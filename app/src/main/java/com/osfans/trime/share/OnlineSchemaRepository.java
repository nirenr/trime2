/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import com.google.gson.JsonParser;
import com.osfans.trime.editor.SchemaDocument;
import com.osfans.trime.editor.OnlineSchemaSelection;
import com.osfans.trime.editor.OnlineRecipeYaml;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** GitHub transport and normalization. All writes stay in private staging until import. */
public final class OnlineSchemaRepository {
    public interface Progress {void update(String message,long bytes,long total);}
    public static final class Cancellation {
        private volatile boolean cancelled;
        private volatile HttpURLConnection connection;
        public boolean isCancelled(){return cancelled;}
        public void cancel(){cancelled=true;HttpURLConnection c=connection;if(c!=null)c.disconnect();}
        public void check()throws IOException{if(cancelled||Thread.currentThread().isInterrupted())throw new InterruptedIOException("下载已取消");}
    }
    public static final class Schema {
        public final String id,name;
        Schema(String id,String name){this.id=id;this.name=name;}
    }
    public static final class Prepared implements AutoCloseable {
        public final OnlineSchemaCatalog.Item item;
        public final File directory;
        public final List<Schema> schemas;
        public final Map<String,String> revisions;
        public List<String> defaults;
        final Map<String,File> files;
        Properties cachedOrigin;
        private boolean closed;
        Prepared(OnlineSchemaCatalog.Item item,File directory,Map<String,File> files,Map<String,String> revisions)throws IOException{
            this.item=item;this.directory=directory;this.files=files;this.revisions=revisions;
            this.defaults=item.defaults;
            List<Schema> list=new ArrayList<>();for(String id:ResourceArchive.schemaIds(files)){Map<String,String> metadata=SchemaDocument.readMetadata(files.get(id+".schema.yaml"),null);list.add(new Schema(id,metadata.getOrDefault("name",id)));}
            if(list.isEmpty())throw new IOException(item.plum==null?"仓库中没有找到根目录的 Rime 输入方案":"此配方只提供扩展资源，请与输入方案一同导入，例如：luna-pinyin emoji");schemas=Collections.unmodifiableList(list);
        }
        public synchronized File packageSelection(List<String> selected,File cache)throws IOException{
            if(closed)throw new IOException("下载内容已释放，请重新下载");
            Set<String> available=new HashSet<>();for(Schema schema:schemas)available.add(schema.id);
            if(selected.isEmpty()||!available.containsAll(selected))throw new IOException("请至少选择一个可用方案");
            File custom=files.get("default.custom.yaml");String before=custom==null?"":readText(custom,1024*1024);
            String patched;
            try{patched=OnlineSchemaSelection.apply(before,selected);}catch(IllegalArgumentException e){throw new IOException("无法合并仓库的启用列表："+e.getMessage(),e);}
            File selection=new File(directory,"selected-default.yaml");writeText(selection,patched);
            Map<String,File> payload=new TreeMap<>(files);payload.put("default.custom.yaml",selection);
            File meta=new File(directory,"online-source.properties");Properties origin=origin();
            try(OutputStream output=new FileOutputStream(meta)){origin.store(output,"Online Rime schema sources");}payload.put("online-source.properties",meta);
            File output=File.createTempFile("schema-",".zip",cache);if(!output.delete())throw new IOException("无法准备安装包");
            try{ResourceArchive.writeZip(ResourceArchive.Type.GROUP,item.name,payload,output);return output;}catch(IOException e){output.delete();throw e;}
        }
        Properties origin(){
            Properties origin=new Properties();
            if(cachedOrigin!=null){origin.putAll(cachedOrigin);return origin;}
            origin.setProperty("catalog.id",item.id);origin.setProperty("catalog.name",item.name);origin.setProperty("download.time",Long.toString(System.currentTimeMillis()));
            origin.setProperty("catalog.author",item.author);origin.setProperty("catalog.repository",item.repositoryUrl());
            for(Map.Entry<String,String> copy:item.copies.entrySet())origin.setProperty("install.copy."+copy.getKey(),copy.getValue());
            for(Map.Entry<String,List<String>> dependency:item.schemaDependencies.entrySet())origin.setProperty("install.dependencies."+dependency.getKey(),String.join(",",dependency.getValue()));
            for(String dictionary:item.emptyDictionaries)origin.setProperty("install.empty_dictionary."+dictionary,"create_if_missing");
            if(item.discovered){origin.setProperty("github.discovery","true");for(OnlineSchemaCatalog.Source source:item.sources)if(!source.supplement)origin.setProperty("github.directory",source.directory);}
            if(item.plum!=null)origin.setProperty("plum.recipe",item.plum.description());
            for(Map.Entry<String,String> revision:revisions.entrySet())origin.setProperty("revision."+revision.getKey(),revision.getValue());
            return origin;
        }
        @Override public synchronized void close(){closed=true;ResourceArchive.deleteTree(directory);}
    }
    private static final long MAX_DOWNLOAD=384L*1024*1024,MAX_EXTRACT=1024L*1024*1024;
    private final File cache;
    public OnlineSchemaRepository(File cache){this.cache=cache;}
    public Prepared prepare(OnlineSchemaCatalog.Item item,Cancellation cancel,Progress progress)throws IOException{
        File stage=ResourceArchive.temporaryDirectory(cache,"stage-");boolean success=false;
        try{
            if(item.plum!=null){Prepared prepared=PlumRecipes.prepare(item,stage,new PlumRecipes.Provider(){
                public PlumRecipes.Checkout get(OnlineSchemaCatalog.Source source)throws IOException{return checkout(source,cancel,progress);}
                public void download(String url,File target)throws IOException{OnlineSchemaRepository.download(url,target,cancel,progress,MAX_DOWNLOAD);}
            },cancel,progress);OnlineSchemaLocal.remember(prepared);success=true;return prepared;}
            Map<String,File> files=new TreeMap<>();Map<String,String> revisions=new LinkedHashMap<>();int index=0;
            for(OnlineSchemaCatalog.Source source:item.sources){
                cancel.check();String message="正在下载 "+(++index)+"/"+item.sources.size()+" · "+source.repo;
                Map<String,File> incoming=source.supplement?new TreeMap<>():files;File directory=source.supplement?new File(stage,"supplement-"+index):stage;
                if(!source.release.isEmpty()){release(source,directory,incoming,revisions,cancel,progress);mergeSupplement(files,incoming);continue;}
                progress.update("正在读取版本 · "+source.repo,0,-1);
                String sha=revision(source,cancel);revisions.put(source.repo,sha);
                File archives=new File(cache,"archives");if(!archives.isDirectory()&&!archives.mkdirs())throw new IOException("无法创建下载缓存");
                File archive=new File(archives,source.repo.replace('/','_')+"-"+sha+".zip");
                if(!archive.isFile()){
                    File part=File.createTempFile("download-",".part",archives);
                    try{download("https://api.github.com/repos/"+source.repo+"/zipball/"+sha,part,cancel,(m,b,t)->progress.update(message,b,t),MAX_DOWNLOAD);cancel.check();if(!part.renameTo(archive))throw new IOException("无法保存下载缓存");}finally{part.delete();}
                }
                progress.update("正在整理依赖 · "+source.repo,0,-1);
                try{extractSource(archive,new File(directory,"payload"),source.repo,incoming,cancel,source.directory);}catch(IOException e){archive.delete();throw e;}
                mergeSupplement(files,incoming);
            }
            cancel.check();if(item.discovered)completeSearchDependencies(files,stage,revisions,cancel,progress);applyCopies(item.copies,files);createEmptyDictionaries(item.emptyDictionaries,files,stage);applySchemaDependencies(item.schemaDependencies,files,stage);mergeSupplement(files,files);PlumRecipes.validatePaths(files.keySet());validateDependencies(files);Prepared prepared=new Prepared(item,stage,files,revisions);OnlineSchemaLocal.remember(prepared);success=true;return prepared;
        }finally{if(!success)ResourceArchive.deleteTree(stage);}
    }
    private static void mergeSupplement(Map<String,File> files,Map<String,File> incoming)throws IOException{
        if(files!=incoming)for(Map.Entry<String,File> entry:incoming.entrySet())files.putIfAbsent(entry.getKey(),entry.getValue());
        long total=0;for(File file:files.values())total+=file.length();if(total>MAX_EXTRACT||files.size()>19000)throw new IOException("合并后的方案资源超过大小限制");
    }
    static void applyCopies(Map<String,String> copies,Map<String,File> files)throws IOException{
        Map<String,File> original=new HashMap<>(files),pending=new LinkedHashMap<>();for(Map.Entry<String,String> entry:copies.entrySet()){
            File source=original.get(entry.getKey());if(source==null)throw new IOException("安装资源缺少文件："+entry.getKey());File existing=original.get(entry.getValue());
            if(existing!=null&&!sameContent(existing,source))throw new IOException("安装文件映射与已有内容冲突："+entry.getValue());
            File other=pending.put(entry.getValue(),source);if(other!=null&&!sameContent(other,source))throw new IOException("安装文件映射目标重复："+entry.getValue());
        }files.putAll(pending);
    }
    private static void applySchemaDependencies(Map<String,List<String>> dependencies,Map<String,File> files,File stage)throws IOException{
        for(Map.Entry<String,List<String>> entry:dependencies.entrySet()){
            String path=entry.getKey()+".schema.yaml";File source=files.get(path);if(source==null)throw new IOException("缺少需要适配的方案："+entry.getKey());
            try{String patched=OnlineRecipeYaml.dependencies(readText(source,1024*1024),entry.getValue());File directory=new File(stage,"adapted");if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("无法创建方案适配目录");File target=ResourceArchive.child(directory,path);writeText(target,patched);files.put(path,target);}catch(IllegalArgumentException e){throw new IOException("方案依赖适配失败："+entry.getKey(),e);}
        }
    }
    private static void createEmptyDictionaries(List<String> dictionaries,Map<String,File> files,File stage)throws IOException{
        for(String id:dictionaries){String path=id+".dict.yaml";if(files.containsKey(path))continue;File directory=new File(stage,"adapted");if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("无法创建用户词库目录");File target=ResourceArchive.child(directory,path);
            writeText(target,"# Empty user dictionary created for this preset\n---\nname: "+id+"\nversion: '1'\nsort: by_weight\nuse_preset_vocabulary: false\n...\n");files.put(path,target);
        }
    }
    private void completeSearchDependencies(Map<String,File> files,File stage,Map<String,String> revisions,Cancellation cancel,Progress progress)throws IOException{
        Map<String,String> known=new HashMap<>();for(String id:new String[]{"luna_pinyin","luna_pinyin_simp","luna_pinyin_tw","luna_pinyin_fluency","luna_quanpin"})known.put(id,"rime/rime-luna-pinyin");for(String id:new String[]{"terra_pinyin","terra_pinyin_12345"})known.put(id,"rime/rime-terra-pinyin");for(String id:new String[]{"cangjie5","cangjie5_express"})known.put(id,"rime/rime-cangjie");known.put("stroke","rime/rime-stroke");known.put("pinyin_simp","rime/rime-pinyin-simp");known.put("loengfan","CanCLID/rime-loengfan");known.put("easy_en","BlindingDark/rime-easy-en");Set<String> loaded=new HashSet<>();
        for(int pass=0;pass<12;pass++){
            cancel.check();String missing=null;
            for(String id:ResourceArchive.schemaIds(files)){for(String required:PlumRecipes.dependenciesIn(readText(files.get(id+".schema.yaml"),1024*1024)))if(!files.containsKey(required+".schema.yaml")){missing=required;break;}if(missing!=null)break;}
            if(missing==null){List<String> absent=missingDictionaryImports(files);if(absent.isEmpty())absent=missingSchemaResources(files);if(absent.isEmpty())return;missing=absent.get(0);}
            String repo=known.get(missing);if(repo==null||!loaded.add(repo))throw new IOException("此搜索方案缺少依赖："+missing+"。请查看项目文档或使用完整发布包 / 东风破配方。");
            progress.update("正在补齐常用依赖 · "+missing,0,-1);PlumRecipes.Checkout checkout=checkout(new OnlineSchemaCatalog.Source(repo,""),cancel,progress);Map<String,File> supplement=new TreeMap<>();extract(checkout.archive,new File(stage,"search-dependency-"+pass),repo,supplement,cancel);mergeSupplement(files,supplement);revisions.put(repo,checkout.revision);
        }throw new IOException("搜索方案依赖过多，请使用完整方案包");
    }
    static List<String> missingDictionaryImports(Map<String,File> files)throws IOException{
        List<String> absent=new ArrayList<>();for(Map.Entry<String,File> entry:files.entrySet())if(entry.getKey().endsWith(".dict.yaml")){
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(new FileInputStream(entry.getValue()),StandardCharsets.UTF_8))){boolean tables=false;int indent=-1,lines=0;String line;while((line=reader.readLine())!=null&&lines++<10000){String text=line.trim();if(text.equals("..."))break;if(text.isEmpty()||text.startsWith("#"))continue;int level=line.length()-line.replaceFirst("^ +","").length();if(tables&&level<=indent&&!text.startsWith("-"))tables=false;if(text.startsWith("import_tables:")){String value=text.substring("import_tables:".length()).split("#",2)[0].trim();if(value.isEmpty()){tables=true;indent=level;}else{try{Object data=((Map<?,?>)OnlineRecipeYaml.read("tables: "+value+"\n")).get("tables");if(!(data instanceof List))throw new IllegalArgumentException();for(Object name:(List<?>)data){if(!(name instanceof String))throw new IllegalArgumentException();checkImportedDictionary((String)name,files,absent);}}catch(IllegalArgumentException e){throw new IOException("搜索方案的词典引用格式不支持："+entry.getKey(),e);}}}else if(tables&&text.startsWith("- "))checkImportedDictionary(text.substring(2).split("#",2)[0].trim().replace("\"","").replace("'",""),files,absent);}}
        }return absent;
    }
    private static void checkImportedDictionary(String name,Map<String,File> files,List<String> absent)throws IOException{if(!name.matches("[A-Za-z0-9_./-]+"))throw new IOException("搜索方案的词典引用格式不支持："+name);ResourceArchive.validatePath(name);if(!files.containsKey(name+".dict.yaml"))absent.add(name);}
    static List<String> missingSchemaResources(Map<String,File> files)throws IOException{
        List<String> absent=new ArrayList<>();for(String id:ResourceArchive.schemaIds(files)){
            boolean grammar=false;int grammarIndent=-1;for(String line:readText(files.get(id+".schema.yaml"),1024*1024).split("\n")){
                String text=line.trim();if(text.isEmpty()||text.startsWith("#"))continue;int indent=line.length()-line.replaceFirst("^ +","").length();if(grammar&&indent<=grammarIndent)grammar=false;if(text.equals("grammar:")){grammar=true;grammarIndent=indent;continue;}
                String field=text.startsWith("dictionary:")?"dictionary:":grammar&&text.startsWith("language:")?"language:":null;if(field==null)continue;String value=text.substring(field.length()).split("#",2)[0].trim().replace("\"","").replace("'","");if(value.isEmpty()||value.equals("null"))continue;
                if(!value.matches("[A-Za-z0-9_./-]+"))throw new IOException("搜索方案的资源引用格式不支持："+id);ResourceArchive.validatePath(value);String path=value+(field.equals("dictionary:")?".dict.yaml":".gram");if(!files.containsKey(path))absent.add(value);
            }
        }return absent;
    }
    private void release(OnlineSchemaCatalog.Source source,File stage,Map<String,File> files,Map<String,String> revisions,Cancellation cancel,Progress progress)throws IOException{
        File directory=new File(cache,"releases");OnlineSchemaRelease.Transport transport=(url,target,limit)->download(url,target,cancel,(m,b,t)->progress.update("正在下载 · "+source.asset,b,t),limit);
        progress.update("正在读取发布版本 · "+source.repo,0,-1);OnlineSchemaRelease.Asset asset=OnlineSchemaRelease.resolve(directory,source,transport);cancel.check();
        progress.update("正在校验下载文件 · "+source.asset,0,-1);File downloaded=OnlineSchemaRelease.obtain(directory,asset,transport,cancel);
        String checksum=asset.sha256.isEmpty()?OnlineSchemaRelease.digest(downloaded,cancel):asset.sha256;
        revisions.put(source.repo+"/"+source.asset,"release="+asset.tag+";asset="+asset.id+";sha256="+checksum);
        progress.update("正在整理发布资源 · "+source.asset,0,-1);
        if(source.path.isEmpty())extractRelease(downloaded,new File(stage,"payload"),source.repo,files,cancel);
        else{
            long bytes=downloaded.length();for(File file:files.values())bytes+=file.length();if(bytes>MAX_EXTRACT)throw new IOException("方案资源总大小超过限制");
            File target=ResourceArchive.child(new File(stage,"payload"),source.path),parent=target.getParentFile();if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("无法创建模型目录");
            File existing=files.get(source.path);if(existing!=null){if(!sameContent(existing,downloaded))throw new IOException("语法模型与方案内文件冲突："+source.path);return;}
            if(!target.createNewFile())throw new IOException("语法模型目标已存在："+source.path);
            long copied=0;try(InputStream in=new BufferedInputStream(new FileInputStream(downloaded));OutputStream out=new BufferedOutputStream(new FileOutputStream(target))){byte[] buffer=new byte[65536];int count;while((count=in.read(buffer))!=-1){cancel.check();copied+=count;if(copied>OnlineSchemaRelease.MAX_RESOURCE)throw new IOException("语法模型超过大小限制");out.write(buffer,0,count);}}if(copied!=asset.size)throw new IOException("语法模型复制不完整，请重试");
            files.put(source.path,target);
        }
    }
    private PlumRecipes.Checkout checkout(OnlineSchemaCatalog.Source source,Cancellation cancel,Progress progress)throws IOException{
        cancel.check();String sha=revision(source,cancel);File archives=new File(cache,"archives");if(!archives.isDirectory()&&!archives.mkdirs())throw new IOException("无法创建下载缓存");
        File archive=new File(archives,source.repo.replace('/','_')+"-"+sha+".zip");
        if(!archive.isFile()){
            File part=File.createTempFile("download-",".part",archives);
            try{download("https://api.github.com/repos/"+source.repo+"/zipball/"+sha,part,cancel,(m,b,t)->progress.update("正在下载 · "+source.repo,b,t),MAX_DOWNLOAD);cancel.check();if(!part.renameTo(archive))throw new IOException("无法保存下载缓存");}finally{part.delete();}
        }return new PlumRecipes.Checkout(source,sha,archive);
    }
    private String revision(OnlineSchemaCatalog.Source source,Cancellation cancel)throws IOException{
        cancel.check();
        if(source.ref.matches("[0-9a-fA-F]{40}"))return source.ref.toLowerCase(Locale.ROOT);
        File versions=new File(cache,"versions");versions.mkdirs();
        File saved=new File(versions,source.repo.replace('/','_')+"-"+Integer.toHexString(source.ref.hashCode())+".txt");
        if(saved.isFile()&&System.currentTimeMillis()-saved.lastModified()<15*60*1000){String value=readText(saved,100).trim();if(value.matches("[0-9a-f]{40}"))return value;}
        File response=File.createTempFile("revision-",".json",cache);
        try{
            download("https://api.github.com/repos/"+source.repo+"/commits/"+URLEncoder.encode(source.ref,"UTF-8").replace("+","%20"),response,cancel,(m,b,t)->{},1024*1024);
            String sha=JsonParser.parseString(readText(response,1024*1024)).getAsJsonObject().get("sha").getAsString();if(!sha.matches("[0-9a-f]{40}"))throw new IOException("GitHub 返回了无效版本");writeText(saved,sha);return sha;
        }catch(RuntimeException e){throw new IOException("无法读取仓库版本",e);}finally{response.delete();}
    }
    public static void download(String address,File target,Cancellation cancel,Progress progress,long limit)throws IOException{
        URL url=new URL(address);
        for(int redirects=0;redirects<6;redirects++){
            cancel.check();if(!url.getProtocol().equals("https"))throw new IOException("下载地址必须使用 HTTPS");
            HttpURLConnection connection=(HttpURLConnection)url.openConnection();cancel.connection=connection;
            connection.setConnectTimeout(20000);connection.setReadTimeout(30000);connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent","Trime-Online-Schemas/1");connection.setRequestProperty("Accept","application/vnd.github+json");
            try{
                int code=connection.getResponseCode();
                if(code>=300&&code<400){String next=connection.getHeaderField("Location");if(next==null)throw new IOException("下载重定向地址为空");url=new URL(url,next);continue;}
                if(code!=200){if(code==403||code==429)throw new IOException("下载源暂时限流，请稍后重试（HTTP "+code+"）");throw new IOException(code==404?"仓库或版本不存在（HTTP 404）":"下载失败（HTTP "+code+"）");}
                long total=connection.getContentLengthLong();if(total>limit)throw new IOException("下载文件过大");long bytes=0,last=0;
                try(InputStream in=new BufferedInputStream(connection.getInputStream());OutputStream out=new BufferedOutputStream(new FileOutputStream(target))){byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1){cancel.check();bytes+=n;if(bytes>limit)throw new IOException("下载文件超过大小限制");out.write(buffer,0,n);long now=System.currentTimeMillis();if(now-last>160){progress.update("下载中",bytes,total);last=now;}}}
                if(total>=0&&bytes!=total)throw new IOException("下载未完成，请重试");cancel.check();progress.update("下载完成",bytes,total);return;
            }catch(UnknownHostException e){throw new IOException("无法连接下载源，请检查网络后重试",e);}
            catch(SocketTimeoutException e){throw new IOException("下载连接超时，请重试",e);}
            finally{connection.disconnect();cancel.connection=null;}
        }
        throw new IOException("下载重定向次数过多");
    }
    static boolean included(String path){
        for(String segment:path.split("/"))if(ResourceArchive.excluded(segment))return false;
        String lower=path.toLowerCase(Locale.ROOT);String name=new File(lower).getName();
        if(Arrays.asList("weasel.yaml","squirrel.yaml","trime.yaml","ibus_rime.yaml","fcitx5.yaml","online-source.properties").contains(name))return false;
        return lower.endsWith(".yaml")||lower.endsWith(".yml")||lower.endsWith(".lua")||lower.endsWith(".txt")||lower.endsWith(".json")||lower.endsWith(".ocd2")||lower.endsWith(".gram");
    }
    static void extract(File archive,File payload,String repo,Map<String,File> files,Cancellation cancel)throws IOException{
        extract(archive,payload,repo,files,cancel,true,"");
    }
    static void extractSource(File archive,File payload,String repo,Map<String,File> files,Cancellation cancel,String directory)throws IOException{
        if(!directory.isEmpty())ResourceArchive.validatePath(directory);extract(archive,payload,repo,files,cancel,true,directory);
    }
    static void extractRelease(File archive,File payload,String repo,Map<String,File> files,Cancellation cancel)throws IOException{
        boolean wrapped=true;String root=null;try(ZipFile zip=new ZipFile(archive)){Enumeration<? extends ZipEntry> entries=zip.entries();while(entries.hasMoreElements()){
            ZipEntry entry=entries.nextElement();String name=entry.getName();if(entry.isDirectory())continue;int at=name.indexOf('/');if(at<1){wrapped=false;break;}String candidate=name.substring(0,at);if(root==null)root=candidate;else if(!root.equals(candidate)){wrapped=false;break;}
        }}extract(archive,payload,repo,files,cancel,wrapped,"");
    }
    private static void extract(File archive,File payload,String repo,Map<String,File> files,Cancellation cancel,boolean wrapped,String directory)throws IOException{
        long bytes=0;for(File file:files.values())bytes+=file.length();int count=0;String root=null;Set<String> seen=new HashSet<>();Map<String,String> caseNames=new HashMap<>();
        try(ZipFile zip=new ZipFile(archive)){
            Enumeration<? extends ZipEntry> entries=zip.entries();while(entries.hasMoreElements()){
                cancel.check();ZipEntry entry=entries.nextElement();if(++count>20000)throw new IOException("仓库文件过多");String full=entry.getName();
                String check=entry.isDirectory()?full.substring(0,full.length()-1):full;ResourceArchive.validatePath(check);
                String path=full;if(wrapped){int slash=full.indexOf('/');if(slash<1)throw new IOException("仓库 ZIP 缺少根目录");String wrapper=full.substring(0,slash);if(root==null)root=wrapper;else if(!root.equals(wrapper))throw new IOException("仓库 ZIP 包含多个根目录");path=full.substring(slash+1);}if(path.isEmpty()||entry.isDirectory())continue;
                if(!seen.add(path))throw new IOException("仓库 ZIP 含重复文件："+path);
                String name=new File(path).getName().toUpperCase(Locale.ROOT);boolean license=name.startsWith("LICENSE")||name.startsWith("COPYING");
                if(!directory.isEmpty()&&!license){if(!path.startsWith(directory+"/"))continue;path=path.substring(directory.length()+1);}
                if(!license&&!included(path))continue;
                if(license)path="online-licenses/"+repo.replace('/','_')+"/"+path;
                for(String part=path;!part.isEmpty();){String before=caseNames.put(part.toLowerCase(Locale.ROOT),part);if(before!=null&&!before.equals(part))throw new IOException("仓库路径大小写冲突："+path);int at=part.lastIndexOf('/');part=at<0?"":part.substring(0,at);}
                long fileLimit=path.endsWith(".gram")?OnlineSchemaRelease.MAX_RESOURCE:256L*1024*1024;
                if(entry.getSize()<0||entry.getSize()>fileLimit||bytes+entry.getSize()>MAX_EXTRACT)throw new IOException("仓库解压文件过大");
                File target=ResourceArchive.child(payload,path),parent=target.getParentFile();if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("仓库目录冲突："+path);
                File temporary=File.createTempFile("source-",".tmp",parent);CRC32 crc=new CRC32();
                try{
                    long size;try(InputStream in=zip.getInputStream(entry);OutputStream out=new BufferedOutputStream(new FileOutputStream(temporary))){size=ResourceArchive.copy(in,out,Math.min(fileLimit,MAX_EXTRACT-bytes),crc);}
                    if(size!=entry.getSize()||crc.getValue()!=entry.getCrc())throw new IOException("ZIP 文件损坏："+path);bytes+=size;
                    File existing=files.get(path);if(existing!=null){if(!sameContent(existing,temporary))throw new IOException("依赖仓库包含不同内容的同名文件："+path);}
                    else{if(target.exists()||!temporary.renameTo(target))throw new IOException("仓库路径冲突："+path);files.put(path,target);if(files.size()>19000)throw new IOException("方案包文件过多");}
                }finally{temporary.delete();}
            }
        }
    }
    private static boolean sameContent(File a,File b)throws IOException{
        if(a.length()!=b.length())return false;
        return Arrays.equals(digest(a),digest(b));
    }
    private static byte[] digest(File file)throws IOException{
        try{MessageDigest digest=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("下载已取消");digest.update(buffer,0,n);}}return digest.digest();}catch(NoSuchAlgorithmException e){throw new IOException(e);}
    }
    static void validateDependencies(Map<String,File> files)throws IOException{
        // Check declared schema dependencies. Dynamic Lua and optional models remain recipe-specific.
        for(String id:ResourceArchive.schemaIds(files)){
            String source=readText(files.get(id+".schema.yaml"),1024*1024);boolean dependencies=false;int indent=-1;
            for(String line:source.split("\n")){
                String text=line.trim();if(text.isEmpty()||text.startsWith("#"))continue;
                int level=line.length()-line.replaceFirst("^ +","").length();
                if(dependencies&&level<=indent&&!text.startsWith("-"))dependencies=false;
                if(text.equals("dependencies:")){dependencies=true;indent=level;continue;}
                if(dependencies&&text.startsWith("- ")){String required=text.substring(2).split("#",2)[0].trim().replace("\"","").replace("'","");if(required.matches("[A-Za-z0-9_.-]+")&&!files.containsKey(required+".schema.yaml"))throw new IOException("缺少方案依赖："+required+"（被 "+id+" 引用）");}
            }
        }
    }
    static String readText(File file,long limit)throws IOException{try(InputStream in=new FileInputStream(file);ByteArrayOutputStream out=new ByteArrayOutputStream()){ResourceArchive.copy(in,out,limit,null);return new String(out.toByteArray(),StandardCharsets.UTF_8);}}
    static void writeText(File file,String text)throws IOException{try(OutputStream out=new FileOutputStream(file)){out.write(text.getBytes(StandardCharsets.UTF_8));}}
}
