package com.osfans.trime.editor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import com.osfans.trime.share.ResourceShareActivity;
import com.osfans.trime.share.ThemeMediaDialog;
import com.osfans.trime.share.ThemeMediaFiles;
import android.os.Bundle;
import android.os.Build;
import android.view.WindowManager;
import com.osfans.trime.ui.EdgeToEdge;
import android.text.Editable;
import android.text.TextWatcher;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.*;
import com.osfans.trime.Config;
import com.osfans.trime.keyboard.LiquidGlassFrameLayout;
import com.osfans.trime.keyboard.MenuKeyState;
import com.osfans.trime.keyboard.MenuOrder;
import com.osfans.trime.keyboard.MenuPanelUi;
import com.osfans.trime.keyboard.MenuStyle;
import com.osfans.trime.core.MenuSnapshot;
import com.osfans.trime.theme.Style;
import com.osfans.trime.theme.StyleBase;
import com.osfans.trime.TrimeService;
import com.osfans.trime.dialog.DeployDialog;
import com.osfans.trime.core.DataManager;
import org.luaj.Globals;
import org.luaj.LuaTable;
import org.luaj.LuaValue;
import org.luaj.lib.jse.JsePlatform;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Standalone editor for Trime's Lua resources and Rime YAML sources. */
public class EditorActivity extends Activity {
    public static final String MODE = "mode";
    public static final String EXTRA_FILE = "editor_file";
    private static final String EXTRA_SHARED_LIST="editor_shared_list";
    private static final int REQUEST_SHARED_LIST=9173;
    public static final String EXTRA_PALETTE_GROUP="editor_palette_group";
    public static final String EXTRA_MANAGE_BUTTONS="editor_manage_buttons";
    public static final String EXTRA_SCHEMA_DIRECTORY = "editor_schema_directory";
    // 从资源管理进入时，固定所属主题或方案组，不随当前输入法配置切换。
    private File scopedStyleTheme, scopedSchemaDirectory;
    private boolean schemaTargetExisted;
    private int mode;
    private File file;
    private String original, source, baseSource;
    private LinearLayout root, panel;
    private EditorAppearance ui;
    private Toolbar toolbar;
    private static final int MENU_SAVE=1, MENU_CHOOSE=2, MENU_MODE=3, MENU_BASE=4, MENU_CLEAR=5, MENU_UNDO=6, MENU_REDO=7, MENU_FIND=8, MENU_LINE=9, MENU_INFO=10, MENU_MERGE=11, MENU_MERGE_RESULT=12, MENU_MERGE_ORIGINAL=13, MENU_MERGE_PATCH=14, MENU_MERGE_CANCEL=15, MENU_WHITESPACE=16, MENU_MANAGE_RESOURCE=17, MENU_FORMAT_PATCH=18;
    private ScrollView scroll;
    private com.androlua.LuaEditor codeEditor;
    private boolean yamlWhitespace=true;
    private LinearLayout codePane;
    private boolean editingBase;
    private MergeDraft mergeDraft;
    private static final class MergeDraft {
        final File target; final String base,diskPatch,usedPatch; final boolean regenerated;
        String merged; int page;
        MergeDraft(File target,String base,String diskPatch,String usedPatch,LuaSourceMerger.Result result){
            this.target=target;this.base=base;this.diskPatch=diskPatch;this.usedPatch=usedPatch;merged=result.source;regenerated=result.regenerated;
        }
    }
    private static final class MergeCommit { final Parsed parsed; final File backup; MergeCommit(Parsed parsed,File backup){this.parsed=parsed;this.backup=backup;} }

    private Globals model, palette;
    private boolean visual = true;
    private String paletteGroup="key";
    private boolean menuButtonsScreen,menuButtonsStandalone;
    private MenuButtonEditorView menuButtonsView;
    private LinearLayout menuListInheritance;
    private volatile MenuSnapshot editorMenuSnapshot;
    private Bundle restoredMenuState;
    private PaletteProperties paletteSchema;
    private PaletteGroupSnapshot paletteGroups;
    private LinearLayout paletteOverview, paletteDetail, paletteList, paletteButtonLists;
    private String paletteButtonGroup;
    // Worker-confined preset snapshot, reused across scalar and list edits.
    private List<PresetKeyConfig> palettePresetCache;
    private String palettePresetTheme;
    private String paletteDetailGroup;
    private long paletteListVersion;
    private Runnable paletteListFrame, paletteOverviewFrame;
    private long paletteOverviewVersion;
    private int paletteRestoreY=-1;
    private android.view.ViewTreeObserver.OnGlobalLayoutListener paletteRestoreLayout;
    private PaletteProperties.Catalog paletteCatalog;
    // Each cache is used by only its own single-thread executor.
    private final PaletteEditSession paletteEdits=new PaletteEditSession(this::newEditorGlobals);
    private final PaletteEditSession palettePreviewEdits=new PaletteEditSession(this::newEditorGlobals);
    private boolean showOptional=false;
    private final java.util.concurrent.ExecutorService io = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.ThreadPoolExecutor previews = new java.util.concurrent.ThreadPoolExecutor(1,1,0L,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.LinkedBlockingQueue<Runnable>());
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private java.util.concurrent.Future<?> previewTask;
    private Runnable pendingPreview;
    private Runnable latestPreview;
    private boolean previewScheduled;
    private long previewVersion;
    private boolean busy, destroyed;
    private final java.util.concurrent.ExecutorService resources = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final android.util.LruCache<String,android.graphics.Typeface> fonts = new android.util.LruCache<>(32);
    private ThemeMediaDialog mediaDialog;
    private ThemeMediaDialog mediaDialog() {
        if (mediaDialog == null) {
            mediaDialog = new ThemeMediaDialog(this, new ThemeMediaDialog.Tasks() {
                @Override public <T> void run(String message, java.util.concurrent.Callable<T> work,
                                               ThemeMediaDialog.Callback<T> result) {
                    background(message, 180, work::call, result::accept);
                }
            });
        }
        return mediaDialog;
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == ThemeMediaDialog.REQUEST_MEDIA) {
            mediaDialog().onActivityResult(requestCode, resultCode, data);
        }else if(requestCode==REQUEST_SHARED_LIST&&mode==1&&file!=null&&!destroyed){
            paletteCatalog=null;palettePresetCache=null;final String draft=source,base=baseSource;
            background("正在刷新主题公共列表…",180,()->parse(draft,true,base),parsed->{
                install(parsed);
                if(parseFailure==null&&menuButtonsScreen&&menuButtonsView!=null){updateMenuButtonItems();updateEditorSubtitle(false);}else render();
            });
        }
    }

    @Override protected void onStop() {
        if (mediaDialog != null) mediaDialog.stopPlayback();
        super.onStop();
    }

    private android.app.ProgressDialog progress;
    private Runnable delayedProgress;
    private interface Work<T>{T run() throws Exception;}
    private interface Result<T>{void accept(T value);}
    private <T> void background(String message,Work<T> work,Result<T> result){background(message,0,work,result);}
    private <T> void background(String message,long delay,Work<T> work,Result<T> result){
        if(busy||destroyed)return;
        busy=true; if(menuButtonsScreen&&menuButtonsView!=null)menuButtonsView.setBusy(true);cancelPreview();
        Runnable show=()->{if(!busy||destroyed)return;progress=new android.app.ProgressDialog(this);progress.setMessage(message);progress.setCancelable(false);progress.show();};
        if(delay>0){delayedProgress=show;main.postDelayed(show,delay);}else show.run();
        io.execute(()->{try{T data=work.run();main.post(()->{if(destroyed)return;endWork();try{result.accept(data);}catch(Exception e){error(e);}});}catch(Exception e){main.post(()->{if(destroyed)return;endWork();error(e);});}});
    }
    private void endWork(){if(delayedProgress!=null){main.removeCallbacks(delayedProgress);delayedProgress=null;}busy=false;if(menuButtonsView!=null)menuButtonsView.setBusy(false);if(progress!=null){progress.dismiss();progress=null;}}
    private void cancelPreview(){previewVersion++;if(pendingPreview!=null)main.removeCallbacks(pendingPreview);previewScheduled=false;latestPreview=null;if(previewTask!=null){previewTask.cancel(false);previews.purge();}}
    @Override protected void onDestroy(){if(mediaDialog!=null)mediaDialog.stopPlayback();if(unregisterBackCallback!=null){unregisterBackCallback.run();unregisterBackCallback=null;}if(codeEditor!=null)codeEditor.cancelSpanning();destroyed=true;cancelPaletteOverview();cancelPaletteList();cancelPreview();main.removeCallbacksAndMessages(null);io.shutdown();previews.shutdownNow();resources.shutdownNow();if(progress!=null)progress.dismiss();super.onDestroy();}
    private static class Parsed { Globals model,palette; PaletteProperties schema; PaletteGroupSnapshot groups; Exception failure; File styleDir; ThemeServiceConfig[] services; List<PresetKeyConfig> presetKeys; String presetError; String paletteNotice; SchemaDocument scheme; }
    private Parsed parse(String input,boolean show){return parse(input,show,baseSource);}
private Parsed parse(String input,boolean show,String base){Parsed r=new Parsed();if(!show)return r;try{if(mode==3){r.scheme=new SchemaDocument(input);return r;}r.model=mode==1?paletteEdits.evaluate(base,input):evaluatePatched(base,input);if(mode==0){r.services=new ThemeServiceConfig[]{ThemeServiceConfig.read(r.model,"ai_config"),ThemeServiceConfig.read(r.model,"asr_config"),ThemeServiceConfig.read(r.model,"ahw_config")};try{r.presetKeys=PresetKeyConfig.read(r.model,evaluate(readDefaultTheme()));}catch(Exception e){r.presetError=e.getMessage();}}if(mode==0){r.palette=sharedStylePalette(r.model);editorMenuSnapshot=readMenuSnapshot(r);}if(mode==1){buildPalette(r);editorMenuSnapshot=readMenuSnapshot(r);}if(mode==2){Globals theme=null;try{theme=evaluateFile(new File(Config.getThemeDir(Config.getTheme()),"main.lua"));r.presetKeys=PresetKeyConfig.read(theme,evaluate(readDefaultTheme()));}catch(Exception e){r.presetError=e.toString();if(theme==null)try{theme=evaluate(readDefaultTheme());r.presetKeys=PresetKeyConfig.read(theme,theme);}catch(Exception ignored){}}loadKeyboardPalette(r,theme);}}catch(Exception e){r.failure=e;}return r;}
    private Globals sharedStylePalette(Globals theme){
        Globals result=JsePlatform.standardGlobals();LuaValue base=theme.get("style_base");
        if(base.istable())for(LuaValue key:base.checktable().keys())result.rawset(key,base.rawget(key));
        return result;
    }
    private MenuSnapshot readMenuSnapshot(Parsed parsed) {
        TrimeService service = TrimeService.getInstance();
        com.osfans.trime.core.Rime engine = service == null ? null : service.getRime();
        if (engine == null || !engine.isReady()) return null;
        LuaValue keys = MenuStyle.resolve(parsed.palette).get("keys");
        try {
            return engine.menuSnapshot(MenuKeyState.toggles(keys, menuPresets(parsed.presetKeys)));
        } catch (RuntimeException error) {
            android.util.Log.w("EditorActivity", "读取菜单预览的方案状态失败", error);
            return null;
        }
    }
    private void buildPalette(Parsed r){
        r.palette=r.model;r.schema=new PaletteProperties(r.model,paletteCatalog());r.groups=new PaletteGroupSnapshot(r.model,r.schema);
        String theme=scopedStyleTheme==null?Config.getTheme():scopedStyleTheme.getName();
        if(palettePresetCache==null||!theme.equals(palettePresetTheme)){
            try{Globals defaults=evaluate(readDefaultTheme());Globals selected=defaults;
                try{selected=evaluateFile(new File(scopedStyleTheme==null?new File(Config.getThemeDir(theme)):scopedStyleTheme,"main.lua"));}catch(Exception ignored){}
                palettePresetCache=PresetKeyConfig.read(selected,defaults);palettePresetTheme=theme;
            }catch(Exception e){r.presetError=e.getMessage();}
        }
        r.presetKeys=palettePresetCache;
    }
    private void install(Parsed r){model=r.model;palette=r.palette;paletteSchema=r.schema;paletteGroups=r.groups;parseFailure=r.failure;activeStyleDir=r.styleDir;themeServices=r.services;presetKeys=r.presetKeys;presetError=r.presetError;paletteNotice=r.paletteNotice;schemeDocument=r.scheme;}
    private LinearLayout appearanceNotice;
    private String paletteNotice;
    private String readAsset(String path) throws IOException {try(InputStream in=getAssets().open(path);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);return new String(out.toByteArray(),StandardCharsets.UTF_8);}}
    private void loadKeyboardPalette(Parsed r,Globals theme){
        String name=Config.getStyle();File dir=new File(Config.getStyleDir(name));
        try{File base=new File(dir,"main.lua");String baseText=read(base),patch=LuaPatchManager.read(base);r.palette=evaluatePalette(baseText,theme);LuaPatchManager.apply(r.palette,r.palette,patch);StyleBase.fillMissing(r.palette,theme);r.styleDir=dir;r.paletteNotice="当前样式："+name+(LuaPatchManager.isBaseUpdated(baseText,patch)&&!LuaPatchNotices.isConfirmed(base,baseText,patch)?"\n"+LuaPatchManager.updateMessage("样式"):"");return;}catch(Exception e){r.paletteNotice="当前样式加载失败，使用内置白昼预览："+e.getMessage();}
        try{Globals fallbackTheme=theme;if(fallbackTheme==null||!fallbackTheme.get("style_base").istable())fallbackTheme=evaluate(readDefaultTheme());r.palette=evaluatePalette(readAsset("themes/default/styles/light/main.lua"),fallbackTheme);r.styleDir=new File(Config.getStyleDir("light"));}catch(Exception e){r.paletteNotice="样式解析失败："+e.getMessage();}
    }
    private Globals evaluatePalette(String input,Globals theme){Globals g=evaluate("");if(theme!=null){org.luaj.LuaTable mt=new org.luaj.LuaTable();mt.set("__index",theme);g.setmetatable(mt);}g.load(input,"palette preview").call();StyleBase.apply(g,theme==null?g:theme);return g;}
    private final Set<String> keyboardKeyStyles=new HashSet<>();
    private PaletteResolver previewResolver(){return new PaletteResolver(palette,mode==2?keyboardKeyStyles:Collections.emptySet());}
    private Exception parseFailure;
    private ThemeServiceConfig[] themeServices;
    private List<PresetKeyConfig> presetKeys;
    private String presetError;
    private String readDefaultTheme() throws IOException {try(InputStream in=getAssets().open("themes/default/main.lua");ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);return new String(out.toByteArray(),StandardCharsets.UTF_8);}}
    private String previewPath="key";
    private final PreviewIcons previewIcons = new PreviewIcons();
    private File activeStyleDir;
    private File previewStyleDir(){return mode==1&&file!=null?file.getParentFile():activeStyleDir;}
    private <T> void resource(Work<T> work,Result<T> result){
        if(destroyed)return;resources.execute(()->{try{T data=work.run();if(data!=null)main.post(()->{if(!destroyed)result.accept(data);});}catch(Exception ignored){}});
    }
    private void iconLabel(TextView target,String label,String style,float fallback){
        setIcon(target,label,tint(style,"text_color",Color.BLACK),Math.max(1,dp(Math.max(1,Math.min(80,metric(style,"text_size",fallback))))));
    }
    private void setIcon(TextView target,String label,int color,int pixels){
        target.setText(label);if(label==null||label.isEmpty())return;File dir=previewStyleDir();android.content.res.Resources res=getResources();
        resource(()->previewIcons.span(res,dir,label,color,pixels),span->{if(span instanceof android.text.Spanned)target.setText(span);});
    }
    private void loadFont(TextView target,String name){File dir=previewStyleDir();resource(()->{File f=PreviewIcons.find(dir,name,"fonts");if(f==null)return null;String key=f.getAbsolutePath()+":"+f.lastModified();android.graphics.Typeface font=fonts.get(key);if(font==null){font=android.graphics.Typeface.createFromFile(f);fonts.put(key,font);}return font;},target::setTypeface);}
    private void loadBackground(View target,String name){
        File dir=previewStyleDir();
        android.content.res.Resources res=getResources();
        resource(()->previewIcons.background(res,dir,name),drawable->{
            int l=target.getPaddingLeft(),t=target.getPaddingTop(),r=target.getPaddingRight(),b=target.getPaddingBottom();
            target.setBackground(drawable);target.setPadding(l,t,r,b);
            LiquidGlassFrameLayout.invalidateGlassTree(target);
        });
    }
    private boolean sharedPreviewEnabled() { return value(palette,"shared_background").optboolean(false); }
    private void sharedPreviewBackground(View target) {
        LuaValue image=value(palette,"shared_background_image");
        if(image.type()==LuaValue.TSTRING&&!image.tojstring().isEmpty()){
            target.setBackground(ui.shape(color("background",Color.LTGRAY),14,0));
            loadBackground(target,image.tojstring());
        }else rootPreviewBackground(target);
        sharedPreviewRoots.put(target,true);
        LiquidGlassFrameLayout.configureSharedBackdrop(target,GlassFields.style(previewResolver(),"keyboard"));
    }
    private void rootPreviewBackground(View target) {
        android.graphics.drawable.GradientDrawable surface=new android.graphics.drawable.GradientDrawable();
        surface.setColor(color("background",Color.LTGRAY));surface.setCornerRadii(new Style(palette).getCornerRadii(0));
        target.setBackground(surface);
        LuaValue background=value(palette,"background");
        if(background.type()==LuaValue.TSTRING)loadBackground(target,background.tojstring());
    }
    private String eventLabel(LuaValue event){return eventLabel(event,0);}
    private String eventLabel(LuaValue event,int depth){
        if(depth>8||event.isnil())return "";
        if(event.istable()){
            LuaValue states=event.get("states");
            if(event.get("options").istable()&&states.istable()&&states.length()>0){int index=Math.max(1,Math.min(states.length(),event.get("reset").optint(0)+1));return states.get(index).optjstring("");}
            if(!event.get("toggle").optjstring("").isEmpty()&&states.istable()&&!states.get(1).isnil())return states.get(1).tojstring();
            LuaValue label=event.get("label");if(!label.isnil()&&!label.tojstring().isEmpty())return label.tojstring();
            if(states.istable()&&!states.get(1).isnil())return states.get(1).tojstring();
            for(String field:new String[]{"click","text","send","commit"})if(!event.get(field).isnil())return eventLabel(event.get(field),depth+1);
            return "";
        }
        String name=event.tojstring();
        if((mode==1||mode==2)&&presetKeys!=null){for(PresetKeyConfig preset:presetKeys){if(!preset.name.equals(name))continue;if(preset.values[8]!=null&&!preset.values[8].isEmpty()&&preset.states!=null&&preset.states.length>0&&preset.states[0]!=null)return preset.states[0];String label=preset.values[0];if(label!=null&&!label.isEmpty())return label;if(preset.states!=null&&preset.states.length>0&&preset.states[0]!=null)return preset.states[0];break;}return name;}
        if(mode==1)return name;
        try{LuaValue preset=com.osfans.trime.Key.presetKeys.get(name);if(preset.istable()){
            LuaValue label=preset.get("label");if(!label.isnil()&&!label.tojstring().isEmpty())return label.tojstring();
            LuaValue states=preset.get("states");if(states.istable()&&!states.get(1).isnil())return states.get(1).tojstring();
        }}catch(Exception ignored){}
        return name;
    }
    private final String[] titles = {"主题编辑器", "样式编辑器", "键盘编辑器", "方案编辑器"};
    @Override public void onCreate(Bundle state) {
        setTheme(Build.VERSION.SDK_INT >= 29 ? android.R.style.Theme_DeviceDefault_DayNight : android.R.style.Theme_DeviceDefault);
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        mode = Math.max(0, Math.min(3, getIntent().getIntExtra(MODE, 0)));
        if(mode==0){String sharedList=getIntent().getStringExtra(EXTRA_SHARED_LIST);
            if(StyleButtonLists.MENU.equals(sharedList)){styleBaseGroup="menu";menuButtonsScreen=true;}
            else if(StyleButtonLists.TOOLBAR.equals(sharedList))styleBaseGroup="toolbar";
        }
        if(mode==1){String group=getIntent().getStringExtra(EXTRA_PALETTE_GROUP);if(group!=null&&!group.isEmpty())paletteGroup=group;menuButtonsScreen=menuButtonsStandalone=getIntent().getBooleanExtra(EXTRA_MANAGE_BUTTONS,false);}
        if((mode==0||mode==1)&&state!=null&&state.getBundle("menuManager")!=null){restoredMenuState=state.getBundle("menuManager");menuButtonsScreen=true;menuButtonsStandalone=restoredMenuState.getBoolean("standalone");paletteGroup="menu";}
        setTitle(titles[mode]);
        ui = new EditorAppearance(this);
        root = column(); root.setPadding(0,0,0,0); root.setBackgroundColor(ui.page); setContentView(root);
        toolbar = new Toolbar(this); toolbar.setBackgroundColor(ui.surface); toolbar.setTitleTextColor(ui.ink); toolbar.setSubtitleTextColor(ui.muted);
        toolbar.setMinimumHeight((int)(56 * getResources().getDisplayMetrics().density + 0.5f));
        toolbar.setTitle(titles[mode]);
        toolbar.setNavigationIcon(android.R.drawable.ic_menu_close_clear_cancel);
        if(toolbar.getNavigationIcon()!=null) toolbar.getNavigationIcon().setTint(ui.ink);
        toolbar.setNavigationContentDescription("返回");
        toolbar.setNavigationOnClickListener(v -> onBackPressed());
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
        EdgeToEdge.apply(this, root);
        toolbar.setOnMenuItemClickListener(this::onEditorMenu);
        refreshEditorMenu();
        scroll=new ScrollView(this); scroll.setFillViewport(true); scroll.setClipToPadding(false); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        panel=column(); panel.setPadding(dp(16),dp(12),dp(16),dp(20)); scroll.addView(panel);
        if(Build.VERSION.SDK_INT>=33) unregisterBackCallback=Api33Back.register(this);
        section(panel,"开始编辑","选择配置文件后即可编辑，修改完成后点击保存。");
        String requestedFile = getIntent().getStringExtra(EXTRA_FILE);
        if(restoredMenuState!=null)requestedFile=restoredMenuState.getString("file",requestedFile);
        if (requestedFile == null || requestedFile.isEmpty()) {
            choose();
        } else {
            File selectedFile = new File(requestedFile);
            if (mode == 1) {
                // 配色入口为 themes/<主题>/styles/<配色>/main.lua。
                scopedStyleTheme = selectedFile.getParentFile().getParentFile().getParentFile();
            }
            if (mode == 3) {
                String directory = getIntent().getStringExtra(EXTRA_SCHEMA_DIRECTORY);
                scopedSchemaDirectory = directory == null ? selectedFile.getParentFile() : new File(directory);
            }
            open(selectedFile);
        }
    }
    /** One persistent save action; infrequent actions remain in the overflow. */
    private void refreshEditorMenu(){
        android.view.Menu menu=toolbar.getMenu();menu.clear();
        toolbar.setTitle(menuButtonsScreen?"菜单按钮":mergeDraft==null?titles[mode]:"合并预览");
        android.text.SpannableString saveTitle=new android.text.SpannableString(menuButtonsScreen?"完成":mergeDraft==null?"保存":"确认合并");
        if(file!=null)saveTitle.setSpan(new android.text.style.ForegroundColorSpan(ui.accent),0,saveTitle.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        menu.add(0,MENU_SAVE,0,saveTitle).setEnabled(file!=null&&(mergeDraft==null||mergeDraft.page==0)).setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS);
        if(Build.VERSION.SDK_INT>=23){
            android.graphics.drawable.Drawable overflow=toolbar.getOverflowIcon();
            if(overflow!=null){overflow=overflow.mutate();overflow.setTint(ui.ink);toolbar.setOverflowIcon(overflow);}
        }
        if(menuButtonsScreen)return;
        if(mergeDraft!=null){
            if(mergeDraft.page!=0)menu.add(0,MENU_MERGE_RESULT,1,"返回合并结果");
            if(mergeDraft.page!=1)menu.add(0,MENU_MERGE_ORIGINAL,2,"对照原始源码");
            if(mergeDraft.page!=2)menu.add(0,MENU_MERGE_PATCH,3,"对照当前补丁");
            if(mergeDraft.page==0){menu.add(0,MENU_UNDO,4,"撤销");menu.add(0,MENU_REDO,5,"重做");}
            menu.add(0,MENU_FIND,6,"查找");menu.add(0,MENU_LINE,7,"跳转行");menu.add(0,MENU_MERGE_CANCEL,8,"取消合并");return;
        }
        menu.add(0,MENU_CHOOSE,1,"选择文件");
        if(file==null)return;
        menu.add(0,MENU_INFO,10,"文件信息");
        if(mode==0||mode==1||mode==3)menu.add(0,MENU_MANAGE_RESOURCE,11,"资源管理");
        menu.add(0,MENU_MODE,2,editingBase||!visual?"返回可视化":mode==3?"编辑源码":"编辑补丁源码");
        if(mode!=3&&!editingBase){
            menu.add(0,MENU_BASE,3,"编辑原始源码");
            menu.add(0,MENU_MERGE,9,"合并补丁到源码");
            menu.add(0,MENU_FORMAT_PATCH,12,"整理补丁源码");
            if(visual)menu.add(0,MENU_CLEAR,8,"清除补丁");
        }
        if(editingBase||!visual){
            if(mode==3)menu.add(0,MENU_WHITESPACE,8,"显示空白符号").setCheckable(true).setChecked(yamlWhitespace);
            menu.add(0,MENU_UNDO,4,"撤销");menu.add(0,MENU_REDO,5,"重做");
            menu.add(0,MENU_FIND,6,"查找");menu.add(0,MENU_LINE,7,"跳转行");
        }
    }
    /** 跳转至正在编辑的资源，而非当前输入法的全局配置。退出编辑页避免继续修改已移动的文件。 */
    private void openResourceManagement() {
        if (file == null || mode == 2) return;
        File target = mode == 3 ? file : file.getParentFile();
        int category = mode == 3 ? 2 : 0;
        String styleTheme = mode == 1 ? target.getParentFile().getParentFile().getName() : null;
        if (mode == 3) {
            String name = target.getName();
            if (name.endsWith(".custom.yaml") && !name.equals("default.custom.yaml")) {
                target = new File(target.getParentFile(), name.substring(0, name.length() - ".custom.yaml".length()) + ".schema.yaml");
            } else if (!name.endsWith(".schema.yaml")) {
                target = target.getParentFile();
                category = 3;
            }
        }
        final File selected = target;
        final int selectedCategory = category;
        guard(() -> {
            Intent intent = new Intent(this, ResourceShareActivity.class);
            intent.putExtra(ResourceShareActivity.EXTRA_MODE, ResourceShareActivity.MODE_MANAGE);
            intent.putExtra(ResourceShareActivity.EXTRA_MANAGED_FILE, selected.getAbsolutePath());
            intent.putExtra(ResourceShareActivity.EXTRA_MANAGED_CATEGORY, selectedCategory);
            if (styleTheme != null) intent.putExtra(ResourceShareActivity.EXTRA_MANAGED_STYLE_THEME, styleTheme);
            // 从资源管理进入编辑器时，返回原页面并定位资源，不反复堆叠两个 Activity。
            android.content.ComponentName caller = getCallingActivity();
            if (caller != null && ResourceShareActivity.class.getName().equals(caller.getClassName())) {
                setResult(RESULT_OK, intent);
            } else {
                startActivity(intent);
            }
            finish();
        });
    }

    private ThemeMediaFiles.Scope editingMediaScope() {
        File style = file.getParentFile();
        File theme = style.getParentFile().getParentFile();
        return new ThemeMediaFiles.Scope(theme.getParentFile(), theme.getName(), style.getName());
    }

    private void updateEditorSubtitle(boolean saved){
        if(file==null){toolbar.setSubtitle(null);return;}
        String name=(mode<2?file.getParentFile().getName()+" / ":"")+file.getName();
        if(mode!=3){
            if(editingBase)name+=" · 原始源码";
            else if(!visual)name=(mode<2?file.getParentFile().getName()+" / ":"")+LuaPatchManager.file(file).getName();
        }else if(!visual)name+=" · 源码";
        if (mode == 1 && scopedStyleTheme != null) name = scopedStyleTheme.getName() + " / " + name;
        if (mode == 3 && scopedSchemaDirectory != null) name = scopedSchemaDirectory.getName() + " / " + name;
        toolbar.setSubtitle(name+(saved?" · 已保存":""));
    }
    private boolean onEditorMenu(android.view.MenuItem item){
        if(busy||destroyed)return true;
        switch(item.getItemId()){
            case MENU_CHOOSE:choose();return true;
            case MENU_MANAGE_RESOURCE:openResourceManagement();return true;
            case MENU_SAVE:if(mergeDraft!=null)confirmMerge();else if(menuButtonsScreen)finishMenuButtons();else save();return true;
            case MENU_MERGE:startMerge();return true;
            case MENU_FORMAT_PATCH:formatPatch();return true;
            case MENU_MERGE_RESULT:switchMergePage(0);return true;
            case MENU_MERGE_ORIGINAL:switchMergePage(1);return true;
            case MENU_MERGE_PATCH:switchMergePage(2);return true;
            case MENU_MERGE_CANCEL:cancelMerge();return true;
            case MENU_MODE:toggleEditorMode();return true;
            case MENU_BASE:if(file!=null&&mode!=3)guard(()->{source=original;editingBase=true;render();});return true;
            case MENU_CLEAR:if(file!=null&&mode<2&&visual&&!editingBase)clearAppearancePatch();else if(file!=null&&mode==2&&visual&&!editingBase)new AlertDialog.Builder(this).setMessage("恢复原始配置？保存后生效。").setNegativeButton("取消",null).setPositiveButton("清除",(d,w)->background("正在恢复…",()->parse("",true),r->{source="";install(r);render();})).show();return true;
            case MENU_WHITESPACE:yamlWhitespace=!yamlWhitespace;if(codeEditor!=null&&mode==3)codeEditor.setNonPrintingCharVisibility(yamlWhitespace);item.setChecked(yamlWhitespace);return true;
            case MENU_UNDO:if(codeEditor!=null)codeEditor.undo();return true;
            case MENU_REDO:if(codeEditor!=null)codeEditor.redo();return true;
            case MENU_FIND:if(codeEditor!=null)codeEditor.search();return true;
            case MENU_LINE:if(codeEditor!=null)codeEditor.gotoLine();return true;
            case MENU_INFO:if(file!=null)new AlertDialog.Builder(this).setTitle("文件信息").setMessage(file.getAbsolutePath()+(mode==3?"":"\n\n补丁："+LuaPatchManager.file(file).getAbsolutePath())).setPositiveButton("关闭",null).show();return true;
            default:return false;
        }
    }
    private void toggleEditorMode(){
        if(file==null||busy)return;
        if(editingBase){guard(this::leaveBaseEditor);return;}
        syncRaw();final boolean next=!visual;final String input=source;
        background("正在解析…",()->parse(input,next),r->{visual=next;install(r);render();});
    }
    private LinearLayout column(){LinearLayout l=new LinearLayout(this); l.setOrientation(1); l.setPadding(dp(12),dp(8),dp(12),dp(8)); return l;}
    private int dp(float n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private Button button(LinearLayout l,String name,View.OnClickListener action){
        Button b=new Button(this); b.setAllCaps(false); b.setText(name); b.setTextSize(14); b.setMinHeight(dp(48)); b.setMinimumHeight(dp(48)); b.setMinWidth(0); b.setMinimumWidth(0); b.setPadding(dp(8),dp(6),dp(8),dp(6));
        boolean primary="保存".equals(name); b.setTextColor(primary?ui.onAccent:ui.accent); ui.clickable(b,primary?ui.accent:ui.soft,14,0); if(Build.VERSION.SDK_INT>=21)b.setStateListAnimator(null); b.setOnClickListener(action);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(l.getOrientation()==0?0:-1,-2,l.getOrientation()==0?1:0); lp.setMargins(dp(3),dp(4),dp(3),dp(4)); l.addView(b,lp); return b;
    }
    private void text(LinearLayout l,String s){TextView t=ui.label(s,13,ui.muted,false);t.setPadding(0,dp(6),0,dp(6));l.addView(t);}
    private void section(LinearLayout l,String title,String detail){TextView t=ui.label(title,18,ui.ink,true);t.setPadding(0,dp(14),0,dp(4));l.addView(t);if(detail!=null)text(l,detail);}
    private LinearLayout card(LinearLayout parent){LinearLayout c=column(); c.setBackground(ui.shape(ui.surface,18,ui.outline)); LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(6),0,dp(8));parent.addView(c,lp);return c;}
    private void styleInput(EditText e){e.setTextColor(ui.ink);e.setHintTextColor(ui.muted);e.setTextSize(15);e.setPadding(dp(12),dp(12),dp(12),dp(12));e.setBackground(ui.shape(ui.surface,12,ui.outline));e.setMinHeight(dp(48));}
    private void error(Exception e){new AlertDialog.Builder(this).setTitle("编辑器").setMessage(e.toString()).setPositiveButton("确定",null).show();}
    private ScrollView wrap(View v){ScrollView scroll=new ScrollView(this);scroll.addView(v);return scroll;}
    private void syncRaw(){if(editingBase||mergeDraft!=null)return;if(codeEditor!=null)source=codeEditor.getText().toString();}
    private boolean dirty(){if(editingBase)return codeEditor!=null&&!Objects.equals(baseSource,codeEditor.getText().toString());syncRaw();if(file==null)return false;if(mode==3)return !Objects.equals(original,source);try{return !LuaPatchManager.sameContent(original,source);}catch(IllegalArgumentException invalid){return !Objects.equals(original,source);}}
    private void guard(Runnable action){if(busy)return;if(!dirty()){action.run();return;}new AlertDialog.Builder(this).setMessage("有未保存的修改，放弃修改？").setPositiveButton("放弃",(d,w)->action.run()).setNegativeButton("取消",null).show();}
    private Runnable unregisterBackCallback;
    // Android 13+ dispatches Back through OnBackInvokedDispatcher when the
    // application enables predictive back. Keep the existing navigation logic.
    // Isolate API 33 types from the Activity on older Android versions.
    private static final class Api33Back {
        static Runnable register(EditorActivity activity) {
            android.window.OnBackInvokedDispatcher dispatcher = activity.getOnBackInvokedDispatcher();
            android.window.OnBackInvokedCallback callback = activity::onBackPressed;
            dispatcher.registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            return () -> dispatcher.unregisterOnBackInvokedCallback(callback);
        }
    }
    @Override public void onBackPressed(){
        if(busy||destroyed)return;
        if(menuButtonsScreen){
            if(menuButtonsView!=null&&menuButtonsView.isFormOpen()){
                if(menuButtonsView.hasDraft())new AlertDialog.Builder(this).setMessage("放弃正在编辑的按钮？")
                    .setNegativeButton("继续编辑",null).setPositiveButton("放弃",(d,w)->menuButtonsView.collapse()).show();
                else menuButtonsView.collapse();
                return;
            }
            if(!menuButtonsStandalone){menuButtonsScreen=false;render();return;}
        }
        if(mergeDraft!=null){
            if(mergeDraft.page!=0)switchMergePage(0);else cancelMerge();
            return;
        }
        if(editingBase){guard(this::leaveBaseEditor);return;}
        // Returning within the editor keeps the unsaved patch/YAML draft in memory.
        // The discard confirmation belongs to leaving the resource, not changing its view.
        if(!visual){toggleEditorMode();return;}
        if(mode==3&&schemeDocument!=null&&schemeCurrent().parent!=null){
            schemeNavigate(schemeCurrent().parent);return;
        }
        guard(this::finish);
    }
    private void choose(){guard(()->background("正在查找文件…",()->{
        List<File> files=new ArrayList<>();
        if(mode==0){for(File d:list(new File(Config.getThemeDir())))add(files,new File(d,"main.lua"));}
        if(mode==1){for(File d:list(styleSelectionDirectory()))add(files,new File(d,"main.lua"));}
        if(mode==2){for(File f:list(new File(Config.getKeyboardDir())))if(f.getName().endsWith(".lua")&&!LuaPatchManager.isPatch(f.getName()))add(files,f);}
        if(mode==3){Map<String,File> map=new TreeMap<>();for(File d:new File[]{DataManager.getSharedDataDir(),schemaSelectionDirectory()})for(File f:list(d))if(f.isFile()&&(f.getName().endsWith(".schema.yaml")||f.getName().endsWith(".custom.yaml")||f.getName().equals("default.yaml")))map.put(f.getName(),f);files.addAll(map.values());}
        return files;
    },files->{
        String[] names=new String[files.size()];for(int i=0;i<names.length;i++)names[i]=mode<2?files.get(i).getParentFile().getName():files.get(i).getName();
        new AlertDialog.Builder(this).setTitle(titles[mode]+" · 选择文件").setItems(names,(d,i)->open(files.get(i))).setNegativeButton("取消",null).show();
    }));}
    private File[] list(File dir){File[] a=dir.listFiles();if(a==null)return new File[0];Arrays.sort(a);return a;}
    private void add(List<File> a,File f){if(f.isFile())a.add(f);}
    private static String read(File f)throws IOException{try(InputStream in=new FileInputStream(f);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);return new String(out.toByteArray(),StandardCharsets.UTF_8);}}
    private File styleSelectionDirectory() {
        return scopedStyleTheme == null ? new File(Config.getStyleDir()) : new File(scopedStyleTheme, "styles");
    }

    private File schemaSelectionDirectory() {
        return scopedSchemaDirectory == null ? DataManager.getUserDataDir() : scopedSchemaDirectory;
    }

    private void checkScopedSchemaTarget(File target) throws IOException {
        if (scopedSchemaDirectory == null) return;
        File groupsRoot = new File(Config.getDataDir(), "schemas").getCanonicalFile();
        File group = scopedSchemaDirectory.getCanonicalFile();
        // 本地副本必须位于用户方案组内，不能通过链接写入共享目录。
        if (!group.isDirectory() || !groupsRoot.equals(group.getParentFile())
                || !group.getName().equals(scopedSchemaDirectory.getName())
                || !new File(group, target.getName()).equals(target.getCanonicalFile())) {
            throw new IOException("方案组或配置文件路径已变化，请重新打开后编辑");
        }
    }

    private static final class Opened {
        String base, input;
        String disk;
        boolean restoredMenu;
        Parsed parsed;
        File target;
        boolean targetExisted;
    }

    private void open(File selectedFile) {
        // 保存目标在读取开始时确定。共享方案只能在指定用户方案组创建副本。
        final File target = mode == 3
                ? new File(schemaSelectionDirectory(), selectedFile.getName()) : selectedFile;
        background("正在读取配置…", () -> {
            if (mode == 3) checkScopedSchemaTarget(target);
            Opened result = new Opened();
            result.target = target;
            result.targetExisted = target.exists();
            File sourceFile = mode == 3 && result.targetExisted ? target : selectedFile;
            result.base = read(sourceFile);
            result.input = mode == 3 ? result.base : LuaPatchManager.read(sourceFile);
            result.disk=result.input;
            result.restoredMenu=restoredMenuState!=null&&result.base.equals(restoredMenuState.getString("base"))&&(mode==3?result.input.equals(restoredMenuState.getString("disk","")):LuaPatchManager.sameContent(result.input,restoredMenuState.getString("disk","")));
            if(result.restoredMenu)result.input=restoredMenuState.getString("patch",result.input);
            result.parsed = parse(result.input, true, result.base);
            return result;
        }, result -> {
            baseSource = result.base;
            source=result.input;original=result.disk;
            if(!result.restoredMenu)restoredMenuState=null;
            file = result.target;
            schemaTargetExisted = result.targetExisted;
            editingBase = false;
            visual = true;
            schemeLocation.clear();
            install(result.parsed);
            render();
        });
    }
    private void applyEditorPatch(Globals g,String base,String patch){if(mode<2)LuaPatchManager.apply(g,g,patch);else LuaPatchManager.applyChecked(g,g,base,patch);}
    private Globals evaluatePatched(String base,String patch){Globals g=evaluate(base);applyEditorPatch(g,base,patch);return g;}
    private Globals evaluateFile(File f)throws IOException{Globals g=evaluate(read(f));LuaPatchManager.applyFile(g,g,f);return g;}
    private String compact(String previous,String code){Globals g=evaluate(baseSource);LuaPatchManager.Snapshot before=new LuaPatchManager.Snapshot(g);applyEditorPatch(g,baseSource,previous);g.load(code,"editor change").call();return LuaPatchManager.bindToBase(baseSource,before.delta());}
    private void formatPatch(){
        if(file==null||mode==3||editingBase||mergeDraft!=null||busy)return;syncRaw();
        if(source.trim().isEmpty()){Toast.makeText(this,"没有可整理的补丁",Toast.LENGTH_SHORT).show();return;}
        if(!LuaPatchManager.isManaged(source)){Toast.makeText(this,"手写补丁保留原样，请在补丁源码模式中排版。",Toast.LENGTH_LONG).show();return;}
        new AlertDialog.Builder(this).setTitle("整理补丁源码")
            .setMessage("按配置节点分组，使用属性路径和十六进制颜色显示修改。保留当前配置效果；原有补丁注释会被替换。\n\n整理后可从「编辑补丁源码」查看，点击保存后才写入文件。")
            .setNegativeButton("取消",null).setPositiveButton("整理",(d,w)->change("")).show();
    }
    private Globals newEditorGlobals(){
        Globals g=JsePlatform.standardGlobals();
        for(String k:new String[]{"io","os","luajava","debug","package","require","dofile","loadfile","load","loadstring","module"})g.set(k,LuaValue.NIL);
        try{
            Globals theme=JsePlatform.standardGlobals();File themeFile=new File(scopedStyleTheme==null?new File(Config.getThemeDir(Config.getTheme())):scopedStyleTheme,"main.lua");
            String themeSource=themeFile.isFile()?read(themeFile):readDefaultTheme();
            theme.load(themeSource,"theme editor").call();
            if(themeFile.isFile())try{LuaPatchManager.applyFile(theme,theme,themeFile);}catch(Exception badPatch){theme=JsePlatform.standardGlobals();theme.load(themeSource,"theme editor").call();}
            org.luaj.LuaTable meta=new org.luaj.LuaTable();meta.set("__index",theme);g.setmetatable(meta);
        }catch(Exception ignored){}
        return g;
    }
    private Globals evaluate(String s){Globals g=newEditorGlobals();g.load(s,"editor").call();return g;}
    private void render(){cancelPaletteOverview();cancelPaletteList();paletteOverview=null;paletteDetail=null;paletteList=null;paletteButtonLists=null;paletteButtonGroup=null;paletteDetailGroup=null;if(codePane!=null){if(codeEditor!=null)codeEditor.cancelSpanning();root.removeView(codePane);codePane=null;codeEditor=null;}scroll.setVisibility(View.VISIBLE);panel.removeAllViews();refreshEditorMenu();if(file==null)return;if(mergeDraft!=null){renderMergePreview();return;}if(editingBase||!visual){renderLuaSource();return;}updateEditorSubtitle(false);
        renderAppearanceUpdateNotice();
        if(menuButtonsScreen&&parseFailure==null){renderMenuButtons();return;}
        try{if(parseFailure!=null)throw parseFailure;if(mode==0){section(panel,"主题属性","编辑主题基本信息及默认资源。");for(String k:new String[]{"name","author","version","description","style"})field(panel,k,k,false);renderStyleBase();renderSchemaKeyboards();if(themeServices!=null)for(ThemeServiceConfig service:themeServices)renderThemeService(service);renderPresetKeys();}
        if(mode==1){renderPalette();}
        if(mode==2)renderKeyboardEditor();
        if(mode==3)renderScheme();
        }catch(Exception e){text(panel,"无法生成预览："+e.getMessage()+"。可切换源码编辑。");}}
    private String styleBaseGroup="key";
    private void renderStyleBase(){
        if(model==null||!model.get("style_base").istable())return;
        section(panel,"公共样式","修改后会作用于声明 style_inherit = true 的全部配色；颜色和图片仍由各配色独立控制。");
        List<String> paths=StyleBase.paths(model.get("style_base"));
        if(!paths.contains("common.font"))paths.add("common.font");
        for(String owner:new String[]{"candidate","candidate.expanded"})for(String field:new String[]{"sound_enabled","sound_effect","vibration_enabled","vibration_effect.1.1","vibration_effect.2.1"}){
            String path=owner+"."+field;if(!paths.contains(path))paths.add(path);
        }
        for(String path:new ArrayList<>(paths))if(path.endsWith(".corner_radius")){
            String advanced=path.substring(0,path.length()-"corner_radius".length())+"corner_radii";
            if(!paths.contains(advanced))paths.add(advanced);
        }
        SortedSet<String> groups=new TreeSet<>(PaletteOrder::groups);
        for(String path:paths){int dot=path.indexOf('.');groups.add(dot<0?"基本信息":path.substring(0,dot));}
        if(groups.isEmpty()){text(panel,"公共样式为空，可在主题源码中添加组件属性。");return;}
        if(!groups.contains(styleBaseGroup))styleBaseGroup=groups.first();
        ArrayList<String> names=new ArrayList<>(groups);String[] labels=new String[names.size()];
        for(int i=0;i<labels.length;i++)labels[i]=names.get(i).equals("common")?"通用":propertyName(names.get(i));
        button(panel,"选择组件："+(styleBaseGroup.equals("common")?"通用":propertyName(styleBaseGroup)),v->new AlertDialog.Builder(this).setTitle("公共样式组件")
            .setSingleChoiceItems(labels,names.indexOf(styleBaseGroup),(d,index)->{styleBaseGroup=names.get(index);d.dismiss();render();}).setNegativeButton("取消",null).show());
        if(styleBaseGroup.equals("menu"))button(panel,"管理共享菜单项目",v->manageStyleButtons(StyleButtonLists.MENU));
        if(styleBaseGroup.equals("toolbar"))button(panel,"管理共享工具栏项目",v->manageStyleButtons(StyleButtonLists.TOOLBAR));
        for(String path:PaletteOrder.sortedFields(paths))if((path.indexOf('.')<0?"基本信息":path.substring(0,path.indexOf('.'))).equals(styleBaseGroup))
            field(panel,"style_base."+path,"style_base."+path,false);
    }
    private void renderAppearanceUpdateNotice(){
        appearanceNotice=null;
        if(!needsAppearanceNotice())return;
        LinearLayout notice=card(panel);notice.setPadding(dp(14),dp(8),dp(14),dp(10));
        appearanceNotice=notice;
        text(notice,(mode==0?"主题":"样式")+"源文件已更新，这不一定表示补丁不兼容。请检查当前效果。"
                +(parseFailure==null?"显示正常可保留补丁并关闭本次提醒；异常时可备份并清除补丁。":"当前补丁无法生成预览，可备份并清除后恢复原始配置。"));
        Button keep=button(notice,"保留补丁，关闭提醒",v->confirmAppearanceUpdate());
        keep.setEnabled(parseFailure==null);
        button(notice,"备份并清除补丁",v->clearAppearancePatch());
    }
    private boolean needsAppearanceNotice(){
        try{return file!=null&&mode<2&&LuaPatchManager.isBaseUpdated(baseSource,original)
                &&!LuaPatchNotices.isConfirmed(file,baseSource,original);
        }catch(IllegalArgumentException invalid){return false;}
    }
    private void removeResolvedAppearanceNotice(){
        if(appearanceNotice!=null&&!needsAppearanceNotice()){
            panel.removeView(appearanceNotice);appearanceNotice=null;
        }
    }
    private void confirmAppearanceUpdate(){
        if(file==null||mode>=2||busy||parseFailure!=null)return;
        final File target=file;final String base=baseSource,diskPatch=original;
        background("正在确认补丁…",180,()->{
            if(!read(target).equals(base)||!LuaPatchManager.sameContent(LuaPatchManager.read(target),diskPatch))
                throw new IOException("源码或补丁已变化，请重新打开后确认");
            // A valid draft cannot certify a different, broken patch still on disk.
            if(mode==1)paletteEdits.evaluate(base,diskPatch);else evaluatePatched(base,diskPatch);
            LuaPatchNotices.confirm(target,base,diskPatch);
            return true;
        },confirmed->{removeResolvedAppearanceNotice();Toast.makeText(this,"已保留补丁，本次更新不再提醒",Toast.LENGTH_SHORT).show();});
    }
    private void clearAppearancePatch(){
        if(file==null||mode>=2||busy)return;
        final File target=file;final String base=baseSource,diskPatch=original;
        boolean unsaved=dirty();
        new AlertDialog.Builder(this).setTitle("备份并清除补丁")
            .setMessage("将备份当前补丁并恢复原始配置，确认后立即保存生效，无需再次点击保存。备份保存在同一目录的 .editor.bak 文件中。"
                    +(unsaved?"\n\n当前未保存的修改也会被放弃。":""))
            .setNegativeButton("取消",null).setPositiveButton("备份并清除",(d,w)->background("正在备份并恢复…",()->{
                Parsed parsed=parse("",true,base);if(parsed.failure!=null)throw parsed.failure;
                LuaPatchManager.backupAndClear(target,base,diskPatch);
                return parsed;
            },parsed->{source=original="";install(parsed);render();updateEditorSubtitle(true);
                Toast.makeText(this,"补丁已备份并清除。"+refreshSavedLua(target),Toast.LENGTH_LONG).show();})).show();
    }
    private void renderSchemaKeyboards(){
        section(panel,"方案默认键盘","主题 keyboards 表定义方案默认键盘；用户修改与其他主题属性一起保存到 main.custom.lua。");
        button(panel,"编辑方案默认键盘",v->{
            if(busy)return;
            new SchemaKeyboardDialog(this,file.getParentFile(),Config.getKeyboardState(),baseSource,source,patch->{
                background("正在更新主题草稿…",180,()->parse(patch,true),parsed->{source=patch;install(parsed);render();});
            }).show();
        });
    }
    // Scheme editor uses the same background queue as the other editors. UI reads immutable parsed nodes.
    private SchemaDocument schemeDocument;
    private final ArrayList<String> schemeLocation=new ArrayList<>();
    private SchemaDocument.Node schemeCurrent(){SchemaDocument.Node n=schemeDocument.root;for(String k:schemeLocation){SchemaDocument.Node next=n.child(k);if(next==null||(next.kind!=SchemaDocument.Kind.MAP&&next.kind!=SchemaDocument.Kind.LIST))break;n=next;}return n;}
    private void schemeNavigate(SchemaDocument.Node n){schemeLocation.clear();for(SchemaDocument.Node x=n;x.parent!=null;x=x.parent)schemeLocation.add(0,x.key);render();scroll.scrollTo(0,0);}
    private String schemeName(SchemaDocument.Node n){SchemaProperties.Field f=SchemaProperties.get(schemeDocument,n.path());return f!=null?f.name:n.key;}
    private String schemeSummary(SchemaDocument.Node n){if(n.kind==SchemaDocument.Kind.MAP||n.kind==SchemaDocument.Kind.LIST){String count=(n.kind==SchemaDocument.Kind.MAP?"映射 · ":"列表 · ")+n.children.size()+" 项";if(n.kind==SchemaDocument.Kind.MAP&&n.parent!=null&&n.parent.kind==SchemaDocument.Kind.LIST){for(String k:new String[]{"name","schema","accept"}){SchemaDocument.Node item=n.child(k);if(item!=null&&item.scalar())return item.value+" · "+count;}SchemaDocument.Node options=n.child("options");if(options!=null&&!options.children.isEmpty())return options.children.get(0).value+" 等 · "+count;}return count;}if(n.kind==SchemaDocument.Kind.OPAQUE)return "复杂 YAML · 源码编辑";return n.kind==SchemaDocument.Kind.EMPTY||n.kind==SchemaDocument.Kind.NULL?"空值 (null)":n.value;}
    private void renderScheme(){
        if(schemeDocument==null){text(panel,"未能解析当前方案，请切换源码编辑。");return;}
        section(panel,"方案属性","显示 YAML 源文件的实际定义；未展开引用或部署后的生效值。修改后请保存并部署。");
        SchemaDocument.Node current=schemeCurrent();
        LinearLayout nav=new LinearLayout(this);panel.addView(nav);button(nav,"全部分组",v->schemeNavigate(schemeDocument.root));if(current.parent!=null)button(nav,"返回上一级",v->schemeNavigate(current.parent));button(nav,"添加",v->schemeAdd(current));
        LinearLayout loc=card(panel);text(loc,current.parent==null?"根配置":current.path());
        SchemaProperties.Field group=SchemaProperties.get(schemeDocument,current.path());if(group!=null)text(loc,group.desc);
        EditText filter=new EditText(this);filter.setSingleLine(true);filter.setHint("搜索当前分组的属性、值或说明");styleInput(filter);panel.addView(filter);
        LinearLayout entries=column();entries.setPadding(0,0,0,0);panel.addView(entries);schemeRows(entries,current,"");
        filter.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){schemeRows(entries,current,s.toString());}public void afterTextChanged(Editable e){}});
        button(panel,"Rime 官方文档与源码",v->new AlertDialog.Builder(this).setTitle("属性说明来源").setItems(new String[]{"Rime 输入方案设计书","Rime 定制指南","朙月拼音官方方案","Rime 默认配置","librime 源码","八股文语言模型源码"},(d,i)->schemeLink(new String[]{SchemaProperties.WIKI,SchemaProperties.CUSTOM,SchemaProperties.EXAMPLE,SchemaProperties.DEFAULT,SchemaProperties.CORE,SchemaProperties.OCTAGRAM}[i])).setNegativeButton("关闭",null).show());
    }
    private void schemeRows(LinearLayout list,SchemaDocument.Node parent,String query){
        list.removeAllViews();String q=query.toLowerCase(Locale.ROOT).trim();int count=0;for(SchemaDocument.Node n:parent.children){SchemaProperties.Field f=SchemaProperties.get(schemeDocument,n.path());String summary=schemeSummary(n);String choiceDesc=SchemaProperties.nodeChoiceDescription(n);if(!q.isEmpty()&&!(n.key+" "+summary+" "+choiceDesc+" "+(f==null?"":f.name+" "+f.desc)).toLowerCase(Locale.ROOT).contains(q))continue;
            if(count++>=150){text(list,"仅显示前 150 项，请缩小搜索范围。");break;}
            LinearLayout item=card(list);ui.clickable(item,ui.surface,16,ui.outline);item.setFocusable(true);
            LinearLayout heading=new LinearLayout(this);heading.setGravity(android.view.Gravity.CENTER_VERTICAL);item.addView(heading);
            TextView title=ui.label(schemeName(n),16,ui.ink,true);heading.addView(title,new LinearLayout.LayoutParams(0,-2,1));heading.addView(ui.label("›",22,ui.accent,true));
            if(f!=null&&!f.name.equals(n.key))text(item,n.key);TextView value=ui.label(summary,14,ui.ink,false);value.setMaxLines(3);value.setEllipsize(android.text.TextUtils.TruncateAt.END);item.addView(value);if(f!=null)text(item,f.desc);if(!choiceDesc.isEmpty())text(item,choiceDesc);else if(f==null&&n.scalar())text(item,"自定义字段 · 按现有类型编辑");
            item.setOnClickListener(v->{if(n.kind==SchemaDocument.Kind.MAP||n.kind==SchemaDocument.Kind.LIST)schemeNavigate(n);else if(n.scalar())schemeEditScalar(n);else new AlertDialog.Builder(this).setTitle(n.key).setMessage("此结构需要源码模式编辑，原始内容不会被覆盖。").setPositiveButton("切换源码",(d,w)->{visual=false;render();}).setNegativeButton("取消",null).show();});
            item.setOnLongClickListener(v->{schemeActions(n);return true;});
        }if(count==0)text(list,"没有匹配的属性。可通过添加创建配置。");
    }
    private void schemeLink(String url){try{startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(url)));}catch(Exception e){new AlertDialog.Builder(this).setMessage(url).setPositiveButton("关闭",null).show();}}
    private void schemeActions(SchemaDocument.Node n){ArrayList<String> labels=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();SchemaProperties.Field f=SchemaProperties.get(schemeDocument,n.path());if(f!=null){labels.add("查看官方来源");actions.add(()->schemeLink(f.url));}if(n.parent.kind==SchemaDocument.Kind.LIST){int i=n.parent.children.indexOf(n);if(i>0){labels.add("向上移动");actions.add(()->schemeChange(doc->doc.move(n,-1)));}if(i<n.parent.children.size()-1){labels.add("向下移动");actions.add(()->schemeChange(doc->doc.move(n,1)));}}if(n.kind!=SchemaDocument.Kind.OPAQUE){labels.add("删除本项定义");actions.add(()->new AlertDialog.Builder(this).setTitle("删除属性？").setMessage(n.path()+"\n删除后可能恢复部署时的默认值或引用值。").setPositiveButton("删除",(d,w)->schemeChange(doc->doc.remove(n))).setNegativeButton("取消",null).show());}if(labels.isEmpty())return;new AlertDialog.Builder(this).setTitle(n.key).setItems(labels.toArray(new String[0]),(d,i)->actions.get(i).run()).setNegativeButton("取消",null).show();}
    private interface SchemeMutation {String run(SchemaDocument doc);}
    private void schemeChange(SchemeMutation mutation){final SchemaDocument doc=schemeDocument;if(doc==null||busy)return;background("正在更新 YAML…",()->{String changed=mutation.run(doc);return new SchemaDocument(changed);},next->{schemeDocument=next;source=next.source;render();});}
    private String[] schemeTypes={"字符串","布尔值","整数","小数","映射（Map）","列表（List）","空值（null）"};
    private SchemaDocument.Kind[] schemeKinds={SchemaDocument.Kind.STRING,SchemaDocument.Kind.BOOL,SchemaDocument.Kind.INT,SchemaDocument.Kind.NUMBER,SchemaDocument.Kind.MAP,SchemaDocument.Kind.LIST,SchemaDocument.Kind.NULL};
    private void schemeEditScalar(SchemaDocument.Node n){SchemaProperties.Field f=SchemaProperties.get(schemeDocument,n.path());SchemaDocument.Kind type=(n.kind==SchemaDocument.Kind.EMPTY||n.kind==SchemaDocument.Kind.NULL)?SchemaDocument.Kind.STRING:n.kind;if(f!=null&&(f.kind==SchemaDocument.Kind.STRING||f.kind==SchemaDocument.Kind.BOOL||f.kind==SchemaDocument.Kind.INT||f.kind==SchemaDocument.Kind.NUMBER))type=f.kind;final SchemaDocument.Kind target=type;final String initial=n.kind==SchemaDocument.Kind.NULL?"":n.value;
        if(type==SchemaDocument.Kind.BOOL){final String[] options={"开启（true）","关闭（false）"};final int[] selected={"true".equalsIgnoreCase(initial)?0:"false".equalsIgnoreCase(initial)?1:-1};new AlertDialog.Builder(this).setTitle(schemeName(n)+(f==null?"":"\n"+f.desc)).setSingleChoiceItems(options,selected[0],(d,i)->selected[0]=i).setPositiveButton("应用",(d,w)->{if(selected[0]>=0){String chosen=selected[0]==0?"true":"false";if(!chosen.equalsIgnoreCase(initial))schemeChange(doc->doc.replace(n,chosen,target));}}).setNegativeButton("取消",null).show();return;}
        LinearLayout form=column();text(form,n.path());if(f!=null){text(form,f.desc);button(form,"官方来源",v->schemeLink(f.url));}EditText value=new EditText(this);styleInput(value);value.setText(initial);if(type==SchemaDocument.Kind.INT||type==SchemaDocument.Kind.NUMBER)value.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED|(type==SchemaDocument.Kind.NUMBER?android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL:0));else{value.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);value.setMinLines(2);}form.addView(value);String[] choices=SchemaProperties.choices(n);if(choices.length>0)button(form,SchemaProperties.switchValuePath(n.path())?"选择预置开关":"选择内置值",v->new AlertDialog.Builder(this).setItems(SchemaProperties.choiceLabels(choices),(d,i)->value.setText(choices[i])).show());
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(schemeName(n)).setView(wrap(form)).setPositiveButton("应用",null).setNegativeButton("取消",null).create();dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String s=value.getText().toString();try{SchemaDocument.encode(s,target);}catch(Exception e){value.setError(e.getMessage());return;}dialog.dismiss();if(!s.equals(initial))schemeChange(doc->doc.replace(n,s,target));}));dialog.show();
    }
    private void schemeAdd(SchemaDocument.Node parent){
        if(parent.kind==SchemaDocument.Kind.LIST){schemeAddForm(parent,"",null);return;}
        Map<String,SchemaProperties.Field> suggestions=parent.path().equals("patch")?SchemaProperties.patchSuggestions(schemeDocument,parent):SchemaProperties.suggestions(schemeDocument,parent);if(parent==schemeDocument.root&&file.getName().endsWith(".custom.yaml"))suggestions.keySet().retainAll(Arrays.asList("patch","__include","__patch"));
        ArrayList<String> names=new ArrayList<>(suggestions.keySet()),labels=new ArrayList<>();for(String name:names)labels.add(suggestions.get(name).name+" · "+name);labels.add("自定义属性 / 扩展字段");new AlertDialog.Builder(this).setTitle("添加属性").setItems(labels.toArray(new String[0]),(d,i)->schemeAddForm(parent,i<names.size()?names.get(i):"",i<names.size()?suggestions.get(names.get(i)):null)).setNegativeButton("取消",null).show();
    }
    private void schemeAddForm(SchemaDocument.Node parent,String suggested,SchemaProperties.Field known){
        LinearLayout form=column();if(known!=null)text(form,known.desc);EditText key=new EditText(this);styleInput(key);key.setHint("属性名称 / 补丁路径");key.setText(suggested);if(parent.kind==SchemaDocument.Kind.MAP)form.addView(key);
        int initial=known==null?0:Arrays.asList(schemeKinds).indexOf(known.kind);if(known==null&&parent.kind==SchemaDocument.Kind.LIST&&(parent.path().equals("switches")||parent.path().endsWith("/bindings")||parent.path().equals("schema_list")))initial=4;final int[] selected={Math.max(0,initial)};
        TextView type=ui.label("",15,ui.ink,true);ui.clickable(type,ui.surface,12,ui.muted);type.setPadding(dp(14),dp(12),dp(14),dp(12));type.setMinHeight(dp(48));type.setFocusable(true);form.addView(type);
        EditText val=new EditText(this);styleInput(val);val.setHint("属性值");form.addView(val);Switch bool=new Switch(this);bool.setText("启用");form.addView(bool);
        Runnable refresh=()->{int i=selected[0];type.setText("类型 · "+schemeTypes[i]+"   ▾");val.setVisibility(i==1||i>=4?View.GONE:View.VISIBLE);bool.setVisibility(i==1?View.VISIBLE:View.GONE);if(i==2||i==3)val.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED|(i==3?android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL:0));else val.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);};refresh.run();
        type.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("属性类型").setSingleChoiceItems(schemeTypes,selected[0],(d,i)->{selected[0]=i;refresh.run();d.dismiss();}).setNegativeButton("取消",null).show());
        String[] componentChoices=SchemaProperties.listChoices(parent);if(componentChoices.length>0)button(form,parent.path().matches("(?:patch/)?switches/[^/]+/options")?"选择预置开关":"选择内置组件",v->new AlertDialog.Builder(this).setItems(SchemaProperties.choiceLabels(componentChoices),(d,i)->{selected[0]=0;refresh.run();val.setText(componentChoices[i]);}).show());
        if(parent.kind==SchemaDocument.Kind.MAP&&parent.path().matches("(?:patch/)?switches/[^/]+"))button(form,"选择预置开关名称",v->{if(parent.child("name")!=null){key.setError("已有 name，请编辑原属性");return;}String[] names=SchemaProperties.switchChoices();new AlertDialog.Builder(this).setItems(SchemaProperties.choiceLabels(names),(d,i)->{key.setText("name");selected[0]=0;refresh.run();val.setText(names[i]);}).show();});
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(parent.kind==SchemaDocument.Kind.LIST?"添加列表项":"添加属性").setView(wrap(form)).setPositiveButton("添加",null).setNegativeButton("取消",null).create();dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String name=key.getText().toString();SchemaDocument.Kind k=schemeKinds[selected[0]];String value=k==SchemaDocument.Kind.BOOL?Boolean.toString(bool.isChecked()):val.getText().toString();if(parent.kind==SchemaDocument.Kind.MAP&&(name.trim().isEmpty()||parent.child(name)!=null)){key.setError("名称不能为空或重复");return;}try{SchemaDocument.encode(value,k);}catch(Exception e){val.setError(e.getMessage());return;}dialog.dismiss();schemeChange(doc->doc.add(parent,name,value,k));}));dialog.show();
    }

    private void renderPresetKeys(){
        section(panel,"Preset keys · 预设按键","管理主题中的按键事件定义，不修改键盘排列。");
        LinearLayout group=card(panel);
        if(presetKeys==null){text(group,"无法读取预设按键："+presetError+"。请使用源码模式。");return;}
        int count=0;for(PresetKeyConfig k:presetKeys)if(k.local)count++;
        text(group,"主题定义 "+count+" 个 · 内置继承 "+(presetKeys.size()-count)+" 个");
        button(group,"管理预设按键",v->showPresetKeys());
        button(group,"添加预设按键",v->editPresetKey(PresetKeyConfig.empty()));
    }
    private void showPresetKeys(){
        if(busy||presetKeys==null)return;
        LinearLayout content=column();
        EditText search=new EditText(this);search.setSingleLine(true);search.setHint("搜索名称、标签或事件");styleInput(search);content.addView(search);
        CheckBox localOnly=new CheckBox(this);localOnly.setText("仅显示主题定义");localOnly.setTextColor(ui.ink);content.addView(localOnly);
        ListView list=new ListView(this);list.setDividerHeight(dp(1));content.addView(list,new LinearLayout.LayoutParams(-1,dp(320)));
        ArrayList<PresetKeyConfig> visible=new ArrayList<>();
        ArrayAdapter<PresetKeyConfig> adapter=new ArrayAdapter<PresetKeyConfig>(this,android.R.layout.simple_list_item_1,visible){
            @Override public View getView(int pos,View convert,android.view.ViewGroup parent){
                TextView row=ui.label(getItem(pos).summary(),15,ui.ink,false);row.setPadding(dp(12),dp(12),dp(12),dp(12));row.setMinHeight(dp(52));ui.clickable(row,ui.surface,8,0);return row;
            }
        };list.setAdapter(adapter);
        Runnable filter=()->{String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);visible.clear();for(PresetKeyConfig k:presetKeys){if(localOnly.isChecked()&&!k.local)continue;String hay=k.name+" "+Arrays.toString(k.values);if(hay.toLowerCase(Locale.ROOT).contains(q))visible.add(k);}adapter.notifyDataSetChanged();};
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){filter.run();}public void afterTextChanged(Editable e){}});localOnly.setOnCheckedChangeListener((b,c)->filter.run());filter.run();
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("预设按键").setView(content).setNegativeButton("关闭",null).setPositiveButton("添加",(d,w)->editPresetKey(PresetKeyConfig.empty())).create();
        list.setOnItemClickListener((parent,view,pos,id)->{PresetKeyConfig key=visible.get(pos);dialog.dismiss();presetKeyActions(key);});
        dialog.show();dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }
    private void presetKeyActions(PresetKeyConfig key){
        String[] actions=key.local?new String[]{"编辑","删除主题定义"}:new String[]{"创建主题覆盖并编辑"};
        new AlertDialog.Builder(this).setTitle(key.name).setItems(actions,(d,i)->{if(i==0)editPresetKey(key);else new AlertDialog.Builder(this).setTitle("删除 "+key.name+"？").setMessage((key.fallback?"删除后将恢复内置同名按键。":"删除后该预设名称不再由主题定义。")+" 键盘、工具栏中引用该名称的位置不会自动修改。").setNegativeButton("取消",(x,y)->showPresetKeys()).setPositiveButton("删除",(x,y)->applyPresetChange(PresetKeyConfig.delete(key.name))).show();}).setNegativeButton("返回",(d,w)->showPresetKeys()).show();
    }
    private void editPresetKey(PresetKeyConfig key){
        if(busy||destroyed)return;
        if(!key.editable){new AlertDialog.Builder(this).setMessage("该预设不是事件表，请使用源码模式编辑。").setPositiveButton("确定",null).show();return;}
        LinearLayout box=column();boolean adding=key.name.isEmpty();
        text(box,"预设名称（区分大小写，键盘通过名称引用）");EditText name=new EditText(this);styleInput(name);name.setSingleLine(true);name.setText(key.name);name.setEnabled(adding);box.addView(name);
        if(!key.local)text(box,"内置按键只读，应用后在当前主题创建独立覆盖。");
        else if(!adding)text(box,"只修改所选属性，保留其他字段；共享同一 Lua 表的按键会同步变化。");
        EditText[] edits=new EditText[PresetKeyConfig.TEXT.length];CheckBox[] enabled=new CheckBox[edits.length];
        for(int i=0;i<edits.length;i++){
            final int index=i;CheckBox check=new CheckBox(this);check.setText(PresetKeyConfig.TITLES[i]+" · "+PresetKeyConfig.TEXT[i]);check.setTextColor(ui.ink);check.setChecked(key.values[i]!=null);check.setEnabled(key.valid[i]);box.addView(check);enabled[i]=check;
            EditText e=new EditText(this);styleInput(e);e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);e.setText(key.values[i]==null?"":key.values[i]);e.setEnabled(key.valid[i]&&check.isChecked());box.addView(e);edits[i]=e;check.setOnCheckedChangeListener((b,on)->edits[index].setEnabled(on));
            if(!key.valid[i])text(box,"非字符串值保留，请使用源码模式修改。");
        }
        text(box,"勾选字段可设置值，取消勾选则清除字段；空字符串和未设置不同。shift_lock 支持 click / double / long。");
        Spinner[] flags=new Spinner[PresetKeyConfig.BOOL.length];
        for(int i=0;i<flags.length;i++){text(box,PresetKeyConfig.BOOL_TITLES[i]+" · "+PresetKeyConfig.BOOL[i]);Spinner sp=new Spinner(this);sp.setBackground(ui.shape(ui.surface,10,ui.outline));ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new String[]{"未设置（默认）","关闭","开启"});a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);sp.setAdapter(a);sp.setSelection(Math.max(0,key.flags[i]));sp.setEnabled(key.flags[i]>=0);box.addView(sp,new LinearLayout.LayoutParams(-1,dp(48)));flags[i]=sp;}
        CheckBox useStates=new CheckBox(this);useStates.setText("状态标签 · states");useStates.setTextColor(ui.ink);useStates.setChecked(key.states!=null);useStates.setEnabled(key.statesEditable);box.addView(useStates);
        EditText states=new EditText(this);styleInput(states);states.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);states.setMinLines(2);String initial=key.states==null?"":android.text.TextUtils.join("\n",key.states);states.setText(initial);states.setEnabled(key.statesEditable&&useStates.isChecked());box.addView(states);useStates.setOnCheckedChangeListener((b,on)->states.setEnabled(on));text(box,"每行一个状态标签。复杂状态表请使用源码模式。");
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(adding?"添加预设按键":"编辑 "+key.name).setView(wrap(box)).setNegativeButton("取消",(d,w)->showPresetKeys()).setPositiveButton("应用",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
            String n=name.getText().toString();if(n.trim().isEmpty()){name.setError("请输入名称");return;}if(adding){for(PresetKeyConfig k:presetKeys)if(k.name.equals(n)){name.setError("名称已存在，请从列表编辑");return;}}
            String[] values=new String[edits.length];for(int i=0;i<values.length;i++)values[i]=enabled[i].isChecked()?edits[i].getText().toString():null;
            int[] bool=new int[flags.length];for(int i=0;i<bool.length;i++)bool[i]=flags[i].getSelectedItemPosition();
            String value=states.getText().toString();String[] stateValues=!useStates.isChecked()?null:key.states!=null&&value.equals(initial)?key.states:value.isEmpty()?new String[0]:value.split("\n",-1);
            try{String code=PresetKeyConfig.assignment(key,n,values,bool,stateValues);dialog.dismiss();applyPresetChange(code);}catch(Exception e){error(e);}
        }));dialog.show();dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }
    private void applyPresetChange(String code){
        if(busy||destroyed)return;
        if(code.isEmpty()){showPresetKeys();return;}
        final String previous=source;final int y=scroll.getScrollY();
        background("正在应用预设按键…",()->{String next=compact(previous,code);Parsed r=parse(next,true);if(r.failure!=null)throw r.failure;if(r.presetKeys==null)throw new IllegalArgumentException(r.presetError);return new AbstractMap.SimpleImmutableEntry<>(next,r);},r->{source=r.getKey();install(r.getValue());render();scroll.post(()->scroll.scrollTo(0,y));showPresetKeys();});
    }
    private void renderThemeService(ThemeServiceConfig config) {
        boolean asr="asr_config".equals(config.path), handwriting="ahw_config".equals(config.path);
        String serviceTitle=handwriting?"AI 手写识别":asr?"ASR 语音识别":"AI 服务";String serviceDescription=handwriting?"独立于对话 AI，需使用支持图片输入的多模态模型；留空时使用内置蓝心识别。":asr?"需要支持 input_audio 的多模态模型；不支持流式输出。":"使用主题自定义 AI 接口；不支持流式输出。";section(panel,serviceTitle,serviceDescription);
        LinearLayout group=card(panel);
        text(group,config.path+" · "+(config.configured()?"必要参数已填写":"尚未填写完整"));
        for(int i=0;i<config.names.length;i++){
            String name=config.names[i], value=config.values[i];
            TextView line=ui.label(ThemeServiceConfig.title(name)+" · "+("key".equals(name)?(value.isEmpty()?"未设置":"已设置（隐藏）"):"extra_params".equals(name)?(config.extraTable?"Lua table":value.isEmpty()?"未设置":"JSON 字符串"):value.isEmpty()?"未设置":value),14,ui.ink,false);
            line.setMaxLines(2);line.setEllipsize(android.text.TextUtils.TruncateAt.END);line.setPadding(0,dp(6),0,dp(6));group.addView(line);
        }
        button(group,handwriting?"编辑手写 AI 配置":asr?"编辑 ASR 配置":"编辑 AI 配置",v->editThemeService(config));
    }
    private void editThemeService(ThemeServiceConfig config){
        LinearLayout box=column();
        EditText[] edits=new EditText[config.names.length];
        CheckBox tableMode=new CheckBox(this);tableMode.setText("扩展参数使用 Lua table（取消勾选则使用 JSON 字符串）");tableMode.setChecked(config.extraTable);
        for(int i=0;i<config.names.length;i++){
            String name=config.names[i];boolean multi=name.endsWith("prompt")||"extra_params".equals(name);
            text(box,ThemeServiceConfig.title(name)+" · "+name);
            EditText e=new EditText(this);e.setSingleLine(!multi);
            e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|(multi?android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE:android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
            if("key".equals(name)){e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);e.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());}
            if(multi){e.setGravity(android.view.Gravity.TOP);e.setMinLines(3);e.setMaxLines(8);}
            styleInput(e);e.setText(config.values[i]);box.addView(e);edits[i]=e;
            if("key".equals(name)){
                CheckBox reveal=new CheckBox(this);reveal.setText("显示 API Key");box.addView(reveal);reveal.setOnCheckedChangeListener((b,checked)->{e.setTransformationMethod(checked?null:android.text.method.PasswordTransformationMethod.getInstance());e.setSelection(e.length());});
            }
            if("extra_params".equals(name)){
                box.addView(tableMode);text(box,"JSON 示例：{\"stream\":false}；Lua 示例：{stream=false}。留空表示无扩展参数。");
                if(!config.extraEditable){e.setEnabled(false);tableMode.setEnabled(false);text(box,"此扩展表包含无法安全转换的值，请在源码模式编辑；其他字段仍可修改。");}
            }
        }
        text(box,"密钥将保存在主题补丁及其备份中。应用修改后仍需点击保存，并重新加载主题。");
        String serviceTitle="ahw_config".equals(config.path)?"AI 手写识别":"ai_config".equals(config.path)?"AI":"ASR";AlertDialog dialog=new AlertDialog.Builder(this).setTitle("编辑 "+serviceTitle+" 配置").setView(wrap(box)).setNegativeButton("取消",null).setPositiveButton("应用",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
            if(busy||destroyed)return;String[] inputs=new String[edits.length];for(int i=0;i<inputs.length;i++)inputs[i]=edits[i].getText().toString();boolean useTable=tableMode.isChecked();
            final String previous=source;final int y=scroll.getScrollY();dialog.dismiss();
            background("正在应用服务配置…",()->{
                String code=ThemeServiceConfig.assignment(config,inputs,useTable);if(code.isEmpty())return new AbstractMap.SimpleImmutableEntry<String,Parsed>(previous,null);
                String next=compact(previous,code);Parsed result=parse(next,true);
                if(result.failure!=null)throw new IllegalArgumentException("配置解析失败，请检查 Lua 扩展参数语法。");
                return new AbstractMap.SimpleImmutableEntry<>(next,result);
            },result->{if(result.getValue()==null)return;source=result.getKey();install(result.getValue());render();scroll.post(()->scroll.scrollTo(0,y));});
        }));dialog.show();dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }
    private LuaValue value(LuaValue g,String p){if(g==null)return LuaValue.NIL;for(String k:p.split("\\.")){if(!g.istable())return LuaValue.NIL;g=g.get(PaletteProperties.luaKey(k));}return g;}
    private String quote(String s){return "\""+s.replace("\\","\\\\").replace("\"","\\\"").replace("\n","\\n").replace("\r","\\r").replace("\t","\\t")+"\"";}
    private String literal(String s,LuaValue old,boolean color){if(color&&s.startsWith("#"))return "0x"+String.format(Locale.US,"%08x",Color.parseColor(s));if(old.isnumber()||color){if(s.matches("(?i)0x[0-9a-f]+"))return s;try{double n=Double.parseDouble(s);if(!Double.isNaN(n)&&!Double.isInfinite(n))return Double.toString(n);}catch(Exception ignored){}if(old.isnumber())throw new IllegalArgumentException("请输入有效数字");}return quote(s);}
    private String display(LuaValue v,boolean color){return color&&v.type()==LuaValue.TNUMBER?String.format(Locale.US,"#%08X",(int)v.tolong()):v.isnil()?"":v.tojstring();}
    private String cornerRadiiDisplay(LuaValue value,String path){
        if(!value.istable()||Style.readCornerRadii(value,getResources().getDisplayMetrics().density)==null){
            String owner=path.substring(0,path.length()-"corner_radii".length());
            LuaValue radius=new PaletteResolver(model).value(owner+"corner_radius");
            if(radius.isnil())radius=new PaletteResolver(model).value(owner+"round_corner");
            return radius.isnil()?"未设置 · 使用默认圆角":"未设置 · 跟随统一圆角（"+radius.tojstring()+"）";
        }
        StringBuilder valueText=new StringBuilder("高级设置 · ");
        for(int i=1;i<=8;i++){if(i>1)valueText.append(" / ");valueText.append(value.get(i).tojstring());}
        return valueText.toString();
    }
    private String propertyName(String key) {
        String glassTitle=GlassFields.title(key);if(glassTitle!=null)return glassTitle;
        switch(key) {
            case "show_raw_label":return "显示原始标签";
            case "menu":return "菜单";case "entry":return "首行入口";case "switch":return "方案开关";case "schema":return "选择列表";case "title":return "菜单标题栏";
            case "group_icon":return "方案组图标";case "schema_icon":return "输入方案图标";case "theme_icon":return "主题图标";case "style_icon":return "样式图标";
            case "expand_schema_switches":return "展开方案开关";
            case "column_count":return "每行列数";case "spacing":return "按钮间距";case "icon_width":return "图标区域宽度";case "icon_height":return "图标区域高度";case "secondary_text_color":return "次要文字颜色";case "secondary_text_size":return "次要文字字号";case "label_text_size":return "标签字号";case "divider_color":return "分隔线颜色";case "config_icon":return "配置图标";case "back_icon":return "返回图标";case "icon_background_color":return "方案图标背景";case "icon_color":return "方案图标颜色";case "icon":return "图标";case "item_height":return "按钮高度";case "icon_size":return "图标大小";case "show_labels":return "显示按钮名称";
            case "name": return "名称"; case "author": return "作者";
            case "version": return "版本"; case "description": return "说明";
            case "keys": return "按钮列表"; case "style": return "样式"; case "hide": return "收起按钮"; case "tool_bar": return "工具按钮栏"; case "tab_bar": return "标签栏"; case "filter_bar": return "筛选栏"; case "item": return "列表项"; case "text": return "文字标签"; case "window": return "窗口组件"; case "sound_effect": return "声音文件"; case "vibration_effect": return "振动波形"; case "keyboard": return "键盘";
            case "hint_long": return "长按助记"; case "hint_up": return "上滑助记"; case "hint_down": return "下滑助记"; case "hint_left": return "左滑助记"; case "hint_right": return "右滑助记"; case "label": return "标签"; case "click": return "单击";
            case "long_click": return "长按"; case "swipe_left": return "左滑";
            case "swipe_right": return "右滑"; case "swipe_up": return "上滑";
            case "swipe_down": return "下滑"; case "width": return "宽度";
            case "height": return "高度"; case "grow": return "布局权重";
            case "shared_background": return "候选栏与键盘共享背景"; case "shared_background_image": return "共享背景图片或动图"; case "phrase": return "短语列表项"; case "background": return "背景"; case "key": return "按键";
            case "touch_radius":return "触摸扰动半径";case "touch_strength":return "触摸扰动强度";
            case "keyboard_effects":return "键盘粒子特效";case "fullscreen":return "全屏特效";case "touch_disturbance":return "触摸扰动";case "frame_rate":return "动画帧率";case "density":return "粒子密度";case "speed":return "粒子速度";case "wind":return "横向风力";case "opacity":return "粒子透明度";case "snow":return "飘雪";case "rain":return "下雨";case "starlight":return "星光闪烁";case "meteor":return "流星划过";case "firefly":return "萤火虫";case "sakura":return "樱花飘落";case "enabled":return "默认开启";case "color":return "粒子颜色";case "size":return "粒子大小";
            case "background_blur":return "透视应用背景模糊（Android 12+）";
            case "background_blur_radius":return "背景模糊半径（dp）";
            case "background_blur_fallback_color":return "模糊不可用时的底色";
            case "text_color": return "文字颜色"; case "corner_radius": return "圆角";case "corner_radii":return "高级圆角（四角独立）";
            case "text_size": return "字号"; case "pressed": return "按下状态";
            case "functional": return "功能键"; case "enter": return "回车键";
            case "candidate": return "候选栏"; case "comment": return "注释";
            case "space": return "空格键"; case "enter2": return "备用回车键"; case "popup": return "弹出键盘"; case "symbol": return "符号面板"; case "clipboard": return "剪贴板"; case "toolbar": return "工具栏"; case "preedit": return "预编辑"; case "composition": return "悬浮窗口"; case "hint": return "助记"; case "preview": return "按键预览"; case "mask": return "遮罩"; case "margins": return "外边距"; case "padding": return "内边距"; case "elevation": return "阴影高度"; case "shadow_color": return "阴影颜色"; case "stroke_width": return "描边宽度"; case "stroke_color": return "描边颜色"; case "scale_x": return "水平缩放"; case "scale_y": return "垂直缩放"; case "translation_x": return "水平位移"; case "translation_y": return "垂直位移"; case "translation_z": return "Z 轴位移"; case "offset_x": return "水平偏移"; case "offset_y": return "垂直偏移"; case "show": return "显示"; case "font": return "字体"; case "gravity": return "对齐方式"; case "long_click_time": return "长按时间（ms）"; case "repeat_click_time": return "连击间隔（ms）"; case "left": return "左"; case "right": return "右"; case "top": return "上"; case "bottom": return "下"; case "up": return "上方"; case "down": return "下方"; case "expanded": return "展开面板"; case "indicator_color": return "指示器颜色"; case "vibration_enabled": return "振动开关"; case "sound_enabled": return "声音开关";
            case "inline": return "预编辑显示模式";case "position": return "悬浮窗口位置";case "movable": return "窗口移动方式";case "min_length": return "悬浮词最小长度";case "max_length": return "每行最大字数";case "sticky_lines": return "固定显示行数";case "max_entries": return "最大候选词条数";case "cloud_max_entries": return "最大云候选词条数";case "all_phrases": return "显示所有匹配词语";case "border": return "边框宽度";case "line_spacing": return "候选行间距";case "line_spacing_multiplier": return "候选行间距倍数";case "use_cursor": return "跟随光标定位";case "start": return "前缀";case "move": return "光标标记";case "end": return "后缀";case "letter_spacing": return "字间距";case "sep": return "候选分隔符";case "align": return "组件对齐方式";case "when": return "按钮显示条件";
            default: return key;
        }
    }
    private String propertyTitle(String path) {
        if(path.startsWith("style_base.common."))return "公共样式 · 通用 · "+propertyTitle(path.substring("style_base.common.".length()));
        if(path.startsWith("style_base.")){
            String rest=path.substring("style_base.".length());int dot=rest.indexOf('.');
            if(dot>=0)return "公共样式 · "+propertyName(rest.substring(0,dot))+" · "+propertyTitle(rest.substring(dot+1));
        }
        if(path.equals("corner_radius"))return "整体圆角";
        if(path.equals("corner_radii"))return "整体高级圆角（四角独立）";
        if(path.startsWith("composition.window.")){
            String[] parts=path.split("\\.");StringBuilder title=new StringBuilder("悬浮窗口");
            if(parts.length>2)title.append(" · 第 ").append(parts[2]).append(" 个内容组件");
            if(parts.length>3){String field=parts[3];String label;
                switch(field){case "composition":label="预编辑文字模板";break;case "candidate":label="候选词模板";break;case "comment":label="候选注释模板";break;case "label":label="候选序号模板";break;case "start":label="前缀文字";break;case "move":label="光标标记";break;case "end":label="后缀文字";break;case "sep":label="候选分隔符";break;default:label=propertyName(field);}
                title.append(" · ").append(label);
            }
            for(int i=4;i<parts.length;i++)title.append(" · ").append(propertyName(parts[i]));
            return title.toString();
        }
        if(path.startsWith("composition.key.pressed.hint."))return "悬浮窗口 · 高亮候选序号 · "+propertyTitle(path.substring("composition.key.pressed.hint.".length()));
        if(path.startsWith("composition.key.hint."))return "悬浮窗口 · 候选序号 · "+propertyTitle(path.substring("composition.key.hint.".length()));
        if(path.equals("composition.key.pressed.hint"))return "悬浮窗口 · 高亮候选序号";
        if(path.equals("composition.key.hint"))return "悬浮窗口 · 候选序号";
        StringBuilder title = new StringBuilder();
        String[] parts = path.split("\\.");
        boolean waveform = false;
        for (int i = 0; i < parts.length; i++) {
            if (title.length() > 0) title.append(" · ");
            String part = parts[i];
            if (waveform && i > 0 && "vibration_effect".equals(parts[i - 1])) {
                if ("1".equals(part)) title.append("时长数组（ms）");
                else if ("2".equals(part)) title.append("强度数组（0～255）");
                else title.append(part);
            } else if (waveform && i > 1 && "vibration_effect".equals(parts[i - 2])
                    && ("1".equals(parts[i - 1]) || "2".equals(parts[i - 1]))) {
                title.append("第 ").append(part).append(" 段");
            } else {
                title.append(propertyName(part));
            }
            waveform |= "vibration_effect".equals(part);
        }
        return title.toString();
    }
    private void field(LinearLayout l,String name,String p,boolean color){field(l,name,p,color,-1);}
    private void field(LinearLayout l,String name,String p,boolean color,int position) {
        PaletteGroupSnapshot.Field cached=mode==1&&paletteGroups!=null?paletteGroups.field(p):null;
        LuaValue actual=mode==1?(cached==null?new PaletteResolver(model).value(p):cached.actual):value(model,p);
        LuaValue resolved=mode==1&&actual.isnil()?paletteSchema.fields.getOrDefault(p,LuaValue.NIL):actual;
        if(mode==0&&p.startsWith("style_base.")&&resolved.isnil()){
            if(p.endsWith("sound_enabled")||p.endsWith("vibration_enabled"))resolved=LuaValue.FALSE;
            else if(p.endsWith("sound_effect"))resolved=LuaValue.valueOf("");
            else if(p.endsWith("vibration_effect.1.1"))resolved=LuaValue.valueOf(30);
            else if(p.endsWith("vibration_effect.2.1"))resolved=LuaValue.valueOf(128);
        }
        final LuaValue old=resolved;
        String propertyOrigin=mode==1?(cached==null?new PaletteResolver(model).origin(p):cached.origin):"";
        LinearLayout item=new LinearLayout(this); item.setGravity(android.view.Gravity.CENTER_VERTICAL); item.setPadding(dp(14),dp(12),dp(14),dp(12)); item.setMinimumHeight(dp(68)); ui.clickable(item,ui.surface,14,ui.outline); LinearLayout.LayoutParams itemLp=new LinearLayout.LayoutParams(-1,-2); itemLp.setMargins(0,dp(4),0,dp(4)); l.addView(item,position,itemLp);if(mode==1||p.startsWith("style_base."))item.setTag(p);
        PaletteChoices choices=mode==1?PaletteChoices.forPath(p):p.startsWith("style_base.")?PaletteChoices.forPath(p.substring("style_base.".length())):null;
        String shownValue=choices!=null?choices.display(old):PaletteProperties.isCornerRadii(p)?cornerRadiiDisplay(old,p):display(old,color);
        LinearLayout labels=column();labels.setPadding(0,0,dp(8),0);item.addView(labels,new LinearLayout.LayoutParams(0,-2,1)); labels.addView(ui.label(propertyTitle(name),15,ui.ink,true)); labels.addView(ui.label(shownValue,13,ui.muted,false)); if(mode==1)labels.addView(ui.label(propertyOrigin,12,ui.muted,false));
        if(color&&old.type()==LuaValue.TNUMBER){View chip=new View(this);chip.setBackground(ui.shape((int)old.tolong(),10,ui.outline));item.addView(chip,new LinearLayout.LayoutParams(dp(34),dp(34)));} TextView arrow=ui.label("  ›",23,ui.muted,false);item.addView(arrow); item.setContentDescription(propertyTitle(name)+"，"+shownValue); item.setOnClickListener(v->{
            if(busy||destroyed)return;
            if(choices!=null){editChoice(p,old,choices);return;}
            if(PaletteProperties.isCornerRadii(p)){editCornerRadii(p,old);return;}
            // 版本号是文本标识，说明允许换行；这些字段无需实时键盘预览。
            boolean metadata = p.equals("name") || p.equals("author") || p.equals("version") || p.equals("description");
            boolean image = mode == 1 && (p.equals("background") || p.endsWith(".background") || p.equals("shared_background_image"));
            boolean sound = (mode == 1 || mode==0&&p.startsWith("style_base.")) && (p.equals("sound_effect") || p.endsWith(".sound_effect"));
            if((mode==1||mode==0&&p.startsWith("style_base."))&&!metadata&&!color&&!sound&&(old.type()==LuaValue.TNUMBER||old.isboolean())){editScalar(p,old);return;}
            previewPath=p;cancelPreview();
            EditText edit=new EditText(this);
            if (p.equals("description")) {
                edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                edit.setMinLines(3);
                edit.setMaxLines(8);
            } else {
                edit.setSingleLine(true);
            }
            edit.setText(display(old,color)); styleInput(edit);
            LinearLayout box=column();
            if(color) {
                ColorPaletteView picker=new ColorPaletteView(this);
                int initial=old.type()==LuaValue.TNUMBER?(int)old.tolong():Color.WHITE;
                picker.setColor(initial);
                float[] hsv=new float[3]; Color.colorToHSV(initial,hsv);
                text(box,"色相"); SeekBar hue=new SeekBar(this); hue.setMax(359); hue.setProgress((int)hsv[0]);
                int[] rainbow=new int[7]; for(int i=0;i<7;i++)rainbow[i]=Color.HSVToColor(new float[]{i*59.999f,1,1});
                GradientDrawable spectrum=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,rainbow);
                spectrum.setCornerRadius(dp(12));hue.setBackground(spectrum); box.addView(hue);
                text(box,"饱和度 / 明度"); picker.setBackground(ui.shape(ui.surface,14,0));picker.setClipToOutline(true);box.addView(picker,new LinearLayout.LayoutParams(-1,dp(200)));
                text(box,"不透明度"); SeekBar opacity=new SeekBar(this); opacity.setMax(255); opacity.setProgress(Color.alpha(initial)); box.addView(opacity);
                View swatch=new View(this); swatch.setBackground(ui.shape(initial,12,ui.outline)); box.addView(swatch,new LinearLayout.LayoutParams(-1,dp(40)));
                text(box,p.endsWith("background")?"颜色值（#AARRGGBB）或图片路径":"颜色值（#AARRGGBB）"); box.addView(edit);
                LinearLayout live=column(); box.addView(live); previewFocused(live);
                final boolean[] syncing={false};
                picker.setListener(c->{if(syncing[0])return; syncing[0]=true; try{edit.setText(String.format(Locale.US,"#%08X",c));}finally{syncing[0]=false;}});
                SeekBar.OnSeekBarChangeListener slider=new SeekBar.OnSeekBarChangeListener(){
                    public void onStartTrackingTouch(SeekBar b){} public void onStopTrackingTouch(SeekBar b){}
                    public void onProgressChanged(SeekBar b,int n,boolean user){if(syncing[0])return;if(b==hue)picker.setHue(n);else picker.setOpacity(n);}
                }; hue.setOnSeekBarChangeListener(slider); opacity.setOnSeekBarChangeListener(slider);
                edit.addTextChangedListener(new TextWatcher(){
                    public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                    public void afterTextChanged(Editable e){}
                    public void onTextChanged(CharSequence s,int start,int before,int count){
                        Globals saved=palette;
                        try {int c=Color.parseColor(s.toString()); swatch.setBackground(ui.shape(c,12,ui.outline));
                            if(!syncing[0]){syncing[0]=true;try{picker.setColor(c);float[] h=new float[3];Color.colorToHSV(c,h);hue.setProgress((int)h[0]);opacity.setProgress(Color.alpha(c));}finally{syncing[0]=false;}}
                            temporaryPreview(live,p,literal(s.toString(),old,true));
                        }catch(Exception ignored){if(image&&(!s.toString().startsWith("#")||ThemeMediaFiles.Kind.IMAGE.accepts(s.toString())))temporaryPreview(live,p,quote(s.toString()));}finally{palette=saved;}
                    }
                });
            } else {box.addView(edit); if(mode==1&&!metadata&&!sound){LinearLayout live=column();box.addView(live);previewFocused(live);edit.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){} public void afterTextChanged(Editable e){} public void onTextChanged(CharSequence s,int st,int before,int count){temporaryPreview(live,p,quote(s.toString()));}});}}
            if (image || sound) {
                ThemeMediaFiles.Scope scope = editingMediaScope();
                ThemeMediaFiles.Kind kind = image ? ThemeMediaFiles.Kind.IMAGE : ThemeMediaFiles.Kind.SOUND;
                button(box, image ? "选择 / 添加背景图片" : "选择 / 添加音效", v2 -> {
                    mediaDialog().show(scope, kind, reference -> {
                        // 文件已独立导入，属性仅在点击应用后修改，仍由原有补丁机制保存。
                        if (edit.isAttachedToWindow()) edit.setText(reference);
                    });
                });
                if (sound) button(box, "试听当前音效", v2 -> mediaDialog().previewSound(scope, edit.getText().toString(), edit));
                text(box, "从系统添加的文件立即复制到资源目录；取消属性编辑不会删除已添加的文件。");
            }
            AlertDialog dialog=new AlertDialog.Builder(this).setTitle(propertyTitle(name)).setView(wrap(box)).setNegativeButton("取消",null).setPositiveButton("应用",null).create();
            dialog.setOnShowListener(d -> dialog.getButton(-1).setOnClickListener(x -> {
                try {
                    String input = edit.getText().toString();
                    // 图片路径（包括以 # 开头的文件名）与颜色值是两种不同的 Lua 类型。
                    boolean imagePath = image && (!input.startsWith("#") || ThemeMediaFiles.Kind.IMAGE.accepts(input));
                    if (color && !imagePath) {
                        if (!input.startsWith("#")) throw new IllegalArgumentException("请输入颜色");
                        Color.parseColor(input);
                    }
                    String val = metadata || sound || imagePath ? quote(input) : literal(input, old, color);
                    if (changeProperty(p,val,false)) dialog.dismiss();
                } catch (Exception e) {
                    edit.setError(color ? "请输入有效的十六进制颜色值或背景图片路径" : e.getMessage());
                }
            }));
            dialog.show();
            if (sound) dialog.setOnDismissListener(d -> { if (mediaDialog != null) mediaDialog.stopPlayback(); });
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        });
        if(mode==1)item.setOnLongClickListener(v->{
            if(StyleBase.sourcePath(model,p)!=null){
                if(busy||destroyed)return true;
                new AlertDialog.Builder(this).setTitle("主题公共样式").setMessage("统一修改请打开主题编辑器的「公共样式」。当前属性也可单独覆盖，清除覆盖后恢复继承。")
                    .setNeutralButton("取消",null).setPositiveButton("单独修改",(d,w)->item.performClick()).setNegativeButton("恢复继承",(d,w)->changePalette(p,"nil",true)).show();
                return true;
            }
            if(busy||destroyed)return true;
            PaletteResolver resolver=new PaletteResolver(model);String origin=resolver.sourcePath(p);
            new AlertDialog.Builder(this).setTitle(resolver.origin(p)).setItems(new String[]{"编辑当前属性（共享表同步修改）","编辑来源属性","解除共享并保留当前值","清除当前覆盖"},(d,n)->{
                if(n==0)item.performClick();
                if(n==1){if(origin==null||origin.equals(p))item.performClick();else {LinearLayout hidden=column();field(hidden,origin,origin,PaletteProperties.color(origin));hidden.getChildAt(0).performClick();}}
                if(n==2){if(PaletteProperties.isCornerRadii(p)&&old.istable()){changePalette(p,cornerRadiiLiteral(old),true);return;}if(old.istable()||old.isnil()){Toast.makeText(this,"请先设置标量值",Toast.LENGTH_SHORT).show();return;}String lit=old.type()==LuaValue.TSTRING?quote(old.tojstring()):old.tojstring();changePalette(p,lit,true);}
                if(n==3&&!resolver.rawPath(p).isnil())changePalette(p,"nil",true);
            }).show();return true;
        });
    }
    private boolean changeProperty(String path,String literal,boolean detach){
        return mode==1?changePalette(path,literal,detach):change(path.startsWith("style_base.")?PaletteProperties.assignment(path,literal,detach):path+" = "+literal);
    }
    private boolean changePalette(String path,String literal,boolean detach){
        if(busy||destroyed)return false;
        final String previous=source,base=baseSource;final int y=scroll.getScrollY();
        // Avoid a modal window flash for quick edits. All config actions check busy.
        background("正在应用修改…",180,()->{
            PaletteEditSession.Result edit=paletteEdits.edit(base,previous,path,literal,detach);
            if(edit.model==null)return new AbstractMap.SimpleImmutableEntry<String,Parsed>(previous,null);
            Parsed parsed=new Parsed();parsed.model=edit.model;buildPalette(parsed);
            return new AbstractMap.SimpleImmutableEntry<>(edit.patch,parsed);
        },r->{
            if(r.getValue()==null)return;
            PaletteProperties oldSchema=paletteSchema;PaletteGroupSnapshot oldGroups=paletteGroups;
            source=r.getKey();install(r.getValue());refreshPaletteAfterChange(oldSchema,oldGroups,y);
        });return true;
    }
    private boolean change(String code){if(busy||destroyed)return false;final String previous=source;int y=scroll.getScrollY();background("正在应用修改…",()->{String next=compact(previous,code);Parsed r=parse(next,true);if(r.failure!=null)throw r.failure;return new AbstractMap.SimpleImmutableEntry<>(next,r);},r->{source=r.getKey();install(r.getValue());render();if(mode==1&&paletteListFrame!=null)paletteRestoreY=y;else scroll.post(()->scroll.scrollTo(0,y));});return true;}
    private PaletteProperties.Catalog paletteCatalog(){
        if(paletteCatalog!=null)return paletteCatalog;
        List<LuaValue> defaults=new ArrayList<>();
        try{String dir="themes/default/styles";for(String name:getAssets().list(dir)){
            try{defaults.add(evaluate(readAsset(dir+"/"+name+"/main.lua")));}catch(Exception ignored){}
        }}catch(IOException ignored){}
        paletteCatalog=PaletteProperties.catalog(defaults);return paletteCatalog;
    }
    private void renderPalette(){
        Set<String> groups=paletteGroups.names();
        if(groups.isEmpty()){text(panel,"没有可编辑的样式属性");return;}
        if(!groups.contains(paletteGroup))paletteGroup=groups.iterator().next();
        section(panel,"实时预览","示例键盘与当前属性状态；修改后即时刷新");
        previewPath=paletteGroup;
        LinearLayout preview=card(panel);
        paletteOverview=column();paletteOverview.setPadding(0,0,0,0);preview.addView(paletteOverview);
        previewKeyboardOverview(paletteOverview);
        paletteDetail=column();paletteDetail.setPadding(0,0,0,0);preview.addView(paletteDetail);
        section(panel,"样式属性",null);
        String[] names=groups.toArray(new String[0]);String[] labels=new String[names.length];for(int i=0;i<names.length;i++)labels[i]=propertyName(names[i]);
        addPaletteGroupSelector(names,labels);
        Switch optional=new Switch(this);optional.setText("显示未设置的可选属性");optional.setChecked(showOptional);panel.addView(optional);
        paletteButtonLists=column();paletteButtonLists.setPadding(0,0,0,0);panel.addView(paletteButtonLists);
        paletteList=column();panel.addView(paletteList);
        refreshPaletteGroup(true);
        optional.setOnCheckedChangeListener((v,checked)->{if(busy||destroyed){if(checked!=showOptional)optional.setChecked(showOptional);return;}showOptional=checked;refreshPaletteGroup(false);});
    }
    /** Keep the selector and unchanged rows alive on an ordinary property edit. */
    private void refreshPaletteAfterChange(PaletteProperties oldSchema,PaletteGroupSnapshot oldGroups,int y){
        if(paletteOverview==null||paletteDetail==null||paletteList==null||oldGroups==null||oldSchema==null
                ||!new ArrayList<>(oldGroups.names()).equals(new ArrayList<>(paletteGroups.names()))){
            render();if(paletteListFrame!=null)paletteRestoreY=y;else scroll.post(()->scroll.scrollTo(0,y));return;
        }
        updateEditorSubtitle(false);previewPath=paletteGroup;
        // Reuse rows only if the previous list is complete and its path order is unchanged.
        List<PaletteGroupSnapshot.Field> before=oldGroups.rows(paletteGroup,showOptional),after=paletteGroups.rows(paletteGroup,showOptional);
        List<Integer> changed=paletteListFrame==null?PaletteGroupSnapshot.changedRows(before,oldSchema,after,paletteSchema):null;
        if(changed!=null&&changed.size()<=8&&replacePaletteRows(after,changed)){
            cancelPaletteList();
            final long generation=paletteListVersion;
            final String group=paletteGroup;final LinearLayout sample=paletteDetail;
            paletteDetailGroup=null;
            // Schedule the small detail refresh without destroying any of the row controls.
            paletteListFrame=()->{
                if(destroyed||generation!=paletteListVersion||sample!=paletteDetail||!sample.isAttachedToWindow())return;
                sample.removeAllViews();String old=previewPath;
                try{previewPath=group;previewGroupDetail(sample);}catch(Exception e){text(sample,"无法生成属性样例："+e.getMessage());}finally{previewPath=old;}
                paletteDetailGroup=group;refreshStyleButtonLists(group);finishPaletteList(generation);
            };
            panel.postOnAnimation(paletteListFrame);
        }else{
            refreshPaletteGroup(true);paletteRestoreY=y;
        }
        schedulePaletteOverview();
    }
    private boolean replacePaletteRows(List<PaletteGroupSnapshot.Field> rows,List<Integer> changed){
        if(changed.isEmpty())return true;
        ArrayList<Integer> positions=new ArrayList<>();int index=0;
        for(int i=0;i<paletteList.getChildCount();i++){
            Object tag=paletteList.getChildAt(i).getTag();if(!(tag instanceof String))continue;
            if(index>=rows.size()||!rows.get(index).path.equals(tag))return false;
            positions.add(i);index++;
        }
        if(index!=rows.size())return false;
        for(int i:changed){int position=positions.get(i);String path=rows.get(i).path;paletteList.removeViewAt(position);field(paletteList,path,path,PaletteProperties.color(path),position);}
        return true;
    }
    private void cancelPaletteOverview(){
        paletteOverviewVersion++;
        if(paletteOverviewFrame!=null){panel.removeCallbacks(paletteOverviewFrame);paletteOverviewFrame=null;}
    }
    /** Build the full preview in small frame-sized pieces; leave the previous preview
     * visible until the replacement is ready. All sections are refreshed because a
     * shared style can affect another component. */
    private void schedulePaletteOverview(){
        cancelPaletteOverview();
        final long generation=paletteOverviewVersion;final Globals expected=model;
        final LinearLayout target=paletteOverview, replacement=column();final String group=paletteGroup;
        paletteOverviewFrame=new Runnable(){
            int stage;LinearLayout keyboard,sharedContent;
            public void run(){
                if(destroyed||generation!=paletteOverviewVersion||expected!=model||target!=paletteOverview||!target.isAttachedToWindow())return;
                String old=previewPath;previewPath=group;
                try{
                    switch(stage++){
                        case 0:
                            compositionSample(replacement,true);
                            sharedContent=rootPreviewPanel(replacement);
                            if(sharedPreviewEnabled()){
                                if(inGroup(previewPath,"candidate"))candidateBarSample(sharedContent);else toolbarSample(sharedContent);
                            }else{toolbarSample(sharedContent);}
                            break;
                        case 1:
                            if(!sharedPreviewEnabled())previewOverviewCandidates(sharedContent);
                            keyboard=sampleKeyboardContainer(sharedContent);sampleKeyboardRow(keyboard,"QWERTYUIOP","key",false);break;
                        case 2:sampleKeyboardRow(keyboard,"ASDFGHJKL","key",false);break;
                        case 3:sampleKeyboardRow(keyboard,"ZXCVBNM","key",false);break;
                        default:finishSampleKeyboard(sharedContent,keyboard,"key",false);target.removeAllViews();target.addView(replacement);paletteOverviewFrame=null;return;
                    }
                }catch(Exception e){target.removeAllViews();text(target,"无法生成预览："+e.getMessage());paletteOverviewFrame=null;return;}
                finally{previewPath=old;}
                panel.postOnAnimation(this);
            }
        };
        panel.postOnAnimation(paletteOverviewFrame);
    }
    private void cancelPaletteList(){
        paletteListVersion++;
        paletteRestoreY=-1;
        if(paletteListFrame!=null){panel.removeCallbacks(paletteListFrame);paletteListFrame=null;}
        if(paletteRestoreLayout!=null){
            android.view.ViewTreeObserver observer=panel.getViewTreeObserver();
            if(observer.isAlive())observer.removeOnGlobalLayoutListener(paletteRestoreLayout);
            paletteRestoreLayout=null;
        }
    }
    private void finishPaletteList(long generation){
        paletteListFrame=null;
        if(paletteRestoreY<0)return;
        final int y=paletteRestoreY;paletteRestoreY=-1;
        // The ScrollView must measure the final batch before restoring its offset.
        paletteRestoreLayout=new android.view.ViewTreeObserver.OnGlobalLayoutListener(){
            @Override public void onGlobalLayout(){
                android.view.ViewTreeObserver observer=panel.getViewTreeObserver();
                if(observer.isAlive())observer.removeOnGlobalLayoutListener(this);
                if(paletteRestoreLayout==this)paletteRestoreLayout=null;
                if(!destroyed&&generation==paletteListVersion)scroll.scrollTo(0,y);
            }
        };
        panel.getViewTreeObserver().addOnGlobalLayoutListener(paletteRestoreLayout);
    }
    private String styleButtonLabel(String path,LuaValue entry){
        if(entry.type()==LuaValue.TSTRING){String label=StyleButtonLists.fixedLabel(path,entry.tojstring());if(label!=null)return label;}
        return eventLabel(entry);
    }
    private LuaValue styleButtons(String path){return StyleButtonLists.read(palette,path);}
    private void refreshStyleButtonLists(String group){
        if(paletteButtonLists==null)return;paletteButtonLists.removeAllViews();paletteButtonGroup=group;
        for(String path:StyleButtonLists.PATHS)if(path.startsWith(group+".")){
            LinearLayout box=card(paletteButtonLists);section(box,propertyTitle(path),null);
            renderButtonListOrigin(box,path,null);
            LuaValue configured=StyleButtonLists.configured(palette,path);
            if(!configured.isnil()&&!configured.istable()){text(box,"按钮列表不是 Lua table，请在源码模式修正。");continue;}
            if (StyleButtonLists.MENU.equals(path)) {
                text(box,"选择菜单项目后，可以前移或后移它的位置。");
            } else {
                LuaValue entries=styleButtons(path);int count=entries.length();
                text(box,count+" 个按钮"+(configured.istable()?"":" · 默认列表"));
                styleButtonPreview(box,path);
            }
            button(box,"管理按钮列表",v->manageStyleButtons(path));
        }
        if("composition".equals(group))refreshCompositionWindowEditor();
    }
    private String compositionWindowSummary(LuaValue component){
        String type=CompositionWindowLists.type(component);
        switch(type){
            case CompositionWindowLists.MOVE:return component.get("move").optjstring("光标手柄");
            case CompositionWindowLists.PREEDIT:return "显示当前预编辑文字";
            case CompositionWindowLists.CANDIDATES:return "候选 · "+component.get("candidate").optjstring("%s");
            case CompositionWindowLists.BUTTON:{
                String label=component.get("label").optjstring("");
                if(label.isEmpty())label=eventLabel(component.get("click"));
                String when=component.get("when").optjstring("");
                return label+(when.isEmpty()?"":" · 条件："+(when.equals("paging")?"翻页中":when.equals("has_menu")?"有方案菜单":when));
            }
            default:return "无法识别 · 保留原始字段，可切换类型或使用源码编辑";
        }
    }
    private void refreshCompositionWindowEditor(){
        LinearLayout box=card(paletteButtonLists);
        section(box,"悬浮窗口组件","组件按列表顺序显示；示例预览会同步更新。每个组件只能选择一种类型。");
        LuaValue configured=CompositionWindowLists.configured(palette);
        if(!configured.isnil()&&!configured.istable()){
            text(box,"composition.window 不是 Lua table，请切换源码模式修复。");return;
        }
        LuaTable components=CompositionWindowLists.read(palette);
        int count=components.length();
        text(box,count+" 个组件"+(configured.istable()?"":" · 当前未单独定义"));
        if(count==0)text(box,"暂无组件，可添加预编辑文字、候选列表、光标手柄或点击按钮。");
        if(count>0){
            ListView list=new ListView(this);list.setDividerHeight(dp(1));
            ArrayList<Integer> positions=new ArrayList<>();for(int i=1;i<=count;i++)positions.add(i);
            list.setAdapter(new ArrayAdapter<Integer>(this,android.R.layout.simple_list_item_1,positions){
                @Override public View getView(int position,View convertView,android.view.ViewGroup parent){
                    int index=getItem(position);LuaValue component=components.get(index);String type=CompositionWindowLists.type(component);
                    LinearLayout row=new LinearLayout(EditorActivity.this);row.setGravity(android.view.Gravity.CENTER_VERTICAL);row.setPadding(dp(12),dp(8),dp(12),dp(8));row.setMinimumHeight(dp(58));
                    TextView number=ui.label(Integer.toString(index),16,ui.accent,true);number.setGravity(android.view.Gravity.CENTER);row.addView(number,new LinearLayout.LayoutParams(dp(34),-2));
                    LinearLayout copy=column();copy.setPadding(dp(8),0,dp(4),0);row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
                    copy.addView(ui.label(CompositionWindowLists.title(type),15,ui.ink,true));
                    copy.addView(ui.label(compositionWindowSummary(component),12,ui.muted,false));
                    row.addView(ui.label("›",22,ui.muted,false));ui.clickable(row,ui.surface,10,ui.outline);
                    row.setContentDescription(index+"，"+CompositionWindowLists.title(type)+"，"+compositionWindowSummary(component)+"，点击管理");
                    return row;
                }
            });
            box.addView(list,new LinearLayout.LayoutParams(-1,dp(Math.min(360,Math.max(58,count*64)))));
            list.setOnItemClickListener((parent,view,position,id)->showCompositionWindowActions(position+1,components.get(position+1),count));
        }
        button(box,"添加窗口组件",v->chooseCompositionWindowType(count+1,LuaValue.NIL));
    }
    private void showCompositionWindowActions(int index,LuaValue component,int count){
        ArrayList<String> actions=new ArrayList<>();ArrayList<Runnable> callbacks=new ArrayList<>();
        actions.add("编辑组件");callbacks.add(()->editCompositionWindowComponent(index,component,false,CompositionWindowLists.type(component)));
        actions.add("更改组件类型");callbacks.add(()->chooseCompositionWindowType(index,component));
        if(index>1){actions.add("向前移动");callbacks.add(()->changeCompositionWindow(list->CompositionWindowLists.swap(list,index,index-1)));}
        if(index<count){actions.add("向后移动");callbacks.add(()->changeCompositionWindow(list->CompositionWindowLists.swap(list,index,index+1)));}
        actions.add("删除组件");callbacks.add(()->new AlertDialog.Builder(this).setMessage("删除“"+CompositionWindowLists.title(CompositionWindowLists.type(component))+"”组件？").setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->changeCompositionWindow(list->CompositionWindowLists.remove(list,index))).show());
        new AlertDialog.Builder(this).setTitle(index+" · "+CompositionWindowLists.title(CompositionWindowLists.type(component))).setItems(actions.toArray(new String[0]),(d,n)->callbacks.get(n).run()).setNegativeButton("取消",null).show();
    }
    private void chooseCompositionWindowType(int index,LuaValue previous){
        String[] types={CompositionWindowLists.PREEDIT,CompositionWindowLists.CANDIDATES,CompositionWindowLists.MOVE,CompositionWindowLists.BUTTON};
        String[] labels={"预编辑文字","候选列表","光标手柄","点击按钮"};
        new AlertDialog.Builder(this).setTitle(previous.isnil()?"添加窗口组件":"更改组件类型").setItems(labels,(d,which)->{
            LuaTable component=previous.istable()?CompositionWindowLists.copyComponent(previous):new LuaTable();
            String previousType=previous.istable()?CompositionWindowLists.type(previous):"";
            if(!previousType.equals(types[which])){
                for(String name:new String[]{CompositionWindowLists.MOVE,CompositionWindowLists.PREEDIT,CompositionWindowLists.CANDIDATES,CompositionWindowLists.BUTTON,"label","comment","sep","letter_spacing","when"})component.set(name,LuaValue.NIL);
                LuaTable defaults=CompositionWindowLists.create(types[which]);for(LuaValue key:defaults.keys())component.rawset(key,defaults.rawget(key));
            }
            editCompositionWindowComponent(index,component,previous.isnil(),types[which]);
        }).setNegativeButton("取消",null).show();
    }
    private boolean changeCompositionWindow(CompositionWindowLists.Edit edit){
        if(busy||destroyed)return false;
        final String previous=source,base=baseSource;final int y=scroll.getScrollY();
        background("正在应用窗口组件…",180,()->{
            PaletteEditSession.Result result=paletteEdits.editCompositionWindow(base,previous,edit);
            if(result.model==null)return new AbstractMap.SimpleImmutableEntry<String,Parsed>(previous,null);
            Parsed parsed;if(mode==0)parsed=parse(result.patch,true,base);else{parsed=new Parsed();parsed.model=result.model;buildPalette(parsed);}
            return new AbstractMap.SimpleImmutableEntry<>(result.patch,parsed);
        },r->{if(r.getValue()==null)return;PaletteProperties oldSchema=paletteSchema;PaletteGroupSnapshot oldGroups=paletteGroups;source=r.getKey();install(r.getValue());if(mode==0)render();else refreshPaletteAfterChange(oldSchema,oldGroups,y);});
        return true;
    }
    private void editCompositionWindowComponent(int index,LuaValue originalComponent,boolean adding,String type){
        if(busy||destroyed)return;
        if(type.isEmpty()){error(new IllegalArgumentException("无法识别此组件，请切换类型或使用源码编辑"));return;}
        LuaTable originalNode=CompositionWindowLists.copyComponent(originalComponent);
        LinearLayout box=column();ScrollView viewport=new ScrollView(this);viewport.addView(box);
        text(box,"组件类型："+CompositionWindowLists.title(type)+"。添加前缀、后缀和对齐方式可调整组件排版。");
        EditText start=compositionTextField(box,"前缀",originalNode.get("start").optjstring(""),true);
        EditText end=compositionTextField(box,"后缀",originalNode.get("end").optjstring(""),true);
        String[] aligns={"默认","left · 左对齐","center · 居中","right · 右对齐"};String[] alignValues={"","left","center","right"};
        Spinner alignment=compositionSpinner(box,"对齐方式",aligns,alignValues,originalNode.get("align").optjstring(""));
        EditText move=null,letterSpacing=null,label=null,candidate=null,comment=null,separator=null,buttonLabel=null;
        Spinner condition=null;String[] event={""};boolean preserveComplexEvent=false;final String[][] conditionChoices={{""}};
        if(type.equals(CompositionWindowLists.MOVE))move=compositionTextField(box,"拖动标记",originalNode.get("move").optjstring(""));
        else if(type.equals(CompositionWindowLists.PREEDIT)){
            text(box,"该组件显示 Rime 当前预编辑内容；composition 字段只标记组件类型。");
            letterSpacing=compositionTextField(box,"字间距",originalNode.get("letter_spacing").isnil()?"0":originalNode.get("letter_spacing").tojstring());
            letterSpacing.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        }else if(type.equals(CompositionWindowLists.CANDIDATES)){
            text(box,"候选模板用 %s 表示候选内容；序号与注释模板也使用 %s。模板可以留空。分隔符可直接输入换行或普通文本。");
            label=compositionTextField(box,"序号模板",originalNode.get("label").optjstring(""));
            candidate=compositionTextField(box,"候选词模板",originalNode.get("candidate").optjstring(""));
            comment=compositionTextField(box,"注释模板",originalNode.get("comment").optjstring(""));
            separator=compositionTextField(box,"候选间分隔符",originalNode.get("sep").optjstring(" "),true);
        }else{
            LuaValue click=originalNode.get("click");preserveComplexEvent=click.istable()||click.isfunction();event[0]=click.type()==LuaValue.TSTRING?click.tojstring():"";
            text(box,"点击按钮会触发按键事件；编辑器预览只显示按钮，不会执行事件。");
            if(preserveComplexEvent)text(box,"当前事件是复杂 Lua 值；保持事件选择不变即可保留它。");
            addKeyEventSelector(box,"click",event,0);
            buttonLabel=compositionTextField(box,"显示标签（留空使用事件名称）",originalNode.get("label").optjstring(""));
            String currentCondition=originalNode.get("when").optjstring("");conditionChoices[0]=new String[]{"","paging","has_menu"};String[] conditionLabels={"始终显示","翻页时显示 · paging","有方案菜单时显示 · has_menu"};
            if(!currentCondition.isEmpty()&&!Arrays.asList(conditionChoices[0]).contains(currentCondition)){
                conditionChoices[0]=new String[]{"", "paging", "has_menu", currentCondition};conditionLabels=new String[]{"始终显示","翻页时显示 · paging","有方案菜单时显示 · has_menu","保留原条件 · "+currentCondition};
            }
            condition=compositionSpinner(box,"显示条件",conditionLabels,conditionChoices[0],currentCondition);
        }
        EditText moveField=move,spacingField=letterSpacing,labelField=label,candidateField=candidate,commentField=comment,separatorField=separator,buttonLabelField=buttonLabel;
        Spinner conditionField=condition;final boolean keepComplexEvent=preserveComplexEvent;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle((adding?"添加":"编辑")+CompositionWindowLists.title(type)).setView(viewport).setNegativeButton("取消",null).setPositiveButton("应用",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                LuaTable updated=CompositionWindowLists.copyComponent(originalNode);
                updated.set("start",start.getText().toString());updated.set("end",end.getText().toString());
                String align=alignValues[alignment.getSelectedItemPosition()];updated.set("align",align.isEmpty()?LuaValue.NIL:LuaValue.valueOf(align));
                if(type.equals(CompositionWindowLists.MOVE))updated.set("move",moveField.getText().toString());
                else if(type.equals(CompositionWindowLists.PREEDIT)){
                    double value=Double.parseDouble(spacingField.getText().toString());if(Double.isNaN(value)||Double.isInfinite(value)||value< -1||value>5)throw new IllegalArgumentException("字间距需在 -1 到 5 之间");
                    updated.set("letter_spacing",value);
                }else if(type.equals(CompositionWindowLists.CANDIDATES)){
                    validateCompositionTemplate(labelField.getText().toString());validateCompositionTemplate(candidateField.getText().toString());validateCompositionTemplate(commentField.getText().toString());
                    updated.set("label",labelField.getText().toString());updated.set("candidate",candidateField.getText().toString());updated.set("comment",commentField.getText().toString());updated.set("sep",separatorField.getText().toString());
                }else{
                    if(!event[0].trim().isEmpty())updated.set("click",event[0]);
                    else if(!keepComplexEvent)throw new IllegalArgumentException("请选择按键事件");
                    updated.set("label",buttonLabelField.getText().toString().isEmpty()?LuaValue.NIL:LuaValue.valueOf(buttonLabelField.getText().toString()));
                    String when=conditionChoices[0][conditionField.getSelectedItemPosition()];updated.set("when",when.isEmpty()?LuaValue.NIL:LuaValue.valueOf(when));
                }
                boolean applied=changeCompositionWindow(list->{if(adding)CompositionWindowLists.insert(list,index,updated);else CompositionWindowLists.replace(list,index,updated);});
                if(applied)dialog.dismiss();
            }catch(Exception error){if(type.equals(CompositionWindowLists.CANDIDATES)&&candidateField!=null)candidateField.setError(error.getMessage());else error(error);}
        }));
        dialog.show();dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }
    private EditText compositionTextField(LinearLayout parent,String label,String initial){return compositionTextField(parent,label,initial,false);}
    private EditText compositionTextField(LinearLayout parent,String label,String initial,boolean multiline){
        text(parent,label);EditText input=new EditText(this);input.setSingleLine(!multiline);styleInput(input);input.setText(initial);if(multiline){input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);input.setGravity(android.view.Gravity.TOP|android.view.Gravity.START);input.setMinLines(2);input.setMaxLines(4);}parent.addView(input);return input;
    }
    private Spinner compositionSpinner(LinearLayout parent,String label,String[] labels,String[] values,String selected){
        text(parent,label);Spinner spinner=new Spinner(this);spinner.setBackground(ui.shape(ui.surface,10,ui.outline));
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,labels);adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);spinner.setAdapter(adapter);
        int index=Arrays.asList(values).indexOf(selected);spinner.setSelection(Math.max(0,index));parent.addView(spinner,new LinearLayout.LayoutParams(-1,dp(48)));return spinner;
    }
    private void validateCompositionTemplate(String template){
        if(template==null||template.isEmpty())return;
        try{String.format(Locale.ROOT,template,"样例");}catch(Exception e){throw new IllegalArgumentException("模板占位符无效，请使用 %s 表示内容");}
    }
    private boolean changeStyleButtons(String path,StyleButtonLists.Edit edit){
        if(busy||destroyed)return false;
        final String previous=source,base=baseSource;final int y=scroll.getScrollY();
        background("正在应用按钮列表…",180,()->{
            PaletteEditSession.Result result=paletteEdits.editButtons(base,previous,mode==0?"style_base."+path:path,edit);
            if(result.model==null)return new AbstractMap.SimpleImmutableEntry<String,Parsed>(previous,null);
            Parsed parsed;if(mode==0)parsed=parse(result.patch,true,base);else{parsed=new Parsed();parsed.model=result.model;buildPalette(parsed);}
            return new AbstractMap.SimpleImmutableEntry<>(result.patch,parsed);
        },r->{if(r.getValue()==null)return;PaletteProperties oldSchema=paletteSchema;PaletteGroupSnapshot oldGroups=paletteGroups;source=r.getKey();install(r.getValue());if(mode==0)render();else refreshPaletteAfterChange(oldSchema,oldGroups,y);});
        return true;
    }
    private void renderButtonListOrigin(LinearLayout parent,String path,Runnable dismiss){
        String origin=mode==0?"主题公共列表 · style_base."+path:StyleButtonLists.origin(palette,path);
        TextView status=ui.label(origin,12,ui.muted,false);status.setPadding(dp(4),dp(6),dp(4),dp(6));
        status.setTag("button-list-origin:"+path);parent.addView(status);
        if(mode!=1||StyleButtonLists.themeSource(model,path)==null)return;
        String help=StyleBase.sourcePath(model,path)!=null?"修改项目将为当前样式保存一份独立列表。":"当前仅修改本样式，可恢复主题公共列表。";
        text(parent,help);
        Runnable actions=()->{if(dismiss!=null)dismiss.run();showButtonListInheritance(path);};
        status.setOnLongClickListener(v->{actions.run();return true;});
        Button options=button(parent,"继承与覆盖操作",v->actions.run());options.setTag("button-list-actions:"+path);
    }
    private void showButtonListInheritance(String path){
        if(busy||destroyed)return;
        if(menuButtonsScreen&&menuButtonsView!=null&&menuButtonsView.hasDraft()){
            Toast.makeText(this,"请先保存或取消正在编辑的按钮",Toast.LENGTH_SHORT).show();return;
        }
        new AlertDialog.Builder(this).setTitle(StyleButtonLists.origin(model,path))
            .setItems(new String[]{"编辑当前样式列表","编辑主题公共列表","解除继承并保留当前列表","清除覆盖，恢复主题继承"},(dialog,index)->{
                if(index==0)manageStyleButtons(path);
                if(index==1)openSharedButtonList(path);
                if(index==2)changeButtonListInheritance(path,true);
                if(index==3)new AlertDialog.Builder(this).setTitle("恢复主题继承")
                    .setMessage("清除当前样式的这份按钮列表覆盖，改用主题公共列表。其他样式属性保留。")
                    .setNegativeButton("取消",null).setPositiveButton("恢复继承",(d,w)->changeButtonListInheritance(path,false)).show();
            }).setNegativeButton("取消",null).show();
    }
    private void openSharedButtonList(String path){
        File theme=scopedStyleTheme;
        if(theme==null&&file!=null)theme=file.getParentFile().getParentFile().getParentFile();
        if(theme==null)return;
        Intent intent=new Intent(this,EditorActivity.class).putExtra(MODE,0)
            .putExtra(EXTRA_FILE,new File(theme,"main.lua").getAbsolutePath()).putExtra(EXTRA_SHARED_LIST,path);
        startActivityForResult(intent,REQUEST_SHARED_LIST);
    }
    private void changeButtonListInheritance(String path,boolean independent){
        if(busy||destroyed)return;
        final String previous=source,base=baseSource;
        background(independent?"正在创建独立列表…":"正在恢复主题列表…",180,()->{
            PaletteEditSession.Result result=independent?paletteEdits.editButtons(base,previous,path,list->{}):paletteEdits.edit(base,previous,path,"nil",true);
            if(result.model==null)return new AbstractMap.SimpleImmutableEntry<String,Parsed>(previous,null);
            Parsed parsed=new Parsed();parsed.model=result.model;buildPalette(parsed);
            return new AbstractMap.SimpleImmutableEntry<>(result.patch,parsed);
        },result->{if(result.getValue()==null)return;source=result.getKey();install(result.getValue());
            if(menuButtonsScreen&&menuButtonsView!=null){updateMenuButtonItems();updateEditorSubtitle(false);}else render();});
    }
    private void manageStyleButtons(String path){
        if(StyleButtonLists.MENU.equals(path)){menuButtonsScreen=true;render();return;}
        if(busy||destroyed)return;LuaValue entries=styleButtons(path);int n=entries.length();
        LinearLayout box=column();final AlertDialog[] owner={null};
        renderButtonListOrigin(box,path,()->{if(owner[0]!=null)owner[0].dismiss();});styleButtonPreview(box,path);
        if(n==0)text(box,"暂无按钮，可直接添加。");
        ListView list=new ListView(this);list.setDividerHeight(dp(1));
        ArrayList<Integer> positions=new ArrayList<>();for(int i=1;i<=n;i++)positions.add(i);
        list.setAdapter(new ArrayAdapter<Integer>(this,android.R.layout.simple_list_item_1,positions){
            @Override public View getView(int pos,View convert,android.view.ViewGroup parent){
                int i=getItem(pos);LuaValue entry=entries.get(i);
                LinearLayout row=new LinearLayout(EditorActivity.this);row.setGravity(android.view.Gravity.CENTER_VERTICAL);row.setPadding(dp(8),dp(5),dp(8),dp(5));
                String label=styleButtonLabel(path,entry),style=styleButtonStyle(path,entry);
                TextView face=buttonFace(label,style,false);face.setMinimumWidth(dp(44));row.addView(face,new LinearLayout.LayoutParams(-2,dp(42)));
                LinearLayout info=column();info.setPadding(dp(10),0,0,0);row.addView(info,new LinearLayout.LayoutParams(0,-2,1));
                info.addView(ui.label(i+". "+(label.isEmpty()?"空标签":label),15,ui.ink,true));
                info.addView(ui.label(entry.istable()?"自定义按钮 / 状态开关":entry.tojstring(),12,ui.muted,false));
                row.addView(ui.label("›",22,ui.muted,false));return row;
            }
        });
        box.addView(list,new LinearLayout.LayoutParams(-1,dp(n==0?56:Math.min(300,n*65))));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(propertyTitle(path)).setView(box)
            .setNegativeButton("关闭",null).setPositiveButton("添加按钮",(d,w)->editStyleButton(path,n+1,LuaValue.NIL)).create();
        owner[0]=dialog;
        list.setOnItemClickListener((a,b,pos,id)->{dialog.dismiss();styleButtonActions(path,pos+1,entries.get(pos+1),n);});dialog.show();
    }
    private LuaValue menuPresets(){return menuPresets(presetKeys);}
    private static LuaValue menuPresets(List<PresetKeyConfig> presetKeys){
        org.luaj.LuaTable result=new org.luaj.LuaTable();
        if(presetKeys!=null)for(PresetKeyConfig key:presetKeys){org.luaj.LuaTable entry=new org.luaj.LuaTable();for(int i=0;i<PresetKeyConfig.TEXT.length;i++)if(key.values[i]!=null)entry.set(PresetKeyConfig.TEXT[i],key.values[i]);if(!key.icon.isEmpty())entry.set("icon",key.icon);if(key.stateIcons!=null){org.luaj.LuaTable icons=new org.luaj.LuaTable();for(int i=0;i<key.stateIcons.length;i++)icons.set(i+1,key.stateIcons[i]);entry.set("state_icons",icons);}if(key.states!=null){org.luaj.LuaTable states=new org.luaj.LuaTable();for(int i=0;i<key.states.length;i++)if(key.states[i]!=null)states.set(i+1,key.states[i]);entry.set("states",states);}result.set(key.name,entry);}
        return result;
    }
    private void renderMenuButtons(){
        menuListInheritance=column();panel.addView(menuListInheritance);
        MenuSnapshot snapshot = editorMenuSnapshot;
        List<MenuSnapshot.Option> switches = snapshot == null ? Collections.emptyList() : snapshot.switches;
        List<String> ids = MenuSnapshot.switchIds(switches);
        boolean expanded = snapshot != null && MenuStyle.resolve(palette).get("expand_schema_switches").optboolean(true);
        final LuaValue presets=menuPresets();
        final Map<String,String> targetNames=new HashMap<>();
        menuButtonsView=new MenuButtonEditorView(this,new MenuButtonEditorView.Host(){
            private MenuOrder.Slot slot(int index) {
                return new MenuOrder(styleButtons(StyleButtonLists.MENU), ids, expanded).items().get(index - 1);
            }
            public boolean remove(int index){
                MenuOrder.Slot slot = slot(index);
                return !slot.group && slot.switchIndex < 0 && changeMenuButtons(list -> StyleButtonLists.remove(list, slot.sourceIndex));
            }
            public boolean move(int from,int to){
                return changeMenuButtons(list -> new MenuOrder(list, ids, expanded).move(list, from, to));
            }
            public boolean add(String id){return changeMenuButtons(list->MenuButtonConfig.add(list,id,presets));}
            public boolean apply(int index,boolean adding,String label,String icon,String kind,String payload){
                MenuButtonConfig.Presentation defaults=describeAction(kind,payload);
                String configuredLabel=MenuButtonConfig.isStateToggle(kind,payload,presets)?"":label;
                MenuOrder.Slot target = adding ? null : slot(index);
                if (target != null && (target.group || target.switchIndex >= 0)) return false;
                return changeMenuButtons(list->{
                    int position = adding ? list.length() + 1 : target.sourceIndex;
                    MenuButtonConfig.configure(list,position,adding,configuredLabel,icon,kind,payload,presets);
                    if(!kind.equals("keep")&&!MenuButtonConfig.isStateToggle(kind,payload,presets))list.get(position).set("default_label",defaults.label);
                },()->menuButtonsView.collapse());
            }
            public boolean isStateToggle(String kind,String payload){return MenuButtonConfig.isStateToggle(kind,payload,presets);}
            public void chooseEvent(java.util.function.Consumer<String> result){
                LinearLayout box=column();String[] value={""};addKeyEventSelector(box,"click",value,0);
                AlertDialog dialog=new AlertDialog.Builder(EditorActivity.this).setTitle("选择按键事件").setView(box).setNegativeButton("取消",null).setPositiveButton("应用",null).create();
                dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{if(value[0].trim().isEmpty()){Toast.makeText(EditorActivity.this,"请选择或输入事件",Toast.LENGTH_SHORT).show();return;}result.accept(value[0]);dialog.dismiss();}));dialog.show();
            }
            public void chooseImage(String current,int index,String label,String kind,String payload,java.util.function.Consumer<String> result){
                MenuButtonConfig.Presentation defaults=describeAction(kind,payload);
                String defaultLabel=label.isEmpty()?defaults.label:label,defaultImage=defaultLabel;
                // Resolve a copy with the default option, even while a fixed PNG is selected.
                org.luaj.LuaTable draft=new org.luaj.LuaTable();
                if(index>0)draft.set(1,slot(index).entry);
                try{
                    MenuButtonConfig.configure(draft,1,index<0,label,MenuButtonConfig.DEFAULT_ICON,kind,payload,presets);
                    if(!kind.equals("keep"))draft.get(1).set("default_label",defaults.label);
                    com.osfans.trime.keyboard.MenuKeyState.Display display=com.osfans.trime.keyboard.MenuKeyState.resolve(draft.get(1),presets,defaults.label,name->false);
                    defaultLabel=display.label;defaultImage=display.icon;
                }catch(IllegalArgumentException ignored){/* Incomplete forms can still choose an icon. */}
                mediaDialog().showIcons(editingMediaScope(),current.equals(MenuButtonConfig.DEFAULT_ICON)?null:current,defaultImage,defaultLabel,value->result.accept(value==null?MenuButtonConfig.DEFAULT_ICON:value));
            }
            public MenuButtonConfig.Presentation describeEvent(String event){return MenuButtonConfig.presentation(event,presets);}
            public MenuButtonConfig.Presentation describeAction(String kind,String payload){
                if(MenuButtonConfig.targeted(kind)){String label=targetNames.get(kind+"/"+payload.trim());if(label!=null)return new MenuButtonConfig.Presentation(label,label);}
                return MenuButtonConfig.presentation(kind,payload,presets);
            }
            public void chooseTarget(String kind,java.util.function.Consumer<String> result){
                File theme=scopedStyleTheme!=null?scopedStyleTheme:new File(Config.getThemeDir(Config.getTheme()));
                File styleDir=previewStyleDir();if(mode==1&&styleDir!=null&&styleDir.getParentFile()!=null)theme=styleDir.getParentFile().getParentFile();
                final File targetTheme=theme;final MenuButtonEditorView view=menuButtonsView;
                background("正在读取"+MenuButtonConfig.targetTitle(kind)+"…",180,()->{TrimeService service=TrimeService.getInstance();return new MenuTargetChoices(kind,targetTheme,service==null?null:service.getRime());},choices->{
                    if(view!=menuButtonsView||!view.isFormOpen())return;
                    if(choices.items.isEmpty()){Toast.makeText(EditorActivity.this,"暂无可选"+MenuButtonConfig.targetTitle(kind)+"，可以直接输入 ID",Toast.LENGTH_SHORT).show();return;}
                    String[] labels=new String[choices.items.size()];for(int i=0;i<labels.length;i++){MenuTargetChoices.Item item=choices.items.get(i);labels[i]=item.title();targetNames.put(kind+"/"+item.id,item.label);}
                    new AlertDialog.Builder(EditorActivity.this).setTitle("选择"+MenuButtonConfig.targetTitle(kind)).setItems(labels,(dialog,index)->result.accept(choices.items.get(index).id)).setNegativeButton("取消",null).show();
                });
            }
            public void bindImage(TextView target,String name,int color,int size){
                File dir=previewStyleDir();android.content.res.Resources res=getResources();
                resource(()->previewIcons.span(res,dir,name,color,size),span->{if(span instanceof android.text.Spanned){target.setCompoundDrawables(null,null,null,null);target.setText(span);}});
            }
        });
        panel.addView(menuButtonsView,new LinearLayout.LayoutParams(-1,-2));
        updateMenuButtonItems();
        if(restoredMenuState!=null){menuButtonsView.restoreUiState(restoredMenuState.getBundle("view"));restoredMenuState=null;}
    }
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);if(menuButtonsScreen&&file!=null){Bundle b=new Bundle();b.putBoolean("standalone",menuButtonsStandalone);b.putString("file",file.getAbsolutePath());b.putString("base",baseSource);b.putString("disk",original);b.putString("patch",source);if(menuButtonsView!=null)b.putBundle("view",menuButtonsView.saveUiState());state.putBundle("menuManager",b);}}
    private void updateMenuButtonItems() {
        if(menuListInheritance!=null){menuListInheritance.removeAllViews();renderButtonListOrigin(menuListInheritance,StyleButtonLists.MENU,null);}
        MenuSnapshot snapshot = editorMenuSnapshot;
        List<MenuSnapshot.Option> switches = snapshot == null ? Collections.emptyList() : snapshot.switches;
        LuaValue keys = styleButtons(StyleButtonLists.MENU);
        boolean expanded = snapshot != null && MenuStyle.resolve(palette).get("expand_schema_switches").optboolean(true);
        MenuOrder order = new MenuOrder(keys, MenuSnapshot.switchIds(switches), expanded);
        menuButtonsView.update(MenuButtonConfig.orderedItems(keys, menuPresets(), order, switches));
    }
    private boolean changeMenuButtons(StyleButtonLists.Edit edit){
        return changeMenuButtons(edit,null);
    }
    private boolean changeMenuButtons(StyleButtonLists.Edit edit,Runnable onApplied){
        if(busy||destroyed)return false;
        final String before=source,base=baseSource;final MenuButtonEditorView view=menuButtonsView;
        background("正在应用按钮修改…",180,()->{
            PaletteEditSession.Result result=paletteEdits.editButtons(base,before,mode==0?"style_base."+StyleButtonLists.MENU:StyleButtonLists.MENU,edit);
            Parsed parsed=null;if(result.model!=null){if(mode==0)parsed=parse(result.patch,true,base);else{parsed=new Parsed();parsed.model=result.model;buildPalette(parsed);}}
            return new AbstractMap.SimpleImmutableEntry<>(result.patch,parsed);
        },result->{source=result.getKey();if(result.getValue()!=null)install(result.getValue());updateEditorSubtitle(false);if(view==menuButtonsView){updateMenuButtonItems();if(onApplied!=null)onApplied.run();}});
        return true;
    }
    private void finishMenuButtons(){
        if(menuButtonsView!=null&&menuButtonsView.hasDraft()){Toast.makeText(this,"请先点击表单中的添加到菜单或保存按钮",Toast.LENGTH_SHORT).show();return;}
        save(()->{if(menuButtonsStandalone)finish();else{menuButtonsScreen=false;render();}});
    }
    private void styleButtonActions(String path,int index,LuaValue entry,int count){
        if(busy||destroyed)return;ArrayList<String> labels=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();
        labels.add("编辑按钮");actions.add(()->editStyleButton(path,index,entry));
        labels.add("在前面添加");actions.add(()->editStyleButton(path,index,LuaValue.NIL));
        labels.add("在后面添加");actions.add(()->editStyleButton(path,index+1,LuaValue.NIL));
        if(index>1){labels.add("向前移动");actions.add(()->changeStyleButtons(path,l->StyleButtonLists.swap(l,index,index-1)));}
        if(index<count){labels.add("向后移动");actions.add(()->changeStyleButtons(path,l->StyleButtonLists.swap(l,index,index+1)));}
        labels.add("删除按钮");actions.add(()->new AlertDialog.Builder(this).setMessage("删除此按钮？").setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->changeStyleButtons(path,l->StyleButtonLists.remove(l,index))).show());
        new AlertDialog.Builder(this).setTitle(styleButtonLabel(path,entry)).setItems(labels.toArray(new String[0]),(d,i)->actions.get(i).run()).setNegativeButton("取消",null).show();
    }
    private void editStyleButton(String path,int index,LuaValue entry){
        if(StyleButtonLists.MENU.equals(path)){editMenuButton(index,entry);return;}
        if(busy||destroyed)return;boolean adding=entry.isnil(),table=entry.istable();boolean toolbar=StyleButtonLists.TOOLBAR.equals(path);
        LinearLayout box=column();EditText label=new EditText(this);styleInput(label);label.setSingleLine(true);
        if(table){
            // Existing table fields, options, states, gestures and functions are never serialized or flattened here.
            if(!toolbar||entry.get("options").istable()){text(box,"状态开关或复杂按钮可在源码中编辑；列表支持删除和移动。");new AlertDialog.Builder(this).setTitle("按钮配置").setView(box).setPositiveButton("关闭",null).show();return;}
            text(box,"显示标签（留空恢复事件标签）");label.setText(entry.get("label").optjstring(""));box.addView(label);
            new AlertDialog.Builder(this).setTitle("编辑按钮标签").setView(box).setNegativeButton("取消",null).setPositiveButton("应用",(d,w)->{
                String value=label.getText().toString();changeStyleButtons(path,l->StyleButtonLists.label(l,index,value));
            }).show();return;
        }
        if(!adding&&entry.type()!=LuaValue.TSTRING){text(box,"该项不是字符串事件，请使用源码编辑。");new AlertDialog.Builder(this).setView(box).setPositiveButton("关闭",null).show();return;}
        String[] selected={adding?"":entry.tojstring()};text(box,"按键事件 · 预设按键或直接输入");addKeyEventSelector(box,"click",selected,0);
        if(!toolbar){
            String[] special=StyleButtonLists.defaults(path);button(box,"选择面板常用按钮",v->{
                String[] names=new String[special.length];for(int i=0;i<special.length;i++)names[i]=styleButtonLabel(path,LuaValue.valueOf(special[i]))+" · "+special[i];
                new AlertDialog.Builder(this).setItems(names,(d,w)->{selected[0]=special[w]; // replace only the selection row, not the dialog
                    box.removeViewAt(1);LinearLayout holder=new LinearLayout(this);holder.setOrientation(LinearLayout.VERTICAL);addKeyEventSelector(holder,"click",selected,0);View row=holder.getChildAt(0);holder.removeView(row);box.addView(row,1);
                }).setNegativeButton("取消",null).show();
            });
        }else{ text(box,"自定义显示标签（可选）");label.setHint("留空使用预设标签");box.addView(label); }
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(adding?"添加按钮":"编辑按钮").setView(box).setNegativeButton("取消",null).setPositiveButton("应用",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
            String event=selected[0],custom=toolbar?label.getText().toString():"";
            if(event.trim().isEmpty()){Toast.makeText(this,"请选择或输入事件",Toast.LENGTH_SHORT).show();return;}
            if(changeStyleButtons(path,l->{if(adding)StyleButtonLists.insert(l,index,event,custom);else StyleButtonLists.replace(l,index,event,custom);}))dialog.dismiss();
        }));dialog.show();
    }
    private void editMenuButton(int index,LuaValue entry){
        if(busy||destroyed)return;boolean adding=entry.isnil();
        LinearLayout box=column();
        text(box,"方案开关可以和自定义按钮一起排序。");
        LuaValue click=entry.istable()?entry.get("click"):entry;
        String[] selected={click.type()==LuaValue.TSTRING?click.tojstring():""};
        text(box,"按键事件 · 预设按键或直接输入");TextView eventSelector=addKeyEventSelector(box,"click",selected,0);
        if(!adding&&selected[0].isEmpty())text(box,"留空保留原有事件；复杂 Lua 事件也可切换源码编辑。");
        text(box,"显示名称（留空使用事件名称）");EditText label=new EditText(this);label.setSingleLine(true);styleInput(label);label.setText(entry.istable()?entry.get("label").optjstring(""):"");box.addView(label);
        text(box,"图标名称（留空按显示名称查找图片）");EditText icon=new EditText(this);icon.setSingleLine(true);styleInput(icon);icon.setHint("例如：菜单 或 menu.png");icon.setText(entry.istable()?entry.get("icon").optjstring(""):"");box.addView(icon);
        final LuaValue presets=menuPresets();MenuButtonConfig.Presentation initial=MenuButtonConfig.presentation(selected[0],presets);
        String[] suggested={initial.label,initial.icon};
        Runnable updateNameMode=()->{
            boolean stateToggle=MenuButtonConfig.isStateToggle("preset",selected[0],presets);
            label.setEnabled(!stateToggle);label.setFocusable(!stateToggle);label.setFocusableInTouchMode(!stateToggle);
            label.setHint(stateToggle?"开关状态名称自动更新":"留空使用事件名称");
            if(stateToggle)label.setText(initial.label);
        };
        updateNameMode.run();
        eventSelector.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){
            if(selected[0].trim().isEmpty()){updateNameMode.run();return;}
            MenuButtonConfig.Presentation match=MenuButtonConfig.presentation(selected[0],presets);
            updateNameMode.run();
            if(MenuButtonConfig.isStateToggle("preset",selected[0],presets))label.setText(match.label);
            else if(label.getText().toString().trim().isEmpty()||label.getText().toString().equals(suggested[0]))label.setText(match.label);
            if(icon.getText().toString().trim().isEmpty()||icon.getText().toString().equals(suggested[1]))icon.setText(match.icon);
            suggested[0]=match.label;suggested[1]=match.icon;
        }public void afterTextChanged(Editable text){}});
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(adding?"添加菜单按钮":"编辑菜单按钮").setView(wrap(box)).setNegativeButton("取消",null).setPositiveButton("应用",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
            if(adding&&selected[0].trim().isEmpty()){Toast.makeText(this,"请选择或输入按键事件",Toast.LENGTH_SHORT).show();return;}
            if(changeStyleButtons(StyleButtonLists.MENU,list->{boolean stateToggle=MenuButtonConfig.isStateToggle("preset",selected[0],presets);StyleButtonLists.configureMenu(list,index,adding,selected[0],stateToggle?"":label.getText().toString(),icon.getText().toString());if(stateToggle){list.get(index).set("label",LuaValue.NIL);list.get(index).set("default_label",LuaValue.NIL);list.get(index).set("label_auto",LuaValue.TRUE);}MenuButtonConfig.followEvent(list.get(index),presets);}))dialog.dismiss();
        }));dialog.show();
    }
    private String styleButtonStyle(String path,LuaValue entry){
        if(StyleButtonLists.MENU.equals(path))return "menu.key";
        String panel=path.equals(StyleButtonLists.TOOLBAR)?"toolbar":path.substring(0,path.indexOf(".tool_bar"));
        String owner=panel.equals("toolbar")?"toolbar.key":(inherited(panel,"glass_panel_styles").optboolean(false)?panel+".tool_bar.key":panel+".key");
        if(path.equals(StyleButtonLists.TOOLBAR)&&entry.istable()&&!entry.get("options").istable()){
            String style=entry.get("style").optjstring(owner);if(value(palette,style).istable())return style;
        }return owner;
    }
    private void styleButtonPreview(LinearLayout parent,String path){
        HorizontalScrollView scroll=new HorizontalScrollView(this);scroll.setHorizontalScrollBarEnabled(false);parent.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout row=new LinearLayout(this);scroll.addView(row,new FrameLayout.LayoutParams(-2,-2));
        String container=path.substring(0,path.lastIndexOf('.'));
        String panelStyle=path.equals(StyleButtonLists.MENU)?"menu":path.equals(StyleButtonLists.TOOLBAR)?"toolbar":path.substring(0,path.indexOf(".tool_bar"));
        if(!hasSharedPreviewParent(parent)){
            if(sharedPreviewEnabled())sharedPreviewBackground(row);
            else{previewBackground(row,panelStyle,Color.TRANSPARENT);markBackdrop(row,panelStyle);}
        }
        LuaValue entries=styleButtons(path);int h=Math.max(dp(24),size(container,"height",42,180));
        for(int i=1;i<=Math.min(entries.length(),24);i++){
            LuaValue e=entries.get(i);String style=styleButtonStyle(path,e);View face=barButton(styleButtonLabel(path,e),style,false,h);face.setMinimumWidth(h);row.addView(face,new LinearLayout.LayoutParams(-2,h));
        }
        if(entries.length()==0)text(parent,"空按钮列表");else if(entries.length()>24)text(parent,"预览前 24 项，管理列表可查看全部按钮");
    }
    private void refreshPaletteGroup(boolean detail){
        cancelPaletteList();
        final long generation=paletteListVersion;
        final LinearLayout list=paletteList, sample=paletteDetail;
        if(list==null)return;
        final String group=paletteGroup;
        final List<PaletteGroupSnapshot.Field> rows=paletteGroups.rows(group,showOptional);
        list.removeAllViews();
        final boolean updateButtons=detail||!group.equals(paletteButtonGroup);
        if(updateButtons&&paletteButtonLists!=null){paletteButtonLists.removeAllViews();paletteButtonGroup=null;}
        final boolean needsDetail=sample!=null&&(detail||!group.equals(paletteDetailGroup));
        if(needsDetail){sample.removeAllViews();paletteDetailGroup=null;}
        // Let the selected label and cleared list paint before creating the next group.
        paletteListFrame=new Runnable(){
            int index;String previous="";boolean updateDetail=needsDetail,updateButtonLists=updateButtons;
            public void run(){
                if(destroyed||generation!=paletteListVersion||list!=paletteList||!list.isAttachedToWindow())return;
                if(updateDetail){updateDetail=false;String old=previewPath;try{previewPath=group;previewGroupDetail(sample);}catch(Exception e){text(sample,"无法生成属性样例："+e.getMessage());}finally{previewPath=old;}paletteDetailGroup=group;panel.postOnAnimation(this);return;}
                if(updateButtonLists){updateButtonLists=false;refreshStyleButtonLists(group);panel.postOnAnimation(this);return;}
                if(rows.isEmpty()){text(list,"本组暂无标量属性");finishPaletteList(generation);return;}
                long start=android.os.SystemClock.uptimeMillis();int count=0;
                do {
                    PaletteGroupSnapshot.Field row=rows.get(index++);String p=row.path;
                    int cut=p.lastIndexOf('.');String parent=cut<0?"":p.substring(0,cut);
                    if(!parent.equals(previous)){section(list,propertyTitle(parent),vibrationHelp(parent));previous=parent;}
                    field(list,p,p,PaletteProperties.color(p));count++;
                }while(index<rows.size()&&count<8&&android.os.SystemClock.uptimeMillis()-start<5);
                if(index<rows.size())panel.postOnAnimation(this);else finishPaletteList(generation);
            }
        };
        panel.postOnAnimation(paletteListFrame);
    }
    /** Outlined selector with a bounded, themed popup; no platform Spinner background. */
    private void addPaletteGroupSelector(final String[] names, final String[] labels) {
        final int[] selected = {Math.max(0, Arrays.asList(names).indexOf(paletteGroup))};
        final LinearLayout anchor = new LinearLayout(this);
        anchor.setOrientation(LinearLayout.HORIZONTAL);
        anchor.setGravity(android.view.Gravity.CENTER_VERTICAL);
        anchor.setMinimumHeight(dp(60));
        ui.clickable(anchor, ui.surface, 12, ui.muted);
        anchor.setPadding(dp(14), dp(8), dp(14), dp(8));
        anchor.setFocusable(true);
        anchor.setContentDescription("样式分组，当前：" + labels[selected[0]] + "，点击展开");
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(ui.label("样式分组", 12, ui.muted, false));
        TextView current = ui.label(labels[selected[0]], 16, ui.ink, true);
        current.setSingleLine(true);
        current.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titles.addView(current);
        anchor.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView arrow = ui.label("▾", 22, ui.accent, true);
        arrow.setGravity(android.view.Gravity.CENTER);
        anchor.addView(arrow, new LinearLayout.LayoutParams(dp(32), -1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(10), 0, dp(12));
        panel.addView(anchor, lp);

        final ListPopupWindow popup = new ListPopupWindow(this);
        popup.setAnchorView(anchor);
        popup.setModal(true);
        popup.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NOT_NEEDED);
        android.graphics.drawable.InsetDrawable popupBackground =
                new android.graphics.drawable.InsetDrawable(ui.shape(ui.surface, 12, ui.muted), dp(1));
        popup.setBackgroundDrawable(popupBackground);
        popup.setVerticalOffset(dp(4));
        final ArrayAdapter<String> adapter=new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
            @Override public View getView(int position, View convertView, android.view.ViewGroup parent) {
                boolean active = position == selected[0];
                LinearLayout row = new LinearLayout(EditorActivity.this);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(dp(48));
                ui.clickable(row, active ? ui.soft : ui.surface, 8, 0);
                row.setPadding(dp(14), dp(8), dp(14), dp(8));
                TextView label = ui.label(getItem(position), 15, active ? ui.accent : ui.ink, active);
                row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
                TextView mark = ui.label(active ? "✓" : "", 17, ui.accent, true);
                mark.setGravity(android.view.Gravity.CENTER);
                row.addView(mark, new LinearLayout.LayoutParams(dp(28), -2));
                row.setContentDescription(getItem(position) + (active ? "，已选中" : ""));
                return row;
            }
        };
        popup.setAdapter(adapter);
        popup.setOnItemClickListener((parent, view, position, id) -> {
            popup.dismiss();
            if (!busy&&!destroyed&&!paletteGroup.equals(names[position])) {
                paletteGroup=names[position];previewPath=paletteGroup;selected[0]=position;
                current.setText(labels[position]);
                anchor.setContentDescription("样式分组，当前："+labels[position]+"，点击展开");
                adapter.notifyDataSetChanged();
                refreshPaletteGroup(true);
            }
        });
        popup.setOnDismissListener(() -> {
            arrow.setText("▾");
            ui.clickable(anchor, ui.surface, 12, ui.muted);
            anchor.setPadding(dp(14), dp(8), dp(14), dp(8));
        });
        anchor.setOnClickListener(v -> {
            if(busy||destroyed)return;
            if (popup.isShowing()) { popup.dismiss(); return; }
            popup.setWidth(anchor.getWidth());
            android.graphics.Rect visible = new android.graphics.Rect();
            anchor.getWindowVisibleDisplayFrame(visible);
            int[] location = new int[2];
            anchor.getLocationOnScreen(location);
            int available = Math.max(location[1] - visible.top, visible.bottom - location[1] - anchor.getHeight());
            popup.setHeight(Math.min(Math.max(dp(48), available - dp(8)), Math.min(dp(320), dp(48) * labels.length + dp(10))));
            popup.show();
            if (popup.getListView() != null) {
                popup.getListView().setDivider(null);
                popup.getListView().setPadding(dp(4), dp(4), dp(4), dp(4));
                popup.getListView().setClipToPadding(false);
                popup.getListView().setSelection(selected[0]);
            }
            arrow.setText("▴");
            ui.clickable(anchor, ui.surface, 12, ui.accent);
            anchor.setPadding(dp(14), dp(8), dp(14), dp(8));
        });
        anchor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { }
            @Override public void onViewDetachedFromWindow(View v) { popup.dismiss(); }
        });
    }
    private void temporaryPreview(LinearLayout live,String p,String literal){
        if(busy||destroyed)return;final long version=++previewVersion;final String input=source,base=baseSource;
        latestPreview=()->{if(destroyed||busy)return;if(previewTask!=null){previewTask.cancel(false);previews.purge();}previewTask=previews.submit(()->{try{Globals result=palettePreviewEdits.evaluate(base,input);result.load(PaletteProperties.assignment(p,literal,false,new PaletteResolver(result)),"preview").call();main.post(()->{if(destroyed||busy||version!=previewVersion||!live.isAttachedToWindow())return;Globals saved=palette;String oldPath=previewPath;try{palette=result;previewPath=p;live.removeAllViews();previewFocused(live);}finally{palette=saved;previewPath=oldPath;}});}catch(Exception ignored){}});};if(!previewScheduled){previewScheduled=true;pendingPreview=()->{previewScheduled=false;Runnable task=latestPreview;latestPreview=null;if(task!=null)task.run();};main.postDelayed(pendingPreview,48);}
    }
    private double[] initialCornerRadii(String path){
        PaletteResolver resolver=new PaletteResolver(model);LuaValue current=resolver.value(path);double[] result=new double[8];
        if(current.istable()&&Style.readCornerRadii(current,1f)!=null){for(int i=0;i<8;i++)result[i]=current.get(i+1).todouble();return result;}
        String owner=path.substring(0,path.length()-"corner_radii".length());LuaValue radius=resolver.value(owner+"corner_radius");
        if(radius.isnil())radius=resolver.value(owner+"round_corner");double fallback=radius.isnumber()?Math.max(0,radius.todouble()):0;
        Arrays.fill(result,fallback);return result;
    }
    private String cornerRadiiLiteral(EditText[] inputs){
        StringBuilder literal=new StringBuilder("{");
        for(int i=0;i<inputs.length;i++){
            String text=inputs[i].getText().toString().trim();if(text.isEmpty())throw new IllegalArgumentException("请填写全部八个圆角值");
            double value;try{value=Double.parseDouble(text);}catch(NumberFormatException e){throw new IllegalArgumentException("请输入有效的圆角数值");}
            if(Double.isNaN(value)||Double.isInfinite(value)||value<0||value>10000)throw new IllegalArgumentException("圆角值需在 0 到 10000 dp 之间");
            if(i>0)literal.append(", ");literal.append(Double.toString(value));
        }
        return literal.append('}').toString();
    }
    private String cornerRadiiLiteral(LuaValue radii){
        if(Style.readCornerRadii(radii,1f)==null)throw new IllegalArgumentException("高级圆角需要八个有效数值");
        StringBuilder literal=new StringBuilder("{");for(int i=1;i<=8;i++){if(i>1)literal.append(", ");literal.append(radii.get(i).tojstring());}return literal.append('}').toString();
    }
    private void editCornerRadii(String path,LuaValue old){
        previewPath=path;cancelPreview();LinearLayout box=column();
        text(box,"按左上、右上、右下、左下顺序，每个角分别填写 X、Y 半径（dp）。设置后优先于统一圆角。留空使用统一圆角。 ");
        LinearLayout live=column();EditText[] inputs=new EditText[8];String[] names={"左上角","右上角","右下角","左下角"};double[] initial=initialCornerRadii(path);
        for(int corner=0;corner<4;corner++){
            LinearLayout row=new LinearLayout(this);row.setGravity(android.view.Gravity.CENTER_VERTICAL);row.setPadding(0,dp(3),0,dp(3));
            TextView label=ui.label(names[corner],14,ui.ink,true);row.addView(label,new LinearLayout.LayoutParams(dp(68),-2));
            for(int axis=0;axis<2;axis++){
                int index=corner*2+axis;TextView axisLabel=ui.label(axis==0?"X":"Y",13,ui.muted,true);row.addView(axisLabel);
                EditText input=new EditText(this);input.setSingleLine(true);input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);styleInput(input);input.setText(Double.toString(initial[index]));
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(4),0,dp(8),0);row.addView(input,lp);inputs[index]=input;
            }
            box.addView(row);
        }
        box.addView(live);previewFocused(live);
        TextWatcher watcher=new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void afterTextChanged(Editable e){}public void onTextChanged(CharSequence s,int start,int before,int count){try{temporaryPreview(live,path,cornerRadiiLiteral(inputs));}catch(IllegalArgumentException ignored){}}};
        for(EditText input:inputs)input.addTextChangedListener(watcher);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(propertyTitle(path)).setView(wrap(box)).setNegativeButton("取消",null).setNeutralButton("清除设置",null).setPositiveButton("应用",null).create();
        dialog.setOnShowListener(d->{dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{changeProperty(path,"nil",true);dialog.dismiss();});dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{String literal=cornerRadiiLiteral(inputs);if(changeProperty(path,literal,false))dialog.dismiss();}catch(IllegalArgumentException e){inputs[0].setError(e.getMessage());}});});
        dialog.show();dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }
    /** 振动波形由两组等长数组组成，按相同下标配对。 */
    private String vibrationHelp(String path) {
        if (path.endsWith("vibration_effect.1") || path.contains("vibration_effect.1.")) {
            return "第一个数组：每段持续时长（毫秒）。与第二个数组同下标的强度配对，0 ms 表示跳过该段。";
        }
        if (path.endsWith("vibration_effect.2") || path.contains("vibration_effect.2.")) {
            return "第二个数组：每段振动强度（0～255）。0 表示不振动，255 表示最大强度；与第一个数组同下标的时长配对。";
        }
        return null;
    }
    private void editChoice(String path,LuaValue old,PaletteChoices choices){
        previewPath=path;cancelPreview();final int[] selected={choices.index(old)};
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(propertyTitle(path))
                .setSingleChoiceItems(choices.labels,selected[0],(d,index)->{selected[0]=index;((AlertDialog)d).getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);})
                .setNegativeButton("取消",null).setNeutralButton("清除设置",(d,w)->{changeProperty(path,"nil",true);})
                .setPositiveButton("应用",null).create();
        dialog.setOnShowListener(d->{
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(selected[0]>=0);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                if(selected[0]>=0){String literal=quote(choices.selectedValue(selected[0],old));if(changeProperty(path,literal,false))dialog.dismiss();}
            });
        });
        dialog.show();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }
    private void editScalar(String p,LuaValue old){
        previewPath=p;cancelPreview();LinearLayout box=column();LinearLayout live=column();final String[] selected={old.tojstring()};
        String vibrationNote = vibrationHelp(p);
        if (vibrationNote != null) text(box, vibrationNote);
        if(old.isboolean()){Switch toggle=new Switch(this);toggle.setText("启用");toggle.setChecked(old.toboolean());box.addView(toggle);toggle.setOnCheckedChangeListener((v,on)->{selected[0]=Boolean.toString(on);if(mode==1)temporaryPreview(live,p,selected[0]);});}
        else {String n=p.substring(p.lastIndexOf('.')+1);double start=old.todouble();boolean fractional=n.startsWith("scale_")||n.equals("line_spacing_multiplier")||n.equals("letter_spacing")||start!=Math.rint(start);double step=fractional?.01:1;double min=n.startsWith("translation_")||n.startsWith("offset_")||n.equals("letter_spacing")?-100:n.endsWith("entries")?-1:0;double max=p.contains("vibration_effect.2.")?255:n.endsWith("_time")||p.contains("vibration_effect.1.")?3000:n.startsWith("scale_")||n.equals("line_spacing_multiplier")?3:n.contains("height")||n.contains("width")?800:n.equals("text_size")?80:n.equals("column_count")?20:100;GlassFields.Field glassField=GlassFields.field(n);if(glassField!=null){min=glassField.min;max=glassField.max;step=glassField.step;fractional=step<1;}min=Math.min(min,start);max=Math.max(max,start);final boolean decimal=fractional;final String format=glassField==null?"%.2f":"%.3f";final double lo=min,hi=max,increment=Math.max(step,(max-min)/20000d);TextView number=ui.label(selected[0],20,ui.accent,true);box.addView(number);SeekBar seek=new SeekBar(this);seek.setMax(Math.max(1,(int)Math.ceil((max-min)/increment)));seek.setProgress((int)Math.round((start-min)/increment));box.addView(seek);text(box,"范围："+min+" ～ "+max);seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}public void onProgressChanged(SeekBar b,int progress,boolean user){if(!user)return;double v=Math.min(hi,lo+progress*increment);selected[0]=decimal?String.format(Locale.US,format,v):Long.toString(Math.round(v));number.setText(selected[0]);if(mode==1)temporaryPreview(live,p,selected[0]);}});}
        if(mode==1){box.addView(live);previewFocused(live);}new AlertDialog.Builder(this).setTitle(propertyTitle(p)).setView(wrap(box)).setNegativeButton("取消",null).setNeutralButton("清除设置",(d,w)->changeProperty(p,"nil",true)).setPositiveButton("应用",(d,w)->changeProperty(p,selected[0],false)).show();
    }
    private LuaValue inherited(String p,String field){String path=p+"."+field;if(mode==1&&palette==model&&paletteGroups!=null){PaletteGroupSnapshot.Field cached=paletteGroups.field(path);if(cached!=null)return cached.actual;}return previewResolver().value(path);}
    private int color(String p,int fallback){LuaValue v=value(palette,p);return v.type()==LuaValue.TNUMBER?(int)v.tolong():fallback;}
    private float metric(String p,String f,float fallback){LuaValue v=inherited(p,f);return v.type()==LuaValue.TNUMBER?(float)v.todouble():fallback;}
    private int tint(String p,String f,int fallback){LuaValue v=inherited(p,f);return v.type()==LuaValue.TNUMBER?(int)v.tolong():fallback;}
    private int size(String p,String f,int fallback,int cap){return dp(Math.max(0,Math.min(cap,metric(p,f,fallback))));}
    private void applyCornerRadii(GradientDrawable drawable,String style,int fallback){
        LuaValue radii=inherited(style,"corner_radii");float[] values=Style.readCornerRadii(radii,getResources().getDisplayMetrics().density);
        if(values!=null){drawable.setCornerRadii(values);return;}
        LuaValue radius=inherited(style,"corner_radius");if(radius.isnil())radius=inherited(style,"round_corner");
        drawable.setCornerRadius(dp((float)Math.max(0,Math.min(100,radius.isnumber()?radius.todouble():fallback))));
    }
    private TextView keyView(String label,String style){TextView t=style.equals("composition")?new com.osfans.trime.ui.RoundedLayout.Text(this):new TextView(this);iconLabel(t,label,style,18);t.setGravity(com.osfans.trime.theme.Style.parse(inherited(style,"gravity").optjstring("center"),17));t.setTextColor(tint(style,"text_color",Color.BLACK));t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,Math.max(1,Math.min(80,metric(style,"text_size",18))));GradientDrawable bg=new GradientDrawable();bg.setColor(tint(style,"background",Color.WHITE));applyCornerRadii(bg,style,0);bg.setStroke(size(style,"stroke_width",0,30),tint(style,"stroke_color",0));t.setBackground(bg);LuaValue image=inherited(style,"background");if(image.type()==LuaValue.TSTRING){loadBackground(t,image.tojstring());}t.setElevation(size(style,"elevation",0,40));if(Build.VERSION.SDK_INT>=28){t.setOutlineAmbientShadowColor(tint(style,"shadow_color",0));t.setOutlineSpotShadowColor(tint(style,"shadow_color",0));}t.setScaleX(Math.max(0,Math.min(3,metric(style,"scale_x",1))));t.setScaleY(Math.max(0,Math.min(3,metric(style,"scale_y",1))));t.setTranslationX(dp(metric(style,"translation_x",0)+metric(style,"offset_x",0)));t.setTranslationY(dp(metric(style,"translation_y",0)+metric(style,"offset_y",0)));t.setTranslationZ(dp(metric(style,"translation_z",0)));t.setPadding(size(style,"padding.left",0,40),size(style,"padding.top",0,40),size(style,"padding.right",0,40),size(style,"padding.bottom",0,40));LuaValue font=inherited(style,"font");if(font.istable())font=font.get(1);if(font.type()==LuaValue.TSTRING){try{loadFont(t,font.tojstring());}catch(Exception ignored){}}LuaValue show=inherited(style,"show");if(!show.isnil()&&!show.toboolean())t.setVisibility(View.INVISIBLE);return t;}
    // KeyView.initView sets text size, font, padding and gravity once. applyStateAnimation
    // changes only background, colors and transforms; ImageSpan is not rebuilt on press.
    private void previewBackground(View v,String style,int fallback){
        GradientDrawable bg=new GradientDrawable();bg.setColor(tint(style,"background",fallback));
        applyCornerRadii(bg,style,0);bg.setStroke(size(style,"stroke_width",0,30),tint(style,"stroke_color",0));v.setBackground(bg);
        LuaValue image=inherited(style,"background");if(image.type()==LuaValue.TSTRING)loadBackground(v,image.tojstring());
    }
    private TextView buttonFace(String label,String style,boolean pressed){
        TextView t=new TextView(this);String state=pressed?style+".pressed":style;
        iconLabel(t,label,style,18);t.setSingleLine(true);t.setIncludeFontPadding(false);
        t.setGravity(com.osfans.trime.theme.Style.parse(inherited(style,"gravity").optjstring("center"),android.view.Gravity.CENTER));
        t.setTextColor(tint(state,"text_color",Color.BLACK));t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,Math.max(1,Math.min(80,metric(style,"text_size",18))));
        if(glassEnabled(style)&&inherited(state,"background").type()==LuaValue.TSTRING){
            GradientDrawable fallback=new GradientDrawable();fallback.setColor(Color.TRANSPARENT);applyCornerRadii(fallback,state,0);t.setBackground(fallback);
        }else previewBackground(t,state,Color.WHITE);t.setElevation(size(style,"elevation",0,40));
        if(Build.VERSION.SDK_INT>=28){int shadow=tint(style,"shadow_color",0),active=tint(state,"shadow_color",0);if(pressed&&shadow!=0&&active!=0)shadow=active;t.setOutlineAmbientShadowColor(shadow);t.setOutlineSpotShadowColor(shadow);}
        t.setPadding(size(style,"padding.left",0,40),size(style,"padding.top",0,40),size(style,"padding.right",0,40),size(style,"padding.bottom",0,40));
        LuaValue font=inherited(style,"font");if(font.isnil())font=value(palette,"keyboard.font");if(font.istable())font=font.get(1);if(font.type()==LuaValue.TSTRING)loadFont(t,font.tojstring());
        t.setTranslationX(dp(metric(style,"offset_x",0)+(pressed?metric(state,"translation_x",0):0)));t.setTranslationY(dp(metric(style,"offset_y",0)+(pressed?metric(state,"translation_y",0):0)));
        if(pressed){t.setScaleX(Math.max(0,Math.min(3,metric(state,"scale_x",1))));t.setScaleY(Math.max(0,Math.min(3,metric(state,"scale_y",1))));t.setTranslationZ(dp(metric(state,"translation_z",0)));}
        return t;
    }
    private TextView popupFace(String label,String style){
        String p=style+".preview";TextView t=inherited(p,"glass_preview").optboolean(false)
                ?new LiquidGlassFrameLayout.GlassPreview(this,GlassFields.style(previewResolver(),p)):new TextView(this);iconLabel(t,label,style,18);
        t.setGravity(android.view.Gravity.CENTER);t.setTextColor(tint(p,"text_color",Color.BLACK));t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,Math.max(1,Math.min(80,metric(p,"text_size",18))));
        previewBackground(t,p,Color.WHITE);t.setElevation(size(p,"elevation",0,40));
        if(Build.VERSION.SDK_INT>=28){int shadow=tint(p,"shadow_color",0);t.setOutlineAmbientShadowColor(shadow);t.setOutlineSpotShadowColor(shadow);}
        t.setScaleX(Math.max(0,Math.min(3,metric(p,"scale_x",1))));t.setScaleY(Math.max(0,Math.min(3,metric(p,"scale_y",1))));return t;
    }
    private void previewMask(FrameLayout key,String style){
        String p=style+".pressed.mask";if(!inherited(p,"show").optboolean(true))return;
        // mask is rendered only by a KeyView inside KeyboardView. Show configured masks
        // rather than inventing an overlay for toolbar and candidate buttons.
        if(!configured(style+".pressed","mask"))return;
        View v=new View(this);previewBackground(v,p,0x33000000);
        int w=inherited(p,"width").isnil()?-1:size(p,"width",48,400),h=inherited(p,"height").isnil()?-1:size(p,"height",48,400);
        key.addView(v,new FrameLayout.LayoutParams(w,h,android.view.Gravity.CENTER));v.setScaleX(metric(p,"scale_x",1));v.setScaleY(metric(p,"scale_y",1));v.setTranslationX(dp(metric(p,"translation_x",0)));v.setTranslationY(dp(metric(p,"translation_y",0)));
        float maskZ=dp(metric(p,"translation_z",0));
        // Keep the preview host above neighboring keys while applying the
        // mask Z only to the mask child. Otherwise a negative mask Z also
        // lowers the popup preview hosted by this same key container.
        v.setTranslationZ(maskZ);
        key.setTranslationZ(dp(32)+Math.max(0f,maskZ));
    }
    private boolean inGroup(String p,String group){return p.equals(group)||p.startsWith(group+".");}
    private String previewStyle(String p){int i=p.indexOf(".preview");return i<0?null:p.substring(0,i);}
    private boolean configured(String style,String child){return previewResolver().hasRaw(style,child);}
    private TextView hintLabel(String label,String style,int gravity,boolean pressed){
        TextView t=style.endsWith(".hint.left")||style.endsWith(".hint.right")?new TextView(this):new com.osfans.trime.keyboard.TightTextView(this);
        t.setIncludeFontPadding(true);String colorStyle=pressed?style+".pressed":style;
        int textColor=tint(colorStyle,"text_color",Color.BLACK);
        float textSize=Math.max(1,Math.min(80,metric(style,"text_size",8)));
        setIcon(t,label,tint(style,"text_color",Color.BLACK),Math.max(1,dp(Math.max(1,metric(style,"text_size",18)))));t.setSingleLine(true);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,textSize);
        t.setTextColor(textColor);
        t.setGravity(gravity);t.setTranslationX(dp(metric(style,"offset_x",0)));t.setTranslationY(dp(metric(style,"offset_y",0)));
        LuaValue font=inherited(style,"font");if(font.isnil())font=value(palette,"keyboard.font");if(font.istable())font=font.get(1);
        if(font.type()==LuaValue.TSTRING)try{loadFont(t,font.tojstring());}catch(Exception ignored){}
        return t;
    }
    private void addSampleHint(FrameLayout key,String label,String style,int gravity,boolean pressed,boolean customGravity){
        LuaValue show=inherited(style,"show");if(!show.isnil()&&!show.toboolean())return;
        if(customGravity)gravity=com.osfans.trime.theme.Style.parse(inherited(style,"gravity").optjstring(""),gravity);
        TextView hint=hintLabel(label,style,gravity,pressed);
        // The key face has elevation/translationZ; drawing order alone is insufficient.
        View face=key.getChildAt(0);
        hint.setTranslationZ(Math.max(0,face.getZ())+dp(1));
        key.addView(hint,new FrameLayout.LayoutParams(-2,-2,gravity));
    }
    /** 复用真实玻璃容器。普通配色保持原来的 TextView 背景与布局。 */
    private boolean glassEnabled(String style){return inherited(style,"liquid_glass").optboolean(false);}
    private FrameLayout glassFace(String style,boolean pressed,View content,boolean highlightOnly){
        FrameLayout frame;
        {
            LiquidGlassFrameLayout glass=new LiquidGlassFrameLayout(this);
            glass.configure(GlassFields.style(previewResolver(),style));glass.setHighlightOnly(highlightOnly);
            if(!highlightOnly||pressed){
                glass.setBackground(content.getBackground());
                LuaValue image=inherited(pressed?style+".pressed":style,"background");
                if(image.type()==LuaValue.TSTRING&&!style.equals("candidate.glass_item"))loadBackground(glass,image.tojstring());
            }
            content.setBackground(null);
            glass.setSelected(pressed&&highlightOnly);glass.setGlassPressed(pressed);
            glass.setOnTouchListener((v,e)->{
                switch(e.getActionMasked()){
                    case android.view.MotionEvent.ACTION_DOWN:glass.setGlassHotspot(e.getX(),e.getY());glass.setGlassPressed(true);return true;
                    case android.view.MotionEvent.ACTION_MOVE:glass.setGlassHotspot(e.getX(),e.getY());return true;
                    case android.view.MotionEvent.ACTION_UP:glass.setGlassPressed(pressed);glass.performClick();return true;
                    case android.view.MotionEvent.ACTION_CANCEL:glass.setGlassPressed(pressed);return true;
                    default:return true;
                }
            });frame=glass;
        }
        frame.setClipChildren(false);frame.setClipToPadding(false);
        frame.addView(content,new FrameLayout.LayoutParams(-1,-1));return frame;
    }
    private final java.util.WeakHashMap<View,Boolean> sharedPreviewRoots=new java.util.WeakHashMap<>();
    private boolean hasSharedPreviewParent(View view){
        for(View v=view;v!=null;v=v.getParent() instanceof View?(View)v.getParent():null)
            if(sharedPreviewRoots.containsKey(v))return true;
        return false;
    }
    private void markBackdrop(View view,String style){if(!sharedPreviewRoots.containsKey(view))LiquidGlassFrameLayout.configureBackdrop(view,GlassFields.style(previewResolver(),style));}
    /** 栏底板可选择折射；未启用时仍为子项提供独立背景坐标系。 */
    private void addBarBackdrop(LinearLayout parent,LinearLayout row,String style,LinearLayout.LayoutParams lp,int fallback){
        if(glassEnabled(style)){
            LiquidGlassFrameLayout glass=new LiquidGlassFrameLayout(this);glass.configure(GlassFields.style(previewResolver(),style));glass.setBackdropPanel(true);
            if(!sharedPreviewEnabled())previewBackground(glass,style,fallback);
            else if(!hasSharedPreviewParent(parent))sharedPreviewBackground(glass);
            markBackdrop(glass,style);row.setBackground(null);
            glass.setElevation(row.getElevation());row.setElevation(0);glass.addView(row,new FrameLayout.LayoutParams(-1,-1));parent.addView(glass,lp);
        }else{if(!sharedPreviewEnabled())previewBackground(row,style,fallback);else if(!hasSharedPreviewParent(parent))sharedPreviewBackground(row);parent.addView(row,lp);markBackdrop(row,style);}
    }
    private View barButton(String label,String style,boolean pressed,int minimum){
        TextView face=buttonFace(label,style,pressed);face.setMinimumWidth(minimum);
        if(!glassEnabled(style))return face;
        FrameLayout glass=glassFace(style,pressed,face,inherited(style,"glass_highlight_only").optboolean(false));glass.setMinimumWidth(minimum);
        face.getLayoutParams().width=-2;return glass;
    }
    // Each sample uses one kind of hint so their positions never obscure one another.
    private FrameLayout decoratedKey(String label,String style,int kind,boolean pressed,boolean draftHint){
        TextView face=buttonFace(label,style,pressed);
        FrameLayout key;if(glassEnabled(style))key=glassFace(style,pressed,face,inherited(style,"glass_highlight_only").optboolean(false));
        else{key=new FrameLayout(this);key.setClipChildren(false);key.setClipToPadding(false);key.addView(face,new FrameLayout.LayoutParams(-1,-1));}
        int top=android.view.Gravity.TOP|android.view.Gravity.CENTER_HORIZONTAL,bottom=android.view.Gravity.BOTTOM|android.view.Gravity.CENTER_HORIZONTAL;
        if(kind==1&&(draftHint||configured(style,"long_click")))addSampleHint(key,"1",style+".long_click",top,pressed,true);
        if(kind==2&&(draftHint||configured(style,"hint")))addSampleHint(key,"注",style+".hint",bottom,pressed,true);
        if(kind==3){String h=style+".hint";String[] dirs={"up","down","left","right"};String[] labels={"↑","↓","←","→"};int[] grav={top,bottom,android.view.Gravity.LEFT|android.view.Gravity.CENTER_VERTICAL,android.view.Gravity.RIGHT|android.view.Gravity.CENTER_VERTICAL};for(int i=0;i<4;i++)if(draftHint||configured(h,dirs[i]))addSampleHint(key,labels[i],h+"."+dirs[i],grav[i],pressed,false);}
        if(pressed&&PaletteCapabilities.keyboardEffects(style))previewMask(key,style);
        return key;
    }
    private void addKeyboardKey(LinearLayout row,String label,String style,int kind,boolean pressed,boolean popup){
        addKeyboardKey(row,label,style,kind,pressed,popup,false);
    }
    private void addKeyboardKey(LinearLayout row,String label,String style,int kind,boolean pressed,boolean popup,boolean draftHint){
        int height=Math.max(dp(24),size("keyboard","height",240,600)/4);
        FrameLayout key=decoratedKey(label,style,kind,pressed,draftHint);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,height,1);lp.setMargins(size(style,"margins.left",1,24),size(style,"margins.top",2,24),size(style,"margins.right",1,24),size(style,"margins.bottom",2,24));row.addView(key,lp);
        if(popup&&configured(style,"preview")){
            String p=style+".preview";TextView bubble=popupFace(label,style);bubble.setGravity(android.view.Gravity.CENTER);bubble.setPadding(0,0,0,0);bubble.setTranslationX(0);bubble.setTranslationZ(Math.max(dp(24),key.getChildAt(0).getZ()+dp(2)));
            int w=inherited(p,"width").isnil()?-1:Math.max(1,size(p,"width",64,240));int h=inherited(p,"height").isnil()?height:Math.max(1,size(p,"height",64,240));
            key.addView(bubble,new FrameLayout.LayoutParams(w,h,android.view.Gravity.CENTER));bubble.setTranslationY(-h*bubble.getScaleY()*1.01f);bubble.setVisibility(View.VISIBLE);
            key.setOnClickListener(v->bubble.setVisibility(bubble.getVisibility()==View.VISIBLE?View.INVISIBLE:View.VISIBLE));key.setContentDescription("按键弹出提示，点击切换");key.setElevation(dp(25));
            row.setElevation(dp(25));
        }
    }
    private LinearLayout sampleKeyboardContainer(LinearLayout parent){
        LinearLayout keyboard=column();keyboard.setPadding(dp(3),dp(3),dp(3),dp(3));if(!sharedPreviewEnabled())applyKeyboardBackground(keyboard,mode==1?"keyboard":model.get("style").optjstring("keyboard"),0xffdddddd);else if(!hasSharedPreviewParent(parent))sharedPreviewBackground(keyboard);markBackdrop(keyboard,mode==1?"keyboard":model.get("style").optjstring("keyboard"));keyboard.setClipChildren(false);keyboard.setClipToPadding(false);parent.addView(keyboard);return keyboard;
    }
    private void sampleKeyboardRow(LinearLayout keyboard,String letters,String style,boolean popupOnly){
        LinearLayout row=new LinearLayout(this);row.setClipChildren(false);row.setClipToPadding(false);keyboard.addView(row);
        for(char c:letters.toCharArray()){int kind=c=='Q'?1:c=='W'?2:c=='E'?3:0;addKeyboardKey(row,String.valueOf(c),popupOnly&&c=='G'?style:"key",kind,c=='G',c=='G');}
    }
    private void finishSampleKeyboard(LinearLayout parent,LinearLayout keyboard,String style,boolean popupOnly){
        LinearLayout row=new LinearLayout(this);keyboard.addView(row);sample(row,"123","functional");sample(row,"空格","space");sample(row,"回车","enter");
        if(!popupOnly){StringBuilder missing=new StringBuilder();if(!configured("key","hint"))missing.append("单助记 ");for(String dir:new String[]{"up","down","left","right"})if(!configured("key.hint",dir))missing.append(propertyTitle(dir)).append("助记 ");if(missing.length()>0)text(parent,"未配置："+missing+"（可在对应属性中预览并添加）");}
        if(popupOnly&&!configured(style,"preview"))text(parent,"当前样式未启用弹出提示，设置 Preview 属性后显示。");
    }
    private void keyboardSample(LinearLayout parent,String style,boolean popupOnly){
        LinearLayout keyboard=sampleKeyboardContainer(parent);
        for(String letters:new String[]{"QWERTYUIOP","ASDFGHJKL","ZXCVBNM"})sampleKeyboardRow(keyboard,letters,style,popupOnly);
        finishSampleKeyboard(parent,keyboard,style,popupOnly);
    }
    private void popupSample(LinearLayout parent,String style,String label){keyboardSample(parent,style,true);}
    private boolean hintFocus(LinearLayout parent,String path){
        String[] parts=path.split("\\.");String style="";
        for(int i=0;i<parts.length;i++){
            String part=parts[i];if(part.equals("hint")||part.equals("long_click")){
                if(style.isEmpty())return false;
                if(style.endsWith(".pressed"))style=style.substring(0,style.length()-8);
                int kind=part.equals("long_click")?1:2;
                if(kind==2&&i+1<parts.length&&Arrays.asList("up","down","left","right").contains(parts[i+1]))kind=3;
                LinearLayout row=new LinearLayout(this);parent.addView(row);addKeyboardKey(row,"A",style,kind,false,false,true);addKeyboardKey(row,"A",style,kind,true,false,true);
                if(kind==3){StringBuilder missing=new StringBuilder();for(String dir:new String[]{"up","down","left","right"})if(!configured(style+".hint",dir)){if(missing.length()>0)missing.append("、");missing.append(propertyTitle(dir));}if(missing.length()>0)text(parent,"未定义方向："+missing+"（仅显示编辑示例，实际键盘不显示未定义方向）");}
                else if(!configured(style,part))text(parent,"当前样式未定义该助记，以下为添加属性后的编辑示例。");
                if(kind!=3&&!inherited(style+"."+part,"show").optboolean(true))text(parent,"当前助记已关闭（show=false）");
                text(parent,"左：正常状态　右：按下状态");return true;
            }
            style=style.isEmpty()?part:style+"."+part;
        }return false;
    }
    private void toolbarSample(LinearLayout parent){
        text(parent,"工具栏 · 收起键盘");
        int h=Math.max(dp(20),size("candidate","height",42,180));
        LinearLayout row=new LinearLayout(this);row.setGravity(android.view.Gravity.CENTER_VERTICAL);addBarBackdrop(parent,row,"toolbar",new LinearLayout.LayoutParams(-1,h),color("candidate.background",Color.LTGRAY));
        HorizontalScrollView keyScroll=new HorizontalScrollView(this);keyScroll.setHorizontalScrollBarEnabled(false);row.addView(keyScroll,new LinearLayout.LayoutParams(0,h,1));
        LinearLayout items=new LinearLayout(this);keyScroll.addView(items,new FrameLayout.LayoutParams(-2,-1));
        LuaValue toolbarKeys=styleButtons(StyleButtonLists.TOOLBAR);
        if(toolbarKeys.istable()){
            for(int i=1;i<=Math.min(toolbarKeys.length(),24);i++){
                LuaValue entry=toolbarKeys.get(i);String label=styleButtonLabel(StyleButtonLists.TOOLBAR,entry);
                boolean eventKey=entry.istable()&&!entry.get("options").istable()&&!entry.get("click").isnil();
                String keyStyle=entry.istable()&&!entry.get("options").istable()?entry.get("style").optjstring("toolbar.key"):"toolbar.key";
                if(!value(palette,keyStyle).istable())keyStyle="toolbar.key";
                FrameLayout face=new FrameLayout(this);face.setMinimumWidth(h);face.setClipChildren(false);face.setClipToPadding(false);
                View labelView=barButton(label,keyStyle,false,h);face.addView(labelView,new FrameLayout.LayoutParams(-2,-1));
                if(eventKey)actualHints(face,entry,keyStyle);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,h);lp.setMargins(size(keyStyle,"margins.left",0,40),size(keyStyle,"margins.top",0,40),size(keyStyle,"margins.right",0,40),size(keyStyle,"margins.bottom",0,40));items.addView(face,lp);
            }
        }
        LuaValue hide=new PaletteResolver(palette).value("toolbar.hide");String label=hide.istable()?hide.get("text").optjstring("▽"):hide.optjstring("▽");
        String path=hide.istable()?"toolbar.hide":"toolbar.key";
        View normal=barButton(label,path,false,h);normal.setMinimumWidth(h);normal.setContentDescription("收起键盘（预览）");row.addView(normal,new LinearLayout.LayoutParams(-2,h));
        final View pressedSample=barButton(label,path,true,h);
        normal.setOnClickListener(v->{int index=row.indexOfChild(v);View pressed=pressedSample;pressed.setMinimumWidth(h);row.removeView(v);row.addView(pressed,index,new LinearLayout.LayoutParams(-2,h));pressed.postDelayed(()->{if(pressed.getParent()==row){row.removeView(pressed);row.addView(normal,index,new LinearLayout.LayoutParams(-2,h));}},350);});
        if(previewPath.startsWith("toolbar.hide.pressed")){View pressed=pressedSample;pressed.setMinimumWidth(h);row.removeView(normal);row.addView(pressed,new LinearLayout.LayoutParams(-2,h));}
    }
    private void appendCompositionSpan(TextView window,android.text.SpannableStringBuilder out,String s,String path,boolean highlight){
        if(s.isEmpty())return;int start=out.length();out.append(s);int end=out.length();int flags=android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        out.setSpan(new android.text.style.ForegroundColorSpan(tint(path,"text_color",Color.BLACK)),start,end,flags);
        out.setSpan(new android.text.style.AbsoluteSizeSpan(Math.max(1,dp(metric(path.equals("composition.key.pressed.hint")?"composition.key.hint":path,"text_size",18)))),start,end,flags);
        if(highlight)out.setSpan(new android.text.style.BackgroundColorSpan(tint(path,"background",Color.LTGRAY)),start,end,flags);
        if(path.equals("composition.key")||path.startsWith("composition.key.")){
            File dir=previewStyleDir();android.content.res.Resources res=getResources();int color=tint(path,"text_color",Color.BLACK),pixels=Math.max(1,dp(metric(path.equals("composition.key.pressed.hint")?"composition.key.hint":path,"text_size",18)));
            resource(()->previewIcons.span(res,dir,s,color,pixels),span->{if(span instanceof android.text.Spanned){android.text.Spanned sp=(android.text.Spanned)span;for(android.text.style.ImageSpan image:sp.getSpans(0,sp.length(),android.text.style.ImageSpan.class))out.setSpan(image,start+sp.getSpanStart(image),start+sp.getSpanEnd(image),flags);window.setText(out);}});
        }
    }
    private String formatSample(LuaValue format,String sample){if(format.isnil())return "";try{return String.format(Locale.ROOT,format.tojstring(),sample);}catch(Exception e){return sample;}}
    private void applyCompositionAlignment(TextView window,android.text.SpannableStringBuilder out,LuaValue component,int start){
        String value=component.get("align").optjstring("");android.text.Layout.Alignment alignment;
        switch(value){case "center":alignment=android.text.Layout.Alignment.ALIGN_CENTER;break;case "right":case "opposite":alignment=android.text.Layout.Alignment.ALIGN_OPPOSITE;break;case "left":case "normal":alignment=android.text.Layout.Alignment.ALIGN_NORMAL;break;default:return;}
        if(out.length()>start)out.setSpan(new android.text.style.AlignmentSpan.Standard(alignment),start,out.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    private void compositionSample(LinearLayout parent){compositionSample(parent,false);}
    private void compositionSample(LinearLayout parent,boolean compact){
        if(!compact)text(parent,"Composition · 悬浮预编辑窗口");
        LuaValue style=new PaletteResolver(palette).value("composition"); if(!style.istable())style=new org.luaj.LuaTable();
        if(!style.get("show").optboolean(true)){if(!compact)text(parent,"悬浮窗口已关闭");return;}
        TextView window=keyView("","composition");window.setGravity(android.view.Gravity.START|android.view.Gravity.TOP);
        ((com.osfans.trime.ui.RoundedLayout.Text)window).roundedClip().configure(new Style(style));
        if(value(palette,"composition.background").type()!=LuaValue.TSTRING){GradientDrawable bg=new GradientDrawable();bg.setColor(tint("composition","background",Color.WHITE));applyCornerRadii(bg,"composition",8);bg.setStroke(size("composition","border",0,30),tint("composition","stroke_color",0));window.setBackground(bg);}
        window.setMinWidth(size("composition","min_width",40,600));window.setMaxWidth(Math.max(dp(1),size("composition","max_width",230,800)));window.setMinHeight(size("composition","min_height",0,600));window.setMaxHeight(Math.max(dp(1),size("composition","max_height",400,800)));
        float multiplier=metric("composition","line_spacing_multiplier",1);window.setLineSpacing(metric("composition","line_spacing",0),multiplier>0?multiplier:1);
        android.text.SpannableStringBuilder out=new android.text.SpannableStringBuilder();LuaValue components=value(palette,"composition.window");int remaining=compact?1:Integer.MAX_VALUE;ArrayList<String> conditionalButtons=new ArrayList<>();
        if(components.istable())for(int i=1;i<=Math.min(components.length(),32);i++){
            LuaValue c=components.get(i);if(!c.istable())continue;int componentStart=out.length();String type=CompositionWindowLists.type(c);
            if(type.equals(CompositionWindowLists.MOVE)){
                out.append(c.get("start").optjstring(""));appendCompositionSpan(window,out,c.get("move").tojstring(),"composition.key",false);out.append(c.get("end").optjstring(""));
            }else if(type.equals(CompositionWindowLists.PREEDIT)){
                out.append(c.get("start").optjstring(""));appendCompositionSpan(window,out,"ni ","composition",false);appendCompositionSpan(window,out,"hao","composition.pressed",true);out.append(c.get("end").optjstring(""));window.setLetterSpacing((float)c.get("letter_spacing").optdouble(0));
            }else if(type.equals(CompositionWindowLists.CANDIDATES)){
                String[] words={"你好世界欢迎使用输入法","输入法主题实时编辑体验","配色实时预览与键盘编辑","键盘编辑"};int count=(int)metric("composition","max_entries",-1);if(count<0)count=words.length;count=Math.min(count,remaining);int max=(int)metric("composition","max_length",10),min=(int)metric("composition","min_length",0),sticky=(int)metric("composition","sticky_lines",0),line=0,shown=0;
                for(int j=0;j<words.length&&shown<count;j++){
                    String word=compact&&min<=2&&j==0?"你好":words[j];if(word.length()<min){if(style.get("all_phrases").optboolean(false))continue;break;}
                    String separator=shown==0?c.get("start").optjstring("\n"):((shown<=sticky||(max>0&&line+word.length()>max))?"\n":c.get("sep").optjstring(" "));out.append(separator);if(separator.contains("\n"))line=0;
                    boolean selected=shown==0&&style.get("use_cursor").optboolean(true);
                    appendCompositionSpan(window,out,formatSample(c.get("label"),Integer.toString(j+1)),selected?"composition.key.pressed.hint":"composition.key.hint",false);
                    appendCompositionSpan(window,out,formatSample(c.get("candidate"),word),selected?"candidate.pressed":"candidate",selected);
                    appendCompositionSpan(window,out,formatSample(c.get("comment"),"ni hao"),selected?"candidate.comment.pressed":"candidate.comment",false);line+=word.length();shown++;
                }
                remaining-=shown;out.append(c.get("end").optjstring(""));
            }else if(type.equals(CompositionWindowLists.BUTTON)){
                out.append(c.get("start").optjstring(""));String label=c.get("label").optjstring("");if(label.isEmpty())label=eventLabel(c.get("click"));
                appendCompositionSpan(window,out,label,"composition.key",false);out.append(c.get("end").optjstring(""));
                String when=c.get("when").optjstring("");if(!when.isEmpty())conditionalButtons.add(label+" · "+(when.equals("paging")?"翻页时显示":when.equals("has_menu")?"有方案菜单时显示":when));
            }else{
                out.append("［未知悬浮组件］");
            }
            applyCompositionAlignment(window,out,c,componentStart);
        }else{
            appendCompositionSpan(window,out,"ni ","composition",false);appendCompositionSpan(window,out,"hao","composition.pressed",true);out.append("\n");appendCompositionSpan(window,out,"1. 你好 ","candidate.pressed",true);if(!compact)appendCompositionSpan(window,out,"2. 世界","candidate",false);
        }
        window.setText(out);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);String pos=style.get("position").optjstring("fixed");lp.gravity=pos.contains("right")?android.view.Gravity.RIGHT:android.view.Gravity.LEFT;int spacing=compact?Math.min(dp(2),size("composition","spacing",1,80)):size("composition","spacing",1,80);lp.setMargins(0,spacing,0,spacing);parent.addView(window,lp);
        if(!conditionalButtons.isEmpty()){TextView conditions=ui.label("条件按钮："+String.join("、",conditionalButtons),12,ui.muted,false);parent.addView(conditions);}
    }
    private boolean buttonFocus(LinearLayout parent,String path){
        String style=PaletteCapabilities.buttonOwner(path);
        if(style==null)return false;
        if(path.contains(".hint.")||path.contains(".long_click.")&&!path.contains("sound_")&&!path.contains("vibration_"))return hintFocus(parent,path);
        String label=style.equals("toolbar.hide")||style.equals("candidate.key")?inherited(style,"text").optjstring("▽"):style.equals("space")?"空格":style.startsWith("candidate.expanded")?"△":"Aa";
        text(parent,"左：正常状态　右：按下状态");LinearLayout row=new LinearLayout(this);parent.addView(row);String backdrop=style.startsWith("toolbar.")?"toolbar":style.startsWith("candidate.expanded.")?"candidate.expanded":style.startsWith("candidate.")?"candidate":style.startsWith("symbol.")?"symbol":style.startsWith("clipboard.")?"clipboard":"keyboard";
        if(sharedPreviewEnabled())sharedPreviewBackground(row);else if(backdrop.equals("keyboard"))applyKeyboardBackground(row,backdrop,0xffdddddd);else previewBackground(row,backdrop,0xffdddddd);markBackdrop(row,backdrop);
        int h=Math.max(dp(30),size("candidate","height",42,180));
        for(boolean pressed:new boolean[]{false,true}){FrameLayout key=decoratedKey(label,style,0,pressed,false);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,h,1);lp.setMargins(dp(2),dp(2),dp(2),dp(2));row.addView(key,lp);}return true;
    }
    /** 时长编辑使用可反复触发的样例，参数在构建时读取，避免临时预览表恢复后取错值。 */
    private boolean animationSample(LinearLayout parent) {
        int dot = previewPath.lastIndexOf('.');
        if (dot < 0) return false;
        String field = previewPath.substring(dot + 1);
        if (!GlassFields.ANIMATION.containsKey(field)) return false;
        String path = previewPath.substring(0, dot);
        boolean popup = field.equals("animation_duration") && path.endsWith(".preview");
        if (field.equals("animation_duration") && !popup) return false;
        String style = popup ? path.substring(0, path.length() - 8) : path;
        boolean candidate = style.endsWith(".glass_item");
        boolean glass = candidate ? glassEnabled(style.substring(0, style.length() - 11)) : glassEnabled(style);
        int press = animationDuration(style, "press_animation_duration", glass ? 120 : 50);
        int release = animationDuration(style, "release_animation_duration", glass ? 340 : 50);
        text(parent, popup ? "点击按键重播弹出动画" : "点击按键切换按下 / 松开状态");
        FrameLayout panel = new FrameLayout(this);
        panel.setClipChildren(false); panel.setClipToPadding(false);
        parent.addView(panel, new LinearLayout.LayoutParams(-1, dp(220)));
        if (sharedPreviewEnabled()) sharedPreviewBackground(panel);
        else if (candidate) previewBackground(panel, style.substring(0, style.length() - 11), Color.LTGRAY);
        else applyKeyboardBackground(panel, "keyboard", Color.LTGRAY);
        markBackdrop(panel, candidate ? style.substring(0, style.length() - 11) : "keyboard");
        FrameLayout host = new FrameLayout(this);
        host.setClipChildren(false); host.setClipToPadding(false);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(dp(72), dp(54), android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
        hp.bottomMargin = dp(12); panel.addView(host, hp);
        TextView normal = buttonFace(candidate ? "你好" : "G", style, false);
        FrameLayout face;
        if (glass) {
            face = glassFace(style, false, normal, inherited(style,"glass_highlight_only").optboolean(candidate));
            face.setOnTouchListener(null);
        } else {
            face = new FrameLayout(this);
            face.addView(normal, new FrameLayout.LayoutParams(-1,-1));
        }
        host.addView(face,new FrameLayout.LayoutParams(-1,-1));
        final float sx = metric(style+".pressed","scale_x",1), sy = metric(style+".pressed","scale_y",1);
        final float tx = dp(metric(style+".pressed","translation_x",0)), ty = dp(metric(style+".pressed","translation_y",0)), tz = dp(metric(style+".pressed","translation_z",0));
        final int normalColor = normal.getCurrentTextColor(), pressedColor = tint(style+".pressed","text_color",normalColor);
        final TextView pressedFace = glass ? null : buttonFace(candidate ? "你好" : "G",style,true);
        if (pressedFace != null) {
            pressedFace.setScaleX(1); pressedFace.setScaleY(1);
            pressedFace.setTranslationX(normal.getTranslationX()); pressedFace.setTranslationY(normal.getTranslationY()); pressedFace.setTranslationZ(0);
            pressedFace.setAlpha(0); face.addView(pressedFace,new FrameLayout.LayoutParams(-1,-1));
        }
        final androidx.interpolator.view.animation.FastOutSlowInInterpolator easing = new androidx.interpolator.view.animation.FastOutSlowInInterpolator();
        if (popup) {
            if (!configured(style,"preview")) { text(parent,"当前样式尚未启用按键预览。"); return true; }
            TextView bubble = popupFace("G",style);
            int w = inherited(path,"width").isnil()?dp(72):Math.max(1,size(path,"width",64,240));
            int h = inherited(path,"height").isnil()?dp(54):Math.max(1,size(path,"height",64,240));
            float bx=bubble.getScaleX(), by=bubble.getScaleY();
            int duration=animationDuration(path,"animation_duration",100);
            host.addView(bubble,new FrameLayout.LayoutParams(w,h,android.view.Gravity.CENTER));
            bubble.setVisibility(View.INVISIBLE); bubble.setTranslationZ(dp(24));
            face.setOnClickListener(v->{
                bubble.animate().cancel(); bubble.setVisibility(View.VISIBLE);
                bubble.setAlpha(0); bubble.setScaleX(.5f); bubble.setScaleY(.5f); bubble.setTranslationY(0);
                bubble.animate().scaleX(bx).scaleY(by).translationY(-h*by*1.01f).alpha(1)
                    .setDuration(duration).setInterpolator(easing).setUpdateListener(a->bubble.invalidate()).start();
            });
        } else {
            int transformPress=animationDuration(style,"press_animation_duration",50);
            int transformRelease=animationDuration(style,"release_animation_duration",50);
            face.setOnClickListener(v->{
                boolean active=!face.isSelected(); face.setSelected(active);
                int duration=active?transformPress:transformRelease;
                if(face instanceof LiquidGlassFrameLayout) {
                    // 复用实际玻璃渲染器及其按压、回弹动画。
                    ((LiquidGlassFrameLayout)face).setGlassPressed(active);
                }
                face.animate().scaleX(active?sx:1).scaleY(active?sy:1).translationX(active?tx:0)
                    .translationY(active?ty:0).translationZ(active?tz:0).setDuration(duration).setInterpolator(easing).start();
                normal.setTextColor(active?pressedColor:normalColor);
                if(pressedFace!=null)pressedFace.animate().alpha(active?1:0).setDuration(duration).setInterpolator(easing).start();
            });
            text(parent,"按下 "+press+" ms / 松开 "+release+" ms"+(glass?"（玻璃曲面）":""));
        }
        return true;
    }
    private int animationDuration(String style,String field,int fallback) {
        return com.osfans.trime.theme.Style.normalizeAnimationDuration(metric(style,field,fallback),fallback);
    }
    private void previewFocused(LinearLayout l){if(previewPath.startsWith("composition.background_blur")){text(l,"仅模糊悬浮预编辑与云候选窗口下方的应用区域，随窗口移动和大小变化；需使用透明或半透明背景。Android 12 以下或系统关闭模糊时使用回退底色，实际效果需在输入法中查看。");compositionSample(l);return;}if(previewPath.startsWith("background_blur")){text(l,"模糊范围为整个键盘根区域，实际效果需在输入法中查看。候选栏、键盘或共享背景如果不透明，会遮住透视效果；Android 12 以下或系统关闭模糊时使用回退底色。");previewKeyboardOverview(l);return;}if(inGroup(previewPath,"menu")){menuSample(l);return;}if(animationSample(l))return;if(inGroup(previewPath,"symbol.tool_bar")||inGroup(previewPath,"clipboard.tool_bar")){if(buttonFocus(l,previewPath))return;styleButtonPreview(l,previewPath.startsWith("symbol")?"symbol.tool_bar.keys":"clipboard.tool_bar.keys");return;}String popup=previewStyle(previewPath);if(popup!=null){popupSample(l,popup,popup.equals("space")?"空格":"G");return;}if(inGroup(previewPath,"toolbar")){if(previewPath.startsWith("toolbar.key.")||previewPath.startsWith("toolbar.hide.")){if(buttonFocus(l,previewPath))return;}toolbarSample(l);return;}if(inGroup(previewPath,"candidate")&&!inGroup(previewPath,"candidate.expanded")){if(previewPath.startsWith("candidate.key.")&&buttonFocus(l,previewPath))return;candidateBarSample(l);return;}if(previewPath.startsWith("key.glass_")||previewPath.equals("key.liquid_glass")){keyboardSample(l,"key",false);return;}if(buttonFocus(l,previewPath))return;if(inGroup(previewPath,"symbol")||inGroup(previewPath,"clipboard")){extraPanelSample(l,inGroup(previewPath,"symbol")?"symbol":"clipboard");return;}if(inGroup(previewPath,"candidate.expanded")){expandedCandidateSample(l);return;}if(inGroup(previewPath,"composition")){compositionSample(l);return;}if(inGroup(previewPath,"preedit")){LinearLayout pre=new LinearLayout(this);l.addView(pre);sample(pre,"ni hao","preedit");return;}if(hintFocus(l,previewPath))return;String focus=previewPath;int dot=focus.lastIndexOf('.');if(dot>=0)focus=focus.substring(0,dot);while(focus.contains(".")&&(focus.endsWith(".padding")||focus.endsWith(".margins")||!value(palette,focus).istable()))focus=focus.substring(0,focus.lastIndexOf('.'));if(focus.equals("corner_radius")||focus.equals("corner_radii")||focus.equals("keyboard")||focus.equals("height")||focus.equals("background")||focus.equals("shared_background")||focus.equals("shared_background_image")){previewSample(l);return;}text(l,"实时预览 · "+propertyTitle(focus));LinearLayout row=new LinearLayout(this);l.addView(row);sample(row,"示例 Aa",focus);sample(row,"按下",focus+".pressed");}
    private void previewSample(LinearLayout l){previewKeyboardOverview(l);previewGroupDetail(l);}
    // CandidateView and ToolbarView occupy the same slot at runtime. This sample
    // deliberately renders only CandidateView, never Composition or inline preedit.
    private TextView candidateSampleText(String label,String style,boolean selected,int defaultSize,int defaultColor){
        TextView t=new TextView(this);
        t.setText(label);t.setSingleLine(true);t.setGravity(android.view.Gravity.CENTER);
        t.setIncludeFontPadding(true);t.setPadding(0,0,0,0);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,Math.max(1,Math.min(80,metric(style,"text_size",defaultSize))));
        t.setTextColor(tint(selected?style+".pressed":style,"text_color",defaultColor));
        LuaValue font=inherited(style,"font");if(font.istable())font=font.get(1);
        if(font.type()==LuaValue.TSTRING)loadFont(t,font.tojstring());
        return t;
    }
    private LinearLayout candidateSampleItem(String word,String comment,boolean selected,boolean expanded){
        LinearLayout item=column();item.setGravity(android.view.Gravity.CENTER);
        item.setPadding(dp(12),dp(expanded?6:1),dp(12),dp(expanded?6:1));
        String style=expanded&&inherited("candidate.expanded","glass_panel_styles").optboolean(false)?"candidate.expanded":"candidate";
        TextView note=candidateSampleText(comment,style+".comment",selected,12,0xff444444);
        TextView text=candidateSampleText(word,style,selected,22,Color.BLACK);
        note.setLineSpacing(0,0);text.setLineSpacing(0,0.1f);
        if(selected)previewBackground(item,style+".pressed",Color.TRANSPARENT);
        if(expanded){item.addView(note,new LinearLayout.LayoutParams(-2,-2));item.addView(text,new LinearLayout.LayoutParams(-2,-2));}
        else{item.addView(note,new LinearLayout.LayoutParams(-2,0,note.getTextSize()));item.addView(text,new LinearLayout.LayoutParams(-2,0,text.getTextSize()));}
        return item;
    }
    private void candidateBarSample(LinearLayout parent){
        int total=size("candidate","height",48,800);
        int elevation=Math.min(total,size("candidate","elevation",2,100));
        int height=Math.max(0,total-elevation);
        LinearLayout row=new LinearLayout(this);row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);row.setClipToPadding(false);
        row.setElevation(elevation);
        if(Build.VERSION.SDK_INT>=28){int shadow=tint("candidate","shadow_color",0);if(shadow!=0){row.setOutlineAmbientShadowColor(shadow);row.setOutlineSpotShadowColor(shadow);}}
        LinearLayout.LayoutParams outer=new LinearLayout.LayoutParams(-1,height);outer.bottomMargin=elevation;addBarBackdrop(parent,row,"candidate",outer,0xffdddddd);
        android.widget.HorizontalScrollView scroll=new android.widget.HorizontalScrollView(this);scroll.setHorizontalScrollBarEnabled(false);scroll.setFillViewport(false);
        row.addView(scroll,new LinearLayout.LayoutParams(0,height,1));
        LinearLayout words=new LinearLayout(this);words.setGravity(android.view.Gravity.CENTER_VERTICAL);
        scroll.addView(words,new android.widget.FrameLayout.LayoutParams(-2,-1));
        String[] labels={"你好","世界","输入法","主题"};String[] notes={"ni hao","shi jie","shu ru fa","zhu ti"};
        for(int i=0;i<labels.length;i++){
            boolean selected=i==0;LinearLayout item=candidateSampleItem(labels[i],notes[i],selected,false);View face=item;
            if(glassEnabled("candidate")&&inherited("candidate","glass_items").optboolean(true)){
                FrameLayout glass=glassFace("candidate.glass_item",false,item,inherited("candidate","glass_highlight_only").optboolean(true));
                glass.setSelected(selected);if(selected){previewBackground(glass,"candidate.pressed",Color.TRANSPARENT);}item.getLayoutParams().width=-2;face=glass;
            }words.addView(face,new LinearLayout.LayoutParams(-2,-1));
        }
        String label=inherited("candidate.key","text").optjstring("▽");
        View more=barButton(label,"candidate.key",inGroup(previewPath,"candidate.key.pressed"),height);
        more.setMinimumWidth(height);more.setContentDescription("更多候选（预览）");row.addView(more,new LinearLayout.LayoutParams(-2,height));
    }
    private void expandedCandidateSample(LinearLayout parent){
        text(parent,"展开候选面板 · 样式示例");
        LinearLayout panel=column();if(sharedPreviewEnabled())sharedPreviewBackground(panel);else previewBackground(panel,"candidate.expanded",Color.TRANSPARENT);markBackdrop(panel,"candidate.expanded");parent.addView(panel);
        for(String[] line:new String[][]{{"你好","世界","输入法"},{"主题","配色","键盘"}}){
            LinearLayout row=new LinearLayout(this);panel.addView(row);
            for(String word:line){
                boolean selected=inGroup(previewPath,"candidate.expanded.pressed")&&word.equals("你好");
                LinearLayout item=candidateSampleItem(word,"abc",selected,true);View face=item;
                if(glassEnabled("candidate.expanded")&&inherited("candidate.expanded","glass_items").optboolean(false)){
                    FrameLayout glass=glassFace("candidate.expanded.glass_item",selected,item,inherited("candidate.expanded","glass_highlight_only").optboolean(true));
                    item.getLayoutParams().width=-2;item.getLayoutParams().height=-2;face=glass;
                }
                row.addView(face,new LinearLayout.LayoutParams(0,-2,1));
            }
        }
        styleButtonPreview(panel,"candidate.expanded.tool_bar.keys");
        if(inherited("candidate.expanded.filter_bar","show").optboolean(true)){
            String style="candidate.expanded.filter_bar.key";
            LinearLayout row=new LinearLayout(this);panel.addView(row);for(String stroke:new String[]{"一","丨","丿","丶","乙","X"})sample(row,stroke,style);
        }
    }
    private void previewOverviewCandidates(LinearLayout b){
        LinearLayout pre=new LinearLayout(this);b.addView(pre);sample(pre,"ni hao","preedit");
        candidateBarSample(b);
    }
    private void previewKeyboardOverview(LinearLayout l){
        compositionSample(l,true);
        LinearLayout b=rootPreviewPanel(l);
        if(sharedPreviewEnabled()){
            // 实际两栏互斥；此处只绘制一套完整的共享底板，避免预览重复解码 GIF。
            if(inGroup(previewPath,"candidate"))candidateBarSample(b);else toolbarSample(b);
            keyboardSample(b,"key",false);
        }else{toolbarSample(b);previewOverviewCandidates(b);keyboardSample(b,"key",false);}
    }
    private LinearLayout rootPreviewPanel(LinearLayout parent){
        com.osfans.trime.ui.RoundedLayout.Linear b=new com.osfans.trime.ui.RoundedLayout.Linear(this);
        b.setOrientation(LinearLayout.VERTICAL);b.setPadding(dp(12),dp(8),dp(12),dp(8));
        b.setClipChildren(false);b.setClipToPadding(false);
        b.roundedClip().configure(new Style(palette));parent.addView(b);
        if(sharedPreviewEnabled())sharedPreviewBackground(b);else rootPreviewBackground(b);
        return b;
    }
    /** 符号、剪贴板和短语共用面板示例；按键材质继续使用真实渲染器。 */
    private void extraPanelSample(LinearLayout parent,String style){
        LinearLayout panel=column();
        if(sharedPreviewEnabled())sharedPreviewBackground(panel);else previewBackground(panel,style,Color.TRANSPARENT);
        markBackdrop(panel,style);parent.addView(panel);
        LinearLayout tabs=new LinearLayout(this);
        previewBackground(tabs,style+".tab_bar",Color.TRANSPARENT);
        boolean phrase=inGroup(previewPath,"clipboard.phrase");
        String[] titles=style.equals("symbol")?new String[]{"常用","中文","数学","表情"}:new String[]{"剪贴板","短语"};
        for(int i=0;i<titles.length;i++){
            boolean active=i==(phrase?1:0);
            TextView label=candidateSampleText(titles[i],style+".tab_bar",active,14,Color.BLACK);
            LinearLayout cell=column();cell.addView(label,new LinearLayout.LayoutParams(-1,0,1));
            View line=new View(this);line.setBackgroundColor(active?tint(style+".tab_bar","indicator_color",0xff0055ff):Color.TRANSPARENT);
            cell.addView(line,new LinearLayout.LayoutParams(-1,dp(2)));
            tabs.addView(cell,new LinearLayout.LayoutParams(0,Math.max(dp(28),size(style+".tab_bar","height",40,120)),1));
        }
        boolean bottom=inherited(style+".tab_bar","gravity").optjstring("top").equals("bottom");
        if(!bottom)panel.addView(tabs);
        if(style.equals("symbol")){
            for(String[] labels:new String[][]{{"！","？","＠","＃","＆"},{"「","」","★","☆","∞"}}){LinearLayout row=new LinearLayout(this);panel.addView(row);for(String label:labels)sample(row,label,"symbol.text");}
        }else{
            String item=phrase?"clipboard.phrase":"clipboard.item";
            for(String[] labels:new String[][]{{"你好，欢迎使用","常用文本"},{"输入法主题","自定义短语"}}){LinearLayout row=new LinearLayout(this);panel.addView(row);for(String label:labels)sample(row,label,item);}
        }
        if(bottom)panel.addView(tabs);
        styleButtonPreview(panel,style+".tool_bar.keys");
    }

    private void menuSample(LinearLayout parent) {
        MenuSnapshot snapshot = editorMenuSnapshot;
        List<MenuSnapshot.Option> switches = snapshot == null ? Arrays.asList(
                new MenuSnapshot.Option(0, "ascii_mode", "ascii_mode", Arrays.asList("中文","英文"), 0),
                new MenuSnapshot.Option(1, "simplification", "simplification", Arrays.asList("简体","繁體"), 0),
                new MenuSnapshot.Option(2, "full_shape", "full_shape", Arrays.asList("半角","全角"), 0)) : snapshot.switches;
        text(parent, snapshot == null ? "菜单面板 · 示例方案" : "菜单面板");
        for(android.view.ViewParent p=parent;p instanceof android.view.ViewGroup&&p!=scroll;p=p.getParent())MenuPanelUi.allowShadows((android.view.ViewGroup)p);
        LuaValue menu = MenuStyle.resolve(palette);
        MenuPanelUi components = new MenuPanelUi(this, menu, new MenuPanelUi.Media(){
            public void icon(TextView target,String name,int color,int pixels){File dir=previewStyleDir();android.content.res.Resources res=getResources();resource(()->previewIcons.span(res,dir,name,color,pixels),span->{if(span instanceof android.text.Spanned)target.setText(span);});}
            public void background(View target,String filename){loadBackground(target,filename);}
            public void font(TextView target,LuaValue face){if(face.istable()&&face.get("font").type()==LuaValue.TSTRING)loadFont(target,face.get("font").tojstring());}
        });
        LinearLayout panel = components.column();
        int padding = dp(Math.max(0, Math.min(40, menu.get("padding").optint(6))));
        if(!sharedPreviewEnabled())previewBackground(panel,"menu",0xffdddddd);
        else if(!hasSharedPreviewParent(parent))sharedPreviewBackground(panel);
        parent.addView(panel);markBackdrop(panel,"menu");
        LuaValue presets = menuPresets();
        List<String> ids = MenuSnapshot.switchIds(switches);
        class Preview {
            final Map<String,Boolean> toggles = new HashMap<>();
            final int[] selected = new int[switches.size()];
            Preview() {
                if (snapshot != null) toggles.putAll(snapshot.options);
                for (int i = 0; i < selected.length; i++) selected[i] = switches.get(i).selected;
            }
            void show(boolean switchesOnly) {
                panel.removeAllViews();
                panel.addView(components.header(switchesOnly ? "方案开关" : "菜单", switchesOnly,
                        () -> { if (switchesOnly) show(false); }, null),
                        new LinearLayout.LayoutParams(-1,size("menu.title","height",40,80)));
                if (!switchesOnly) {
                    int gap = dp(Math.max(0, Math.min(32, menu.get("spacing").optint(4))));
                    LinearLayout entries = new LinearLayout(EditorActivity.this);
                    MenuPanelUi.allowShadows(entries);
                    LinearLayout.LayoutParams entryRow = new LinearLayout.LayoutParams(-1,size("menu.entry","height",64,140));
                    entryRow.bottomMargin = gap;
                    panel.addView(entries,entryRow);
                    String[] labels = {"方案组","输入方案","主题","样式"};
                    String[] values = {"默认方案组",snapshot == null ? "示例方案" : snapshot.schemaName,"默认主题",value(palette,"name").optjstring("当前样式")};
                    String[] icons = {"group_icon","schema_icon","theme_icon","style_icon"};
                    for (int i = 0; i < labels.length; i++) {
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,-1,1);
                        if (i > 0) lp.leftMargin = gap;
                        entries.addView(components.entry(labels[i],values[i],menu.get("entry").get(icons[i]).optjstring(labels[i]),null),lp);
                    }
                    LinearLayout.LayoutParams divider = new LinearLayout.LayoutParams(-1,dp(1));
                    divider.bottomMargin = gap;
                    panel.addView(components.divider(),divider);
                }
                boolean expanded = switchesOnly || menu.get("expand_schema_switches").optboolean(true);
                MenuOrder order = new MenuOrder(menu.get("keys"),ids,expanded);
                List<View> tiles = new ArrayList<>();
                for (MenuOrder.Slot slot : order.items()) {
                    int i = slot.switchIndex;
                    if (i >= 0) {
                        MenuSnapshot.Option option = switches.get(i);
                        List<String> states = option.states;
                        int next = (selected[i] + 1) % states.size();
                        String current = states.get(selected[i]), nextLabel = states.get(next);
                        tiles.add(components.schemaSwitch(current,current.equals(nextLabel) ? "" : nextLabel,() -> {
                            selected[i] = next;
                            if (!option.name.isEmpty()) toggles.put(option.name, next != 0);
                            show(switchesOnly);
                        }));
                    } else if (slot.group) {
                        tiles.add(components.switchGroup(() -> show(true)));
                    } else if (!switchesOnly) {
                        LuaValue entry = slot.entry;
                        String label = styleButtonLabel(StyleButtonLists.MENU,entry);
                        MenuKeyState.Display display = MenuKeyState.resolve(entry,presets,label,name -> Boolean.TRUE.equals(toggles.get(name)));
                        String toggle = MenuKeyState.toggle(entry,presets);
                        tiles.add(components.tile(display.label,display.icon,display.fallback,menuPreviewFace(menu,entry),display.current,display.next,() -> {
                            if (toggle.isEmpty()) return;
                            boolean enabled = !Boolean.TRUE.equals(toggles.get(toggle));
                            toggles.put(toggle,enabled);
                            for (int k = 0; k < switches.size(); k++) {
                                if (toggle.equals(switches.get(k).name) && switches.get(k).states.size() == 2) selected[k] = enabled ? 1 : 0;
                            }
                            show(false);
                        }));
                    }
                }
                if (switchesOnly && tiles.isEmpty()) text(panel,"当前方案没有可显示的开关");
                components.grid(panel,tiles);
                panel.setPadding(padding,0,padding,padding+MenuPanelUi.shadowInset(panel)*2);
            }
        }
        new Preview().show(false);
    }

    private LuaValue menuPreviewFace(LuaValue menu, LuaValue entry) {
        LuaValue face = menu.get("key");
        LuaValue named = entry.istable() ? entry.get("style") : LuaValue.NIL;
        if (named.type() != LuaValue.TSTRING) return face;
        LuaValue source = value(palette,named.tojstring());
        if (!source.istable()) return face;
        LuaTable copy = new LuaTable(), meta = new LuaTable();
        for (LuaValue key : source.checktable().keys()) copy.set(key,source.get(key));
        meta.set("__index",face);
        copy.setmetatable(meta);
        return copy;
    }
    private void previewGroupDetail(LinearLayout l){if(previewPath.equals("corner_radius")||previewPath.equals("corner_radii"))return;if(inGroup(previewPath,"menu")){menuSample(l);return;}if(inGroup(previewPath,"symbol")||inGroup(previewPath,"clipboard")){extraPanelSample(l,inGroup(previewPath,"symbol")?"symbol":"clipboard");return;}if(inGroup(previewPath,"candidate")){if(inGroup(previewPath,"candidate.expanded"))expandedCandidateSample(l);else candidateBarSample(l);return;}String focus=previewPath;while(focus.contains(".")&&!value(palette,focus).istable())focus=focus.substring(0,focus.lastIndexOf('.'));if(!focus.equals("基本信息")&&!focus.equals("corner_radii")&&!inGroup(focus,"toolbar")&&!inGroup(focus,"composition")&&value(palette,focus).istable()){if(hintFocus(l,previewPath))return;text(l,"属性样例 · "+propertyTitle(focus));LinearLayout detail=new LinearLayout(this);l.addView(detail);if(PaletteCapabilities.isButton(focus)){applyKeyboardBackground(detail,"keyboard",0xffdddddd);markBackdrop(detail,"keyboard");}sample(detail,"示例 Aa",focus);sample(detail,"按下",focus+".pressed");} }
    private void sample(LinearLayout r,String label,String style){int h=style.equals("candidate")||style.equals("candidate.pressed")||style.equals("candidate.comment")?size("candidate","height",42,100):style.equals("key")||style.equals("key.pressed")||style.equals("space")||style.equals("functional")||style.equals("enter")?Math.max(dp(20),size("keyboard","height",240,600)/4):size(style,"height",42,180);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,Math.max(dp(12),h),1);lp.setMargins(size(style,"margins.left",1,24),size(style,"margins.top",2,24),size(style,"margins.right",1,24),size(style,"margins.bottom",2,24));String owner=style.endsWith(".pressed")?style.substring(0,style.length()-8):style;r.addView(PaletteCapabilities.isButton(owner)?(glassEnabled(owner)?decoratedKey(label,owner,0,style.endsWith(".pressed"),false):buttonFace(label,owner,style.endsWith(".pressed"))):keyView(label,style),lp);}
    private static final String NEW_KEY = "{click=\"a\"}";
    private static class LayoutEntry {
        final LuaValue config; final String path, label; final boolean root;
        LayoutEntry(LuaValue config,String path,String label,boolean root){this.config=config;this.path=path;this.label=label;this.root=root;}
    }
    private final List<LayoutEntry> layoutEntries=new ArrayList<>();
    private int keyboardPreviewHeight(){return Math.max(dp(24),size("keyboard","height",240,600));}
    private int tableLength(LuaValue value){return value.istable()?value.length():0;}
    private double rowDefaultWidth(){LuaValue rows=model.get("rows");int n=rows.length()>0&&rows.get(1).istable()?tableLength(rows.get(1).get("keys")):0;return model.get("key_width").optdouble(100.0/Math.max(1,n));}
    private double rowDefaultHeight(){return model.get("key_height").optdouble(100.0/Math.max(1,model.get("rows").length()));}
    private boolean absoluteKeyboard(){return !model.get("rows").istable()&&!model.get("flex_box").istable()&&model.get("keys").istable();}
    private void renderKeyboardEditor(){
        previewPath="key";layoutEntries.clear();keyboardKeyStyles.clear();
        section(panel,"键盘布局","点击按键编辑；长按可在前后插入、删除、移动或编辑所在行。");
        LinearLayout controls=card(panel);
        if(paletteNotice!=null)text(controls,paletteNotice);
        LinearLayout layoutCard=card(panel);
        boolean rows=model.get("rows").istable();
        if(rows){
            text(controls,"RowKeyboard · 百分比布局");
            LinearLayout actions=new LinearLayout(this);controls.addView(actions);
            button(actions,"默认宽高",v->editLayoutFields(model,"",new String[]{"key_width","key_height","style"},true,false));
            renderRows(layoutCard);
            button(actions,"行属性",v->chooseLayoutEntry(true));
            button(actions,"添加一行",v->change("table.insert(rows, {keys={"+NEW_KEY+"}})"));
        }else if(model.get("flex_box").istable()){
            text(controls,"Flexbox · 容器布局");
            LuaValue config=model.get("flex_box");
            com.google.android.flexbox.FlexboxLayout rootFlex=makeFlex(config);
            FrameLayout surface=new FrameLayout(this);applyKeyboardBackground(surface,model.get("style").optjstring("keyboard"),0xffdddddd);markBackdrop(surface,model.get("style").optjstring("keyboard"));surface.addView(rootFlex,new FrameLayout.LayoutParams(-1,-1));layoutCard.addView(surface,new LinearLayout.LayoutParams(-1,keyboardPreviewHeight()));
            fillFlex(rootFlex,config,"flex_box",0,true);
            button(controls,"行 / 列属性",v->chooseLayoutEntry(false));
        }else if(absoluteKeyboard()){
            text(controls,"AbsKeyboard · 绝对坐标百分比布局");
            text(controls,"点击按键编辑坐标与功能；长按可插入、删除或调整叠放顺序。");
            LinearLayout actions=new LinearLayout(this);controls.addView(actions);
            button(actions,"布局属性",v->editLayoutFields(model,"",new String[]{"key_width","key_height","style"},true,false));
            if(model.get("keys").length()==0)button(actions,"创建首个按键",v->insertKey("keys",1,true));
            else button(actions,"全部按键",v->chooseAbsoluteKey());
            renderAbsolute(layoutCard);
        }else{text(layoutCard,"此布局类型暂不支持可视化，请使用源码编辑。");}
    }
    private void chooseAbsoluteKey(){
        LuaValue keys=model.get("keys");LayoutEntry entry=new LayoutEntry(model,"","绝对布局",true);
        ArrayList<String> names=new ArrayList<>();ArrayList<Integer> indices=new ArrayList<>();
        for(int i=1;i<=keys.length();i++){
            LuaValue key=keys.get(i);if(!key.istable())continue;
            String label=key.get("label").optjstring(eventLabel(key.get("click")));
            names.add(i+". "+(label.isEmpty()?"空白按键":label)+" · ("+key.get("x").optdouble(0)+"%, "+key.get("y").optdouble(0)+"%)");indices.add(i);
        }
        new AlertDialog.Builder(this).setTitle("全部按键（含重叠及画布外按键）").setItems(names.toArray(new String[0]),(d,n)->{
            int index=indices.get(n);LuaValue key=keys.get(index);
            new AlertDialog.Builder(this).setTitle(names.get(n)).setItems(new String[]{"编辑按键","管理按键"},(a,b)->{
                if(b==0)editKey(key,"keys["+index+"]",true);else showKeyActions(key,entry,index,true);
            }).setNegativeButton("取消",null).show();
        }).setNegativeButton("取消",null).show();
    }
    private void applyKeyboardBackground(View target,String style,int fallback){
        LuaValue v=palette==null?LuaValue.NIL:palette.get(style);
        if(!v.istable())v=new org.luaj.LuaTable();
        LuaValue image=v.get("background");GradientDrawable bg=new GradientDrawable();bg.setColor(image.type()==LuaValue.TNUMBER?(int)image.tolong():fallback);applyCornerRadii(bg,style,0);bg.setStroke(Math.max(0,dp((float)v.get("stroke_width").optdouble(0))),v.get("stroke_color").optint(0));target.setBackground(bg);
        if(image.type()==LuaValue.TSTRING)loadBackground(target,image.tojstring());
    }
    private void renderAbsolute(LinearLayout parent){
        final int totalHeight=keyboardPreviewHeight();
        final ArrayList<double[]> rectangles=new ArrayList<>();
        FrameLayout keyboard=new FrameLayout(this){
            @Override protected void onMeasure(int ws,int hs){
                int width=View.MeasureSpec.getSize(ws);
                for(int i=0;i<getChildCount();i++){
                    double[] r=rectangles.get(i);FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)getChildAt(i).getLayoutParams();
                    lp.width=Math.max(0,(int)(width*r[2]/100));lp.height=Math.max(0,(int)(totalHeight*r[3]/100));
                    lp.leftMargin=(int)(width*r[0]/100);lp.topMargin=(int)(totalHeight*r[1]/100);
                }
                super.onMeasure(ws,hs);
            }
        };
        applyKeyboardBackground(keyboard,model.get("style").optjstring("keyboard"),0xffdddddd);markBackdrop(keyboard,model.get("style").optjstring("keyboard"));
        keyboard.setClipChildren(true);keyboard.setClipToPadding(true);
        parent.addView(keyboard,new LinearLayout.LayoutParams(-1,totalHeight));
        LayoutEntry entry=new LayoutEntry(model,"","绝对布局",true);
        LuaValue keys=model.get("keys");boolean overflow=false;
        for(int i=1;i<=keys.length();i++){
            LuaValue key=keys.get(i);if(!key.istable())continue;
            double x=key.get("x").optdouble(0),y=key.get("y").optdouble(0);
            double w=key.get("width").optdouble(model.get("key_width").optdouble(20)),h=key.get("height").optdouble(model.get("key_height").optdouble(10));
            rectangles.add(new double[]{x,y,w,h});
            keyboard.addView(editorKey(key,entry,i,true),new FrameLayout.LayoutParams(0,0,android.view.Gravity.TOP|android.view.Gravity.LEFT));
            if(x<0||y<0||x+w>100.0001||y+h>100.0001||w<=0||h<=0)overflow=true;
        }
        if(overflow)text(parent,"部分按键超出画布或尺寸为零，可通过「全部按键」继续编辑。");
    }
    /** Absolute percentages, not LinearLayout weights: unused width stays empty. */
    private void renderRows(LinearLayout parent){
        LuaValue rows=model.get("rows");final int totalHeight=keyboardPreviewHeight();
        final ArrayList<double[]> rectangles=new ArrayList<>();
        FrameLayout keyboard=new FrameLayout(this){
            @Override protected void onMeasure(int ws,int hs){
                int width=View.MeasureSpec.getSize(ws);
                for(int i=0;i<getChildCount();i++){
                    double[] r=rectangles.get(i);FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)getChildAt(i).getLayoutParams();
                    lp.width=Math.max(0,(int)(width*r[2]/100));lp.height=Math.max(0,(int)(totalHeight*r[3]/100));
                    lp.leftMargin=(int)(width*r[0]/100);lp.topMargin=(int)(totalHeight*r[1]/100);
                }
                super.onMeasure(ws,hs);
            }
        };
        applyKeyboardBackground(keyboard,model.get("style").optjstring("keyboard"),0xffdddddd);markBackdrop(keyboard,model.get("style").optjstring("keyboard"));
        parent.addView(keyboard,new LinearLayout.LayoutParams(-1,totalHeight));
        double top=0;boolean overflow=false;
        for(int i=1;i<=rows.length();i++){
            LuaValue row=rows.get(i);if(!row.istable())continue;
            String path="rows["+i+"]";LayoutEntry entry=new LayoutEntry(row,path,"第 "+i+" 行",false);layoutEntries.add(entry);
            double height=row.get("height").optdouble(rowDefaultHeight()),width=row.get("width").optdouble(rowDefaultWidth()),left=0;
            if(row.get("style").type()==LuaValue.TSTRING){View background=new View(this);applyKeyboardBackground(background,row.get("style").tojstring(),0);rectangles.add(0,new double[]{0,top,100,height});keyboard.addView(background,0,new FrameLayout.LayoutParams(0,0,android.view.Gravity.TOP|android.view.Gravity.LEFT));}
            LuaValue keys=row.get("keys");
            for(int j=1;j<=tableLength(keys);j++){
                LuaValue key=keys.get(j);if(!key.istable())continue;
                double w=key.get("width").optdouble(width),h=key.get("height").optdouble(height);
                rectangles.add(new double[]{left,top,w,h});
                keyboard.addView(editorKey(key,entry,j,true),new FrameLayout.LayoutParams(0,0,android.view.Gravity.TOP|android.view.Gravity.LEFT));
                if(top+h>100.0001)overflow=true;left+=w;
            }
            if(left>100.0001)overflow=true;top+=height;
        }
        if(rows.length()==0)text(parent,"键盘没有行，可点击「添加一行」恢复。");
        if(overflow||top>100.0001)text(parent,"部分按键或行超出键盘范围，请调整宽高百分比。预览不会自动压缩。");
    }
    private com.google.android.flexbox.FlexboxLayout makeFlex(LuaValue config){
        com.google.android.flexbox.FlexboxLayout view=new com.google.android.flexbox.FlexboxLayout(this);
        view.setFlexDirection("column".equals(config.get("direction").optjstring("row"))?com.google.android.flexbox.FlexDirection.COLUMN:com.google.android.flexbox.FlexDirection.ROW);
        view.setJustifyContent(com.google.android.flexbox.JustifyContent.FLEX_START);view.setAlignItems(com.google.android.flexbox.AlignItems.STRETCH);view.setFlexWrap(com.google.android.flexbox.FlexWrap.NOWRAP);
        view.setClipChildren(false);view.setClipToPadding(false);
        if(config.get("style").isstring()){
            String style=config.get("style").tojstring();GradientDrawable bg=new GradientDrawable();bg.setColor(tint(style,"background",0));applyCornerRadii(bg,style,0);bg.setStroke(size(style,"stroke_width",0,30),tint(style,"stroke_color",0));view.setBackground(bg);view.setElevation(size(style,"elevation",0,40));
            LuaValue image=inherited(style,"background");if(image.type()==LuaValue.TSTRING)loadBackground(view,image.tojstring());
        }
        return view;
    }
    private com.google.android.flexbox.FlexboxLayout.LayoutParams flexParams(com.google.android.flexbox.FlexboxLayout parent,LuaValue config){
        int w=config.get("width").optint(-1),h=config.get("height").optint(-1);float grow=(float)config.get("grow").optdouble(1);
        boolean row=parent.getFlexDirection()==com.google.android.flexbox.FlexDirection.ROW;
        com.google.android.flexbox.FlexboxLayout.LayoutParams lp=new com.google.android.flexbox.FlexboxLayout.LayoutParams(w>0?dp(w):row?0:-1,h>0?dp(h):row?-1:0);
        lp.setFlexGrow((row?w>0:h>0)?0:grow);lp.setFlexShrink(w>0||h>0?0:1);return lp;
    }
    private void fillFlex(com.google.android.flexbox.FlexboxLayout parent,LuaValue config,String path,int depth,boolean root){
        if(depth>12)return;
        LayoutEntry entry=new LayoutEntry(config,path,root?"根容器":path.substring("flex_box".length())+" · "+("column".equals(config.get("direction").optjstring("row"))?"列":"行"),root);layoutEntries.add(entry);
        for(int i=1;i<=config.length();i++){
            LuaValue child=config.get(i);if(!child.istable()||(!child.get("keys").istable()&&child.length()==0))continue;
            com.google.android.flexbox.FlexboxLayout container=makeFlex(child);parent.addView(container,flexParams(parent,child));fillFlex(container,child,path+"["+i+"]",depth+1,false);
        }
        if(!root){LuaValue keys=config.get("keys");for(int i=1;i<=tableLength(keys);i++){LuaValue key=keys.get(i);if(!key.istable())continue;parent.addView(editorKey(key,entry,i,false),flexParams(parent,key));}}
    }
    private View editorKey(LuaValue key,LayoutEntry entry,int index,boolean percent){
        String path=entry.path.isEmpty()?"keys":entry.path+".keys",p=path+"["+index+"]";
        String label=key.get("label").optjstring(eventLabel(key.get("click")));
        String style=key.get("style").optjstring(key.get("click").optjstring("key"));
        if(style.isEmpty()||palette==null||!palette.get(style).istable())style="key";
        keyboardKeyStyles.add(style);
        FrameLayout view=new FrameLayout(this);view.setClipChildren(false);view.setClipToPadding(false);
        TextView mainKey=buttonFace(label,style,false);FrameLayout face;
        if(glassEnabled(style)){
            face=glassFace(style,false,mainKey,inherited(style,"glass_highlight_only").optboolean(false));
            // 布局编辑器的点击和长按属于外层编辑控件，不交给材质样例处理。
            face.setOnTouchListener(null);face.setClickable(false);
        }else{face=new FrameLayout(this);face.setClipChildren(false);face.setClipToPadding(false);face.addView(mainKey,new FrameLayout.LayoutParams(-1,-1));}
        int elevation=size(style,"elevation",0,40);
        FrameLayout.LayoutParams faceParams=new FrameLayout.LayoutParams(-1,-1);
        faceParams.setMargins(size(style,"margins.left",0,40),size(style,"margins.top",0,40),size(style,"margins.right",0,40),size(style,"margins.bottom",0,40));
        if(inherited(style,"margins").isnil())faceParams.setMargins(elevation/3,elevation/3,elevation/3,elevation/3*2);
        view.addView(face,faceParams);
        actualHints(face,key,style);
        if(label.isEmpty())view.setAlpha(.4f);
        view.setContentDescription(label.isEmpty()?"空白按键":label);
        view.setOnClickListener(v->editKey(key,p,percent));
        view.setOnLongClickListener(v->{showKeyActions(key,entry,index,percent);return true;});return view;
    }
    private void actualHints(FrameLayout face,LuaValue key,String style){
        int top=android.view.Gravity.TOP|android.view.Gravity.CENTER_HORIZONTAL,bottom=android.view.Gravity.BOTTOM|android.view.Gravity.CENTER_HORIZONTAL;
        String longLabel=key.get("long_click").isnil()?"":key.get("hint_long").optjstring(eventLabel(key.get("long_click")));
        if(!longLabel.isEmpty()&&configured(style,"long_click"))addSampleHint(face,longLabel,style+".long_click",top,false,true);
        String hint=key.get("hint").optjstring("");if(!hint.isEmpty()&&configured(style,"hint"))addSampleHint(face,hint,style+".hint",bottom,false,true);
        String[] dirs={"up","down","left","right"};int[] grav={top,bottom,android.view.Gravity.LEFT|android.view.Gravity.CENTER_VERTICAL,android.view.Gravity.RIGHT|android.view.Gravity.CENTER_VERTICAL};
        for(int i=0;i<dirs.length;i++){String dir=dirs[i];String h=key.get("hint_"+dir).optjstring(eventLabel(key.get("swipe_"+dir)));if(!h.isEmpty()&&configured(style+".hint",dir))addSampleHint(face,h,style+".hint."+dir,grav[i],false,false);}
    }
    private void showKeyActions(LuaValue key,LayoutEntry entry,int index,boolean percent){
        boolean absolute=entry.path.isEmpty();String path=absolute?"keys":entry.path+".keys";
        String label=key.get("label").optjstring(eventLabel(key.get("click")));
        ArrayList<String> labels=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();
        labels.add("在前面添加按键");actions.add(()->insertKey(path,index,percent));
        labels.add("在后面添加按键");actions.add(()->insertKey(path,index+1,percent));
        if(index>1){labels.add(absolute?"向前调整叠放顺序":"向前移动");actions.add(()->swapKeys(path,index,index-1));}
        if(index<entry.config.get("keys").length()){labels.add(absolute?"向后调整叠放顺序":"向后移动");actions.add(()->swapKeys(path,index,index+1));}
        labels.add(absolute?"编辑布局属性":percent?"编辑行属性":"编辑所在行 / 列属性");actions.add(()->{
            if(absolute)editLayoutFields(model,"",new String[]{"key_width","key_height","style"},true,false);else editLayoutEntry(entry,percent);
        });
        labels.add("删除按键");actions.add(()->{
            new AlertDialog.Builder(this).setMessage("删除此按键？").setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->change("table.remove("+path+", "+index+")")).show();
        });
        new AlertDialog.Builder(this).setTitle(label.isEmpty()?"空白按键":label).setItems(labels.toArray(new String[0]),(d,n)->actions.get(n).run()).show();
    }
    private void swapKeys(String path,int a,int b){String x=path+"["+a+"]",y=path+"["+b+"]";change(x+", "+y+" = "+y+", "+x);}
    private void chooseLayoutEntry(boolean percent){
        if(layoutEntries.isEmpty()){Toast.makeText(this,"没有可编辑的行",Toast.LENGTH_SHORT).show();return;}
        String[] names=new String[layoutEntries.size()];for(int i=0;i<names.length;i++)names[i]=layoutEntries.get(i).label;
        new AlertDialog.Builder(this).setTitle(percent?"选择行":"选择布局容器").setItems(names,(d,n)->editLayoutEntry(layoutEntries.get(n),percent)).setNegativeButton("取消",null).show();
    }
    private void editLayoutEntry(LayoutEntry entry,boolean percent){
        String[] fields=percent?new String[]{"width","height","style"}:entry.root?new String[]{"direction","style"}:new String[]{"direction","style","width","height","grow"};
        editLayoutFields(entry.config,entry.path,fields,percent,entry.root);
    }
    private void editLayoutFields(LuaValue config,String path,String[] fields,boolean percent,boolean rootContainer){
        LinearLayout box=column();EditText[] inputs=new EditText[fields.length];Spinner[] choices=new Spinner[fields.length];String[] initial=new String[fields.length];
        String[] dirs={"未设置（row）","row","column"};
        text(box,percent?"宽高为整个键盘宽高的百分比；留空使用默认值。style 为背景样式，不改变按键独立样式。":"固定宽高使用 dp；主轴未固定尺寸时 grow 才参与分配。留空使用默认值。");
        for(int i=0;i<fields.length;i++){
            String field=fields[i];LuaValue val=config.get(field);initial[i]=val.isnil()?"":val.tojstring();
            text(box,(field.equals("key_width")?"默认按键宽度":field.equals("key_height")?"默认行高度":field.equals("direction")?"排列方向":propertyName(field))+" ("+field+")");
            if(field.equals("direction")){Spinner choice=new Spinner(this);choice.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,dirs));choice.setSelection("column".equals(initial[i])?2:"row".equals(initial[i])?1:0);choices[i]=choice;box.addView(choice);}
            else{EditText input=new EditText(this);input.setSingleLine(true);styleInput(input);input.setText(initial[i]);if(!field.equals("style")){input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);if(percent&&absoluteKeyboard())input.setHint("默认 "+(field.endsWith("width")?20:10)+" %");else if(percent)input.setHint("默认 "+(field.endsWith("width")?(field.equals("key_width")?100.0/Math.max(1,model.get("rows").length()>0&&model.get("rows").get(1).istable()?tableLength(model.get("rows").get(1).get("keys")):0):rowDefaultWidth()):(field.equals("key_height")?100.0/Math.max(1,model.get("rows").length()):rowDefaultHeight()))+" %");}inputs[i]=input;box.addView(input);}
        }
        final AlertDialog[] owner=new AlertDialog[1];
        if(!rootContainer&&!path.isEmpty()&&tableLength(config.get("keys"))>0){
            button(box,"查看本行 / 列的按键",v->{
                if(owner[0]!=null)owner[0].dismiss();
                LuaValue keys=config.get("keys");String[] names=new String[keys.length()];
                for(int i=1;i<=keys.length();i++){LuaValue key=keys.get(i);names[i-1]=i+". "+(key.istable()?key.get("label").optjstring(eventLabel(key.get("click"))):eventLabel(key));}
                new AlertDialog.Builder(this).setTitle("选择按键（包含超出预览的按键）").setItems(names,(d,n)->editKey(keys.get(n+1),path+".keys["+(n+1)+"]",percent)).setNegativeButton("取消",null).show();
            });
        }
        if(!path.isEmpty()){
            if(percent){
                int index=Integer.parseInt(path.substring(5,path.length()-1));
                button(box,"在前面添加一行",v->{if(owner[0]!=null)owner[0].dismiss();change("table.insert(rows, "+index+", {keys={"+NEW_KEY+"}})");});
                button(box,"在后面添加一行",v->{if(owner[0]!=null)owner[0].dismiss();change("table.insert(rows, "+(index+1)+", {keys={"+NEW_KEY+"}})");});
                button(box,"删除此行",v->confirmRemoveLayout(owner,"删除整行及其中所有按键？","table.remove(rows, "+index+")"));
            }else{
                button(box,"添加子行 / 列",v->{if(owner[0]!=null)owner[0].dismiss();addFlexContainer(path,config.length()+1);});
                if(!rootContainer){
                    int bracket=path.lastIndexOf('['),index=Integer.parseInt(path.substring(bracket+1,path.length()-1));String parent=path.substring(0,bracket);
                    button(box,"在前面添加行 / 列",v->{if(owner[0]!=null)owner[0].dismiss();addFlexContainer(parent,index);});
                    button(box,"在后面添加行 / 列",v->{if(owner[0]!=null)owner[0].dismiss();addFlexContainer(parent,index+1);});
                    String remove="table.remove("+parent+", "+index+")";
                    if(!parent.equals("flex_box"))remove+="\nif #"+parent+"==0 and type("+parent+".keys)~='table' then "+parent+".keys={} end";
                    final String removeCode=remove;
                    button(box,"删除此容器",v->confirmRemoveLayout(owner,"删除此容器及其中所有按键、子容器？",removeCode));
                }
            }
        }
        ScrollView sc=new ScrollView(this);sc.addView(box);AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle(path.isEmpty()?"键盘默认宽高":percent?"行属性":"布局容器属性").setView(sc).setNegativeButton("取消",null).setPositiveButton("应用",null);
        if(!path.isEmpty()&&!rootContainer&&tableLength(config.get("keys"))==0)builder.setNeutralButton("创建首个按键",(d,w)->change(config.get("keys").istable()?"table.insert("+path+".keys, "+NEW_KEY+")":path+".keys = {"+NEW_KEY+"}"));
        
        AlertDialog dialog=builder.create();owner[0]=dialog;dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{try{
            StringBuilder code=new StringBuilder();for(int i=0;i<fields.length;i++){
                String field=fields[i];String input=inputs[i]!=null?inputs[i].getText().toString().trim():choices[i].getSelectedItemPosition()==0?"":dirs[choices[i].getSelectedItemPosition()];
                if(input.equals(initial[i])||(field.equals("direction")&&choices[i].getSelectedItemPosition()==0&&!initial[i].isEmpty()&&!initial[i].equals("row")&&!initial[i].equals("column")))continue;String value=input.isEmpty()?"nil":field.equals("style")||field.equals("direction")?quote(input):layoutNumber(input,percent,field);
                code.append(path.isEmpty()?field:path+"."+field).append(" = ").append(value).append('\n');
            }if(code.length()==0||change(code.toString()))dialog.dismiss();
        }catch(Exception e){error(e);}}));dialog.show();
    }
    private void confirmRemoveLayout(AlertDialog[] owner,String message,String code){new AlertDialog.Builder(this).setMessage(message).setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->{if(owner[0]!=null)owner[0].dismiss();change(code);}).show();}
    private void addFlexContainer(String path,int index){new AlertDialog.Builder(this).setTitle("新建布局容器").setItems(new String[]{"横向（row）","纵向（column）"},(d,n)->change("table.insert("+path+", "+index+", {direction="+quote(n==0?"row":"column")+", keys={"+NEW_KEY+"}})")).setNegativeButton("取消",null).show();}
    private String layoutNumber(String input,boolean percent,String field){
        double n=Double.parseDouble(input);if(Double.isNaN(n)||Double.isInfinite(n)||(n<0&&!field.equals("x")&&!field.equals("y"))||Math.abs(n)>Integer.MAX_VALUE||(!percent&&!field.equals("grow")&&n!=Math.floor(n)))throw new IllegalArgumentException("请输入有效的"+(percent?(field.equals("x")||field.equals("y")?"坐标百分比":"非负百分比"):field.equals("grow")?"非负权重":"非负整数尺寸"));
        return Double.toString(n);
    }
    /** Pick a reference, not the label or a copy of the preset definition. */
    private void chooseKeyEvent(TextView target,String field, String[] values, int index){
        final List<PresetKeyConfig> all=presetKeys==null?Collections.emptyList():presetKeys;
        LinearLayout content=column();
        if(presetKeys==null) text(content,"无法加载预设按键，仍可直接输入。");
        EditText search=new EditText(this);search.setSingleLine(true);search.setHint("搜索名称、标签、描述或事件");styleInput(search);content.addView(search);
        CheckBox local=new CheckBox(this);local.setText("仅显示主题定义");local.setTextColor(ui.ink);content.addView(local);
        TextView count=ui.label("",13,ui.muted,false);content.addView(count);
        ListView list=new ListView(this);list.setDividerHeight(dp(1));content.addView(list,new LinearLayout.LayoutParams(-1,dp(300)));
        ArrayList<PresetKeyConfig> visible=new ArrayList<>();
        ArrayAdapter<PresetKeyConfig> adapter=new ArrayAdapter<PresetKeyConfig>(this,android.R.layout.simple_list_item_1,visible){
            @Override public View getView(int pos,View convert,android.view.ViewGroup parent){
                PresetKeyConfig key=getItem(pos);String label=key.summary();if(key.name.equals(values[index]))label="✓ "+label;
                TextView row=ui.label(label,15,ui.ink,false);row.setPadding(dp(12),dp(10),dp(12),dp(10));row.setMinHeight(dp(52));ui.clickable(row,ui.surface,8,0);return row;
            }
        };list.setAdapter(adapter);
        Runnable filter=()->{String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);visible.clear();for(PresetKeyConfig key:all){if(local.isChecked()&&!key.local)continue;if((key.name+" "+Arrays.toString(key.values)).toLowerCase(Locale.ROOT).contains(q))visible.add(key);}adapter.notifyDataSetChanged();count.setText(visible.isEmpty()?"没有匹配的预设按键，可返回直接输入。":"共 "+visible.size()+" 个预设按键");};
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){filter.run();}public void afterTextChanged(Editable e){}});local.setOnCheckedChangeListener((v,c)->filter.run());filter.run();
        AlertDialog picker=new AlertDialog.Builder(this).setTitle(propertyName(field)+" · 选择预设按键").setView(content).setNegativeButton("取消",null).setNeutralButton("清除",(d,w)->setKeyEvent(target,values,index,"" )).setPositiveButton("直接输入",(d,w)->inputKeyEvent(target,field,values,index)).create();
        list.setOnItemClickListener((parent,view,pos,id)->{setKeyEvent(target,values,index,visible.get(pos).name);picker.dismiss();});
        picker.show();picker.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }
    private void setKeyEvent(TextView target,String[] values,int index,String value){
        values[index]=value;
        target.setText(value.isEmpty()?"未设置 · 点击选择":value);
        target.setTextColor(value.isEmpty()?ui.muted:ui.ink);
    }
    private void inputKeyEvent(TextView target,String field,String[] values,int index){
        LinearLayout content=column();
        EditText input=new EditText(this);input.setSingleLine(true);styleInput(input);
        input.setHint("输入事件或预设名称");input.setText(values[index]);input.selectAll();content.addView(input);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(propertyName(field)+" · 直接输入").setView(content)
            .setNegativeButton("取消",null).setPositiveButton("应用",(d,w)->setKeyEvent(target,values,index,input.getText().toString())).create();
        dialog.show();input.requestFocus();dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }
    private TextView addKeyEventSelector(LinearLayout box,String field,String[] values,int index){
        LinearLayout row=new LinearLayout(this);row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14),dp(8),dp(14),dp(8));row.setMinimumHeight(dp(56));ui.clickable(row,ui.surface,12,ui.muted);
        TextView value=ui.label("",15,ui.ink,false);value.setSingleLine(true);value.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(value,new LinearLayout.LayoutParams(0,-2,1));
        TextView arrow=ui.label("⌄",24,ui.accent,true);arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(arrow,new LinearLayout.LayoutParams(dp(28),-2));
        setKeyEvent(value,values,index,values[index]);
        row.setFocusable(true);row.setOnClickListener(v->chooseKeyEvent(value,field,values,index));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,0,0,dp(8));box.addView(row,lp);return value;
    }
    private void insertKey(String path,int index,boolean percent){
        org.luaj.LuaTable key=new org.luaj.LuaTable();key.set("click",LuaValue.valueOf("a"));
        editKey(key,path,percent,index);
    }
    private void editKey(LuaValue k,String path,boolean percent){editKey(k,path,percent,0);}
    private void editKey(LuaValue k,String path,boolean percent,int insertIndex){
        boolean absolute=absoluteKeyboard();
        String[] fields=absolute?new String[]{"label","click","long_click","swipe_left","swipe_right","swipe_up","swipe_down","combo","style","width","height","x","y","hint","hint_long","hint_up","hint_down","hint_left","hint_right"}:percent?new String[]{"label","click","long_click","swipe_left","swipe_right","swipe_up","swipe_down","combo","style","width","height","hint","hint_long","hint_up","hint_down","hint_left","hint_right"}:new String[]{"label","click","long_click","swipe_left","swipe_right","swipe_up","swipe_down","combo","style","width","height","grow","hint","hint_long","hint_up","hint_down","hint_left","hint_right"};
        LinearLayout box=column();EditText[] edits=new EditText[fields.length];String[] initial=new String[fields.length];String[] eventValues=new String[fields.length];
        for(int i=0;i<fields.length;i++){
            if(i==0)section(box,"基本属性",null);if(i==2)section(box,"手势事件","可直接输入事件或选择预设按键名称。");if(i==8)section(box,"外观与布局",absolute?"坐标和宽高均为键盘总尺寸百分比；x/y 默认 0，宽高留空继承键盘默认值。":percent?"宽高为键盘总尺寸的百分比，留空继承行属性。":"宽高为 dp，留空自动布局；grow 为伸展权重。");
            final String field=fields[i];boolean event=i>=1&&i<=7;if(field.equals("hint"))section(box,"助记文字","方向助记留空时使用对应滑动事件的标签。");
            text(box,(field.equals("x")?"水平坐标":field.equals("y")?"垂直坐标":field.equals("combo")?"组合按键":propertyName(field))+" ("+field+")");
            LuaValue val=k.get(field);initial[i]=val.isnil()?"":val.tojstring();
            if(event){eventValues[i]=initial[i];addKeyEventSelector(box,field,eventValues,i);if(val.istable()||val.isfunction())text(box,"当前为复杂事件；不修改则保留原值。");}
            else {EditText e=new EditText(this);e.setSingleLine(true);styleInput(e);if(i>=9&&!field.startsWith("hint")){e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|(field.equals("x")||field.equals("y")?android.text.InputType.TYPE_NUMBER_FLAG_SIGNED:0));if(absolute)e.setHint("默认 "+(field.equals("width")?model.get("key_width").optdouble(20):field.equals("height")?model.get("key_height").optdouble(10):0)+" %");}e.setText(initial[i]);edits[i]=e;box.addView(e);}
        }
        ScrollView scroll=new ScrollView(this);scroll.addView(box);
        AlertDialog d=new AlertDialog.Builder(this).setTitle(insertIndex>0?"添加按键":"编辑按键").setView(scroll).setNegativeButton("取消",null).setPositiveButton("应用",null).create();
        d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{StringBuilder code=new StringBuilder();try{for(int i=0;i<fields.length;i++){String input=edits[i]==null?eventValues[i]:edits[i].getText().toString();if(insertIndex==0&&input.equals(initial[i]))continue;if(insertIndex>0&&input.isEmpty())continue;String val=input.isEmpty()?"nil":i>=9&&!fields[i].startsWith("hint")?layoutNumber(input,percent,fields[i]):quote(input);if(insertIndex>0)code.append(fields[i]).append(" = ").append(val).append(", ");else code.append(path).append('.').append(fields[i]).append(" = ").append(val).append('\n');}String patch=insertIndex>0?"table.insert("+path+", "+insertIndex+", {"+code+"})":code.toString();if(patch.isEmpty()||change(patch))d.dismiss();}catch(Exception e){error(e);}}));
        d.show();d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }
    /** Merge is an explicit operation, never part of ordinary Save. Include any
     * unsaved visual/patch edits in the draft, but do not change files at preview. */
    private void startMerge(){
        if(file==null||mode==3||editingBase||mergeDraft!=null||busy)return;
        syncRaw();final File target=file;final String base=baseSource,diskPatch=original,usedPatch=source;
        if(usedPatch.trim().isEmpty()){Toast.makeText(this,"没有可合并的补丁",Toast.LENGTH_SHORT).show();return;}
        background("正在生成合并预览…",()->{
            if(!read(target).equals(base)||!LuaPatchManager.sameContent(LuaPatchManager.read(target),diskPatch))throw new IOException("原始源码或补丁已变化，请重新打开文件");
            LuaSourceMerger.Result result=LuaSourceMerger.merge(base,usedPatch,LuaSourceMerger::evaluateFile);
            // File loading and the editor's string loading differ for some Unicode
            // strings in this LuaJ fork. Check both environments before offering Save.
            LuaSourceMerger.verifyEquivalent(base,usedPatch,result.source,LuaSourceMerger::evaluateEditor);
            return new MergeDraft(target,base,diskPatch,usedPatch,result);
        },draft->{mergeDraft=draft;render();});
    }
    private void syncMergeDraft(){if(mergeDraft!=null&&mergeDraft.page==0&&codeEditor!=null)mergeDraft.merged=codeEditor.getText().toString();}
    private void switchMergePage(int page){if(mergeDraft==null||mergeDraft.page==page)return;syncMergeDraft();mergeDraft.page=page;render();}
    private void cancelMerge(){
        if(mergeDraft==null)return;syncMergeDraft();
        new AlertDialog.Builder(this).setTitle("取消合并？").setMessage("只放弃本次合并预览。原始源码、已保存补丁及此前尚未保存的编辑均保留。")
            .setNegativeButton("继续查看",null).setPositiveButton("取消合并",(d,w)->{mergeDraft=null;render();}).show();
    }
    private void renderMergePreview(){
        final MergeDraft draft=mergeDraft;scroll.setVisibility(View.GONE);
        toolbar.setSubtitle(draft.target.getName()+" · "+(draft.page==0?"合并结果":draft.page==1?"原始源码":"当前补丁"));
        codePane=column();codePane.setPadding(dp(12),dp(8),dp(12),dp(8));root.addView(codePane,new LinearLayout.LayoutParams(-1,0,1));
        if(draft.page==0){
            text(codePane,draft.regenerated?"部分表声明已重新生成，内部注释或格式可能变化。可编辑结果；确认前将再次校验配置等价性。":"已尝试原位更新属性。可编辑结果；确认前将再次校验配置等价性。");
            if(!LuaPatchManager.sameContent(draft.usedPatch,draft.diskPatch))text(codePane,"本次合并包含尚未保存的补丁修改。");
        }else text(codePane,"只读对照 · 可上下、左右滑动查看代码。通过更多菜单返回合并结果。");
        codeEditor=new com.androlua.LuaEditor(this);
        boolean dark=(getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES;
        codeEditor.setDark(dark);codeEditor.setTextColor(ui.ink);codeEditor.setBackgroundColor(ui.surface);codeEditor.setWordWrap(false);codeEditor.setShowLineNumbers(true);
        codeEditor.setText(draft.page==0?draft.merged:draft.page==1?draft.base:draft.usedPatch);
        if(draft.page!=0)enableReadOnlyCodeScrolling(codeEditor);
        codePane.addView(codeEditor,new LinearLayout.LayoutParams(-1,0,1));
    }
    /** TextWarrior normally gates touch navigation on focus. Comparison pages stay
     * unfocusable; send gestures directly to its bounded scroll/fling handler. */
    private void enableReadOnlyCodeScrolling(com.androlua.LuaEditor editor){
        editor.setFocusableInTouchMode(false);editor.setFocusable(false);editor.setLongClickable(false);
        com.myopicmobile.textwarrior.android.TouchNavigationMethod navigation=new com.myopicmobile.textwarrior.android.TouchNavigationMethod(editor){
            @Override public boolean onDown(android.view.MotionEvent event){
                super.onDown(event);_isCaretTouched=false;return true;
            }
            // Taps must not position a caret, open the IME or start edit actions.
            @Override public boolean onSingleTapUp(android.view.MotionEvent event){return true;}
            @Override public boolean onDoubleTap(android.view.MotionEvent event){return true;}
            @Override public void onLongPress(android.view.MotionEvent event){}
        };
        editor.setNavigationMethod(navigation);
        editor.setOnTouchListener((view,event)->{navigation.onTouchEvent(event);return true;});
    }
    private void confirmMerge(){
        if(mergeDraft==null||mergeDraft.page!=0||busy)return;syncMergeDraft();final MergeDraft draft=mergeDraft;final String candidate=draft.merged;
        new AlertDialog.Builder(this).setTitle("合并补丁到源码")
            .setMessage("确认后将备份原始源码和补丁，将合并结果写入原始 Lua 文件，并停用旧补丁。普通保存仍然使用独立补丁。"+(draft.regenerated?"\n\n部分表声明重新生成，内部注释和格式可能变化。":""))
            .setNegativeButton("取消",null).setPositiveButton("确认合并",(d,w)->background("正在校验并合并…",()->{
                LuaSourceMerger.verifyEquivalent(draft.base,draft.usedPatch,candidate,LuaSourceMerger::evaluateFile);
                LuaSourceMerger.verifyEquivalent(draft.base,draft.usedPatch,candidate,LuaSourceMerger::evaluateEditor);
                Parsed parsed=parse("",true,candidate);if(parsed.failure!=null)throw parsed.failure;
                File backup=LuaSourceMerger.commit(draft.target,draft.base,draft.diskPatch,draft.usedPatch,candidate);
                return new MergeCommit(parsed,backup);
            },result->{baseSource=candidate;source=original="";mergeDraft=null;editingBase=false;visual=true;install(result.parsed);render();updateEditorSubtitle(true);
                String refresh=refreshSavedLua(draft.target);
                new AlertDialog.Builder(this).setTitle("合并完成").setMessage("补丁已合并到原始源码，旧补丁已停用。"+refresh+"\n\n备份目录：\n"+result.backup.getAbsolutePath()).setPositiveButton("确定",null).show();
            })).show();
    }
    /** The existing TextWarrior editor owns its scroll area; never nest it inside ScrollView. */
    private void renderLuaSource(){
        scroll.setVisibility(View.GONE);
        updateEditorSubtitle(false);
        codePane=column();codePane.setPadding(dp(12),dp(8),dp(12),dp(8));
        root.addView(codePane,new LinearLayout.LayoutParams(-1,0,1));
        text(codePane,mode==3?"YAML · 保存后请部署。":editingBase?"直接修改原文件。已有补丁时，保存前将确认是否备份并移除旧补丁。":"独立 Lua 补丁 · 保存不会修改原文件。");
        codeEditor=new com.androlua.LuaEditor(this);
        boolean dark=(getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES;
        codeEditor.setDark(dark);codeEditor.setTextColor(ui.ink);codeEditor.setBackgroundColor(ui.surface);
        codeEditor.setWordWrap(false);codeEditor.setShowLineNumbers(true);
        if(mode==3){codeEditor.setYamlMode(true);codeEditor.setNonPrintingCharVisibility(yamlWhitespace);}
        codeEditor.setText(editingBase?baseSource:source);
        codePane.addView(codeEditor,new LinearLayout.LayoutParams(-1,0,1));
    }
    private void leaveBaseEditor(){
        background("正在解析…",()->parse(source,true,baseSource),r->{editingBase=false;visual=true;install(r);render();});
    }
    private void saveBaseSource(){
        if(codeEditor==null)return;
        final String input=codeEditor.getText().toString(),previous=baseSource,patch=original;
        final File target=file;
        if(input.equals(previous)){Toast.makeText(this,"原始源码没有修改",Toast.LENGTH_SHORT).show();return;}
        if(mode>=2&&!patch.trim().isEmpty()){
            new AlertDialog.Builder(this).setTitle("原始源码与已有补丁").setMessage("原始源码变更可能导致旧补丁中的按键或行索引错位。继续将备份原始源码与旧补丁，并移除生效的旧补丁；不会自动重绑。取消可保留当前编辑内容。")
                .setNegativeButton("取消",null).setPositiveButton("备份并保存",(d,w)->writeBaseSource(target,input,previous,patch)).show();return;
        }
        writeBaseSource(target,input,previous,patch);
    }
    private void writeBaseSource(File target,String input,String previous,String patch){
        final boolean keepPatch=mode<2&&!patch.trim().isEmpty();
        background("正在校验并保存原始源码…",()->{
            synchronized(LuaPatchManager.class){
            if(!read(target).equals(previous))throw new IOException("原始文件已被其他程序修改，请重新打开后编辑");
            String currentPatch=LuaPatchManager.read(target);
            if(!LuaPatchManager.sameContent(currentPatch,patch))throw new IOException("补丁已变化，请重新打开后编辑");
            Parsed parsed=parse("",true,input);if(parsed.failure!=null)throw parsed.failure;
            if(keepPatch)parsed=parse(patch,true,input);
            File parent=target.getParentFile();File tmp=File.createTempFile("editor-base-", ".tmp",parent);
            File sidecar=LuaPatchManager.file(target),patchBackup=null;
            boolean moved=false,committed=false;
            try{
                try(FileOutputStream out=new FileOutputStream(tmp)){out.write(input.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
                try(FileOutputStream out=new FileOutputStream(new File(parent,target.getName()+".editor.bak"))){out.write(previous.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
                if(!patch.trim().isEmpty()){
                    patchBackup=File.createTempFile(sidecar.getName()+"-", ".editor.bak",parent);
                    if(keepPatch){
                        try(FileOutputStream out=new FileOutputStream(patchBackup)){out.write(currentPatch.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
                    }else{
                        if(!sidecar.renameTo(patchBackup)){patchBackup.delete();throw new IOException("无法备份旧补丁");}
                        moved=true;
                    }
                }
                if(!tmp.renameTo(target))throw new IOException("无法替换原始文件");
                committed=true;
            }finally{
                tmp.delete();
                if(moved&&!committed&&!patchBackup.renameTo(sidecar))throw new IOException("无法恢复旧补丁，备份位于："+patchBackup.getAbsolutePath());
            }
            return parsed;
            }
        },parsed->{baseSource=input;if(!keepPatch&&!patch.trim().isEmpty())source=original="";install(parsed);updateEditorSubtitle(true);Toast.makeText(this,(keepPatch?"原始源码已保存。"+LuaPatchManager.updateMessage(mode==0?"主题":"样式"):patch.trim().isEmpty()?"原始源码已保存。":"原始源码已保存，旧补丁已备份并移除。")+refreshSavedLua(target),Toast.LENGTH_LONG).show();});
    }
    /** Called on the main thread only after the file transaction succeeds.
     * Match the actual base file, not merely its name (many themes use main.lua).
     * Never switch the user's current theme/style just to reload an edited file. */
    private String refreshSavedLua(File saved){
        try{
            String theme=Config.getTheme();
            String style=Config.getStyle();
            File activeTheme=new File(Config.getThemeDir(theme),"main.lua");
            File activeStyle=new File(new File(new File(Config.getThemeDir(theme),"styles"),style),"main.lua");
            File keyboards=new File(Config.getThemeDir(theme),"keyboards");
            File path=saved.getAbsoluteFile();
            boolean reloadTheme=mode==0&&sameFile(path,activeTheme)
                    ||mode==2&&sameFile(keyboards,path.getParentFile());
            boolean reloadStyle=mode==1&&sameFile(path,activeStyle);
            if(!reloadTheme&&!reloadStyle)return "当前未使用此配置，切换后生效。";
            TrimeService service=TrimeService.getInstance();
            if(service==null||service.getRootView()==null)return "下次启动输入法时生效。";
            // These existing service methods rebuild Android Views and must run on main.
            if(reloadTheme)service.setTheme(theme);else service.setStyle(style);
            return reloadTheme?"已刷新当前主题。":"已刷新当前配色样式。";
        }catch(Exception e){
            android.util.Log.e("EditorActivity","Saved Lua refresh failed",e);
            return "配置已保存，但刷新失败，请重新加载主题。";
        }
    }
    /** Deployment is explicit, and uses the same dialog as the launcher. */
    private void confirmSchemaDeploy(File saved){
        if(destroyed||isFinishing())return;
        if (!sameFile(new File(Config.getUserDataDir()), saved.getParentFile())) {
            new AlertDialog.Builder(this).setTitle("方案已保存")
                    .setMessage("已保存到方案组：" + saved.getParentFile().getName()
                            + "。请切换到该方案组后部署。")
                    .setPositiveButton("确定", null).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle("方案已保存")
            .setMessage("是否立即部署 Rime 输入方案，使修改生效？")
            .setNegativeButton("稍后部署",null)
            .setPositiveButton("立即部署",(d,w)->{
                if(!sameFile(new File(Config.getUserDataDir()), saved.getParentFile())){
                    Toast.makeText(this,"当前方案组已切换，请切回编辑的方案组后部署。",Toast.LENGTH_LONG).show();return;
                }
                TrimeService service=TrimeService.getInstance();
                if(service==null||service.getRime()==null||!service.getRime().isReady()){
                    Toast.makeText(this,"方案已保存，请先启动输入法，待初始化完成后再部署。",Toast.LENGTH_LONG).show();return;
                }
                new DeployDialog(this).show();
            }).show();
    }
    private static boolean sameFile(File first, File second) {
        try { return first.getCanonicalFile().equals(second.getCanonicalFile()); }
        catch (IOException e) { return false; }
    }

    private void save(){save(null);}
    private void save(Runnable afterSave){
        if(file==null||busy)return;if(editingBase){saveBaseSource();return;}syncRaw();final boolean lua=mode!=3;final File base=file,target=lua?LuaPatchManager.file(base):base;
        final String input=lua&&source.trim().isEmpty()?"":source,previous=original,baseText=baseSource;
        final boolean targetExisted = schemaTargetExisted;
        background("正在保存…",()->{
            if (!lua) checkScopedSchemaTarget(target);
            // 防止共享方案的本地副本或指定方案组文件在编辑期间被外部修改。
            if (!lua && (target.exists() != targetExisted
                    || targetExisted && !read(target).equals(previous))) {
                throw new IOException("方案文件已变化，请重新打开后编辑");
            }
            if(lua){
                if(!read(base).equals(baseText))throw new IOException("原始文件已变化，请重新打开后编辑");
                if(!LuaPatchManager.sameContent(LuaPatchManager.read(base),previous))throw new IOException("补丁文件已被其他程序修改，请重新打开后编辑");
                if(!LuaPatchManager.sameContent(input,previous)){
                    if(mode==1)paletteEdits.evaluate(baseText,input);else evaluatePatched(baseText,input);
                }
                return LuaPatchManager.savePatch(base,baseText,previous,input);
            }
            File parent=target.getParentFile();if(!parent.exists()&&!parent.mkdirs())throw new IOException("无法创建目录");
            File tmp=File.createTempFile("editor-", ".tmp",parent);
            try{
                if(!(lua&&input.isEmpty()))try(FileOutputStream out=new FileOutputStream(tmp)){out.write(input.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
                if(target.exists()){try(FileOutputStream out=new FileOutputStream(new File(parent,target.getName()+".editor.bak"))){out.write(read(target).getBytes(StandardCharsets.UTF_8));out.getFD().sync();}}
                if(lua&&input.isEmpty()){if(target.exists()&&!target.delete())throw new IOException("无法移除补丁文件");}
                else if(!tmp.renameTo(target))throw new IOException("无法替换文件");
            }finally{tmp.delete();}
            return input;
        },saved->{source=original=saved;if(codeEditor!=null&&!codeEditor.getText().toString().equals(saved))codeEditor.setText(saved);removeResolvedAppearanceNotice();updateEditorSubtitle(true);if(lua)Toast.makeText(this,"补丁已保存。"+refreshSavedLua(base),Toast.LENGTH_LONG).show();else {schemaTargetExisted=true;confirmSchemaDeploy(base);}if(afterSave!=null)afterSave.run();});
    }
}
