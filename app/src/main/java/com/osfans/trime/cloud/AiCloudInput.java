/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.cloud;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import com.osfans.trime.AiClient;
import com.osfans.trime.VivoGpt;
import com.osfans.trime.theme.ThemeManager;
import okhttp3.*;
import org.json.JSONObject;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Isolated IME requests: own timeout, cancellation, no chat history and no credential logging. */
public final class AiCloudInput implements AutoCloseable {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final OkHttpClient client=new OkHttpClient.Builder().connectTimeout(4,TimeUnit.SECONDS)
            .readTimeout(8,TimeUnit.SECONDS).callTimeout(10,TimeUnit.SECONDS).retryOnConnectionFailure(false).build();
    private final Set<Job> jobs=Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final class Job implements CloudInputController.Cancel {
        volatile boolean cancelled;Call call;
        @Override public void cancel(){cancelled=true;if(call!=null)call.cancel();}
    }
    public static String backendKey(){
        AiClient configured=ThemeManager.getAiClient();
        return configured==null?"builtin:BlueLM-Vision-Aid":configured.cloudInputCacheKey();
    }
    public CloudInputController.Cancel request(String payload,Consumer<List<String>> callback){
        Job job=new Job();jobs.add(job);
        try {
            JSONObject data=new JSONObject(payload);
            if(!backendKey().equals(data.getString("backend")))throw new IllegalStateException("AI configuration changed");
            AiClient configured=ThemeManager.getAiClient();
            String prompt=AiCloudRequest.prompt(payload);
            boolean builtin=configured==null;
            job.call=builtin?VivoGpt.cloudInputCall(client,AiCloudRequest.SYSTEM,prompt)
                    :configured.cloudInputCall(client,AiCloudRequest.SYSTEM,prompt);
            job.call.enqueue(new Callback(){
                @Override public void onFailure(Call call,IOException e){complete(Collections.emptyList(),e);}
                @Override public void onResponse(Call call,Response response){
                    try(Response res=response){
                        if(!res.isSuccessful()||res.body()==null)throw new IOException("AI HTTP "+res.code());
                        if(res.body().contentLength()>64*1024)throw new IOException("AI response too large");
                        String body;
                        try(java.io.InputStream input=res.body().byteStream();java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
                            byte[] buffer=new byte[2048];int read;
                            while((read=input.read(buffer))!=-1){
                                if(out.size()+read>64*1024)throw new IOException("AI response too large");
                                out.write(buffer,0,read);
                            }
                            body=new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);
                        }
                        String answer=extract(body,builtin);
                        complete(AiCloudRequest.parse(answer,payload),null);
                    }catch(Exception e){complete(Collections.emptyList(),e);}
                }
                private void complete(List<String> words,Exception failure){
                    jobs.remove(job);
                    if(failure!=null&&!job.cancelled)Log.w("AiCloudInput","AI lookup unavailable ("+failure.getClass().getSimpleName()+")");
                    if(!job.cancelled)main.post(()->{if(!job.cancelled)callback.accept(words);});
                }
            });
        }catch(Exception e){
            jobs.remove(job);
            Log.w("AiCloudInput","Unable to prepare AI lookup ("+e.getClass().getSimpleName()+")");
            main.post(()->{if(!job.cancelled)callback.accept(Collections.emptyList());});
        }
        return ()->{job.cancel();jobs.remove(job);};
    }
    static String extract(String body,boolean builtin)throws Exception{
        JSONObject response=new JSONObject(body);
        if(!builtin)return response.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content");
        if(response.optInt("code",0)!=0)throw new IOException("BlueLM request failed");
        Object content=response.getJSONObject("data").get("content");
        // BlueLM may serialize its text-part array inside the content string.
        if(content instanceof String){
            String value=((String)content).trim();
            if(!value.startsWith("["))return value;
            content=new org.json.JSONArray(value);
        }
        if(content instanceof org.json.JSONArray){
            StringBuilder text=new StringBuilder();org.json.JSONArray parts=(org.json.JSONArray)content;
            for(int i=0;i<parts.length();i++)text.append(parts.getJSONObject(i).optString("text",""));
            return text.toString();
        }
        throw new IOException("Missing BlueLM content");
    }
    @Override public void close(){
        for(Job job:jobs)job.cancel();
        jobs.clear();
        client.dispatcher().cancelAll();
        // Closing an idle TLS socket can write close_notify to the network.
        // Service teardown runs on the main thread, so evict connections off it.
        client.dispatcher().executorService().execute(()->client.connectionPool().evictAll());
    }
}
