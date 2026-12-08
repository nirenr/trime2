/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import com.osfans.trime.editor.OnlineRecipeYaml;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/** Native, declarative Plum v1/v2 recipe resolution into the existing resource importer. */
public final class PlumRecipes {
    public static final String OFFICIAL_URL="https://raw.githubusercontent.com/rime/plum/master/catalog.toml";
    public static final class Catalog {
        final Map<String,Object> recipes;final String origin;
        Catalog(Map<String,Object> recipes,String origin)throws IOException{if(recipes.isEmpty()||recipes.size()>200)throw new IOException("东风破目录条目数量无效");this.recipes=recipes;this.origin=origin;}
        public List<OnlineSchemaCatalog.Item> items()throws IOException{
            List<OnlineSchemaCatalog.Item> items=new ArrayList<>();
            for(String key:recipes.keySet()){
                Map<String,Object> recipe=map(recipes.get(key));String source=string(recipe,"source","");
                String category=category(key,source.isEmpty());String description=string(recipe,"description",source.isEmpty()?"按配方安装所含资源及依赖":"官方东风破方案，自动整理配方依赖");
                items.add(makeItem(":"+key,"",this,string(recipe,"name",key),category,description));
            }return items;
        }
    }
    public static final class Request {
        final String text,branch;final Catalog catalog;
        Request(String text,String branch,Catalog catalog){this.text=text;this.branch=branch;this.catalog=catalog;}
        public String description(){return text;}
    }
    public static Catalog catalog(String text,String origin)throws IOException{
        Map<String,Object> root=PlumToml.read(text);only(root,"recipes");return new Catalog(map(root.get("recipes")),origin);
    }
    public static OnlineSchemaCatalog.Item item(String reference,String branch,Catalog catalog)throws IOException{
        parseCalls(reference);return makeItem(reference.trim(),branch,catalog,"东风破 · "+shortName(reference),"其他","按东风破配方下载方案、词库和所需依赖。");
    }
    private static String shortName(String reference){String first=reference.trim().split("\\s+",2)[0].replaceAll("[:/]+"," · ").replaceFirst("^ · ","");return first.length()>55?first.substring(0,55)+"…":first;}
    private static OnlineSchemaCatalog.Item makeItem(String reference,String branch,Catalog catalog,String name,String category,String description)throws IOException{
        List<Call> calls=parseCalls(reference);String repo="rime/plum";String target=calls.get(0).target;
        if(target.contains("/")){String prefix=target.split(":",2)[0];repo=source(prefix,branch).repo;}
        else{String key=target.replaceFirst("^:","");Object entry=catalog.recipes.get(key);if(entry instanceof Map){String src=string(map(entry),"source","");if(!src.isEmpty())repo=source(src,branch).repo;}}
        String canonical=reference.trim()+"@"+branch+"#"+catalog.origin;
        return new OnlineSchemaCatalog.Item("plum-"+digest(canonical.getBytes(StandardCharsets.UTF_8)).substring(0,24),name,category,"东风破",description,"下载后选择启用方案，再导入独立方案组",new ArrayList<>(Collections.singletonList(new OnlineSchemaCatalog.Source(repo,branch))),new ArrayList<>(),new Request(reference.trim(),branch,catalog));
    }
    private static String category(String key,boolean group){
        if(Arrays.asList("prelude","essay","emoji","octagram").contains(key))return "扩展资源";if(group)return "方案集";
        if(key.equals("bopomofo"))return "注音";if(key.equals("double-pinyin"))return "双拼";
        if(Arrays.asList("cangjie","quick","stroke","array","wubi","scj").contains(key))return "形码";
        if(Arrays.asList("cantonese","jyutping","wugniu","soutzoe","middle-chinese").contains(key))return "方言";
        if(key.equals("ipa"))return "其他";return "拼音";
    }
    static final class Call {final String target;final Map<String,String> params=new TreeMap<>();Call(String target){this.target=target;}}
    static List<Call> parseCalls(String input)throws IOException{
        if(input==null||input.trim().isEmpty()||input.length()>2048)throw new IOException("请输入东风破配方名称或仓库地址");
        List<Call> result=new ArrayList<>();
        for(String token:input.trim().split("\\s+")){
            if(token.matches("[A-Za-z0-9_-]+=.*")){if(result.isEmpty())throw new IOException("参数需要放在配方名称后面");parameter(result.get(result.size()-1).params,token);continue;}
            String[] legacy=token.split(":",3);String target=legacy.length==3?legacy[0]+":"+legacy[1]:token;
            if(!target.matches("[A-Za-z0-9_./@:-]+")||target.contains("..")||target.contains("\\")||target.endsWith(":"))throw new IOException("东风破配方地址无效");
            Call call=new Call(target);if(legacy.length==3)for(String p:legacy[2].split(","))parameter(call.params,p);
            result.add(call);if(result.size()>24)throw new IOException("一次最多导入 24 个配方");
        }return result;
    }
    private static void parameter(Map<String,String> params,String token)throws IOException{
        int at=token.indexOf('=');if(at<1||!token.substring(0,at).matches("[A-Za-z0-9_-]+")||token.length()>300)throw new IOException("配方参数格式应为 名称=值");
        String key=token.substring(0,at),value=token.substring(at+1);if(params.put(key,value)!=null)throw new IOException("配方参数重复："+key);
    }
    static OnlineSchemaCatalog.Source source(String ref,String branch)throws IOException{
        String[] parts=ref.split("@",-1);if(parts.length>2||(parts.length==2&&parts[1].isEmpty()))throw new IOException("配方分支名称无效");
        String repo=parts[0];if(!repo.contains("/"))repo="rime/rime-"+repo.replaceFirst("^rime-","");
        return new OnlineSchemaCatalog.Source(repo,parts.length==2?parts[1]:branch);
    }

    interface Provider {Checkout get(OnlineSchemaCatalog.Source source)throws IOException;void download(String url,File target)throws IOException;}
    static final class Checkout {
        final OnlineSchemaCatalog.Source source;final String revision;final File archive;
        Checkout(OnlineSchemaCatalog.Source source,String revision,File archive){this.source=source;this.revision=revision;this.archive=archive;}
        String read(String path)throws IOException{
            ResourceArchive.validatePath(path);try(ZipFile zip=new ZipFile(archive)){Enumeration<? extends ZipEntry> entries=zip.entries();String root=null;while(entries.hasMoreElements()){
                ZipEntry entry=entries.nextElement();String name=entry.getName();int slash=name.indexOf('/');if(slash<1)throw new IOException("仓库 ZIP 缺少根目录");String wrapper=name.substring(0,slash);if(root==null)root=wrapper;else if(!root.equals(wrapper))throw new IOException("仓库 ZIP 包含多个根目录");
                if(!entry.isDirectory()&&name.substring(slash+1).equals(path)){try(InputStream in=zip.getInputStream(entry);ByteArrayOutputStream out=new ByteArrayOutputStream()){ResourceArchive.copy(in,out,512*1024,null);return new String(out.toByteArray(),StandardCharsets.UTF_8);}}
            }}catch(ZipException e){archive.delete();throw new IOException("配方仓库 ZIP 已损坏，请重试下载",e);}return null;
        }
    }
    static OnlineSchemaRepository.Prepared prepare(OnlineSchemaCatalog.Item item,File stage,Provider provider,OnlineSchemaRepository.Cancellation cancel,OnlineSchemaRepository.Progress progress)throws IOException{
        try{Session session=new Session(item,stage,provider,cancel,progress);for(Call call:parseCalls(item.plum.text))session.resolve(call,item.plum.catalog,0);
            session.completeDependencies();cancel.check();validatePaths(session.files.keySet());OnlineSchemaRepository.validateDependencies(session.files);
            OnlineSchemaRepository.Prepared prepared=new OnlineSchemaRepository.Prepared(item,stage,session.files,session.revisions);
            Set<String> available=new HashSet<>();for(OnlineSchemaRepository.Schema schema:prepared.schemas)available.add(schema.id);
            if(!available.containsAll(session.enabled))throw new IOException("配方启用列表包含未提供的方案："+session.enabled);
            prepared.defaults=Collections.unmodifiableList(new ArrayList<>(session.enabled));return prepared;
        }catch(IllegalArgumentException e){throw new IOException("东风破配方无法解析："+e.getMessage(),e);}
    }
    private static final class Session {
        final OnlineSchemaCatalog.Item item;final File stage;final Provider provider;final OnlineSchemaRepository.Cancellation cancel;final OnlineSchemaRepository.Progress progress;
        final Map<String,File> files=new TreeMap<>();final Map<String,String> revisions=new LinkedHashMap<>();final Set<String> enabled=new LinkedHashSet<>(),visiting=new HashSet<>(),done=new HashSet<>();
        final Map<String,Checkout> checkouts=new LinkedHashMap<>();final Map<String,Map<String,File>> unpacked=new HashMap<>();boolean supplement;long stagedBytes;int externalFiles;
        Session(OnlineSchemaCatalog.Item item,File stage,Provider provider,OnlineSchemaRepository.Cancellation cancel,OnlineSchemaRepository.Progress progress){this.item=item;this.stage=stage;this.provider=provider;this.cancel=cancel;this.progress=progress;}
        Checkout checkout(OnlineSchemaCatalog.Source source)throws IOException{
            String key=source.repo+"@"+source.ref;Checkout data=checkouts.get(key);if(data==null){if(checkouts.size()>=48)throw new IOException("配方依赖仓库过多");cancel.check();progress.update("正在读取配方 · "+key,0,-1);data=provider.get(source);checkouts.put(key,data);revisions.put(key,data.revision);}return data;
        }
        Map<String,File> unpack(Checkout checkout)throws IOException{
            String key=checkout.source.repo+"@"+checkout.source.ref;Map<String,File> found=unpacked.get(key);if(found==null){found=new TreeMap<>();try{OnlineSchemaRepository.extract(checkout.archive,new File(stage,"source-"+unpacked.size()),checkout.source.repo,found,cancel);}catch(IOException e){checkout.archive.delete();throw e;}for(File file:found.values())stagedBytes+=file.length();if(stagedBytes>1024L*1024*1024)throw new IOException("配方整理后的资源超过大小限制");unpacked.put(key,found);}return new TreeMap<>(found);
        }
        void resolve(Call call,Catalog scope,int depth)throws IOException{
            cancel.check();if(depth>32||done.size()>160)throw new IOException("配方依赖层数或数量过多");
            String identity=scope.origin+"/"+call.target+call.params+(supplement?"/supplement":"");if(done.contains(identity))return;if(!visiting.add(identity))throw new IOException("东风破配方存在循环依赖："+call.target);
            try{
                String target=call.target;int colon=target.indexOf(':');String prefix=colon<0?target:target.substring(0,colon),name=colon<0?"":target.substring(colon+1);
                Object entry=null;
                if(prefix.isEmpty()||(colon<0&&!target.contains("/")&&!target.contains("@")))entry=scope.recipes.get(prefix.isEmpty()?name:target.replaceFirst("^rime-",""));
                if(prefix.equals("rime/plum")&&scope.origin.equals("rime/plum")&&!name.isEmpty())entry=scope.recipes.get(name);
                if(entry!=null){applyEntry(map(entry),call.params,scope,depth);}
                else if(prefix.isEmpty())throw new IOException("目录中没有此东风破配方："+name);
                else{
                    OnlineSchemaCatalog.Source src=source(prefix,item.plum.branch);
                    if(!prefix.contains("@"))for(Object value:scope.recipes.values()){String raw=string(map(value),"source","");if(!raw.isEmpty()&&source(raw,"").repo.equals(src.repo)){src=source(raw,item.plum.branch);break;}}
                    Checkout data=checkout(src);Catalog local=scope;String catalogText=data.read("catalog.toml");if(catalogText!=null)local=catalog(catalogText,src.repo+"@"+src.ref);
                    if(!name.isEmpty()&&local!=scope&&local.recipes.containsKey(name))applyEntry(map(local.recipes.get(name)),call.params,local,depth);
                    else{
                        // Bare official repository references inherit catalog dependencies as aliases do.
                        if(name.isEmpty())for(Object value:scope.recipes.values()){Map<String,Object> candidate=map(value);String raw=string(candidate,"source","");if(!raw.isEmpty()&&source(raw,"").repo.equals(src.repo))dependencies(candidate,call.params,scope,depth);}
                        install(data,name,call.params,local,null,depth);
                    }
                }
                done.add(identity);
            }finally{visiting.remove(identity);}
        }
        void applyEntry(Map<String,Object> entry,Map<String,String> provided,Catalog scope,int depth)throws IOException{
            only(entry,"name","description","source","dependencies","install","params","steps","catalogs");
            if(!list(entry.get("catalogs")).isEmpty())throw new IOException("此配方使用局部目录 catalogs，当前尚不支持");
            Map<String,String> params=parameters(mapOrEmpty(entry.get("params")),provided);
            dependencies(entry,params,scope,depth);String src=expand(string(entry,"source",""),params);
            if(!src.isEmpty())install(checkout(source(src,item.plum.branch)),"",params,scope,mapOrEmpty(entry.get("install")),depth);
            steps(list(entry.get("steps")),params,scope,depth);
        }
        void dependencies(Map<String,Object> entry,Map<String,String> params,Catalog scope,int depth)throws IOException{
            for(Object dependency:list(entry.get("dependencies")))invoke(dependency,params,scope,depth+1);
        }
        void invoke(Object target,Map<String,String> params,Catalog scope,int depth)throws IOException{
            Call call;if(target instanceof String)call=single(expand((String)target,params));else{Map<String,Object> data=map(target);only(data,"recipe","params");call=single(expand(string(data,"recipe",""),params));for(Map.Entry<String,Object> p:mapOrEmpty(data.get("params")).entrySet())call.params.put(p.getKey(),expand(asString(p.getValue()),params));}resolve(call,scope,depth);
        }
        void install(Checkout data,String name,Map<String,String> provided,Catalog scope,Map<String,Object> override,int depth)throws IOException{
            String toml=data.read(name.isEmpty()?"recipe.toml":name+".recipe.toml");String yaml=toml==null?data.read(name.isEmpty()?"recipe.yaml":name+".recipe.yaml"):null;
            if(!name.isEmpty()&&toml==null&&yaml==null)throw new IOException("仓库中找不到配方："+name);
            if(toml!=null){Map<String,Object> document=PlumToml.read(toml);only(document,"recipe","install","params","steps");Map<String,Object> recipe=mapOrEmpty(document.get("recipe"));only(recipe,"id","name","description","source","build","catalogs","dependencies","steps");
                if(recipe.get("build")!=null||!list(recipe.get("catalogs")).isEmpty())throw new IOException("此配方需要尚不支持的 build 或局部目录操作");
                Map<String,String> params=parameters(mapOrEmpty(document.get("params")),provided);dependencies(recipe,params,scope,depth);
                String src=expand(string(recipe,"source",""),params);if(!src.isEmpty()&&!source(src,item.plum.branch).repo.equals(data.source.repo))resolve(single(src),scope,depth+1);
                else copy(unpack(data),override!=null&&!override.isEmpty()?override:mapOrEmpty(document.get("install")),params);
                steps(list(recipe.get("steps")),params,scope,depth);steps(list(document.get("steps")),params,scope,depth);
            }else if(yaml!=null)legacy(data,name,map(OnlineRecipeYaml.read(yaml)),provided,scope,depth);
            else{if(!provided.isEmpty()&&override==null)throw new IOException("此仓库没有声明可接受的配方参数");copy(unpack(data),override==null?Collections.emptyMap():override,provided);}
        }
        void legacy(Checkout data,String name,Map<String,Object> document,Map<String,String> provided,Catalog scope,int depth)throws IOException{
            only(document,"recipe","install_files","download_files","patch_files","dependencies");Map<String,Object> recipe=mapOrEmpty(document.get("recipe"));only(recipe,"Rx","args","description");
            if(!name.isEmpty()&&!string(recipe,"Rx",name).equals(name))throw new IOException("配方 Rx 与文件名不一致");
            Map<String,String> params=new TreeMap<>();for(Object arg:list(recipe.get("args"))){String declaration=asString(arg);int at=declaration.indexOf('=');String key=at<0?declaration:declaration.substring(0,at);if(!key.matches("[A-Za-z0-9_-]+"))throw new IOException("配方参数声明无效");params.put(key,at<0?null:declaration.substring(at+1));}
            for(Map.Entry<String,String> p:provided.entrySet()){if(!params.containsKey(p.getKey()))throw new IOException("配方不接受参数："+p.getKey());params.put(p.getKey(),p.getValue());}
            dependencies(document,params,scope,depth);Map<String,File> available=unpack(data);
            for(String raw:patterns(document.get("download_files"))){cancel.check();if(++externalFiles>256)throw new IOException("配方额外下载文件过多");String spec=expand(raw,params);int sep=spec.indexOf("::");String url=sep<0?spec:spec.substring(sep+2),path=sep<0?filename(url):spec.substring(0,sep);ResourceArchive.validatePath(path);if(!OnlineSchemaRepository.included(path))throw new IOException("配方下载了不支持的资源文件："+path);File file=ResourceArchive.child(new File(stage,"external"),path);if(!file.getParentFile().isDirectory()&&!file.getParentFile().mkdirs())throw new IOException("无法创建配方下载目录");provider.download(url,file);stagedBytes+=file.length();if(stagedBytes>1024L*1024*1024)throw new IOException("配方整理后的资源超过大小限制");available.put(path,file);revisions.put("download."+url,digestFile(file));}
            if(document.containsKey("install_files")){Map<String,Object> rules=new LinkedHashMap<>();rules.put("source",patterns(document.get("install_files")));copy(available,rules,params);}else for(Map.Entry<String,File> e:available.entrySet())if(e.getKey().startsWith("online-licenses/"))put(e.getKey(),e.getValue());
            for(Map.Entry<String,Object> patch:mapOrEmpty(document.get("patch_files")).entrySet()){
                String path=expand(patch.getKey(),params);ResourceArchive.validatePath(path);if(!path.endsWith(".yaml")||!OnlineSchemaRepository.included(path))throw new IOException("配方补丁目标不支持："+path);
                File before=files.get(path);String source=before==null?"":OnlineSchemaRepository.readText(before,1024*1024);write(path,OnlineRecipeYaml.append(source,expandData(patch.getValue(),params)));
            }
        }
        void copy(Map<String,File> available,Map<String,Object> rules,Map<String,String> params)throws IOException{
            only(rules,"source","assets","exclude");List<String> include=new ArrayList<>();include.addAll(patterns(rules.get("source")));include.addAll(patterns(rules.get("assets")));boolean explicit=rules.containsKey("source")||rules.containsKey("assets");List<String> exclude=patterns(rules.get("exclude"));
            for(String pattern:include)glob(expand(pattern,params),"");for(String pattern:exclude)glob(expand(pattern,params),"");
            for(Map.Entry<String,File> e:available.entrySet()){
                cancel.check();
                String path=e.getKey();boolean license=path.startsWith("online-licenses/");if(!license&&(path.equals("recipe.yaml")||path.endsWith(".recipe.yaml")))continue;
                if(license||((!explicit||matches(include,path,params))&&!matches(exclude,path,params)))put(path,e.getValue());
            }
            long size=0;for(File file:files.values())size+=file.length();if(files.size()>19000||size>1024L*1024*1024)throw new IOException("配方合并后的资源过大");
        }
        void put(String path,File file){if(supplement)files.putIfAbsent(path,file);else files.put(path,file);}
        void write(String path,String text)throws IOException{ResourceArchive.validatePath(path);File file=ResourceArchive.child(new File(stage,"patch-"+revisions.size()+"-"+done.size()),path);if(!file.getParentFile().isDirectory()&&!file.getParentFile().mkdirs())throw new IOException("无法创建补丁目录");OnlineSchemaRepository.writeText(file,text);files.put(path,file);}
        void steps(List<?> steps,Map<String,String> params,Catalog scope,int depth)throws IOException{
            for(Object step:steps){cancel.check();if(step instanceof String){invoke(step,params,scope,depth+1);continue;}Map<String,Object> data=map(step);if(data.containsKey("recipe")){invoke(data,params,scope,depth+1);continue;}if(data.size()!=1)throw new IOException("配方步骤格式不支持");
                if(data.containsKey("add")){for(Object id:list(data.get("add")))enabled.add(schemaId(expand(asString(id),params)));}
                else if(data.containsKey("select")){String selected=schemaId(expand(asString(data.get("select")),params));List<String> rest=new ArrayList<>(enabled);enabled.clear();enabled.add(selected);enabled.addAll(rest);}
                else if(data.containsKey("patch")){Map<String,Object> patch=map(data.get("patch"));only(patch,"config","key","value");if(!patch.containsKey("value"))throw new IOException("配方补丁缺少 value");String config=expand(string(patch,"config",""),params);if(!config.matches("[A-Za-z0-9_.-]+")||config.contains(".."))throw new IOException("配方补丁配置名无效");String path=config+".custom.yaml",key=expand(string(patch,"key",""),params);if(key.isEmpty()||key.length()>512)throw new IOException("配方补丁键无效");Object value=expandData(patch.get("value"),params);if(value instanceof String)value=map(OnlineRecipeYaml.read("value: "+value+"\n")).get("value");File before=files.get(path);write(path,OnlineRecipeYaml.patch(before==null?"":OnlineSchemaRepository.readText(before,1024*1024),key,value));}
                else throw new IOException("此配方步骤暂不支持："+data.keySet());
            }
        }
        void completeDependencies()throws IOException{
            // Upstream catalogs sometimes omit reverse-lookup dependencies used by sibling schemas.
            supplement=true;try{for(int pass=0;pass<12;pass++){
                String missing=null;for(String id:ResourceArchive.schemaIds(files)){String text=OnlineSchemaRepository.readText(files.get(id+".schema.yaml"),1024*1024);for(String required:dependenciesIn(text))if(!files.containsKey(required+".schema.yaml")){missing=required;break;}if(missing!=null)break;}
                if(missing==null)return;String recipe=SCHEMA_RECIPES.get(missing);if(recipe==null)throw new IOException("配方缺少输入方案依赖："+missing);String path=missing+".schema.yaml";resolve(single(recipe),item.plum.catalog,0);if(!files.containsKey(path))throw new IOException("无法补齐配方依赖："+missing);
            }throw new IOException("配方依赖过多");}finally{supplement=false;}
        }
    }
    private static final Map<String,String> SCHEMA_RECIPES=new HashMap<>();
    static{for(String id:new String[]{"luna_pinyin","luna_pinyin_simp","luna_pinyin_fluency","luna_pinyin_tw","luna_quanpin"})SCHEMA_RECIPES.put(id,"luna-pinyin");for(String id:new String[]{"terra_pinyin","terra_pinyin_12345"})SCHEMA_RECIPES.put(id,"terra-pinyin");for(String id:new String[]{"cangjie5","cangjie5_express"})SCHEMA_RECIPES.put(id,"cangjie");SCHEMA_RECIPES.put("stroke","stroke");SCHEMA_RECIPES.put("pinyin_simp","pinyin-simp");SCHEMA_RECIPES.put("loengfan","CanCLID/rime-loengfan");}
    static List<String> dependenciesIn(String source){List<String> result=new ArrayList<>();boolean active=false;int indent=-1;for(String line:source.split("\n")){String text=line.trim();if(text.isEmpty()||text.startsWith("#"))continue;int level=line.length()-line.replaceFirst("^ +","").length();if(active&&level<=indent&&!text.startsWith("-"))active=false;if(text.equals("dependencies:")){active=true;indent=level;}else if(active&&text.startsWith("- ")){String required=text.substring(2).split("#",2)[0].trim().replace("\"","").replace("'","");if(required.matches("[A-Za-z0-9_.-]+"))result.add(required);}}return result;}
    private static Call single(String text)throws IOException{List<Call> calls=parseCalls(text);if(calls.size()!=1)throw new IOException("依赖项只能引用一个配方");return calls.get(0);}
    private static String schemaId(String text)throws IOException{if(!text.matches("[A-Za-z0-9_.-]+")||text.contains(".."))throw new IOException("配方方案 ID 无效");return text;}
    private static Map<String,String> parameters(Map<String,Object> definitions,Map<String,String> provided)throws IOException{
        Map<String,String> params=new TreeMap<>();for(String key:provided.keySet())if(!definitions.containsKey(key))throw new IOException("配方不接受参数："+key);
        for(Map.Entry<String,Object> e:definitions.entrySet()){Map<String,Object> def=map(e.getValue());only(def,"required","default","values","description");String value=provided.get(e.getKey());if(value==null&&def.get("default")!=null)value=asString(def.get("default"));if(value==null&&Boolean.TRUE.equals(def.get("required")))throw new IOException("配方缺少必填参数："+e.getKey()+"（在配方后填写 "+e.getKey()+"=值）");if(value!=null){List<?> choices=list(def.get("values"));if(!choices.isEmpty()&&!choices.contains(value))throw new IOException("配方参数 "+e.getKey()+" 可选值："+choices);params.put(e.getKey(),value);}}return params;
    }
    private static String expand(String text,Map<String,String> params)throws IOException{
        Matcher legacy=Pattern.compile("\\$\\{([A-Za-z0-9_-]+)(?::-([^}]*))?\\}").matcher(text);StringBuffer output=new StringBuffer();while(legacy.find()){String value=params.get(legacy.group(1));if(value==null||value.isEmpty())value=legacy.group(2);if(value==null)throw new IOException("配方缺少参数："+legacy.group(1));legacy.appendReplacement(output,Matcher.quoteReplacement(value));}legacy.appendTail(output);
        Matcher modern=Pattern.compile("(?<!\\$)\\{([A-Za-z0-9_-]+)\\}").matcher(output.toString());StringBuffer expanded=new StringBuffer();while(modern.find()){String value=params.get(modern.group(1));if(value==null)throw new IOException("配方缺少参数："+modern.group(1));modern.appendReplacement(expanded,Matcher.quoteReplacement(value));}modern.appendTail(expanded);
        String value=expanded.toString();if(value.contains("$(")||value.contains("${")||value.contains("`"))throw new IOException("配方含尚不支持的脚本表达式");return value;
    }
    private static Object expandData(Object value,Map<String,String> params)throws IOException{if(value instanceof String)return expand((String)value,params);if(value instanceof Map){Map<String,Object> result=new LinkedHashMap<>();for(Map.Entry<String,Object> e:map(value).entrySet())result.put(expand(e.getKey(),params),expandData(e.getValue(),params));return result;}if(value instanceof List){List<Object> result=new ArrayList<>();for(Object x:(List<?>)value)result.add(expandData(x,params));return result;}return value;}
    private static List<String> patterns(Object data)throws IOException{List<String> result=new ArrayList<>();if(data==null)return result;if(data instanceof List){for(Object x:(List<?>)data)result.add(asString(x));}else if(data instanceof String){for(String line:((String)data).split("\\r?\\n")){String text=line.trim();if(text.isEmpty()||text.startsWith("#"))continue;for(String part:text.split("\\s+"))result.add(part);}}else throw new IOException("配方文件列表格式不支持");return result;}
    static boolean glob(String pattern,String path)throws IOException{
        if(pattern.startsWith("/")||pattern.contains("..")||pattern.contains("\\")||pattern.length()>300||pattern.contains("[")||pattern.contains("{")||pattern.isEmpty())throw new IOException("配方文件模式不支持（支持 *、** 和 ?）："+pattern);
        StringBuilder regex=new StringBuilder("^");for(int i=0;i<pattern.length();i++){char c=pattern.charAt(i);if(c=='*'){if(i+1<pattern.length()&&pattern.charAt(i+1)=='*'){i++;if(i+1<pattern.length()&&pattern.charAt(i+1)=='/'){i++;regex.append("(?:.*/)?");}else regex.append(".*");}else regex.append("[^/]*");}else if(c=='?')regex.append("[^/]");else regex.append(Pattern.quote(String.valueOf(c)));}return path.matches(regex.append('$').toString());
    }
    static void validatePaths(Set<String> paths)throws IOException{
        Map<String,String> seen=new HashMap<>();for(String path:paths){for(String part=path;!part.isEmpty();){String before=seen.put(part.toLowerCase(Locale.ROOT),part);if(before!=null&&!before.equals(part))throw new IOException("配方合并后出现路径大小写冲突："+path);int at=part.lastIndexOf('/');part=at<0?"":part.substring(0,at);}
            int slash=path.lastIndexOf('/');while(slash>=0){if(paths.contains(path.substring(0,slash)))throw new IOException("配方合并后文件与目录冲突："+path);slash=path.lastIndexOf('/',slash-1);}
        }
    }
    private static boolean matches(List<String> patterns,String path,Map<String,String> params)throws IOException{for(String pattern:patterns)if(glob(expand(pattern,params),path))return true;return false;}
    private static String filename(String address)throws IOException{try{URI uri=URI.create(address);if(!"https".equals(uri.getScheme()))throw new IllegalArgumentException();String path=uri.getPath();return path.substring(path.lastIndexOf('/')+1);}catch(RuntimeException e){throw new IOException("配方下载地址需要使用 HTTPS",e);}}
    private static String digest(byte[] data)throws IOException{try{return ImportHistory.hex(MessageDigest.getInstance("SHA-256").digest(data));}catch(NoSuchAlgorithmException e){throw new IOException(e);}}
    private static String digestFile(File file)throws IOException{try{MessageDigest md=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)md.update(buf,0,n);}return ImportHistory.hex(md.digest());}catch(NoSuchAlgorithmException e){throw new IOException(e);}}
    private static void only(Map<String,Object> map,String...allowed)throws IOException{Set<String> keys=new HashSet<>(Arrays.asList(allowed));for(String key:map.keySet())if(!keys.contains(key))throw new IOException("尚不支持的配方字段："+key);}
    @SuppressWarnings("unchecked") private static Map<String,Object> map(Object value)throws IOException{if(!(value instanceof Map))throw new IOException("配方需要映射结构");return (Map<String,Object>)value;}
    private static Map<String,Object> mapOrEmpty(Object value)throws IOException{return value==null?Collections.emptyMap():map(value);}
    private static List<?> list(Object value)throws IOException{if(value==null)return Collections.emptyList();if(!(value instanceof List))throw new IOException("配方需要列表结构");return (List<?>)value;}
    private static String asString(Object value)throws IOException{if(!(value instanceof String))throw new IOException("配方需要文本值");return (String)value;}
    private static String string(Map<String,Object> map,String key,String fallback)throws IOException{return map.get(key)==null?fallback:asString(map.get(key));}
}
