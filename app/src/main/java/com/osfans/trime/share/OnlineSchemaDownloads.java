/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.*;

/** Process-owned job: leaving the page does not retain an Activity or cancel a download. */
final class OnlineSchemaDownloads {
    enum State {DOWNLOADING,READY,FAILED,CANCELLED}
    static final class Job {
        volatile OnlineSchemaCatalog.Item item;
        final OnlineSchemaCache.Entry cachedEntry;
        final OnlineSchemaRepository.Cancellation cancellation=new OnlineSchemaRepository.Cancellation();
        volatile State state=State.DOWNLOADING;
        volatile String message="准备下载…";
        volatile long bytes,total=-1;
        volatile OnlineSchemaRepository.Prepared prepared;
        Job(OnlineSchemaCatalog.Item item){this(item,null);}
        Job(OnlineSchemaCatalog.Item item,OnlineSchemaCache.Entry cachedEntry){this.item=item;this.cachedEntry=cachedEntry;}
        void cancel(){cancellation.cancel();}
    }
    private static final ExecutorService worker=Executors.newSingleThreadExecutor(r->new Thread(r,"online-schema-download"));
    private static volatile Job current;
    private static boolean cleaning;
    private static int users;
    static Job current(){return current;}
    static synchronized boolean pin(Job job){if(cleaning||job!=current||job.prepared==null||job.state!=State.READY)return false;users++;return true;}
    static synchronized void unpin(){if(users>0)users--;}
    static long clean(File cache,OnlineSchemaCache.Entry entry)throws IOException{
        synchronized(OnlineSchemaDownloads.class){if(cleaning||users>0||current!=null&&current.state==State.DOWNLOADING)throw new IOException("请先完成或取消下载，并关闭导入预览后再清理");cleaning=true;}
        try{
            long bytes=entry==null?OnlineSchemaCache.clear(cache):OnlineSchemaCache.delete(cache,entry);
            synchronized(OnlineSchemaDownloads.class){if(current!=null&&current.prepared!=null&&(entry==null||!current.prepared.directory.isDirectory())){current.prepared.close();current=null;}}
            return bytes;
        }finally{synchronized(OnlineSchemaDownloads.class){if(current!=null&&current.prepared!=null&&!current.prepared.directory.isDirectory()){current.prepared.close();current=null;}cleaning=false;}}
    }
    static synchronized Job start(OnlineSchemaCatalog.Item item,File cache){
        return start(item,cache,null);
    }
    static synchronized Job reopen(OnlineSchemaCache.Entry entry,File cache)throws IOException{
        if(cleaning||users>0)return null;
        if(current!=null&&current.state==State.READY&&current.prepared!=null&&current.prepared.directory.equals(entry.file)){
            OnlineSchemaCache.validate(cache,entry);return current;
        }
        return start(OnlineSchemaLocal.placeholder(entry),cache,entry);
    }
    private static Job start(OnlineSchemaCatalog.Item item,File cache,OnlineSchemaCache.Entry entry){
        if(cleaning||users>0)return null;
        if(current!=null&&current.state==State.DOWNLOADING)return entry==null?current:null;
        Job previous=current;Job next=new Job(item,entry);if(entry!=null)next.message="正在准备本地方案…";current=next;
        worker.execute(()->{
            try{
                // A local reimport retains its source stage as a reusable cache entry.
                if(entry==null&&previous!=null&&previous.prepared!=null)previous.prepared.close();
                OnlineSchemaRepository.Progress progress=(message,bytes,total)->{next.message=message;next.bytes=bytes;next.total=total;};
                next.prepared=entry==null?new OnlineSchemaRepository(cache).prepare(item,next.cancellation,progress):OnlineSchemaLocal.prepare(cache,entry,next.cancellation,progress);
                next.item=next.prepared.item;
                next.cancellation.check();next.message=entry==null?"下载完成，选择需要启用的方案":"本地方案已准备好，选择需要启用的方案";next.state=State.READY;
            }catch(Exception error){if(next.prepared!=null)next.prepared.close();next.prepared=null;next.state=next.cancellation.isCancelled()?State.CANCELLED:State.FAILED;next.message=next.state==State.CANCELLED?(entry==null?"下载已取消":"准备已取消"):error.getMessage()==null?"方案准备失败，请重试":error.getMessage();}
        });
        return next;
    }
}
