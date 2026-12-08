/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import android.os.Handler;
import android.os.Looper;
import com.osfans.trime.Config;
import com.osfans.trime.TrimeService;
import com.osfans.trime.core.Rime;
import com.osfans.trime.core.RimeMessage;

/** One activation at a time, independent of the download screen's lifecycle. */
final class OnlineSchemaActivation {
    static volatile boolean running;
    static volatile String message="";
    private static long generation;
    private static final Handler main=new Handler(Looper.getMainLooper());
    static synchronized boolean start(String group){
        if(running)return false;
        TrimeService service=TrimeService.getInstance();Rime rime=service==null?null:service.getRime();
        if(rime==null||!rime.isReady()){message="请先启用输入法，待引擎就绪后再启用方案";return false;}
        String previous=Config.getGroup();final long token=++generation;running=true;message="正在启用并部署…";
        Rime.Consumer<RimeMessage<?>> listener=new Rime.Consumer<RimeMessage<?>>(){
            @Override public void accept(RimeMessage<?> event){
                if(!(event instanceof RimeMessage.DeployMessage))return;
                RimeMessage.DeployMessage.State state=((RimeMessage.DeployMessage)event).getData();
                if(state==RimeMessage.DeployMessage.State.Start)return;
                Rime.unregisterRimeMessageHandler(this);
                main.post(()->{
                    if(token!=generation||!running)return;
                    boolean same=Config.getGroup().equals(group);
                    if(state==RimeMessage.DeployMessage.State.Success)message=same?"方案组已启用":"部署已完成，当前方案组已改变";
                    else{message="部署失败";if(same){Config.setGroup(previous);restore(rime,previous,token,0);return;}}
                    running=false;
                });
            }
        };
        Rime.registerRimeMessageHandler(listener);Config.setGroup(group);
        if(!rime.requestDeploy()){
            Rime.unregisterRimeMessageHandler(listener);Config.setGroup(previous);running=false;message="引擎忙，未切换方案组，请稍后重试";return false;
        }
        main.postDelayed(()->{
            if(token!=generation||!running)return;
            Rime.unregisterRimeMessageHandler(listener);running=false;
            message="等待部署结果超时，请返回首页检查部署日志后重试";
        },180000);
        return true;
    }
    private static void restore(Rime rime,String previous,long token,int attempt){
        if(token!=generation||!running)return;
        if(!Config.getGroup().equals(previous)){message="部署失败，当前方案组已改变";running=false;return;}
        if(rime.isReady()){rime.restart();message="部署失败，已恢复原方案组";running=false;}
        else if(attempt<100){message="部署失败，正在恢复原方案组…";main.postDelayed(()->restore(rime,previous,token,attempt+1),100);}
        else{message="部署失败，已恢复原方案组设置，请在首页重新部署";running=false;}
    }
}
