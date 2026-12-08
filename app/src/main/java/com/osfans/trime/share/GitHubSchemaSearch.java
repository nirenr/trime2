/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import com.google.gson.*;
import java.io.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Anonymous GitHub repository discovery. Search hits are checked before offering installation. */
public final class GitHubSchemaSearch {
    static final int PAGE_SIZE=20,MAX_PAGES=50;
    static final long CACHE_AGE=10*60*1000;
    private final File cache;
    public GitHubSchemaSearch(File cache){this(cache,(url,file,cancel,limit)->OnlineSchemaRepository.download(url,file,cancel,(m,b,t)->{},limit));}
    public static final class Repository {
        public final String fullName,name,description,branch,updated;public final long stars;public final boolean archived,fork;
        Repository(String fullName,String description,String branch,String updated,long stars,boolean archived,boolean fork)throws IOException{
            OnlineSchemaCatalog.Source source=new OnlineSchemaCatalog.Source(fullName,branch);this.fullName=source.repo;this.name=fullName.substring(fullName.indexOf('/')+1);this.description=description;this.branch=source.ref;this.updated=updated;this.stars=stars;this.archived=archived;this.fork=fork;
        }
        OnlineSchemaCatalog.Item display()throws IOException{return new OnlineSchemaCatalog.Item("search-"+key(fullName.toLowerCase(Locale.ROOT)).substring(0,24),safeName(name),"GitHub",fullName,description.isEmpty()?"暂无项目简介，打开后检查可安装内容":description,"",new ArrayList<>(Collections.singletonList(new OnlineSchemaCatalog.Source(fullName,branch))),new ArrayList<>());}
    }
    public static final class Page {
        public final List<Repository> repositories;public final int number,total;public final boolean incomplete,hasMore,cached;
        Page(List<Repository> repositories,int number,int total,boolean incomplete,boolean hasMore,boolean cached){this.repositories=Collections.unmodifiableList(repositories);this.number=number;this.total=total;this.incomplete=incomplete;this.hasMore=hasMore;this.cached=cached;}
    }
    public static final class Option {
        public final String label;public final OnlineSchemaCatalog.Item item;
        Option(String label,OnlineSchemaCatalog.Item item){this.label=label;this.item=item;}
    }
    public static final class Inspection {
        public final List<Option> options;public final String note;
        Inspection(List<Option> options,String note){this.options=Collections.unmodifiableList(options);this.note=note;}
    }
    interface Transport {void get(String url,File output,OnlineSchemaRepository.Cancellation cancel,long limit)throws IOException;}
    private final Transport transport;
    GitHubSchemaSearch(File cache,Transport transport){this.cache=new File(cache,"github-search");this.transport=transport;}
    static String query(String input)throws IOException{
        String value=input.trim().replaceAll("\\s+"," ");if(value.length()>160)throw new IOException("搜索词过长，请控制在 160 字以内");for(int i=0;i<value.length();i++)if(Character.isISOControl(value.charAt(i)))throw new IOException("搜索词包含控制字符");
        if(value.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")){new OnlineSchemaCatalog.Source(value,"");return "repo:"+value;}
        if(value.isEmpty())value="rime";else if(!value.toLowerCase(Locale.ROOT).contains("rime"))value="rime "+value;
        return value+" in:name,description,readme archived:false";
    }
    static String searchUrl(String input,int sort,int page)throws IOException{
        if(page<1||page>MAX_PAGES||sort<0||sort>2)throw new IOException("搜索页码或排序无效");
        return "https://api.github.com/search/repositories?q="+URLEncoder.encode(query(input),"UTF-8")+"&per_page="+PAGE_SIZE+"&page="+page+(sort==0?"":"&sort="+(sort==1?"stars":"updated")+"&order=desc");
    }
    public Page search(String input,int sort,int page,OnlineSchemaRepository.Cancellation cancel)throws IOException{
        String url=searchUrl(input,sort,page);File saved=cachedFile(url);boolean cached=saved.isFile()&&System.currentTimeMillis()-saved.lastModified()<CACHE_AGE;
        return readPage(fetch(url,8*1024*1024,cancel),page,cached);
    }
    static Page readPage(String text,int page,boolean cached)throws IOException{
        try{JsonObject root=JsonParser.parseString(text).getAsJsonObject();int total=root.get("total_count").getAsInt();if(total<0)throw new IOException("搜索结果数量无效");JsonArray items=root.getAsJsonArray("items");if(items.size()>PAGE_SIZE)throw new IOException("搜索结果数量超过页大小");List<Repository> repos=new ArrayList<>();Set<String> seen=new HashSet<>();
            for(JsonElement item:items){JsonObject r=item.getAsJsonObject();if(!"public".equals(text(r,"visibility","public"))||bool(r,"private",false))continue;String name=text(r,"full_name","");if(!seen.add(name.toLowerCase(Locale.ROOT)))continue;
                repos.add(new Repository(name,text(r,"description",""),text(r,"default_branch","HEAD"),text(r,"pushed_at",""),Math.max(0,r.get("stargazers_count").getAsLong()),bool(r,"archived",false),bool(r,"fork",false)));
            }return new Page(repos,page,total,bool(root,"incomplete_results",false),items.size()==PAGE_SIZE&&page<MAX_PAGES&&page*PAGE_SIZE<Math.min(total,1000),cached);
        }catch(IllegalArgumentException|IllegalStateException|NullPointerException|JsonParseException e){throw new IOException("GitHub 搜索结果格式错误",e);}
    }
    public Inspection inspect(Repository repository,List<OnlineSchemaCatalog.Item> presets,PlumRecipes.Catalog official,OnlineSchemaRepository.Cancellation cancel)throws IOException{
        List<Option> known=recommended(repository,presets);List<Option> options=new ArrayList<>(known);String note="";
        try{
            JsonObject commit=object(fetch("https://api.github.com/repos/"+repository.fullName+"/commits/"+URLEncoder.encode(repository.branch,"UTF-8"),1024*1024,cancel));String sha=text(commit,"sha","");if(!sha.matches("[a-f0-9]{40}"))throw new IOException("仓库提交版本无效");
            String tree=fetch("https://api.github.com/repos/"+repository.fullName+"/git/trees/"+sha+"?recursive=1",12*1024*1024,cancel);
            List<String> paths=treePaths(tree);boolean truncated=bool(object(tree),"truncated",false);if(truncated)note="仓库文件列表过大，仅显示已检查到的安装方式。";
            // Curated variants already account for releases, dependencies, models and file placement.
            if(!known.isEmpty())return new Inspection(known,"已匹配预置安装配置，使用已适配的依赖、发布包及模型。"+(truncated?" 文件列表未完整返回。":""));
            options.addAll(sourceOptions(repository,sha,paths,official));
            if(paths.contains("catalog.toml")){
                try{PlumRecipes.Catalog local=PlumRecipes.catalog(fetch("https://raw.githubusercontent.com/"+repository.fullName+"/"+sha+"/catalog.toml",512*1024,cancel),repository.fullName+"@"+sha);for(OnlineSchemaCatalog.Item recipe:local.items())options.add(new Option("东风破目录 · "+recipe.name,recipe));}
                catch(IOException error){cancel.check();note+=(note.isEmpty()?"":"\n")+"配方目录检查未完成："+error.getMessage();}
            }
            try{String release=fetch("https://api.github.com/repos/"+repository.fullName+"/releases/latest",4*1024*1024,cancel);options.addAll(releaseOptions(repository,release));}
            catch(IOException error){cancel.check();if(!error.getMessage().contains("404"))note+=(note.isEmpty()?"":"\n")+"发布包检查未完成："+error.getMessage();}
            if(options.isEmpty())note+=(note.isEmpty()?"":"\n")+"未找到可直接安装的方案、东风破配方或 ZIP 发布包。纯词库、构建源码或 Git 子模块可能需要额外整理。";
            else note+=(note.isEmpty()?"":"\n")+"下载后还会检查实际方案和常用依赖；第三方特殊脚本、模型及布局可能需要项目文档中的额外配置。";
            return new Inspection(options,note);
        }catch(IOException error){cancel.check();if(!known.isEmpty())return new Inspection(known,"已找到预置安装配置。仓库文件检查暂未完成："+error.getMessage());throw error;}
    }
    static List<Option> recommended(Repository repository,List<OnlineSchemaCatalog.Item> presets){List<Option> result=new ArrayList<>();for(OnlineSchemaCatalog.Item item:presets)if(item.repositoryUrl().equalsIgnoreCase("https://github.com/"+repository.fullName))result.add(new Option("推荐安装 · "+item.name,item));return result;}
    static List<String> treePaths(String text)throws IOException{
        JsonObject tree=object(text);JsonArray entries=tree.getAsJsonArray("tree");if(entries==null||entries.size()>80000)throw new IOException("仓库文件列表无效或过大");List<String> paths=new ArrayList<>();
        for(JsonElement entry:entries){JsonObject e=entry.getAsJsonObject();if(!"blob".equals(text(e,"type",""))||"120000".equals(text(e,"mode","")))continue;String path=text(e,"path","");try{ResourceArchive.validatePath(path);}catch(IOException ignored){continue;}boolean excluded=false;for(String segment:path.split("/"))if(ResourceArchive.excluded(segment)){excluded=true;break;}if(!excluded)paths.add(path);}return paths;
    }
    static List<Option> sourceOptions(Repository repository,String sha,List<String> paths,PlumRecipes.Catalog official)throws IOException{
        List<Option> result=new ArrayList<>();Map<String,List<String>> directories=new LinkedHashMap<>();
        for(String path:paths)if(path.endsWith(".schema.yaml")){int slash=path.lastIndexOf('/');String directory=slash<0?"":path.substring(0,slash),id=path.substring(slash+1,path.length()-".schema.yaml".length());if(!id.matches("[A-Za-z0-9_.-]+"))continue;directories.computeIfAbsent(directory,k->new ArrayList<>()).add(id);}
        for(Map.Entry<String,List<String>> entry:directories.entrySet()){if(result.size()>=24)break;String directory=entry.getKey();OnlineSchemaCatalog.Source source=new OnlineSchemaCatalog.Source(repository.fullName,sha,"","","",false,directory);String label=directory.isEmpty()?"仓库根目录":"方案子目录 · "+directory;
            result.add(new Option(label+"（"+entry.getValue().size()+" 个方案）",discovered(repository,source,directory,entry.getValue())));
        }
        if(paths.contains("recipe.toml")||paths.contains("recipe.yaml"))result.add(0,new Option("东风破 · 默认配方",PlumRecipes.item(repository.fullName+"@"+sha,"",official)));
        int recipes=0;for(String path:paths)if((path.endsWith(".recipe.yaml")||path.endsWith(".recipe.toml"))&&recipes++<20){String name=path.substring(0,path.lastIndexOf(".recipe."));result.add(new Option("东风破 · "+name,PlumRecipes.item(repository.fullName+"@"+sha+":"+name,"",official)));}
        return result;
    }
    static List<Option> releaseOptions(Repository repository,String text)throws IOException{
        JsonObject release=object(text);String tag=text(release,"tag_name","");List<Option> options=new ArrayList<>();JsonArray assets=release.getAsJsonArray("assets");if(assets==null)return options;
        for(JsonElement e:assets){String name=text(e.getAsJsonObject(),"name","");if(!name.endsWith(".zip")||options.size()>=20)continue;
            try{OnlineSchemaCatalog.Source source=new OnlineSchemaCatalog.Source(repository.fullName,"",tag,name,"");OnlineSchemaRelease.parse(text,source);options.add(new Option("发布包 · "+name+"（"+tag+"）",discovered(repository,source,"",Collections.emptyList())));}catch(IOException ignored){}
        }return options;
    }
    private static OnlineSchemaCatalog.Item discovered(Repository repository,OnlineSchemaCatalog.Source source,String directory,List<String> defaults)throws IOException{
        String identity=repository.fullName.toLowerCase(Locale.ROOT)+"/"+directory+"/"+source.asset;String name=safeName(repository.name+(directory.isEmpty()?"":" · "+directory.replace('/','·')));
        List<OnlineSchemaCatalog.Source> sources=new ArrayList<>();sources.add(source);
        // Basic settings and vocabulary are missing from many standalone schema repositories.
        sources.add(new OnlineSchemaCatalog.Source("rime/rime-prelude","","","","",true));sources.add(new OnlineSchemaCatalog.Source("rime/rime-essay","","","","",true));
        return new OnlineSchemaCatalog.Item("github-"+key(identity).substring(0,24),name,"GitHub",repository.fullName,repository.description,"从 GitHub 搜索发现；下载检查后选择输入方案，再导入独立方案组",sources,new ArrayList<>(defaults),null,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
    }
    private static String safeName(String name){String result=name;if(result.startsWith(".")||ResourceArchive.excluded(result))result="GitHub · "+result;result=result.length()>110?result.substring(0,110):result;while(result.endsWith(".")||result.endsWith(" "))result=result.substring(0,result.length()-1);return result;}
    private String fetch(String url,long limit,OnlineSchemaRepository.Cancellation cancel)throws IOException{
        cancel.check();if(!cache.isDirectory()&&!cache.mkdirs())throw new IOException("无法创建搜索缓存");File saved=cachedFile(url);
        if(saved.isFile()&&System.currentTimeMillis()-saved.lastModified()<CACHE_AGE){try{return OnlineSchemaRepository.readText(saved,limit);}catch(IOException ignored){}}
        File part=File.createTempFile("search-",".json",cache);try{transport.get(url,part,cancel,limit);String result=OnlineSchemaRepository.readText(part,limit);if(url.startsWith("https://api.github.com/"))object(result);cancel.check();OnlineSchemaRepository.writeText(saved,result);return result;}finally{part.delete();}
    }
    private File cachedFile(String url)throws IOException{return new File(cache,key(url)+".json");}
    static String key(String value)throws IOException{return OnlineSchemaRelease.cacheKey(value);}
    private static JsonObject object(String text)throws IOException{try{return JsonParser.parseString(text).getAsJsonObject();}catch(RuntimeException e){throw new IOException("GitHub 返回的数据格式无效",e);}}
    private static String text(JsonObject object,String key,String fallback)throws IOException{JsonElement value=object.get(key);if(value==null||value.isJsonNull())return fallback;String s=value.getAsString();if(s.length()>10000)throw new IOException("GitHub 字段过长");return s;}
    private static boolean bool(JsonObject object,String key,boolean fallback){JsonElement value=object.get(key);return value==null||value.isJsonNull()?fallback:value.getAsBoolean();}
}
