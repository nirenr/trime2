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
import com.osfans.trime.Key;
import com.osfans.trime.Event;
import com.osfans.trime.TrimeService;
import com.osfans.trime.core.MenuSnapshot;
import com.osfans.trime.core.Rime;
import com.osfans.trime.core.SchemaItem;
import com.osfans.trime.dialog.MenuAppearanceChoices;
import com.osfans.trime.dialog.MenuGroupChoices;
import com.osfans.trime.dialog.MenuResourceChoices;
import com.androlua.LuaActivity;
import android.net.Uri;
import com.osfans.trime.editor.EditorActivity;
import com.osfans.trime.theme.KeyStyle;
import com.osfans.trime.theme.Style;
import com.osfans.trime.theme.ThemeManager;
import com.osfans.trime.util.Function;

import org.luaj.LuaTable;
import org.luaj.LuaValue;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Native key-area menu and its selection pages. */
public final class MenuKeyboardView extends LinearLayout {
    private final TrimeService service;
    private final Runnable close;
    private final Style style;
    private final MenuPanelUi panelUi;
    private final LinearLayout header,body;
    private final ScrollView scroll;
    private final java.util.Set<String> menuOptions;
    private enum Page { MENU,SWITCHES,EFFECTS,GROUPS,SCHEMES,THEMES,STYLES,SCRIPTS,TOOLS }
    private Page page=Page.MENU;
    private MenuAppearanceChoices appearance;
    private MenuGroupChoices groups;
    private MenuResourceChoices resources;
    private String appearanceKey="",themeName="",styleName="";
    private boolean disposed;
    private String fingerprint="";
    private final Runnable refreshTask=()->{if(!disposed&&isAttachedToWindow())refresh();};

    public MenuKeyboardView(Context context,TrimeService service,Runnable close){
        super(context);this.service=service;this.close=close;
        setOrientation(VERTICAL);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        MenuPanelUi.allowShadows(this);
        setContentDescription("输入法菜单");
        style=new Style(MenuStyle.resolve(ThemeManager.getStyle().getTable()));
        menuOptions=MenuKeyState.toggles(style.get("keys"),Key.presetKeys);
        menuOptions.addAll(Arrays.asList(MenuStyle.effectToggleNames()));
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
        String title=page==Page.SWITCHES?"方案开关":page==Page.EFFECTS?"键盘特效":page==Page.GROUPS?"选择方案组":page==Page.SCHEMES?"选择输入方案":page==Page.THEMES?"选择主题":page==Page.STYLES?"选择样式":page==Page.SCRIPTS?"脚本":page==Page.TOOLS?"工具":"菜单";
        header.removeAllViews();header.addView(panelUi.header(title,page!=Page.MENU,this::back,()->edit(true)),new LayoutParams(-1,-1));
    }
    private void showPage(Page target){page=target;fingerprint="";refresh();scroll.scrollTo(0,0);}
    public void showSchemes(){showPage(Page.SCHEMES);}
    private void showGroups(){groups=new MenuGroupChoices();showPage(Page.GROUPS);}
    private void showAppearance(boolean themes){appearance=new MenuAppearanceChoices(themes);showPage(themes?Page.THEMES:Page.STYLES);}
    private void showResources(boolean tools){resources=new MenuResourceChoices(tools);showPage(tools?Page.TOOLS:Page.SCRIPTS);}
    public void showEffects(){showPage(Page.EFFECTS);}
    public void back(){if(page!=Page.MENU){appearance=null;groups=null;resources=null;showPage(Page.MENU);}else close.run();}
    private boolean toggleEvent(Event event){
        return event.getCode()==KeyEvent.KEYCODE_SWITCH_CHARSET
                &&TextUtils.isEmpty(event.getCommit())&&TextUtils.isEmpty(event.getText());
    }
    private void activate(Event event){
        if(disposed)return;
        if(toggleEvent(event)){service.onEvent(event);requestRefresh();return;}
        if(TextUtils.isEmpty(event.getCommit())&&TextUtils.isEmpty(event.getText())&&TextUtils.isEmpty(event.getSelect())){
            if(event.getCode()==KeyEvent.KEYCODE_SETTINGS){
                if("theme".equals(event.getOption())){showAppearance(true);return;}
                if("color".equals(event.getOption())){showAppearance(false);return;}
                if("group".equals(event.getOption())){showGroups();return;}
                if("schema".equals(event.getOption())){showSchemes();return;}
                if("scripts".equals(event.getOption())){showResources(false);return;}
                if("tools".equals(event.getOption())){showResources(true);return;}
                if("keyboard_effects".equals(event.getOption())){showEffects();return;}
            }else if(event.getCode()==KeyEvent.KEYCODE_PROG_RED){showAppearance(false);return;}
        }
        close.run();service.onEvent(event);
    }
    public void dispose(){disposed=true;removeCallbacks(refreshTask);}
    public void requestRefresh(){if(disposed)return;removeCallbacks(refreshTask);postDelayed(refreshTask,24);}
    @Override protected void onDetachedFromWindow(){removeCallbacks(refreshTask);super.onDetachedFromWindow();}
    private void edit(boolean buttons){
        boolean effectsPage=page==Page.EFFECTS;
        File file=new File(Config.getStyleDir(Config.getStyle()),"main.lua");
        if(!file.isFile()){Toast.makeText(getContext(),"当前样式文件不存在，请在资源管理中选择样式",Toast.LENGTH_SHORT).show();return;}
        close.run();
        Intent intent=new Intent(getContext(),EditorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.putExtra(EditorActivity.MODE,1).putExtra(EditorActivity.EXTRA_FILE,file.getAbsolutePath())
                .putExtra(EditorActivity.EXTRA_PALETTE_GROUP,effectsPage?"keyboard_effects":"menu")
                .putExtra(EditorActivity.EXTRA_MANAGE_BUTTONS,buttons&&!effectsPage);
        getContext().startActivity(intent);
    }
    public void refresh(){
        if(disposed)return;
        Rime rime=service.getRime();MenuSnapshot snapshot=rime!=null&&rime.isReady()?rime.menuSnapshot(menuOptions):null;
        StringBuilder stamp=new StringBuilder(page.name());
        String selectedAppearance=Config.getKeyboardState().name()+"/"+Config.getTheme()+"/"+Config.getStyle();
        if(!selectedAppearance.equals(appearanceKey)){
            appearanceKey=selectedAppearance;themeName=MenuAppearanceChoices.currentName(true);styleName=MenuAppearanceChoices.currentName(false);
        }
        stamp.append('|').append(Config.getGroup()).append('|').append(selectedAppearance);
        if(snapshot!=null){stamp.append(snapshot.schemaId).append(snapshot.options);for(SchemaItem item:snapshot.schemes)stamp.append(item.getId()).append(item.getName());for(MenuSnapshot.Option opt:snapshot.switches)stamp.append(opt.index).append(opt.orderKey).append(opt.label).append(opt.nextLabel);}
        for(String toggle:KeyboardEffectConfig.toggleNames())stamp.append('|').append(toggle).append('=').append(Config.isKeyboardEffectEnabled(toggle));
        if(stamp.toString().equals(fingerprint))return;fingerprint=stamp.toString();
        heading();body.removeAllViews();refreshBody(rime,snapshot);MenuPanelUi.insetShadows(scroll,body);
    }
    private void refreshBody(Rime rime,MenuSnapshot snapshot){
        if(page==Page.SCRIPTS||page==Page.TOOLS){
            final MenuResourceChoices choices=resources;
            if(choices.items.isEmpty()){row(text(choices.tools?"暂无工具，请在工具文件夹中添加工具":"暂无脚本，请在脚本文件夹中添加脚本",face("schema")),dp(48));return;}
            for(MenuResourceChoices.Item item:choices.items){
                row(panelUi.resource(item.label,choices.tools?"工具":"脚本",item.icon,()->{
                    if(disposed||resources!=choices||page!=(choices.tools?Page.TOOLS:Page.SCRIPTS))return;
                    if(!choices.isCurrent(item)){
                        Toast.makeText(getContext(),"文件已变化，请重新选择",Toast.LENGTH_SHORT).show();showResources(choices.tools);return;
                    }
                    if(choices.tools){
                        Intent intent=new Intent(service,LuaActivity.class).setData(Uri.parse(item.file.getAbsolutePath()))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NEW_DOCUMENT|Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
                        try{service.startActivity(intent);close.run();}
                        catch(android.content.ActivityNotFoundException|SecurityException error){Toast.makeText(getContext(),"工具打开失败",Toast.LENGTH_SHORT).show();}
                    }else{
                        LuaTable action=new LuaTable();action.set("command",item.name);action.set("label",item.label);
                        close.run();service.onEvent(new Event(action));
                    }
                }),dimension(style.getStyle("schema"),"height",48,40,100));
            }return;
        }
        if(page==Page.GROUPS){
            if(groups.items.isEmpty()){row(text("暂无方案组，请先在资源管理中添加",face("schema")),dp(48));return;}
            for(MenuGroupChoices.Item item:groups.items)row(panelUi.choice(item.label,"方案组",item.selected,()->{
                if(disposed||page!=Page.GROUPS)return;
                if(groups.apply(item,service)){if(!disposed)back();}
                else{Toast.makeText(getContext(),"方案组已变化或引擎尚未就绪，请重新选择",Toast.LENGTH_SHORT).show();back();}
            }),dimension(style.getStyle("schema"),"height",48,40,100));
            return;
        }
        if(page==Page.THEMES||page==Page.STYLES){
            if(appearance.items.isEmpty()){row(text(appearance.themes?"暂无主题，请先导入或部署主题":"暂无样式，请先在资源管理中添加",face("schema")),dp(48));return;}
            for(MenuAppearanceChoices.Item item:appearance.items){
                row(panelUi.choice(item.label,appearance.themes?"主题":"样式",item.selected,()->{
                    if(disposed||page!=Page.THEMES&&page!=Page.STYLES)return;
                    if(appearance.apply(item)){if(!disposed)back();}
                    else{Toast.makeText(getContext(),"配置已变化，请重新选择",Toast.LENGTH_SHORT).show();back();}
                }),dimension(style.getStyle("schema"),"height",48,40,100));
            }return;
        }
        if(page==Page.SCHEMES){
            if(snapshot==null){row(text("输入引擎尚未就绪",face("key")),dp(48));return;}
            if(snapshot.schemes.isEmpty()){
                body.addView(action("暂无启用方案 · 前往管理","schema",()->{close.run();service.showSchemaDialog();}));return;
            }
            for(SchemaItem item:snapshot.schemes){
                final String group=Config.getGroup();
                View view=panelUi.schema(item.getName().trim().isEmpty()?item.getId():item.getName(),true,snapshot.schemaId.equals(item.getId()),()->{
                    if(disposed||page!=Page.SCHEMES||!group.equals(Config.getGroup()))return;
                    if(!item.getId().equals(snapshot.schemaId)&&!rime.selectSchema(item.getId())){Toast.makeText(getContext(),"方案切换失败",Toast.LENGTH_SHORT).show();return;}
                    Function.saveString(getContext(),"select_schema_id",item.getId());showPage(Page.MENU);
                });row(view,dimension(style.getStyle("schema"),"height",48,40,100));
            }return;
        }
        if (page == Page.SWITCHES) {
            menuTiles(rime, snapshot);
            return;
        }
        if (page == Page.EFFECTS) {
            List<View> tiles = new ArrayList<>();
            int index = 0;
            for (int i=0;i<KeyboardEffectConfig.NAMES.length;i++) {
                View tile = customTile(KeyboardEffectConfig.action(i), ++index, snapshot);
                if (tile != null) tiles.add(tile);
            }
            KeyStyle key=face("key");
            tiles.add(panelUi.tile("全部关闭","全部关闭","全部关闭",key.getTable(),"","",()->{
                for(String toggle:KeyboardEffectConfig.toggleNames())Config.setKeyboardEffectEnabled(toggle,false);
                service.refreshKeyboardEffects();
                requestRefresh();
            }));
            panelUi.grid(body, tiles);
            return;
        }
        LinearLayout entries=new LinearLayout(getContext());MenuPanelUi.allowShadows(entries);
        int gap=dimension(style,"spacing",4,0,32);
        String schemaName=snapshot==null?"加载中":snapshot.schemaName.isEmpty()?snapshot.schemaId:snapshot.schemaName;
        String[] labels={"方案组","输入方案","主题","样式"};
        String[] values={MenuGroupChoices.displayName(Config.getGroup()),schemaName,themeName,styleName};
        String[] icons={"group_icon","schema_icon","theme_icon","style_icon"};
        Runnable[] actions={this::showGroups,this::showSchemes,()->showAppearance(true),()->showAppearance(false)};
        for(int i=0;i<labels.length;i++){
            View entry=panelUi.entry(labels[i],values[i],style.getStyle("entry").getString(icons[i],labels[i]),actions[i]);
            LayoutParams lp=new LayoutParams(0,-1,1);if(i>0)lp.leftMargin=gap;entries.addView(entry,lp);
        }
        row(entries,dimension(style.getStyle("entry"),"height",64,64,140));
        LayoutParams divider=new LayoutParams(-1,dp(1));
        divider.bottomMargin=gap;
        body.addView(panelUi.divider(),divider);
        menuTiles(rime, snapshot);
    }

    private void menuTiles(Rime rime, MenuSnapshot snapshot) {
        boolean switchesOnly = page == Page.SWITCHES;
        if (snapshot == null || switchesOnly && snapshot.switches.isEmpty()) {
            row(text(snapshot == null ? "输入引擎尚未就绪" : "当前方案没有可显示的开关", face("key")), dp(40));
            if (switchesOnly) return;
        }
        List<MenuSnapshot.Option> options = snapshot == null ? Collections.emptyList() : snapshot.switches;
        MenuOrder order = new MenuOrder(style.get("keys"), MenuSnapshot.switchIds(options),
                switchesOnly || style.getBoolean("expand_schema_switches", true));
        List<View> tiles = new ArrayList<>();
        for (MenuOrder.Slot slot : order.items()) {
            if (slot.switchIndex >= 0) {
                MenuSnapshot.Option option = options.get(slot.switchIndex);
                tiles.add(panelUi.schemaSwitch(option.label, option.nextLabel, () -> {
                    if (disposed) return;
                    rime.toggleMenuSwitch(snapshot.schemaId, option.index);
                    refresh();
                }));
            } else if (slot.group) {
                tiles.add(panelUi.switchGroup(() -> showPage(Page.SWITCHES)));
            } else if (!switchesOnly && snapshot != null) {
                View tile = customTile(slot.entry, slot.sourceIndex, snapshot);
                if (tile != null) tiles.add(tile);
            }
        }
        panelUi.grid(body, tiles);
    }

    private View customTile(LuaValue entry, int index, MenuSnapshot snapshot) {
        Event event;
        try {
            LuaValue click = entry.istable() ? entry.get("click") : LuaValue.NIL;
            LuaValue action = click.isnil() ? entry : click;
            event = action.istable() ? new Event(action) : new Event(action.tojstring());
        } catch (Exception e) {
            return null;
        }
        String fallback = toggleEvent(event) ? "" : event.getLabel();
        if (fallback == null || fallback.isEmpty()) fallback = "按钮 " + index;
        MenuKeyState.Display display = MenuKeyState.resolve(entry, Key.presetKeys, fallback,
                name -> Config.isKeyboardEffectToggle(name) ? Config.isKeyboardEffectEnabled(name)
                        : snapshot != null && snapshot.option(name));
        KeyStyle key = face("key");
        LuaValue named = entry.istable() ? entry.get("style") : LuaValue.NIL;
        if (named.type() == LuaValue.TSTRING) key = ThemeManager.getStyle().getKeyStyle(named.tojstring(), key);
        return panelUi.tile(display.label, display.icon, display.fallback, key.getTable(),
                display.current, display.next, () -> activate(event));
    }
    private void row(View view,int height){LayoutParams lp=new LayoutParams(-1,height);lp.bottomMargin=dimension(style,"spacing",8,0,32);body.addView(view,lp);}
}
