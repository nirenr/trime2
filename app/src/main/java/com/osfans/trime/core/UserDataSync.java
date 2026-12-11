/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** A successful start is not completion: wait for native work and inspect its terminal result. */
public final class UserDataSync {
    private UserDataSync(){}
    public static final class Result {
        public final boolean success;public final String directory,message;
        Result(boolean success,String directory,String message){this.success=success;this.directory=directory;this.message=message;}
    }
    interface Backend {
        void listen(Consumer<Boolean> listener);
        void unlisten();
        boolean start();
        void await();
        default Boolean result() { return null; }
        String directory();
        void restore();
    }
    static Result execute(Backend backend){
        AtomicReference<Boolean> completed=new AtomicReference<>();String directory="",message;boolean success=false,started=false;
        try{
            backend.listen(completed::set);started=backend.start();
            if(started){backend.await();if(completed.get()==null)completed.set(backend.result());directory=backend.directory();success=Boolean.TRUE.equals(completed.get());message=success?"用户词库同步完成":completed.get()==null?"同步已停止，但未收到引擎完成结果":"用户词库同步失败，请检查同步目录和日志";}
            else message="同步未启动，引擎正在维护，请稍后重试";
        }catch(Exception e){message="用户词库同步失败："+(e.getMessage()==null?e.toString():e.getMessage());}
        finally{backend.unlisten();}
        if(started)try{backend.restore();}catch(Exception e){success=false;message="词库同步已结束，但输入会话恢复失败，请重新启用输入法";}
        return new Result(success,directory,message);
    }
}
