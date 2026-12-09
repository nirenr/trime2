/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import com.osfans.trime.editor.OnlineRecipeYaml;
import java.io.*;
import java.util.*;
import java.util.zip.ZipFile;

/** Reopens cached resources without network access or taking ownership of the original. */
final class OnlineSchemaLocal {
    private static final String RECORD=".online-prepared.properties";
    static boolean canImport(OnlineSchemaCache.Entry entry){
        return entry.file.isDirectory()?entry.file.getName().startsWith("stage-"):
            entry.path.endsWith(".zip")||entry.path.endsWith(".bin")&&(entry.path.startsWith("releases/")||entry.path.startsWith("releases\\"));
    }
    static OnlineSchemaCatalog.Item placeholder(OnlineSchemaCache.Entry entry)throws IOException{
        return item(new Properties(),"已下载方案",entry.path);
    }
    private static OnlineSchemaCatalog.Item item(Properties origin,String name,String key)throws IOException{
        return new OnlineSchemaCatalog.Item(origin.getProperty("catalog.id","cached-"+Integer.toHexString(key.hashCode())),
            origin.getProperty("catalog.name",name),"其他",origin.getProperty("catalog.author",""),"从本地下载缓存重新导入","",
            Collections.emptyList(),Collections.emptyList());
    }
    private static Properties read(File file,int limit)throws IOException{
        if(!file.isFile()||file.length()>limit)throw new IOException("缓存恢复信息不完整，请重新下载方案");
        Properties properties=new Properties();try(InputStream in=new FileInputStream(file)){properties.load(in);}catch(IllegalArgumentException e){throw new IOException("缓存恢复信息损坏",e);}return properties;
    }
    static void remember(OnlineSchemaRepository.Prepared prepared)throws IOException{
        Properties record=new Properties();record.setProperty("version","1");
        Properties origin=prepared.origin();
        for(String key:origin.stringPropertyNames())record.setProperty("origin."+key,origin.getProperty(key));
        File root=prepared.directory.getCanonicalFile();
        for(Map.Entry<String,File> entry:prepared.files.entrySet()){
            File file=entry.getValue().getCanonicalFile();
            if(!file.getPath().startsWith(root.getPath()+File.separator))throw new IOException("方案缓存路径无效");
            record.setProperty("file."+entry.getKey(),file.getPath().substring(root.getPath().length()+1).replace(File.separatorChar,'/'));
            record.setProperty("size."+entry.getKey(),Long.toString(file.length()));
        }
        record.setProperty("defaults",String.join(",",prepared.defaults));
        try(OutputStream out=new FileOutputStream(new File(root,RECORD))){record.store(out,"Offline Rime import resources");}
    }
    static OnlineSchemaRepository.Prepared prepare(File cache,OnlineSchemaCache.Entry entry,
            OnlineSchemaRepository.Cancellation cancel,OnlineSchemaRepository.Progress progress)throws IOException{
        File source=OnlineSchemaCache.validate(cache,entry);cancel.check();
        File stage=ResourceArchive.temporaryDirectory(cache,"stage-");boolean success=false;
        try{
            Map<String,File> files=new TreeMap<>();Properties origin=new Properties();List<String> defaults=new ArrayList<>();String name="已下载方案";
            progress.update("正在读取已下载文件…",0,-1);
            if(source.isDirectory()){
                File marker=new File(source,RECORD);
                if(!marker.isFile())throw new IOException("此旧版临时缓存没有完整的恢复信息，请使用「导入 ZIP」，或重新下载原方案");
                Properties record=read(marker,8*1024*1024);
                if(!"1".equals(record.getProperty("version")))throw new IOException("不支持的缓存恢复信息版本");
                Map<String,File> original=new TreeMap<>();
                for(String key:record.stringPropertyNames()){
                    if(key.startsWith("origin."))origin.setProperty(key.substring(7),record.getProperty(key));
                    if(!key.startsWith("file."))continue;
                    String path=ResourceArchive.validatePath(key.substring(5));File file=ResourceArchive.child(source,record.getProperty(key));
                    if(!file.getAbsoluteFile().equals(file.getCanonicalFile())||!file.isFile()||!Long.toString(file.length()).equals(record.getProperty("size."+path)))throw new IOException("下载资源缺失或已变化："+path);
                    original.put(path,file);
                }
                copy(original,stage,files,cancel,progress);
                String selected=record.getProperty("defaults","");if(!selected.isEmpty())defaults.addAll(Arrays.asList(selected.split(",")));
            }else{
                boolean packaged;
                try(ZipFile zip=new ZipFile(source)){packaged=zip.getEntry("trime-resource.properties")!=null;}
                catch(java.util.zip.ZipException e){throw new IOException("此缓存不是可独立导入的方案 ZIP，模型文件需要随所属方案一起导入",e);}
                if(packaged||source.getName().startsWith("schema-")){
                    try(ResourceArchive.PackageData data=ResourceArchive.inspect(source,cache,"已下载方案")){
                        if(data.type!=ResourceArchive.Type.GROUP&&data.type!=ResourceArchive.Type.SCHEMA)throw new IOException("此缓存不是输入方案包");
                        name=data.name;copy(data.sourceFiles(),stage,files,cancel,progress);
                    }
                    File metadata=files.get("online-source.properties");if(metadata!=null)origin=read(metadata,65536);
                }else{
                    OnlineSchemaRepository.extractRelease(source,new File(stage,"payload"),"cached/source",files,cancel);
                    if(ResourceArchive.schemaIds(files).isEmpty())throw new IOException("此下载包只有依赖资源，没有可独立导入的输入方案，请选择完整的「导入 ZIP」或「待导入方案资源」");
                    OnlineSchemaRepository.validateDependencies(files);
                    List<String> absent=OnlineSchemaRepository.missingDictionaryImports(files);absent.addAll(OnlineSchemaRepository.missingSchemaResources(files));
                    if(!absent.isEmpty())throw new IOException("此原始下载包缺少资源："+String.join("、",new LinkedHashSet<>(absent))+"。请导入完整方案包，或从原目录重新准备方案。");
                }
                defaults=selection(files);
            }
            cancel.check();OnlineSchemaCache.validate(cache,entry);
            OnlineSchemaRepository.validateDependencies(files);PlumRecipes.validatePaths(files.keySet());
            OnlineSchemaCatalog.Item item=item(origin,name,entry.path);
            OnlineSchemaRepository.Prepared prepared=new OnlineSchemaRepository.Prepared(item,stage,files,Collections.emptyMap());
            if(origin.isEmpty()){
                origin.setProperty("catalog.id",item.id);origin.setProperty("catalog.name",prepared.schemas.get(0).name);
                origin.setProperty("cache.source",entry.path);origin.setProperty("download.time",Long.toString(entry.modified));
                prepared=new OnlineSchemaRepository.Prepared(item(origin,name,entry.path),stage,files,Collections.emptyMap());
            }
            prepared.cachedOrigin=origin;prepared.defaults=defaults;remember(prepared);success=true;return prepared;
        }finally{if(!success)ResourceArchive.deleteTree(stage);}
    }
    private static void copy(Map<String,File> original,File stage,Map<String,File> files,
            OnlineSchemaRepository.Cancellation cancel,OnlineSchemaRepository.Progress progress)throws IOException{
        if(original.size()>19000)throw new IOException("方案缓存文件过多");long bytes=0;
        for(Map.Entry<String,File> entry:original.entrySet()){
            cancel.check();File target=ResourceArchive.child(new File(stage,"payload"),entry.getKey());
            if(!target.getParentFile().isDirectory()&&!target.getParentFile().mkdirs())throw new IOException("无法创建导入缓存");
            try(InputStream in=new FileInputStream(entry.getValue());OutputStream out=new BufferedOutputStream(new FileOutputStream(target))){bytes+=ResourceArchive.copy(in,out,1024L*1024*1024-bytes,null);}
            files.put(entry.getKey(),target);progress.update("正在准备本地方案 · "+entry.getKey(),bytes,-1);
        }
    }
    private static List<String> selection(Map<String,File> files)throws IOException{
        List<String> ids=new ArrayList<>();
        for(String path:new String[]{"default.custom.yaml","default.yaml"}){
            File source=files.get(path);if(source==null)continue;
            try{
                Object root=OnlineRecipeYaml.read(OnlineSchemaRepository.readText(source,1024*1024));
                if(!(root instanceof Map))continue;Object node=path.endsWith("custom.yaml")?((Map<?,?>)root).get("patch"):root;
                if(!(node instanceof Map))continue;Object list=((Map<?,?>)node).get("schema_list");
                if(!(list instanceof List))continue;
                for(Object value:(List<?>)list)if(value instanceof Map){Object id=((Map<?,?>)value).get("schema");if(id instanceof String&&files.containsKey(id+".schema.yaml")&&!ids.contains(id))ids.add((String)id);}
                return ids;
            }catch(IllegalArgumentException ignored){/* The schema picker remains usable if an upstream list uses unsupported YAML. */}
        }
        return ids;
    }
}
