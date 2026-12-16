package com.osfans.trime.editor;

import android.util.Log;
import java.io.File;
import java.io.IOException;

/** Update notices live in the inert comment header, independently of executable contents. */
public final class LuaPatchNotices {
    private LuaPatchNotices(){}
    public static synchronized void notifyOnce(File base,String token,Runnable notification){
        if(token.isEmpty())return;
        try{
            if(LuaPatchManager.recordUpdate(base,token,false))notification.run();
        }catch(IOException e){Log.w("LuaPatchNotices","Unable to save patch update metadata",e);}
    }
    public static synchronized boolean isConfirmed(File base,String source,String patch){
        String token=LuaPatchManager.updateToken(source,patch);
        if(token.isEmpty())return false;
        try{return LuaPatchManager.isUpdateConfirmed(base,source,patch);}
        catch(IOException e){Log.w("LuaPatchNotices","Unable to read patch update metadata",e);return false;}
    }
    public static synchronized void confirm(File base,String source,String patch)throws IOException{
        String token=LuaPatchManager.updateToken(source,patch);
        if(!token.isEmpty())LuaPatchManager.recordUpdate(base,token,true);
    }
}
