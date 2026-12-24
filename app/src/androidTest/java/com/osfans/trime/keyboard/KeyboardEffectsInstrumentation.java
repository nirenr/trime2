/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.keyboard;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import com.osfans.trime.Config;
import com.osfans.trime.Key;
import com.osfans.trime.Event;
import com.osfans.trime.TrimeService;
import com.osfans.trime.theme.Style;
import com.osfans.trime.theme.ThemeManager;
import com.osfans.trime.ui.RoundedLayout;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.Map;
import org.luaj.Globals;
import org.luaj.LuaTable;
import org.luaj.LuaValue;
import org.luaj.lib.jse.JsePlatform;

/** Runs only against an isolated package: pixels, lifecycle and passive touch dispatch. */
public final class KeyboardEffectsInstrumentation extends Instrumentation {
    private Activity activity;
    private FrameLayout host;
    private RoundedLayout.Frame viewport;
    private KeyboardEffectsView effects;
    private LuaTable root, settings;
    private int checks, clicks, longClicks;
    private MenuKeyboardView menu;
    private final class MenuService extends TrimeService {
        MenuService(){attachBaseContext(activity);}
        @Override public void onEvent(Event event){String toggle=event.getToggle();Config.setKeyboardEffectEnabled(toggle,!Config.isKeyboardEffectEnabled(toggle));refreshKeyboardEffects();}
        @Override public void refreshKeyboardEffects(){effects.refreshStyle();if(menu!=null)menu.requestRefresh();}
    }
    interface Step { void run() throws Exception; }
    private void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    private void ui(Step work){Throwable[] error={null};runOnMainSync(()->{try{work.run();}catch(Throwable e){error[0]=e;}});waitForIdleSync();if(error[0]!=null)throw new AssertionError(error[0]);}
    private static Object field(Object object,String name)throws Exception{Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
    private static void set(Object object,Class<?> type,String name,Object value)throws Exception{Field f=type.getDeclaredField(name);f.setAccessible(true);f.set(object,value);}
    private void configure(String effect,boolean fullscreen)throws Exception{
        for(String toggle:KeyboardEffectConfig.toggleNames())Config.setKeyboardEffectEnabled(toggle,false);
        if(effect!=null)Config.setKeyboardEffectEnabled(KeyboardEffectConfig.PREFIX+effect,true);
        Config.setKeyboardEffectEnabled("keyboard_effect_fullscreen",fullscreen);
        settings.set("density",1);settings.set("opacity",1);settings.set("touch_disturbance",LuaValue.TRUE);
        set(null,ThemeManager.class,"mStyle",new Style(root));effects.refreshStyle();
    }
    private Bitmap pixels(){Bitmap[] image={null};ui(()->{image[0]=Bitmap.createBitmap(effects.getWidth(),effects.getHeight(),Bitmap.Config.ARGB_8888);effects.draw(new Canvas(image[0]));});return image[0];}
    private int ink(Bitmap image,int left,int top,int right,int bottom){int n=0;for(int y=Math.max(0,top);y<Math.min(image.getHeight(),bottom);y++)for(int x=Math.max(0,left);x<Math.min(image.getWidth(),right);x++)if((image.getPixel(x,y)>>>24)>5)n++;return n;}
    private void save(Bitmap image,String name)throws Exception{File directory=getTargetContext().getExternalFilesDir("effects-test");if(!directory.exists())directory.mkdirs();try(FileOutputStream file=new FileOutputStream(new File(directory,name))){image.compress(Bitmap.CompressFormat.PNG,100,file);}image.recycle();}
    private void tap(int action,float x,float y){long t=SystemClock.uptimeMillis();MotionEvent event=MotionEvent.obtain(t,t,action,x,y,0);try{host.dispatchTouchEvent(event);check(event.getX()==x&&event.getY()==y,"observer preserves original event coordinates");}finally{event.recycle();}}
    @SuppressWarnings("unchecked") private Map<Object,Object[]> particles()throws Exception{return(Map<Object,Object[]>)field(effects,"particles");}
    private void initialize()throws Exception{
        check(getTargetContext().getPackageName().equals("com.nirenr.round"),"must use isolated test package");
        Globals theme=JsePlatform.standardGlobals();theme.set("preset_keys",new LuaTable());
        set(null,ThemeManager.class,"mGlobals",theme);Key.presetKeys=theme.get("preset_keys");
        root=new LuaTable();settings=new LuaTable();root.set("keyboard_effects",settings);
        set(null,ThemeManager.class,"mStyle",new Style(root));
        activity=startActivitySync(new Intent().setClassName(getTargetContext(),"com.osfans.trime.logs.LogActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ui(()->{
            host=new FrameLayout(activity){@Override public boolean dispatchTouchEvent(MotionEvent e){if(effects!=null)effects.observeTouch(e);return super.dispatchTouchEvent(e);}};
            host.setBackgroundColor(0xff15263e);
            TextView application=new TextView(activity);application.setText("应用内容区域\n全屏特效可以越过键盘显示");application.setTextColor(0xffdce9f8);application.setTextSize(22);application.setGravity(Gravity.CENTER);
            host.addView(application,new FrameLayout.LayoutParams(-1,-1));
            viewport=new RoundedLayout.Frame(activity);LuaTable rounding=new LuaTable();rounding.set("corner_radius",30);viewport.roundedClip().configure(new Style(rounding));viewport.setBackgroundColor(0xff344b68);
            TextView key=new TextView(activity);key.setText("键盘区域 · 正常点击与长按");key.setTextColor(0xfff0f6ff);key.setTextSize(20);key.setGravity(Gravity.CENTER);key.setOnClickListener(v->clicks++);key.setOnLongClickListener(v->{longClicks++;return true;});
            viewport.addView(key,new FrameLayout.LayoutParams(-1,-1));FrameLayout.LayoutParams bounds=new FrameLayout.LayoutParams(-1,600,Gravity.BOTTOM);bounds.leftMargin=35;bounds.rightMargin=35;host.addView(viewport,bounds);
            effects=new KeyboardEffectsView(activity);effects.setViewport(viewport);host.addView(effects,new FrameLayout.LayoutParams(-1,-1));activity.setContentView(host);
            configure("snow",false);
        });SystemClock.sleep(250);waitForIdleSync();
    }
    private void geometry()throws Exception{
        Bitmap image=pixels();RectF bounds=(RectF)field(effects,"simulationBounds");
        check(ink(image,0,0,image.getWidth(),(int)bounds.top)==0,"keyboard-only mode leaves application area transparent");
        check(ink(image,(int)bounds.left,(int)bounds.top,(int)bounds.right,(int)bounds.bottom)>20,"keyboard mode has visible particles immediately");image.recycle();
        final RectF cornerBounds=new RectF(bounds);
        ui(()->{for(Object[] group:particles().values())for(Object particle:group){set(particle,particle.getClass(),"x",cornerBounds.left+2);set(particle,particle.getClass(),"y",cornerBounds.top+2);}});
        image=pixels();check(ink(image,(int)bounds.left,(int)bounds.top,(int)bounds.left+8,(int)bounds.top+8)==0,"particles obey rounded viewport clipping");image.recycle();
        ui(()->configure("snow",true));SystemClock.sleep(80);image=pixels();
        check(ink(image,0,0,image.getWidth(),viewport.getTop())>20,"fullscreen particles are visible above keyboard");save(image,"fullscreen-layer.png");
        ui(()->{viewport.setScaleX(.7f);viewport.setTranslationX(-20);viewport.setTranslationY(-90);configure("sakura",false);});image=pixels();bounds=(RectF)field(effects,"simulationBounds");
        check(Math.abs(bounds.width()-viewport.getWidth()*.7f)<2,"one-hand transform maps the simulation width");
        check(ink(image,0,0,image.getWidth(),(int)bounds.top)==0,"translated keyboard still clips the upper application area");image.recycle();
        ui(()->{viewport.setScaleX(1);viewport.setTranslationX(0);viewport.setTranslationY(0);});
    }
    private void drawing()throws Exception{
        for(String name:new String[]{"snow","rain","starlight","meteor","firefly","sakura"}){
            ui(()->configure(name,true));
            if(name.equals("meteor"))ui(()->{Object p=particles().values().iterator().next()[0];set(p,p.getClass(),"age",.2f);set(p,p.getClass(),"x",effects.getWidth()*.5f);set(p,p.getClass(),"y",effects.getHeight()*.3f);});
            Bitmap image=pixels();check(ink(image,0,0,image.getWidth(),image.getHeight())>5,name+" draws actual pixels");image.recycle();
        }
        ui(()->{for(String name:KeyboardEffectConfig.toggleNames())Config.setKeyboardEffectEnabled(name,true);settings.set("density",2);effects.refreshStyle();});
        int count=0;for(Object[] group:particles().values()){check(group.length>0,"every selected effect keeps particles under global budget");count+=group.length;}check(count<=180,"simultaneous effects respect global particle cap: "+count);
        Bitmap before=pixels();SystemClock.sleep(180);Bitmap after=pixels();check(!before.sameAs(after),"ambient animation moves without key presses");before.recycle();after.recycle();
    }
    private void interaction()throws Exception{
        ui(()->{configure("snow",true);float x=viewport.getX()+viewport.getWidth()/2f,y=viewport.getY()+viewport.getHeight()/2f;tap(MotionEvent.ACTION_DOWN,x,y);tap(MotionEvent.ACTION_UP,x,y);});
        check(clicks==1,"particle layer passes taps to underlying keyboard exactly once");
        check(!effects.isClickable()&&!effects.isFocusable(),"effects never become an input target");
        boolean kicked=false;
        for(Object[] group:particles().values())for(Object particle:group){float x=(Float)field(particle,"impulseX"),y=(Float)field(particle,"impulseY");if(Math.abs(x)+Math.abs(y)>0.01f)kicked=true;}
        check(kicked,"down/up produces an immediate particle burst");
        ui(()->{float x=viewport.getX()+viewport.getWidth()/2f,y=viewport.getY()+viewport.getHeight()/2f;for(int i=0;i<80;i++){tap(MotionEvent.ACTION_DOWN,x,y);tap(MotionEvent.ACTION_UP,x,y);}});check(clicks==81,"rapid taps are neither lost nor duplicated");
        ui(()->tap(MotionEvent.ACTION_DOWN,viewport.getX()+viewport.getWidth()/2f,viewport.getY()+viewport.getHeight()/2f));SystemClock.sleep(650);
        ui(()->tap(MotionEvent.ACTION_UP,viewport.getX()+viewport.getWidth()/2f,viewport.getY()+viewport.getHeight()/2f));check(longClicks==1&&clicks==81,"long press remains owned by underlying view");
        ui(()->effects.setVisibility(View.GONE));check(!(Boolean)field(effects,"running"),"hidden layer stops frame callbacks");
        ui(()->effects.setVisibility(View.VISIBLE));check((Boolean)field(effects,"running"),"shown layer resumes animation");
        ui(()->effects.setAvailable(false));check(!(Boolean)field(effects,"running"),"candidates-only mode stops animation");Bitmap hidden=pixels();check(ink(hidden,0,0,hidden.getWidth(),hidden.getHeight())==0,"candidates-only mode clears the previous frame");hidden.recycle();ui(()->effects.setAvailable(true));
        ui(()->host.removeView(effects));check(!(Boolean)field(effects,"running"),"detached layer stops callbacks");ui(()->host.addView(effects,new FrameLayout.LayoutParams(-1,-1)));check((Boolean)field(effects,"running"),"reattached layer resumes animation");
        ui(()->{configure(null,true);});check(!(Boolean)field(effects,"running"),"all effects disabled leaves no animation callbacks");
        ui(()->{configure("snow",true);settings.set("density",Double.NaN);settings.set("speed",Double.POSITIVE_INFINITY);effects.refreshStyle();});check(particles().values().iterator().next().length==0,"nonfinite style input remains safe");
    }
    private View button(View view,String prefix){
        CharSequence label=view.getContentDescription();if(view.isClickable()&&label!=null&&label.toString().startsWith(prefix))return view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){View found=button(((ViewGroup)view).getChildAt(i),prefix);if(found!=null)return found;}return null;
    }
    private void menu()throws Exception{
        ui(()->{
            configure(null,false);
            menu=new MenuKeyboardView(activity,new MenuService(),()->{});
            viewport.removeAllViews();viewport.addView(menu,new FrameLayout.LayoutParams(-1,-1));menu.showEffects();
            check(button(menu,"飘雪关")!=null&&button(menu,"樱花关")!=null,"effects page works without Rime snapshot or new presets");
            check(button(menu,"全屏关")!=null&&button(menu,"全部关闭")!=null,"fullscreen and all-off actions are visible");
            button(menu,"飘雪关").performClick();
        });SystemClock.sleep(75);waitForIdleSync();
        ui(()->{check(Config.isKeyboardEffectEnabled("keyboard_effect_snow")&&button(menu,"飘雪开")!=null,"menu toggle updates its state caption");button(menu,"全屏关").performClick();});SystemClock.sleep(75);waitForIdleSync();
        ui(()->check(Config.isKeyboardEffectEnabled("keyboard_effect_fullscreen")&&button(menu,"全屏开")!=null,"fullscreen action follows its state"));
        Bitmap[] screenshot={null};ui(()->{screenshot[0]=Bitmap.createBitmap(host.getWidth(),host.getHeight(),Bitmap.Config.ARGB_8888);host.draw(new Canvas(screenshot[0]));});save(screenshot[0],"fullscreen-menu.png");
        ui(()->{button(menu,"全部关闭").performClick();for(String toggle:KeyboardEffectConfig.toggleNames())check(!Config.isKeyboardEffectEnabled(toggle),"all-off clears "+toggle);check(!(Boolean)field(effects,"running"),"menu all-off stops the renderer");menu.dispose();});
    }
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{initialize();geometry();drawing();interaction();menu();ui(()->{effects.dispose();activity.finish();});result.putString("stream","PASS "+checks+" particle geometry, drawing, lifecycle, menu and passive touch checks\n");finish(Activity.RESULT_OK,result);}catch(Throwable error){result.putString("stream",android.util.Log.getStackTraceString(error));finish(Activity.RESULT_CANCELED,result);}}
}
