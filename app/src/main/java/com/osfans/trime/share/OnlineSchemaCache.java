/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import java.io.*;
import java.util.*;

/** Only manages files beneath the app's private online-schemas cache. */
final class OnlineSchemaCache {
    static final class Entry {
        final File file;final String path,label;final long bytes,modified;
        Entry(File root,File file,String label)throws IOException{this.file=file;this.path=file.getPath().substring(root.getPath().length()+1);this.label=label;bytes=size(file);modified=file.lastModified();}
    }
    private static void direct(File file)throws IOException{if(!file.getAbsoluteFile().equals(file.getCanonicalFile()))throw new IOException("缓存路径已变化："+file.getName());}
    private static File root(File directory)throws IOException{
        File input=directory.getAbsoluteFile();if(!input.getName().equals("online-schemas")||input.getParentFile()==null)throw new IOException("无效的下载缓存目录");
        // Android may expose the app data parent through /data/user/0 or /data/data.
        File expected=new File(input.getParentFile().getCanonicalFile(),input.getName());
        if(!expected.equals(input.getCanonicalFile()))throw new IOException("下载缓存目录已变化");return expected;
    }
    static List<Entry> list(File directory)throws IOException{
        File root=root(directory);List<Entry> result=new ArrayList<>();File[] files=root.listFiles();if(files==null)return result;
        for(File file:files){direct(file);String name=file.getName();
            if(file.isDirectory()&&Arrays.asList("archives","releases").contains(name)){
                File[] children=file.listFiles();if(children!=null)for(File child:children){direct(child);result.add(new Entry(root,child,name.equals("archives")?"仓库下载包":"发布包／模型缓存"));}
            }else result.add(new Entry(root,file,name.startsWith("stage-")?"待导入方案资源":name.startsWith("schema-")?"导入 ZIP":name.equals("github-search")?"GitHub 搜索缓存":name.equals("versions")?"仓库版本缓存":"目录／临时缓存"));
        }
        result.sort((a,b)->Long.compare(b.modified,a.modified));return result;
    }
    private static long size(File file)throws IOException{direct(file);if(file.isFile())return file.length();long total=0;File[] children=file.listFiles();if(children!=null)for(File child:children)total+=size(child);return total;}
    static File validate(File directory,Entry entry)throws IOException{
        File root=root(directory),file=new File(root,entry.path).getAbsoluteFile();direct(file);
        if(file.equals(root)||!file.getPath().startsWith(root.getPath()+File.separator)||!file.equals(entry.file))throw new IOException("无效的缓存文件");
        if(!file.exists())throw new IOException("缓存已不存在，请刷新后重试");
        if(file.lastModified()!=entry.modified||size(file)!=entry.bytes)throw new IOException("缓存内容已变化，请刷新后重试");
        return file;
    }
    static long delete(File directory,Entry entry)throws IOException{
        File file=validate(directory,entry);
        remove(file);return entry.bytes;
    }
    static long clear(File directory)throws IOException{
        File root=root(directory);File[] files=root.listFiles();if(files==null)return 0;
        long bytes=0;for(File file:files)bytes+=size(file); // Validate the entire tree before deleting anything.
        for(File file:files)remove(file);return bytes;
    }
    private static void remove(File file)throws IOException{
        direct(file);File[] children=file.listFiles();if(children!=null)for(File child:children)remove(child);
        if(file.exists()&&!file.delete())throw new IOException("无法删除缓存："+file.getName());
    }
}
