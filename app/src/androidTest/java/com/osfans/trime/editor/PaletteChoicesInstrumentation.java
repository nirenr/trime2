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
        group("candidate");row("candidate.sound_enabled");row("candidate.vibration_enabled");row("candidate.expanded.sound_enabled");row("candidate.expanded.vibration_enabled");group("composition");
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
    private View activeDialog()throws Exception{
        View[] found={null};long deadline=SystemClock.uptimeMillis()+4000;
        while(SystemClock.uptimeMillis()<deadline&&found[0]==null){ui(()->{java.util.List<View> windows=WindowInspector.getGlobalWindowViews();for(int i=windows.size()-1;i>=0;i--){View root=windows.get(i);if(root.isShown()&&root.findViewById(android.R.id.button1)!=null){found[0]=root;break;}}});if(found[0]==null)SystemClock.sleep(25);}
        check(found[0]!=null,"public style property opens an editor dialog");return found[0];
    }
    private void publicStyleBase()throws Exception{
        ui(activity::finish);
        base=new File(getTargetContext().getFilesDir(),"public-style-test/theme/main.lua");base.getParentFile().mkdirs();
        String original="name='Public style test'\nstyle_base={menu={show_labels=true,key={text_size=12,corner_radius=6}},composition={position='fixed'},key={text_size=20}}\n";
        Files.write(base.toPath(),original.getBytes(StandardCharsets.UTF_8));
        activity=(EditorActivity)startActivitySync(new Intent().setClassName(getTargetContext(),EditorActivity.class.getName()).putExtra(EditorActivity.MODE,0).putExtra(EditorActivity.EXTRA_FILE,base.getAbsolutePath()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));ready();
        ui(()->{set(activity,EditorActivity.class,"styleBaseGroup","menu");call("render",new Class<?>[]{});});
        View toggle=row("style_base.menu.show_labels");ui(()->toggle.performClick());View dialog=activeDialog();
        android.widget.Switch[] control={null};ui(()->{control[0]=(android.widget.Switch)find(dialog,android.widget.Switch.class);check(control[0]!=null&&control[0].isChecked(),"public boolean uses a native switch");control[0].setChecked(false);dialog.findViewById(android.R.id.button1).performClick();});ready();
        check(com.osfans.trime.theme.StyleBase.at((LuaValue)get(activity,EditorActivity.class,"model"),"style_base.menu.show_labels").isboolean(),"public switch saves a Lua boolean");
        check(!com.osfans.trime.theme.StyleBase.at((LuaValue)get(activity,EditorActivity.class,"model"),"style_base.menu.show_labels").toboolean(),"public switch saves false");
        View corners=row("style_base.menu.key.corner_radii");ui(()->corners.performClick());View radiusDialog=activeDialog();
        java.util.ArrayList<EditText> inputs=new java.util.ArrayList<>();ui(()->collectInputs(radiusDialog,inputs));check(inputs.size()==8,"public advanced corners expose eight values");
        ui(()->{for(int i=0;i<8;i++)inputs.get(i).setText(Integer.toString(i+1));radiusDialog.findViewById(android.R.id.button1).performClick();});ready();
        check(com.osfans.trime.theme.StyleBase.at((LuaValue)get(activity,EditorActivity.class,"model"),"style_base.menu.key.corner_radii").get(8).toint()==8,"public radius array applies through theme patch");
        ui(()->{set(activity,EditorActivity.class,"styleBaseGroup","common");call("render",new Class<?>[]{});});View font=row("style_base.common.font");ui(()->font.performClick());View fontDialog=activeDialog();
        ui(()->{EditText input=(EditText)find(fontDialog,EditText.class);check(input!=null,"unset common font remains editable");input.setText("shared.ttf");fontDialog.findViewById(android.R.id.button1).performClick();});ready();
        check(com.osfans.trime.theme.StyleBase.at((LuaValue)get(activity,EditorActivity.class,"model"),"style_base.common.font").tojstring().equals("shared.ttf"),"editing font creates missing common table");
        ui(()->{set(activity,EditorActivity.class,"styleBaseGroup","composition");call("render",new Class<?>[]{});});open("style_base.composition.position",10);click("（right_up）");click("应用");ready();
        check(com.osfans.trime.theme.StyleBase.at((LuaValue)get(activity,EditorActivity.class,"model"),"style_base.composition.position").tojstring().equals("right_up"),"public fixed choices use theme save pipeline");
        ui(()->call("save",new Class<?>[]{}));ready();Globals replay=JsePlatform.standardGlobals();replay.load(original,"theme").call();LuaPatchManager.apply(replay,replay,LuaPatchManager.read(base));
        check(com.osfans.trime.theme.StyleBase.at(replay,"style_base.common.font").tojstring().equals("shared.ttf"),"public font reloads from saved sidecar");
        check(!com.osfans.trime.theme.StyleBase.at(replay,"style_base.menu.show_labels").toboolean(),"public boolean reloads from saved sidecar");
        check(Files.readString(base.toPath()).equals(original),"public editor leaves original theme source unchanged");
    }
    private void sharedButtonsAndFeedback()throws Exception{
        ui(()->{call("manageStyleButtons",new Class<?>[]{String.class},StyleButtonLists.MENU);});
        check((Boolean)get(activity,EditorActivity.class,"menuButtonsScreen"),"public menu uses native menu button manager");
        ui(()->call("changeMenuButtons",new Class<?>[]{StyleButtonLists.Edit.class},(StyleButtonLists.Edit)(list->StyleButtonLists.insert(list,list.length()+1,"Hide","Shared menu"))));ready();
        check(com.osfans.trime.theme.StyleBase.at((LuaValue)get(activity,EditorActivity.class,"model"),"style_base.menu.keys").length()>1,"public menu addition writes theme list");
        check(((LuaValue)get(activity,EditorActivity.class,"model")).rawget("menu").isnil(),"public menu does not create a palette-local list");
        ui(activity::onBackPressed);check(!(Boolean)get(activity,EditorActivity.class,"menuButtonsScreen"),"public menu returns to theme editor");
        ui(()->call("changeStyleButtons",new Class<?>[]{String.class,StyleButtonLists.Edit.class},StyleButtonLists.TOOLBAR,(StyleButtonLists.Edit)(list->StyleButtonLists.insert(list,1,"Hide",""))));ready();
        check(com.osfans.trime.theme.StyleBase.at((LuaValue)get(activity,EditorActivity.class,"model"),"style_base.toolbar.keys").get(1).tojstring().equals("Hide"),"public toolbar addition writes theme list");
        ui(()->{set(activity,EditorActivity.class,"styleBaseGroup","candidate");call("render",new Class<?>[]{});});
        for(String field:new String[]{"sound_enabled","vibration_enabled"}){
            View property=row("style_base.candidate."+field);ui(()->property.performClick());View dialog=activeDialog();
            ui(()->{android.widget.Switch toggle=(android.widget.Switch)find(dialog,android.widget.Switch.class);check(toggle!=null,"candidate feedback exposes native toggle");toggle.setChecked(true);dialog.findViewById(android.R.id.button1).performClick();});ready();
            check(com.osfans.trime.theme.StyleBase.at((LuaValue)get(activity,EditorActivity.class,"model"),"style_base.candidate."+field).toboolean(),"candidate feedback setting applies: "+field);
        }
        ui(()->call("save",new Class<?>[]{}));ready();
        Globals replay=JsePlatform.standardGlobals();replay.load(Files.readString(base.toPath()),"theme").call();LuaPatchManager.apply(replay,replay,LuaPatchManager.read(base));
        check(com.osfans.trime.theme.StyleBase.at(replay,"style_base.toolbar.keys").get(1).tojstring().equals("Hide"),"shared toolbar survives actual file save");
        check(com.osfans.trime.theme.StyleBase.at(replay,"style_base.candidate.sound_enabled").isboolean(),"candidate sound saves as boolean");
        feedbackDispatch();
    }
    private static final class FeedbackView extends View {
        int sounds,vibrations;
        FeedbackView(android.content.Context context){super(context);}
        @Override public void playSoundEffect(int effect){if(isSoundEffectsEnabled())sounds++;}
        @Override public boolean performHapticFeedback(int effect,int flags){vibrations++;return true;}
    }
    private void feedbackDispatch(){ui(()->{
        boolean force=com.osfans.trime.Config.isForceRimeStateManagement();
        boolean sound=com.osfans.trime.Config.isSoundDisabled(),vibration=com.osfans.trime.Config.isVibrationDisabled();
        try{
            com.osfans.trime.Config.setForceRimeStateManagement(false);com.osfans.trime.Config.setFeedbackDisabled(false,false);
            LuaTable settings=new LuaTable();settings.set("sound_enabled",LuaValue.TRUE);settings.set("vibration_enabled",LuaValue.TRUE);
            com.osfans.trime.theme.KeyStyle style=new com.osfans.trime.theme.KeyStyle(settings);
            FeedbackView target=new FeedbackView(activity);com.osfans.trime.candidate.CandidateFeedback.bind(target);target.setOnClickListener(v->com.osfans.trime.candidate.CandidateFeedback.play(v,style));
            target.performClick();check(target.sounds==1&&target.vibrations==1,"one candidate click produces exactly one sound and one vibration");
            check(!target.isSoundEffectsEnabled(),"automatic Android click sound remains disabled");
            com.osfans.trime.Config.setFeedbackDisabled(true,true);target.performClick();check(target.sounds==1&&target.vibrations==1,"runtime disabled options silence candidate feedback");
            com.osfans.trime.Config.setFeedbackDisabled(false,false);target.performClick();check(target.sounds==2&&target.vibrations==2,"runtime re-enable works with cached style");
            com.osfans.trime.theme.KeyStyle off=new com.osfans.trime.theme.KeyStyle(new LuaTable());
            target.setOnClickListener(v->com.osfans.trime.candidate.CandidateFeedback.play(v,off));target.performClick();check(target.sounds==2&&target.vibrations==2,"unset style feedback defaults off");
            com.osfans.trime.Config.setForceRimeStateManagement(true);target.performClick();check(target.sounds==3&&target.vibrations==3,"forced Rime state can enable candidate feedback");
        }finally{com.osfans.trime.Config.setForceRimeStateManagement(force);com.osfans.trime.Config.setFeedbackDisabled(vibration,sound);}
    });}
    private void listAction(String path,int index)throws Exception{
        View action=row("button-list-actions:"+path);ui(()->action.performClick());selectListAction(index);
    }
    private void selectListAction(int index)throws Exception{
        View[] dialog={null};ListView[] list={null};long deadline=SystemClock.uptimeMillis()+4000;
        while(SystemClock.uptimeMillis()<deadline&&list[0]==null){ui(()->{
            java.util.List<View> windows=WindowInspector.getGlobalWindowViews();
            for(int i=windows.size()-1;i>=0;i--){View root=windows.get(i),candidate=find(root,ListView.class);
                if(root.isShown()&&candidate instanceof ListView&&((ListView)candidate).getCount()==4){dialog[0]=root;list[0]=(ListView)candidate;break;}}
        });if(list[0]==null)SystemClock.sleep(25);}
        check(list[0]!=null,"list inheritance menu exposes all four operations");
        ui(()->{ListView choices=list[0];choices.performItemClick(choices.getChildAt(index-choices.getFirstVisiblePosition()),index,choices.getAdapter().getItemId(index));});
    }
    private void listOrigin(String path,String expected)throws Exception{
        View status=row("button-list-origin:"+path);
        check(status instanceof TextView&&((TextView)status).getText().toString().contains(expected),"list source label: "+path+" / "+expected);
    }
    private void inheritedButtonLists()throws Exception{
        ui(activity::finish);
        File theme=new File(getTargetContext().getFilesDir(),"list-inheritance-test/theme/main.lua");theme.getParentFile().mkdirs();
        String themeText="name='List inheritance';preset_keys={F4={label='菜单',send='Menu'}};style_base={key={text_size=20},menu={keys={{label='共同',send='Menu'}},key={text_size=12}},toolbar={keys={'F4','Mode_switch'},key={text_size=16}}}";
        Files.writeString(theme.toPath(),themeText);
        base=new File(theme.getParentFile(),"styles/test/main.lua");base.getParentFile().mkdirs();
        String styleText="name='list test';style_inherit=true;key={background=0xffffffff};menu={};toolbar={};preedit={};composition={window={}};";
        Files.writeString(base.toPath(),styleText);
        activity=(EditorActivity)startActivitySync(new Intent().setClassName(getTargetContext(),EditorActivity.class.getName()).putExtra(EditorActivity.MODE,1).putExtra(EditorActivity.EXTRA_FILE,base.getAbsolutePath()).putExtra(EditorActivity.EXTRA_PALETTE_GROUP,"menu").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));ready();
        listOrigin("menu.keys","继承自主题公共样式");
        listAction("menu.keys",2);ready();listOrigin("menu.keys","当前样式独立列表");
        check(value("menu","keys").length()==1,"detach retains original menu buttons");
        String parentDraft=source();EditorActivity parent=activity;
        ActivityMonitor monitor=addMonitor(EditorActivity.class.getName(),null,false);
        listAction("menu.keys",1);
        Activity target=waitForMonitorWithTimeout(monitor,7000);removeMonitor(monitor);
        check(target instanceof EditorActivity&&target!=parent,"source action opens actual theme editor");
        activity=(EditorActivity)target;ready();
        check((Integer)get(activity,EditorActivity.class,"mode")==0,"source action targets theme editing");
        check(((File)get(activity,EditorActivity.class,"file")).getCanonicalFile().equals(theme.getCanonicalFile()),"source action opens the owning theme");
        check((Boolean)get(activity,EditorActivity.class,"menuButtonsScreen"),"source action opens shared menu manager directly");
        listOrigin("menu.keys","主题公共列表");
        ui(()->call("changeMenuButtons",new Class<?>[]{StyleButtonLists.Edit.class},(StyleButtonLists.Edit)(list->StyleButtonLists.insert(list,list.length()+1,"Hide","共享新增"))));ready();
        ui(()->call("save",new Class<?>[]{}));ready();
        ui(activity::finish);activity=parent;waitForIdleSync();ready();
        check(source().equals(parentDraft),"return from theme preserves unsaved palette draft");
        listOrigin("menu.keys","当前样式独立列表");
        check(value("menu","keys").length()==1,"detached menu stays frozen after shared menu changes");
        listAction("menu.keys",3);View confirm=activeDialog();ui(()->confirm.findViewById(android.R.id.button1).performClick());ready();
        listOrigin("menu.keys","继承自主题公共样式");check(value("menu","keys").length()==2,"restore inherits current shared buttons");
        ui(()->call("manageStyleButtons",new Class<?>[]{String.class},StyleButtonLists.MENU));
        check((Boolean)get(activity,EditorActivity.class,"menuButtonsScreen"),"palette still exposes independent menu manager");
        listOrigin("menu.keys","继承自主题公共样式");
        ui(()->call("changeMenuButtons",new Class<?>[]{StyleButtonLists.Edit.class},(StyleButtonLists.Edit)(list->StyleButtonLists.insert(list,list.length()+1,"Settings","本样式新增"))));ready();
        listOrigin("menu.keys","当前样式独立列表");check(value("menu","keys").length()==3,"editing menu still creates a palette-only list");
        ui(activity::onBackPressed);group("toolbar");listOrigin("toolbar.keys","继承自主题公共样式");
        listAction("toolbar.keys",2);ready();listOrigin("toolbar.keys","当前样式独立列表");
        listAction("toolbar.keys",3);View toolbarConfirm=activeDialog();ui(()->toolbarConfirm.findViewById(android.R.id.button1).performClick());ready();
        listOrigin("toolbar.keys","继承自主题公共样式");
        check(value("menu","keys").length()==3,"toolbar restore leaves palette menu unchanged");
        ui(()->call("save",new Class<?>[]{}));ready();
        check(Files.readString(base.toPath()).equals(styleText),"list inheritance operations keep palette source unchanged");
    }
    private void collectInputs(View view,java.util.List<EditText> out){if(view instanceof EditText)out.add((EditText)view);else if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)collectInputs(((ViewGroup)view).getChildAt(i),out);}
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{verify();publicStyleBase();sharedButtonsAndFeedback();inheritedButtonLists();result.putString("stream","PASS "+checks+" native style choice, cancel, clear, save and runtime checks\n");finish(Activity.RESULT_OK,result);}catch(Throwable error){result.putString("stream",android.util.Log.getStackTraceString(error));finish(Activity.RESULT_CANCELED,result);}finally{if(activity!=null)ui(activity::finish);}}
}
