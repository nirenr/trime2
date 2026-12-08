/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** Resolve exact GitHub release assets and verify streamed files before installation. */
final class OnlineSchemaRelease {
    static final long MAX_RESOURCE=512L*1024*1024;
    static final class Asset {
        final long id,size;final String tag,url,sha256;
        Asset(long id,long size,String tag,String url,String sha256){this.id=id;this.size=size;this.tag=tag;this.url=url;this.sha256=sha256;}
    }
    interface Transport {void download(String url,File target,long limit)throws IOException;}
    private OnlineSchemaRelease(){}
    static String cacheKey(String value)throws IOException{return hash(value.getBytes(StandardCharsets.UTF_8));}
    static Asset parse(String text,OnlineSchemaCatalog.Source source)throws IOException{
        try{
            JsonObject release=JsonParser.parseString(text).getAsJsonObject();
            String tag=release.get("tag_name").getAsString();if(tag.isEmpty()||tag.length()>180||(!"latest".equals(source.release)&&!source.release.equals(tag))||release.get("draft").getAsBoolean()||("latest".equals(source.release)&&release.get("prerelease").getAsBoolean()))throw new IOException("发布版本无效或尚未正式发布");
            for(JsonElement element:release.getAsJsonArray("assets")){
                JsonObject item=element.getAsJsonObject();if(!source.asset.equals(item.get("name").getAsString()))continue;
                long id=item.get("id").getAsLong(),size=item.get("size").getAsLong();if(id<=0||size<=0||size>MAX_RESOURCE)throw new IOException("发布文件大小无效或超过限制");
                URI url=URI.create(item.get("browser_download_url").getAsString());String expected="/"+source.repo+"/releases/download/";
                if(!"https".equals(url.getScheme())||!"github.com".equalsIgnoreCase(url.getHost())||url.getUserInfo()!=null||url.getPort()!=-1||url.getQuery()!=null||url.getFragment()!=null||!url.getPath().startsWith(expected)||!url.getPath().endsWith("/"+source.asset))throw new IOException("发布文件地址与仓库不一致");
                String digest="";if(item.has("digest")&&!item.get("digest").isJsonNull()){String raw=item.get("digest").getAsString();if(!raw.matches("sha256:[0-9a-fA-F]{64}"))throw new IOException("发布文件校验摘要无效");digest=raw.substring(7).toLowerCase(Locale.ROOT);}
                return new Asset(id,size,tag,url.toString(),digest);
            }throw new IOException("此发布版本没有找到文件："+source.asset);
        }catch(IllegalArgumentException|IllegalStateException|NullPointerException|JsonParseException e){throw new IOException("GitHub 发布信息格式错误",e);}
    }
    static Asset resolve(File directory,OnlineSchemaCatalog.Source source,Transport transport)throws IOException{
        if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("无法创建发布下载缓存");
        File saved=new File(directory,source.repo.replace('/','_')+"-"+cacheKey(source.release)+".json");
        if(saved.isFile()&&System.currentTimeMillis()-saved.lastModified()<15*60*1000){try{return parse(OnlineSchemaRepository.readText(saved,4*1024*1024),source);}catch(IOException ignored){}}
        File temp=File.createTempFile("release-",".json",directory);try{
            String endpoint="latest".equals(source.release)?"latest":"tags/"+URLEncoder.encode(source.release,"UTF-8");
            transport.download("https://api.github.com/repos/"+source.repo+"/releases/"+endpoint,temp,4*1024*1024);
            String text=OnlineSchemaRepository.readText(temp,4*1024*1024);Asset result=parse(text,source);OnlineSchemaRepository.writeText(saved,text);return result;
        }finally{temp.delete();}
    }
    static File obtain(File directory,Asset asset,Transport transport,OnlineSchemaRepository.Cancellation cancel)throws IOException{
        File file=new File(directory,asset.id+"-"+(asset.sha256.isEmpty()?cacheKey(asset.url):asset.sha256)+".bin");
        if(file.isFile()){try{verify(file,asset,cancel);return file;}catch(IOException error){cancel.check();if(!file.delete())throw new IOException("无法清理损坏的发布缓存",error);}}
        File part=File.createTempFile("release-",".part",directory);try{
            transport.download(asset.url,part,Math.min(asset.size,MAX_RESOURCE));verify(part,asset,cancel);cancel.check();
            if(!part.renameTo(file))throw new IOException("无法保存发布文件缓存");return file;
        }finally{part.delete();}
    }
    static void verify(File file,Asset asset,OnlineSchemaRepository.Cancellation cancel)throws IOException{
        cancel.check();if(file.length()!=asset.size)throw new IOException("发布文件下载不完整，请重试");
        if(!asset.sha256.isEmpty()&&!digest(file,cancel).equals(asset.sha256))throw new IOException("发布文件 SHA-256 校验失败，请重试");
    }
    static String digest(File file,OnlineSchemaRepository.Cancellation cancel)throws IOException{
        try{MessageDigest md=MessageDigest.getInstance("SHA-256");try(InputStream in=new BufferedInputStream(new FileInputStream(file))){byte[] bytes=new byte[65536];int n;while((n=in.read(bytes))!=-1){cancel.check();md.update(bytes,0,n);}}return ImportHistory.hex(md.digest());}catch(NoSuchAlgorithmException e){throw new IOException(e);}
    }
    private static String hash(byte[] data)throws IOException{try{return ImportHistory.hex(MessageDigest.getInstance("SHA-256").digest(data));}catch(NoSuchAlgorithmException e){throw new IOException(e);}}
}
