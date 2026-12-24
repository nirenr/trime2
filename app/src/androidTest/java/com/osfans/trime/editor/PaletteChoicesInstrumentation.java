/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.editor;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.EditText;
import com.osfans.trime.enums.InlineModeType;
import com.osfans.trime.theme.Style;
import com.osfans.trime.theme.ThemeManager;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.luaj.Globals;
import org.luaj.LuaTable;
import org.luaj.LuaValue;
import org.luaj.lib.jse.JsePlatform;

/** Native choice dialogs and the real editor save pipeline, in a disposable app package. */
public final class PaletteChoicesInstrumentation extends Instrumentation {
    private EditorActivity activity;private File base;private int checks;
    private View dialogRoot;private ListView choices;
    interface Step{void run()throws Exception;}
    private void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    private void ui(Step work){Throwable[] error={null};runOnMainSync(()->{try{work.run();}catch(Throwable e){error[0]=e;}});waitForIdleSync();if(error[0]!=null)throw new AssertionError(error[0]);}
    private static Object get(Object object,Class<?> type,String name)throws Exception{Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(object);}
    private static void set(Object object,Class<?> type,String name,Object value)throws Exception{Field f=type.getDeclaredField(name);f.setAccessible(true);f.set(object,value);}
    private void call(String name,Class<?>[] types,Object... args)throws Exception{Method method=EditorActivity.class.getDeclaredMethod(name,types);method.setAccessible(true);method.invoke(activity,args);}
    private void ready()throws Exception{long deadline=SystemClock.uptimeMillis()+10000;while(SystemClock.uptimeMillis()<deadline){boolean[] done={false};ui(()->{Object failure=get(activity,EditorActivity.class,"parseFailure");if(failure!=null)throw new AssertionError(failure);done[0]=!(Boolean)get(activity,EditorActivity.class,"busy")&&get(activity,EditorActivity.class,"model")!=null;});if(done[0])return;SystemClock.sleep(35);}throw new AssertionError("editor did not finish background work");}
    private View row(String path)throws Exception{View[] found={null};long deadline=SystemClock.uptimeMillis()+6000;while(SystemClock.uptimeMillis()<deadline){ui(()->found[0]=activity.getWindow().getDecorView().findViewWithTag(path));if(found[0]!=null)return found[0];SystemClock.sleep(30);}throw new AssertionError("missing editor row: "+path);}
    private LuaValue value(String owner,String name)throws Exception{return ((LuaValue)get(activity,EditorActivity.class,"model")).get(owner).get(name);}
    private String source()throws Exception{return (String)get(activity,EditorActivity.class,"source");}
    private View find(View view,Class<?> type){if(type.isInstance(view))return view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){View found=find(((ViewGroup)view).getChildAt(i),type);if(found!=null)return found;}return null;}
    private void click(String label){ui(()->{
        for(int i=0;i<choices.getCount();i++)if(choices.getAdapter().getItem(i).toString().contains(label)){choices.performItemClick(choices.getChildAt(i-choices.getFirstVisiblePosition()),i,choices.getAdapter().getItemId(i));check(true,"native list option clicked: "+label);return;}
        for(int id:new int[]{android.R.id.button1,android.R.id.button2,android.R.id.button3}){View candidate=dialogRoot.findViewById(id);if(candidate instanceof TextView&&((TextView)candidate).getText().toString().contains(label)){check(candidate.isEnabled()&&candidate.performClick(),"native dialog button clicked: "+label);return;}}
        throw new AssertionError("missing native dialog control: "+label);
    });}
    private void open(String path,int count)throws Exception{View view=row(path);ui(()->{check(!(Boolean)get(activity,EditorActivity.class,"busy"),"editor ready for choice click");check(view.performClick(),"real property row handles click");});
        long deadline=SystemClock.uptimeMillis()+4000;choices=null;
        while(SystemClock.uptimeMillis()<deadline&&choices==null){ui(()->{java.util.List<View> windows=WindowInspector.getGlobalWindowViews();for(int i=windows.size()-1;i>=0;i--){View root=windows.get(i);View list=find(root,ListView.class);if(root.isShown()&&root.findViewById(android.R.id.button1)!=null&&list!=null){dialogRoot=root;choices=(ListView)list;break;}}});if(choices==null)SystemClock.sleep(35);}
        check(choices!=null,"property click opens a native single-choice dialog");check(choices.getCount()==count,"dialog has "+count+" fixed choices");check(find(dialogRoot,EditText.class)==null,"fixed choice dialog has no free-text editor");}
    private void group(String name)throws Exception{ui(()->{set(activity,EditorActivity.class,"paletteGroup",name);call("refreshPaletteGroup",new Class<?>[]{boolean.class},true);});}
    private void image(String name)throws Exception{Bitmap[] bitmap={null};ui(()->{bitmap[0]=Bitmap.createBitmap(dialogRoot.getWidth(),dialogRoot.getHeight(),Bitmap.Config.ARGB_8888);dialogRoot.draw(new Canvas(bitmap[0]));});check(bitmap[0]!=null,"native dialog screenshot is available");File directory=getTargetContext().getExternalFilesDir("effects-test");directory.mkdirs();try(FileOutputStream out=new FileOutputStream(new File(directory,name))){bitmap[0].compress(Bitmap.CompressFormat.PNG,100,out);}bitmap[0].recycle();}
    private void verify()throws Exception{
        check(getTargetContext().getPackageName().equals("com.nirenr.round"),"test requires isolated application");
        base=new File(getTargetContext().getFilesDir(),"choice-test/theme/styles/test/main.lua");base.getParentFile().mkdirs();
        String original="name = \"Choice test\"\nbackground = 0xffeaf0fa\nkey = { background = 0xffffffff, text_color = 0xff182230 }\ncomposition = { window = {} }\npreedit = {}\n";Files.write(base.toPath(),original.getBytes(StandardCharsets.UTF_8));
        activity=(EditorActivity)startActivitySync(new Intent().setClassName(getTargetContext(),EditorActivity.class.getName()).putExtra(EditorActivity.MODE,1).putExtra(EditorActivity.EXTRA_FILE,base.getAbsolutePath()).putExtra(EditorActivity.EXTRA_PALETTE_GROUP,"composition").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));ready();
        check("composition".equals(get(activity,EditorActivity.class,"paletteGroup")),"requested editor group is honored");
        check(value("composition","position").isnil(),"opening editor leaves unset position unmodified");
        open("composition.position",10);check(choices.getCheckedItemPosition()==0,"fixed is the selected default");image("composition-position.png");
        click("（top_right）");click("应用");ready();check(value("composition","position").tojstring().equals("top_right"),"selected position is applied to the model");
        String previous=source();open("composition.position",10);click("（bottom_right）");click("取消");check(source().equals(previous),"cancel preserves the patch draft");
        open("composition.position",10);click("清除设置");ready();check(value("composition","position").isnil(),"clear restores the unset position");row("composition.position");
        open("composition.position",10);click("（right_up）");click("应用");ready();
        group("preedit");row("preedit.inline");check(value("preedit","inline").isnil(),"unset inline mode remains visible and unmodified");
        open("preedit.inline",4);image("preedit-inline.png");click("（composition）");click("应用");ready();check(value("preedit","inline").tojstring().equals("composition"),"inline mode applies as a Lua string");
        open("preedit.inline",4);click("清除设置");ready();check(value("preedit","inline").isnil(),"clear restores default inline mode");row("preedit.inline");
        open("preedit.inline",4);click("（input）");click("应用");ready();ui(()->call("save",new Class<?>[]{}));ready();
        File patch=LuaPatchManager.file(base);check(patch.isFile(),"editor saves a real sidecar patch");check(new String(Files.readAllBytes(base.toPath()),StandardCharsets.UTF_8).equals(original),"saving choices leaves original style unchanged");
        Globals replay=JsePlatform.standardGlobals();replay.load(original,"original").call();replay.load(LuaPatchManager.body(new String(Files.readAllBytes(patch.toPath()),StandardCharsets.UTF_8)),"patch").call(replay);
        check(replay.get("composition").get("position").tojstring().equals("right_up")&&replay.get("preedit").get("inline").tojstring().equals("input"),"saved position and inline selections reload correctly");
        for(String[] mode:new String[][]{{"none","INLINE_NONE"},{"preview","INLINE_PREVIEW"},{"composition","INLINE_COMPOSITION"},{"input","INLINE_INPUT"},{"true","INLINE_PREVIEW"},{"preedit","INLINE_COMPOSITION"}}){LuaTable config=new LuaTable(),preedit=new LuaTable();preedit.set("inline",mode[0]);config.set("preedit",preedit);set(null,ThemeManager.class,"mStyle",new Style(config));set(null,ThemeManager.class,"mInlineModeType",null);check(ThemeManager.getInlinePreedit()==InlineModeType.valueOf(mode[1]),"runtime accepts editor mode "+mode[0]);}
    }
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{verify();result.putString("stream","PASS "+checks+" native style choice, cancel, clear, save and runtime checks\n");finish(Activity.RESULT_OK,result);}catch(Throwable error){result.putString("stream",android.util.Log.getStackTraceString(error));finish(Activity.RESULT_CANCELED,result);}finally{if(activity!=null)ui(activity::finish);}}
}
