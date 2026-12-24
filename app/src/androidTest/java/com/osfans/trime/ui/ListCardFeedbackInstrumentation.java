/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ui;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import com.osfans.trime.cloud.CloudHistoryDocument;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Actual adapter layouts and real ListView gestures, sampled from the GPU window. */
public final class ListCardFeedbackInstrumentation extends Instrumentation {
    private int checks, clicks, longClicks;
    private Activity activity;
    private ListView list;
    private long down;
    private float touchX, touchY;
    interface Step { void run() throws Exception; }
    interface Row { View create(ViewGroup parent); }
    private void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    private void ui(Step work) {
        Throwable[] error = {null};
        runOnMainSync(() -> { try { work.run(); } catch (Throwable e) { error[0]=e; } });
        waitForIdleSync(); if (error[0] != null) throw new AssertionError(error[0]);
    }
    private Object field(Object owner, String name) throws Exception {
        Field field=owner.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(owner);
    }
    private void launch(String name) {
        activity=startActivitySync(new Intent().setClassName(getTargetContext(), name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        SystemClock.sleep(800); waitForIdleSync();
    }
    private Bitmap pixels(View view) throws Exception {
        Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);
        CountDownLatch latch=new CountDownLatch(1); int[] result={-1};
        ui(() -> {
            int[] at=new int[2]; view.getLocationInWindow(at);
            PixelCopy.request(activity.getWindow(),new Rect(at[0],at[1],at[0]+view.getWidth(),at[1]+view.getHeight()),bitmap,
                    value->{result[0]=value;latch.countDown();},new Handler(Looper.getMainLooper()));
        });
        check(latch.await(3,TimeUnit.SECONDS)&&result[0]==PixelCopy.SUCCESS,"window pixels available"); return bitmap;
    }
    private void touch(int action) {
        if(action==MotionEvent.ACTION_DOWN)down=SystemClock.uptimeMillis();
        MotionEvent event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,touchX,touchY,0);
        try {list.dispatchTouchEvent(event);} finally {event.recycle();}
    }
    private boolean pressed(View view) {
        for(int state:view.getDrawableState())if(state==android.R.attr.state_pressed)return true;return false;
    }
    private void exercise(Row rows,String label,boolean opaqueIcon) throws Exception {
        clicks=longClicks=0;
        ui(() -> {
            list=new ListView(activity); list.setDivider(null);list.setSelector(android.R.color.transparent);list.setBackgroundColor(0xffeaf0fa);
            TextView header=new TextView(activity);header.setText("不可点击的列表头");header.setHeight(60);list.addHeaderView(header,null,false);
            list.setAdapter(new BaseAdapter(){public int getCount(){return 30;}public Object getItem(int i){return i;}public long getItemId(int i){return i;}
                public View getView(int i,View v,ViewGroup p){return rows.create(p);}});
            list.setOnItemClickListener((a,v,p,id)->clicks++);
            list.setOnItemLongClickListener((a,v,p,id)->{longClicks++;return true;});
            list.setLongClickable(false);
            activity.setContentView(list);
        });
        SystemClock.sleep(200);waitForIdleSync();
        ViewGroup row=(ViewGroup)list.getChildAt(1);ViewGroup card=(ViewGroup)row.getChildAt(0);
        ui(() -> {
            check(card.getForeground() instanceof RippleDrawable,label+" places ripple above the card content");
            check(!card.isClickable()&&!card.isFocusable(),label+" preserves ListView click ownership");
            touchX=row.getLeft()+card.getLeft()+card.getWidth()*.5f;
            touchY=row.getTop()+card.getTop()+card.getHeight()*.5f;
        });
        Bitmap before=pixels(row);
        ui(()->touch(MotionEvent.ACTION_DOWN));SystemClock.sleep(ViewConfiguration.getTapTimeout()+500);waitForIdleSync();
        ui(()->check(pressed(card),label+" visible card inherits actual row press"));
        Bitmap during=pixels(row);
        int changed=0;
        for(int y=card.getTop()+20;y<card.getBottom()-20;y+=3)for(int x=card.getLeft()+20;x<card.getRight()-20;x+=3)
            if(before.getPixel(x,y)!=during.getPixel(x,y))changed++;
        check(changed>100,label+" card surface visibly changes while pressed: "+changed);
        check(before.getPixel(card.getLeft()+1,card.getTop()+1)==during.getPixel(card.getLeft()+1,card.getTop()+1),label+" rounded exterior stays unchanged");
        check(before.getPixel(row.getWidth()/2,row.getHeight()-2)==during.getPixel(row.getWidth()/2,row.getHeight()-2),label+" row spacing has no underlay feedback");
        if(opaqueIcon){
            ViewGroup content=(ViewGroup)card.getChildAt(0); View icon=content.getChildAt(0);
            int x=card.getLeft()+content.getLeft()+icon.getLeft()+icon.getWidth()/2;
            int y=card.getTop()+content.getTop()+icon.getTop()+icon.getHeight()-8;
            int iconChanges=0;
            for(int py=y-8;py<=y;py++)for(int px=x-8;px<=x+8;px++)if(before.getPixel(px,py)!=during.getPixel(px,py))iconChanges++;
            check(iconChanges>0,label+" feedback is above the opaque icon too");
        }
        before.recycle();during.recycle();
        ui(()->touch(MotionEvent.ACTION_UP));SystemClock.sleep(220);waitForIdleSync();
        check(clicks==1,label+" tap fires once");
        ui(()->{check(!pressed(card),label+" release clears visible press");touch(MotionEvent.ACTION_DOWN);});
        SystemClock.sleep(ViewConfiguration.getTapTimeout()+80);
        ui(()->touch(MotionEvent.ACTION_CANCEL));SystemClock.sleep(220);
        ui(()->check(!pressed(card)&&clicks==1,label+" cancellation clears feedback without a click"));
        ui(()->{list.setLongClickable(true);touch(MotionEvent.ACTION_DOWN);});SystemClock.sleep(ViewConfiguration.getLongPressTimeout()+160);waitForIdleSync();
        ui(()->touch(MotionEvent.ACTION_UP));SystemClock.sleep(150);
        check(longClicks==1&&clicks==1,label+" long press stays owned by the list");
        ui(()->{touch(MotionEvent.ACTION_DOWN);touchY-=list.getHeight()*.4f;touch(MotionEvent.ACTION_MOVE);touch(MotionEvent.ACTION_UP);});
        SystemClock.sleep(120);check(clicks==1,label+" scrolling does not trigger a tap");
    }
    @SuppressWarnings({"unchecked","rawtypes"}) private void verify() throws Exception {
        launch("com.osfans.trime.share.OnlineSchemaActivity");
        ArrayAdapter online=(ArrayAdapter)field(activity,"adapter");
        check(online.getCount()>0,"built-in download entries loaded locally");
        exercise(parent->online.getView(0,null,parent),"在线方案",true);
        ArrayAdapter downloads=(ArrayAdapter)field(activity,"downloadsAdapter");
        File root=((File)field(activity,"cache")).getCanonicalFile();File file=new File(root,"feedback-probe.txt");
        try(java.io.FileOutputStream out=new java.io.FileOutputStream(file)){out.write(1);}
        Class<?> entry=Class.forName("com.osfans.trime.share.OnlineSchemaCache$Entry");
        Constructor<?> constructor=entry.getDeclaredConstructor(File.class,File.class,String.class);constructor.setAccessible(true);
        Object value=constructor.newInstance(root,file,"测试下载缓存");ui(()->downloads.add(value));
        exercise(parent->downloads.getView(0,null,parent),"已下载",false);
        ui(()->activity.finish());
        launch("com.osfans.trime.cloud.CloudInputActivity");
        List shown=(List)field(activity,"shown");ArrayAdapter cloud=(ArrayAdapter)field(activity,"adapter");
        ui(()->{shown.add(new CloudHistoryDocument.Entry("nihao","云词库反馈",2));cloud.notifyDataSetChanged();});
        exercise(parent->cloud.getView(0,null,parent),"云词库",false);ui(()->activity.finish());
        launch("com.osfans.trime.logs.LogActivity");
        ArrayAdapter logs=(ArrayAdapter)field(activity,"adapter");
        ui(()->logs.add(new File(getTargetContext().getCacheDir(),"feedback.log")));
        exercise(parent->logs.getView(0,null,parent),"日志记录",false);
        for(boolean dark:new boolean[]{false,true}){
            Configuration config=new Configuration(activity.getResources().getConfiguration());
            config.uiMode=(config.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|(dark?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO);
            Context context=activity.createConfigurationContext(config);HomeAppearance ui=new HomeAppearance(context,false);
            exercise(parent->{
                LinearLayout row=new LinearLayout(context);row.setPadding(16,0,16,20);
                TextView text=new TextView(context);text.setText("内容本身有不透明背景");text.setTextColor(ui.ink);text.setBackgroundColor(ui.surface);text.setPadding(40,60,40,60);
                row.addView(ui.listCard(text,12),new LinearLayout.LayoutParams(-1,-2));return row;
            },dark?"深色卡片":"浅色卡片",false);
        }
    }
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{verify();result.putString("stream","PASS "+checks+" ListView card foreground, GPU pixels, gutters, click, long press, scroll and cancellation checks\n");}
        catch(Throwable e){result.putString("stream","FAILED after "+checks+": "+android.util.Log.getStackTraceString(e));}
        finally{if(activity!=null)ui(()->activity.finish());}finish(result.getString("stream").startsWith("PASS")?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);}
}
