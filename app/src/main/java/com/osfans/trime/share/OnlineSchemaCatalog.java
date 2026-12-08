/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import com.google.gson.*;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Declarative sources only: installation never executes repository recipes. */
public final class OnlineSchemaCatalog {
    public static final class Source {
        public final String repo,ref,release,asset,path,directory;
        public final boolean supplement;
        public Source(String repo,String ref)throws IOException{
            this(repo,ref,"","","");
        }
        public Source(String repo,String ref,String release,String asset,String path)throws IOException{
            this(repo,ref,release,asset,path,false);
        }
        public Source(String repo,String ref,String release,String asset,String path,boolean supplement)throws IOException{
            this(repo,ref,release,asset,path,supplement,"");
        }
        public Source(String repo,String ref,String release,String asset,String path,boolean supplement,String directory)throws IOException{
            if(repo==null||!repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")||repo.contains(".."))throw new IOException("GitHub 仓库地址无效");
            if(ref==null||ref.isEmpty())ref="HEAD";
            if(ref.length()>180||!ref.matches("[A-Za-z0-9_./-]+")||ref.contains(".."))throw new IOException("版本或分支名称无效");
            if(!release.isEmpty()){
                if(!release.matches("[A-Za-z0-9_.-]{1,100}")||release.contains(".."))throw new IOException("发布版本名称无效");
                if(!asset.matches("[A-Za-z0-9_.-]{1,180}")||asset.contains(".."))throw new IOException("发布文件名称无效");
                if(path.isEmpty()){if(!asset.endsWith(".zip"))throw new IOException("发布方案包需要使用 ZIP 格式");}
                else{ResourceArchive.validatePath(path);if(!path.endsWith(".gram")||!asset.endsWith(".gram"))throw new IOException("独立发布资源仅支持语法模型");}
            }else if(!asset.isEmpty()||!path.isEmpty())throw new IOException("发布文件需要指定 release");
            this.repo=repo;this.ref=ref;this.release=release;this.asset=asset;this.path=path;
            this.supplement=supplement;
            if(!directory.isEmpty()){ResourceArchive.validatePath(directory);if(!release.isEmpty())throw new IOException("发布资源不能指定源码子目录");}this.directory=directory;
        }
    }
    public static final class Item {
        public final String id,name,category,author,description,requirements;
        public final List<Source> sources;
        public final List<String> defaults;
        public final PlumRecipes.Request plum;
        public final Map<String,String> copies;
        public final Map<String,List<String>> schemaDependencies;
        public final List<String> emptyDictionaries;
        public final boolean discovered;
        Item(String id,String name,String category,String author,String description,String requirements,List<Source> sources,List<String> defaults)throws IOException{
            this(id,name,category,author,description,requirements,sources,defaults,null);
        }
        Item(String id,String name,String category,String author,String description,String requirements,List<Source> sources,List<String> defaults,PlumRecipes.Request plum)throws IOException{
            this(id,name,category,author,description,requirements,sources,defaults,plum,Collections.emptyMap());
        }
        Item(String id,String name,String category,String author,String description,String requirements,List<Source> sources,List<String> defaults,PlumRecipes.Request plum,Map<String,String> copies)throws IOException{
            this(id,name,category,author,description,requirements,sources,defaults,plum,copies,Collections.emptyMap());
        }
        Item(String id,String name,String category,String author,String description,String requirements,List<Source> sources,List<String> defaults,PlumRecipes.Request plum,Map<String,String> copies,Map<String,List<String>> schemaDependencies)throws IOException{
            this(id,name,category,author,description,requirements,sources,defaults,plum,copies,schemaDependencies,Collections.emptyList());
        }
        Item(String id,String name,String category,String author,String description,String requirements,List<Source> sources,List<String> defaults,PlumRecipes.Request plum,Map<String,String> copies,Map<String,List<String>> schemaDependencies,List<String> emptyDictionaries)throws IOException{
            this(id,name,category,author,description,requirements,sources,defaults,plum,copies,schemaDependencies,emptyDictionaries,false);
        }
        Item(String id,String name,String category,String author,String description,String requirements,List<Source> sources,List<String> defaults,PlumRecipes.Request plum,Map<String,String> copies,Map<String,List<String>> schemaDependencies,List<String> emptyDictionaries,boolean discovered)throws IOException{
            if(!id.matches("[A-Za-z0-9_-]{1,80}"))throw new IOException("目录条目标识无效");
            this.id=id;this.name=ResourceArchive.validateName(name);this.category=category;this.author=author;this.description=description;this.requirements=requirements;
            this.sources=Collections.unmodifiableList(sources);this.defaults=Collections.unmodifiableList(defaults);
            this.plum=plum;
            this.copies=Collections.unmodifiableMap(new LinkedHashMap<>(copies));
            Map<String,List<String>> dependencies=new LinkedHashMap<>();for(Map.Entry<String,List<String>> e:schemaDependencies.entrySet())dependencies.put(e.getKey(),Collections.unmodifiableList(new ArrayList<>(e.getValue())));this.schemaDependencies=Collections.unmodifiableMap(dependencies);
            this.emptyDictionaries=Collections.unmodifiableList(new ArrayList<>(emptyDictionaries));
            this.discovered=discovered;
        }
        public String repositoryUrl(){for(Source source:sources)if(!source.release.isEmpty()&&source.path.isEmpty()&&!source.supplement)return "https://github.com/"+source.repo;for(int i=sources.size()-1;i>=0;i--)if(!sources.get(i).supplement)return "https://github.com/"+sources.get(i).repo;return "https://github.com/rime/plum";}
        public boolean matches(String query,String filter){return (filter.equals("全部")||category.equals(filter))&&(name+" "+id+" "+author+" "+description).toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT));}
    }
    public static List<Item> read(InputStream input)throws IOException{
        try{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();ResourceArchive.copy(input,bytes,512*1024,null);
            JsonObject root=JsonParser.parseString(new String(bytes.toByteArray(),StandardCharsets.UTF_8)).getAsJsonObject();
            int version=root.get("version").getAsInt();if(version<1||version>3)throw new IOException("不支持的在线目录版本");
            JsonArray entries=root.getAsJsonArray("packages");if(entries.size()>200)throw new IOException("在线目录条目过多");
            List<Item> result=new ArrayList<>();Set<String> ids=new HashSet<>();
            for(JsonElement element:entries){
                JsonObject entry=element.getAsJsonObject();List<Source> sources=new ArrayList<>();
                for(JsonElement source:entry.getAsJsonArray("sources")){JsonObject s=source.getAsJsonObject();boolean supplement=false;if(s.has("supplement")){if(!s.get("supplement").isJsonPrimitive()||!s.get("supplement").getAsJsonPrimitive().isBoolean())throw new IOException("依赖补充模式需要使用布尔值");supplement=s.get("supplement").getAsBoolean();}Source value=new Source(text(s,"repo",""),text(s,"ref","HEAD"),text(s,"release",""),text(s,"asset",""),text(s,"path",""),supplement);if(version==1&&!value.release.isEmpty())throw new IOException("发布文件来源需要使用第 2 版在线目录");if(version<3&&supplement)throw new IOException("依赖补充模式需要使用第 3 版在线目录");sources.add(value);}
                if(sources.isEmpty()||sources.size()>12)throw new IOException("依赖仓库数量无效");
                List<String> defaults=new ArrayList<>();if(entry.has("defaults"))for(JsonElement id:entry.getAsJsonArray("defaults")){String value=id.getAsString();if(!value.matches("[A-Za-z0-9_.-]+"))throw new IOException("方案 ID 无效");defaults.add(value);}
                Map<String,String> copies=new LinkedHashMap<>();if(entry.has("copies")){if(version<3)throw new IOException("安装文件映射需要使用第 3 版在线目录");for(Map.Entry<String,JsonElement> copy:entry.getAsJsonObject("copies").entrySet()){String from=ResourceArchive.validatePath(copy.getKey()),to=ResourceArchive.validatePath(copy.getValue().getAsString());if(!OnlineSchemaRepository.included(from)||!OnlineSchemaRepository.included(to))throw new IOException("安装文件映射不支持此文件类型");copies.put(from,to);}if(copies.size()>32)throw new IOException("安装文件映射过多");}
                Map<String,List<String>> schemaDependencies=new LinkedHashMap<>();if(entry.has("schema_dependencies")){if(version<3)throw new IOException("方案依赖适配需要使用第 3 版在线目录");for(Map.Entry<String,JsonElement> dependency:entry.getAsJsonObject("schema_dependencies").entrySet()){if(!dependency.getKey().matches("[A-Za-z0-9_.-]+")||dependency.getKey().contains(".."))throw new IOException("待适配方案 ID 无效");List<String> values=new ArrayList<>();for(JsonElement id:dependency.getValue().getAsJsonArray()){String value=id.getAsString();if(!value.matches("[A-Za-z0-9_.-]+")||value.contains(".."))throw new IOException("方案依赖 ID 无效");values.add(value);}if(values.size()>64)throw new IOException("适配方案依赖过多");schemaDependencies.put(dependency.getKey(),values);}if(schemaDependencies.size()>32)throw new IOException("待适配方案过多");}
                List<String> emptyDictionaries=new ArrayList<>();if(entry.has("empty_dictionaries")){if(version<3)throw new IOException("空白用户词库需要使用第 3 版在线目录");for(JsonElement value:entry.getAsJsonArray("empty_dictionaries")){String id=value.getAsString();if(!id.matches("[A-Za-z0-9_-]{1,100}"))throw new IOException("用户词库名称无效");emptyDictionaries.add(id);}if(emptyDictionaries.size()>16)throw new IOException("用户词库数量过多");}
                Item item=new Item(text(entry,"id",""),text(entry,"name",""),text(entry,"category","其他"),text(entry,"author",""),text(entry,"description",""),text(entry,"requirements",""),sources,defaults,null,copies,schemaDependencies,emptyDictionaries);
                if(!ids.add(item.id))throw new IOException("在线目录有重复条目");result.add(item);
            }
            return Collections.unmodifiableList(result);
        }catch(IllegalStateException|NullPointerException|JsonParseException|NumberFormatException e){throw new IOException("在线目录格式错误",e);}
    }
    private static String text(JsonObject object,String key,String fallback)throws IOException{String value=object.has(key)?object.get(key).getAsString():fallback;if(value.length()>2048)throw new IOException("在线目录文本过长");return value;}
    public static Item custom(String address,String ref)throws IOException{
        String repo=address.trim();
        if(repo.startsWith("https://")){
            try{URI uri=URI.create(repo);if(!"github.com".equalsIgnoreCase(uri.getHost())||uri.getUserInfo()!=null||uri.getPort()!=-1||uri.getQuery()!=null||uri.getFragment()!=null)throw new IllegalArgumentException();repo=uri.getPath().replaceFirst("^/","").replaceFirst("/$","");}catch(IllegalArgumentException e){throw new IOException("请输入 GitHub 仓库首页地址或 owner/repo",e);}
        }
        repo=repo.replaceFirst("\\.git$","");Source source=new Source(repo,ref.trim());
        return new Item("custom-"+Integer.toHexString(repo.toLowerCase(Locale.ROOT).hashCode()),repo.substring(repo.indexOf('/')+1),"其他",repo.substring(0,repo.indexOf('/')),"自定义仓库：下载后检查方案和依赖。","仓库需要包含完整 Rime 文件及所需依赖",new ArrayList<>(Collections.singletonList(source)),new ArrayList<>());
    }
}
