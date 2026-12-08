/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import java.io.File;
import java.util.concurrent.*;

/** Process-owned job: leaving the page does not retain an Activity or cancel a download. */
final class OnlineSchemaDownloads {
    enum State {DOWNLOADING,READY,FAILED,CANCELLED}
    static final class Job {
        final OnlineSchemaCatalog.Item item;
        final OnlineSchemaRepository.Cancellation cancellation=new OnlineSchemaRepository.Cancellation();
        volatile State state=State.DOWNLOADING;
        volatile String message="准备下载…";
        volatile long bytes,total=-1;
        volatile OnlineSchemaRepository.Prepared prepared;
        Job(OnlineSchemaCatalog.Item item){this.item=item;}
        void cancel(){cancellation.cancel();}
    }
    private static final ExecutorService worker=Executors.newSingleThreadExecutor(r->new Thread(r,"online-schema-download"));
    private static volatile Job current;
    static Job current(){return current;}
    static synchronized Job start(OnlineSchemaCatalog.Item item,File cache){
        if(current!=null&&current.state==State.DOWNLOADING)return current;
        Job previous=current;Job next=new Job(item);current=next;
        worker.execute(()->{
            if(previous!=null&&previous.prepared!=null)previous.prepared.close();
            try{
                next.prepared=new OnlineSchemaRepository(cache).prepare(item,next.cancellation,(message,bytes,total)->{next.message=message;next.bytes=bytes;next.total=total;});
                next.cancellation.check();next.message="下载完成，选择需要启用的方案";next.state=State.READY;
            }catch(Exception error){if(next.prepared!=null)next.prepared.close();next.prepared=null;next.state=next.cancellation.isCancelled()?State.CANCELLED:State.FAILED;next.message=next.state==State.CANCELLED?"下载已取消":error.getMessage()==null?"下载失败，请重试":error.getMessage();}
        });
        return next;
    }
}
