package com.osfans.trime.keyboard;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ImageSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.osfans.trime.Config;
import com.osfans.trime.Event;
import com.osfans.trime.TrimeService;
import com.osfans.trime.core.MenuSnapshot;
import com.osfans.trime.core.Rime;
import com.osfans.trime.core.SchemaItem;
import com.osfans.trime.dialog.MenuAppearanceChoices;
import com.osfans.trime.editor.EditorActivity;
import com.osfans.trime.theme.KeyStyle;
import com.osfans.trime.theme.Style;
import com.osfans.trime.theme.ThemeManager;
import com.osfans.trime.util.Function;

import org.luaj.LuaTable;
import org.luaj.LuaValue;
import java.io.File;

/** A native key-area panel; mandatory Rime controls are separate from editable menu.keys. */
public final class MenuKeyboardView extends LinearLayout {
    private final TrimeService service;
    private final Runnable close;
    private final Style style;
    private final MenuPanelUi panelUi;
    private final LinearLayout header,body;
    private final ScrollView scroll;
    private enum Page { MENU,SCHEMES,THEMES,COLORS }
    private Page page=Page.MENU;
    private MenuAppearanceChoices appearance;
    private boolean disposed;
    private String fingerprint="";
    private final Runnable refreshTask=()->{if(!disposed&&isAttachedToWindow())refresh();};

    public MenuKeyboardView(Context context,TrimeService service,Runnable close){
        super(context);this.service=service;this.close=close;
        setOrientation(VERTICAL);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        MenuPanelUi.allowShadows(this);
        setContentDescription("输入法菜单");
        style=new Style(MenuStyle.resolve(ThemeManager.getStyle().getTable()));
        panelUi=new MenuPanelUi(context,style.getTable(),new MenuPanelUi.Media(){
            public void icon(TextView target,String name,int color,int pixels){LuaTable table=new LuaTable();table.set("text_color",color);table.set("text_size",pixels/getResources().getDisplayMetrics().density);CharSequence span=new KeyStyle(table).getSpan(name);if(span instanceof Spanned)target.setText(span);}
            public void background(View target,String name){File file=Config.findStyleMedia(name,"images");if(file!=null)target.setBackground(new com.androlua.LuaBitmapDrawable(file.getAbsolutePath()));}
            public void font(TextView target,LuaValue face){target.setTypeface(face.istable()?new KeyStyle(face).getFont():android.graphics.Typeface.DEFAULT);}
        });
        setBackground(ThemeManager.getStyle().getBoolean("shared_background",false)?null:style.getBackground(0xffdddddd));
        LiquidGlassFrameLayout.configureBackdrop(this,style);
        int padding=dimension(style,"padding",10,0,40);setPadding(padding,0,padding,padding);
        header=new LinearLayout(context);header.setGravity(Gravity.CENTER_VERTICAL);
        MenuPanelUi.allowShadows(header);
        addView(header,new LayoutParams(-1,dimension(style.getStyle("title"),"height",40,36,80)));
        scroll=MenuPanelUi.scrollViewport(context);
        scroll.setVerticalScrollBarEnabled(false);addView(scroll,new LayoutParams(-1,0,1));
        body=new LinearLayout(context);body.setOrientation(VERTICAL);MenuPanelUi.allowShadows(body);scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        refresh();
    }
    private int dp(float value){return (int)(getResources().getDisplayMetrics().density*value+.5f);}
    private int dimension(Style s,String key,int fallback,int min,int max){return dp(Math.max(min,Math.min(max,s.getInt(key,fallback))));}
    private KeyStyle face(String name){return new KeyStyle(style.getStyle(name).getTable());}
    private TextView text(String value,KeyStyle face){
        TextView view=new TextView(getContext());view.setText(value);view.setTextColor(face.getTextColor());
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP,Math.max(8,Math.min(48,face.getTextSize())));
        view.setTextColor(new ColorStateList(new int[][]{new int[]{android.R.attr.state_pressed},new int[]{}},new int[]{face.getStyle("pressed").getColor("text_color",face.getTextColor()),face.getTextColor()}));
        view.setDuplicateParentStateEnabled(true);view.setTypeface(face.getFont());view.setGravity(Gravity.CENTER_VERTICAL);view.setIncludeFontPadding(false);
        return view;
    }
    private void clickable(View view,Style face,Runnable action){
        StateListDrawable states=new StateListDrawable();states.addState(new int[]{android.R.attr.state_pressed},face.getStyle("pressed",face).getBackground(face.getBackgroundColor(0)));
        states.addState(new int[]{},face.getBackground(0));view.setBackground(states);
        view.setElevation(face.getSize("elevation",0));
        if(android.os.Build.VERSION.SDK_INT>=28){view.setOutlineAmbientShadowColor(face.getColor("shadow_color",0));view.setOutlineSpotShadowColor(face.getColor("shadow_color",0));}
        view.setClickable(true);view.setFocusable(true);view.setOnClickListener(v->action.run());
    }
    private TextView action(String label,String name,Runnable run){
        TextView view=text(label,face(name));view.setDuplicateParentStateEnabled(false);view.setGravity(Gravity.CENTER);view.setPadding(dp(10),dp(4),dp(10),dp(4));view.setSingleLine(true);view.setEllipsize(TextUtils.TruncateAt.END);
        view.setMinHeight(dp(40));clickable(view,style.getStyle(name),run);return view;
    }
    private void heading(){
        String title=page==Page.SCHEMES?"切换方案":page==Page.THEMES?"选择主题":page==Page.COLORS?"选择配色":"菜单";
        header.removeAllViews();header.addView(panelUi.header(title,page!=Page.MENU,this::back,()->edit(true)),new LayoutParams(-1,-1));
    }
    private void showPage(Page target){page=target;fingerprint="";refresh();scroll.scrollTo(0,0);}
    public void showSchemes(){showPage(Page.SCHEMES);}
    private void showAppearance(boolean themes){appearance=new MenuAppearanceChoices(themes);showPage(themes?Page.THEMES:Page.COLORS);}
    public void back(){if(page!=Page.MENU){appearance=null;showPage(Page.MENU);}else close.run();}
    private boolean modeEvent(Event event){
        return event.getCode()==KeyEvent.KEYCODE_SWITCH_CHARSET
                &&TextUtils.isEmpty(event.getCommit())&&TextUtils.isEmpty(event.getText())
                &&("small_mode".equals(event.getToggle())||"float_mode".equals(event.getToggle()));
    }
    private void activate(Event event){
        if(disposed)return;
        if(modeEvent(event)){service.onEvent(event);requestRefresh();return;}
        if(TextUtils.isEmpty(event.getCommit())&&TextUtils.isEmpty(event.getText())&&TextUtils.isEmpty(event.getSelect())){
            if(event.getCode()==KeyEvent.KEYCODE_SETTINGS){
                if("theme".equals(event.getOption())){showAppearance(true);return;}
                if("color".equals(event.getOption())){showAppearance(false);return;}
            }else if(event.getCode()==KeyEvent.KEYCODE_PROG_RED){showAppearance(false);return;}
        }
        close.run();service.onEvent(event);
    }
    public void dispose(){disposed=true;removeCallbacks(refreshTask);}
    public void requestRefresh(){if(disposed)return;removeCallbacks(refreshTask);postDelayed(refreshTask,24);}
    @Override protected void onDetachedFromWindow(){removeCallbacks(refreshTask);super.onDetachedFromWindow();}
    private void edit(boolean buttons){
        File file=new File(Config.getStyleDir(Config.getStyle()),"main.lua");
        if(!file.isFile()){Toast.makeText(getContext(),"当前样式文件不存在，请在资源管理中选择样式",Toast.LENGTH_SHORT).show();return;}
        close.run();
        Intent intent=new Intent(getContext(),EditorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.putExtra(EditorActivity.MODE,1).putExtra(EditorActivity.EXTRA_FILE,file.getAbsolutePath())
                .putExtra(EditorActivity.EXTRA_PALETTE_GROUP,"menu").putExtra(EditorActivity.EXTRA_MANAGE_BUTTONS,buttons);
        getContext().startActivity(intent);
    }
    public void refresh(){
        if(disposed)return;
        Rime rime=service.getRime();MenuSnapshot snapshot=rime!=null&&rime.isReady()?rime.menuSnapshot():null;
        StringBuilder stamp=new StringBuilder(page.name());
        if(snapshot!=null){stamp.append(snapshot.schemaId).append(snapshot.smallMode).append(snapshot.floatMode);for(SchemaItem item:snapshot.schemes)stamp.append(item.getId()).append(item.getName());for(MenuSnapshot.Option opt:snapshot.switches)stamp.append(opt.index).append(opt.label).append(opt.nextLabel);}
        if(stamp.toString().equals(fingerprint))return;fingerprint=stamp.toString();
        heading();body.removeAllViews();refreshBody(rime,snapshot);MenuPanelUi.insetShadows(scroll,body);
    }
    private void refreshBody(Rime rime,MenuSnapshot snapshot){
        if(page==Page.THEMES||page==Page.COLORS){
            if(appearance.items.isEmpty()){row(text("暂无主题，请先导入或部署主题",face("schema")),dp(48));return;}
            for(MenuAppearanceChoices.Item item:appearance.items){
                row(panelUi.choice(item.label,appearance.themes?"主题":"配色",item.selected,()->{
                    if(disposed)return;
                    if(appearance.apply(item)){if(!disposed)back();}
                    else{Toast.makeText(getContext(),"配置已变化，请重新选择",Toast.LENGTH_SHORT).show();back();}
                }),dimension(style.getStyle("schema"),"height",48,40,100));
            }return;
        }
        if(snapshot==null){body.addView(text("输入引擎尚未就绪",face("key")));return;}
        if(page==Page.SCHEMES){
            if(snapshot.schemes.isEmpty()){
                body.addView(action("暂无启用方案 · 前往管理","schema",()->{close.run();service.showSchemaDialog();}));return;
            }
            for(SchemaItem item:snapshot.schemes){
                View view=panelUi.schema(item.getName().trim().isEmpty()?item.getId():item.getName(),true,snapshot.schemaId.equals(item.getId()),()->{
                    if(!item.getId().equals(snapshot.schemaId)&&!rime.selectSchema(item.getId())){Toast.makeText(getContext(),"方案切换失败",Toast.LENGTH_SHORT).show();return;}
                    Function.saveString(getContext(),"select_schema_id",item.getId());showPage(Page.MENU);
                });row(view,dimension(style.getStyle("schema"),"height",48,40,100));
            }return;
        }
        View scheme=panelUi.schema(snapshot.schemaName.isEmpty()?snapshot.schemaId:snapshot.schemaName,false,true,this::showSchemes);
        row(scheme,dimension(style.getStyle("schema"),"height",48,40,100));
        if(snapshot.switches.isEmpty())row(text("当前方案没有可显示的开关",face("switch")),dp(40));
        else{
            int count=0;LinearLayout line=null;
            for(MenuSnapshot.Option option:snapshot.switches){
                if(count++%4==0){line=new LinearLayout(getContext());MenuPanelUi.allowShadows(line);row(line,dimension(style.getStyle("switch"),"height",44,36,100));}
                View toggle=panelUi.option(option.label,option.nextLabel,()->{rime.toggleMenuSwitch(snapshot.schemaId,option.index);fingerprint="";refresh();});
                LayoutParams lp=new LayoutParams(0,-1,1);lp.setMargins(dp(3),0,dp(3),0);line.addView(toggle,lp);
            }
        }
        LayoutParams divider=new LayoutParams(-1,dp(1));divider.bottomMargin=dp(6);body.addView(panelUi.divider(),divider);
        LuaValue keys=style.get("keys").opttable(new LuaTable());int columns=Math.max(1,Math.min(8,style.getInt("column_count",4)));
        int spacing=dimension(style,"spacing",8,0,32),height=dimension(style,"item_height",64,44,160);
        LinearLayout line=null;
        for(int i=1;i<=keys.length();i++){
            if((i-1)%columns==0){line=new LinearLayout(getContext());MenuPanelUi.allowShadows(line);row(line,height);}
            final LuaValue entry=keys.get(i);Event event;
            try{LuaValue click=entry.istable()?entry.get("click"):LuaValue.NIL;event=click.isnil()?(entry.istable()?new Event(entry):new Event(entry.tojstring())):click.istable()?new Event(click):new Event(click.tojstring());}catch(Exception e){continue;}
            String label=entry.istable()?entry.get("label").optjstring(event.getLabel()):event.getLabel();
            if(label==null||label.isEmpty())label="按钮 "+i;
            KeyStyle key=face("key");LuaValue named=entry.istable()?entry.get("style"):LuaValue.NIL;
            if(named.type()==LuaValue.TSTRING)key=ThemeManager.getStyle().getKeyStyle(named.tojstring(),key);
            String image=entry.istable()?entry.get("icon").optjstring(label):label;
            View tile=panelUi.tile(label,image,key.getTable(),modeEvent(event)?snapshot.mode(event.getToggle()):null,()->activate(event));
            LayoutParams lp=new LayoutParams(0,-1,1);lp.setMargins(spacing/2,0,spacing/2,0);line.addView(tile,lp);
        }
        if(line!=null){int remainder=keys.length()%columns;for(int n=remainder;n>0&&n<columns;n++)line.addView(new View(getContext()),new LayoutParams(0,-1,1));}
    }
    private void row(View view,int height){LayoutParams lp=new LayoutParams(-1,height);lp.bottomMargin=dimension(style,"spacing",8,0,32);body.addView(view,lp);}
}
