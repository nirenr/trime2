package com.osfans.trime.dialog;

import com.osfans.trime.Config;
import com.osfans.trime.KeyboardState;
import com.osfans.trime.editor.LuaPatchManager;
import org.luaj.Globals;
import org.luaj.LuaTable;
import org.luaj.LuaValue;
import org.luaj.lib.jse.JsePlatform;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Appearance choices for the key-area menu, using the existing save/reload path. */
public final class MenuAppearanceChoices {
    public static final class Item {
        public final String id,label;
        public final boolean selected;
        private Item(String id,String label,boolean selected){this.id=id;this.label=label;this.selected=selected;}
    }
    public final boolean themes;
    public final KeyboardState state;
    public final List<Item> items;
    private final String theme;

    public MenuAppearanceChoices(boolean themes){
        this.themes=themes;state=Config.getKeyboardState();theme=Config.getTheme(state);
        String current=themes?theme:Config.getStyle(state);
        boolean inherited=themes?state.fallback()!=null&&!Config.hasThemeOverride(state):!Config.hasStyleOverride(state);
        List<Item> choices=new ArrayList<>();
        for(String id:themes?Config.getThemes():Config.getStyles(state)){
            File source=source(id);
            String label=displayName(themes?id:theme,source,id);
            choices.add(new Item(id,label,!inherited&&id.equals(current)));
        }
        OptionsDialog.LocaleComparator comparator=new OptionsDialog.LocaleComparator();
        choices.sort((a,b)->{int result=comparator.compare(a.label,b.label);return result!=0?result:comparator.compare(a.id,b.id);});
        if(!themes||state.fallback()!=null){
            String label=themes?"继承"+state.fallback().label+"主题":"使用继承或主题默认样式";
            choices.add(0,new Item(null,label,inherited));
        }
        items=Collections.unmodifiableList(choices);
    }
    private File source(String id){
        return themes?new File(Config.getThemeDir(id),"main.lua"):new File(Config.getThemeDir(theme),"styles/"+id+"/main.lua");
    }
    private static String displayName(String theme,File source,String fallback){
        String label=resourceName(theme,source,fallback);
        return label.equals(fallback)?fallback:label+" ("+fallback+")";
    }
    /** Effective selection shown by the fixed entry, including inherited values. */
    public static String currentName(boolean themes){
        String theme=Config.getTheme();String id=themes?theme:Config.getStyle();
        File source=themes?new File(Config.getThemeDir(theme),"main.lua"):new File(Config.getThemeDir(theme),"styles/"+id+"/main.lua");
        return resourceName(theme,source,id);
    }
    public static String resourceName(String theme,File source,String fallback){
        Globals globals=JsePlatform.standardGlobals();globals.finder=AppearanceDialogSupport.finder(theme);
        LuaTable env=new LuaTable(),meta=new LuaTable();meta.set("__index",globals);env.setmetatable(meta);
        try{globals.loadfilex(source.getAbsolutePath(),env).call();LuaPatchManager.applyFile(globals,env,source);}catch(Exception ignored){/* A broken optional name must not hide an installed choice. */}
        LuaValue name=env.get("name");String label=name.type()==LuaValue.TSTRING?name.tojstring().trim():"";
        return label.isEmpty()?fallback:label;
    }
    /** A detached menu or a removed resource must not change another mode's settings. */
    public boolean apply(Item item){
        if(!items.contains(item)||state!=Config.getKeyboardState()||!theme.equals(Config.getTheme(state)))return false;
        if(item.id!=null&&!source(item.id).isFile())return false;
        if(item.selected)return true;
        AppearanceDialogSupport.apply(themes?AppearanceDialogSupport.Target.THEME:AppearanceDialogSupport.Target.STYLE,state,null,()->{
            if(themes){if(item.id==null)Config.clearTheme(state);else Config.setTheme(item.id,state);}
            else{if(item.id==null)Config.clearStyle(state);else Config.setStyle(item.id,state);}
        },null);
        return true;
    }
}
