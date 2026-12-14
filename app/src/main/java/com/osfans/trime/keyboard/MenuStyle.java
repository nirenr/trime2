package com.osfans.trime.keyboard;

import org.luaj.LuaTable;
import org.luaj.LuaValue;

/** Shared, non-mutating menu defaults for the renderer and the Lua style editor. */
public final class MenuStyle {
    private MenuStyle() {}
    /** Use the fewest rows at up to five switches each, with longer rows first. */
    public static int[] switchRowSizes(int count){
        if(count<=0)return new int[0];
        int rows=(count-1)/5+1;
        int[] sizes=new int[rows];
        for(int i=0;i<rows;i++)sizes[i]=count/rows+(i<count%rows?1:0);
        return sizes;
    }
    private static LuaValue field(LuaValue root,String owner,String key,LuaValue fallback){
        LuaValue table=root.get(owner);LuaValue value=table.istable()?table.get(key):LuaValue.NIL;
        return value.isnil()?fallback:value;
    }
    private static LuaTable face(LuaValue root,int size) {
        LuaTable out=new LuaTable();
        for(String name:new String[]{"background","text_color","font","corner_radius","corner_radii","stroke_color","stroke_width","elevation","shadow_color",
                "liquid_glass","glass_highlight_only","glass_refraction","glass_bevel","glass_edge_smoothness","glass_thickness","glass_ior","glass_tint","glass_highlight","glass_inner_shadow","glass_softness","glass_corner_power","glass_press_depth","glass_rest_inset","press_animation_duration","release_animation_duration"}){
            LuaValue value=field(root,"key",name,LuaValue.NIL);if(!value.isnil())out.set(name,value);
        }
        if(out.get("background").isnil())out.set("background",0xfffafcffL);
        if(out.get("text_color").isnil())out.set("text_color",0xff182230L);
        out.set("text_size",size);out.set("corner_radius",6);
        LuaValue source=field(root,"key","pressed",LuaValue.NIL);
        LuaTable pressed=new LuaTable();pressed.set("background",source.istable()?source.get("background"):out.get("background"));
        pressed.set("text_color",source.istable()&&!source.get("text_color").isnil()?source.get("text_color"):out.get("text_color"));out.set("pressed",pressed);
        return out;
    }
    public static LuaTable defaults(LuaValue root){
        LuaTable out=new LuaTable();
        LuaValue background=field(root,"keyboard","background",root.get("background"));
        out.set("background",background.isnil()?LuaValue.valueOf(0xffeaf0faL):background);
        out.set("column_count",4);out.set("spacing",4);out.set("padding",6);
        out.set("item_height",48);out.set("icon_size",24);out.set("show_labels",LuaValue.TRUE);
        out.set("glass_dynamic",field(root,"keyboard","glass_dynamic",LuaValue.TRUE));
        out.set("glass_dynamic_fps",field(root,"keyboard","glass_dynamic_fps",LuaValue.valueOf(30)));
        out.set("glass_render_scale",field(root,"keyboard","glass_render_scale",LuaValue.valueOf(.75)));
        out.set("key",face(root,12));out.set("entry",face(root,12));out.set("switch",face(root,14));out.set("schema",face(root,15));out.set("title",face(root,15));
        out.get("entry").set("height",64);out.get("entry").set("secondary_text_size",11);
        out.get("entry").set("group_icon","方案组");out.get("entry").set("schema_icon","输入方案");
        out.get("entry").set("theme_icon","主题");out.get("entry").set("style_icon","样式");
        out.get("title").set("background",0);out.get("title").set("height",36);
        out.get("title").set("config_icon","菜单配置");out.get("title").set("back_icon","返回键盘");
        out.get("schema").set("height",48);out.get("switch").set("height",44);
        int ink=out.get("key").get("text_color").optint(0xff182230);
        int canvas=background.type()==LuaValue.TNUMBER?background.toint():0xffeaf0fa;
        int secondary=mix(ink,canvas,.22f),line=mix(ink,canvas,.82f);
        out.set("secondary_text_color",secondary);out.set("divider_color",line);
        out.get("entry").set("secondary_text_color",secondary);
        out.set("icon_width",48);out.set("icon_height",24);
        out.get("schema").set("icon","方案切换");out.get("schema").set("icon_color",ink);
        out.get("schema").set("icon_background_color",mix(ink,canvas,.9f));
        out.get("schema").set("secondary_text_color",secondary);out.get("schema").set("label_text_size",11);out.get("schema").set("corner_radius",14);
        out.get("switch").set("secondary_text_color",secondary);out.get("switch").set("secondary_text_size",11);out.get("switch").set("corner_radius",9);
        out.set("keys",defaultKeys());return out;
    }
    private static int mix(int ink,int canvas,float amount){
        int red=Math.round(((ink>>16)&255)*(1-amount)+((canvas>>16)&255)*amount);
        int green=Math.round(((ink>>8)&255)*(1-amount)+((canvas>>8)&255)*amount);
        int blue=Math.round((ink&255)*(1-amount)+(canvas&255)*amount);
        return 0xff000000|red<<16|green<<8|blue;
    }
    private static LuaTable event(String label,String send,String option,String select){
        LuaTable entry=new LuaTable();entry.set("label",label);entry.set("send",send);
        if(option!=null)entry.set("option",option);if(select!=null)entry.set("select",select);return entry;
    }
    public static LuaTable defaultKeys(){
        LuaTable list=new LuaTable();
        list.set(1,event("剪贴板","Eisu_toggle",null,"clipboard"));
        list.set(2,event("常用语","Eisu_toggle",null,"phrase"));
        list.set(3,event("符号","Eisu_toggle",null,"symbols"));
        LuaTable small=event("单手","Mode_switch",null,null);small.set("toggle","small_mode");small.set("label_auto",LuaValue.TRUE);list.set(4,small);
        LuaTable floating=event("悬浮","Mode_switch",null,null);floating.set("toggle","float_mode");floating.set("label_auto",LuaValue.TRUE);list.set(5,floating);
        list.set(6,event("脚本","SETTINGS","scripts",null));
        list.set(7,event("工具","SETTINGS","tools",null));
        list.set(8,event("设置","SETTINGS",null,null));return list;
    }
    /** Resolve mode controls from their action, independent of their visible label. */
    public static String modeToggle(LuaValue entry,LuaValue presets){
        LuaValue action=entry.istable()&&!entry.get("click").isnil()?entry.get("click"):entry;
        if(action.type()==LuaValue.TSTRING&&presets.istable())action=presets.get(action);
        if(!action.istable()||!action.get("commit").optjstring("").isEmpty()||!action.get("text").optjstring("").isEmpty())return "";
        String send=action.get("send").optjstring("");if(!send.equals("Mode_switch")&&!send.equals("SWITCH_CHARSET"))return "";
        String toggle=action.get("toggle").optjstring("");return toggle.equals("small_mode")||toggle.equals("float_mode")?toggle:"";
    }
    /** Only copies the style subtree; Lua functions, aliases and event tables stay intact. */
    private static LuaTable merge(LuaValue base,LuaValue own,int depth){
        LuaTable out=new LuaTable();
        if(base.istable())for(LuaValue key:base.checktable().keys()){
            LuaValue inherited=own.istable()?own.get(key):LuaValue.NIL;
            out.rawset(key,inherited.isnil()?base.rawget(key):inherited);
        }
        if(!own.istable()||depth>8)return out;
        for(LuaValue key:own.checktable().keys())out.rawset(key,own.rawget(key));
        LuaValue meta=own.getmetatable();if(meta!=null&&meta.istable())out.setmetatable(meta);
        for(String key:new String[]{"key","entry","switch","schema","title","pressed"}){
            LuaValue a=base.istable()?base.get(key):LuaValue.NIL,b=own.get(key);
            if(a.istable()&&(b.istable()||b.isnil()))out.rawset(key,merge(a,b,depth+1));
        }
        return out;
    }
    public static LuaTable resolve(LuaValue root){
        LuaValue own=root.get("menu");LuaTable result=merge(defaults(root),own,0);
        if(own.istable()&&!own.get("secondary_text_color").isnil())for(String child:new String[]{"entry","schema","switch"}){
            LuaValue face=own.get(child);if(!face.istable()||face.get("secondary_text_color").isnil())result.get(child).set("secondary_text_color",own.get("secondary_text_color"));
        }
        return result;
    }
    public static LuaValue value(LuaValue root,String path){
        LuaValue value=resolve(root);if(path.equals("menu"))return value;
        for(String part:path.substring(5).split("\\.")){
            if(!value.istable())return LuaValue.NIL;
            value=value.get(part.matches("[1-9][0-9]*")?LuaValue.valueOf(Integer.parseInt(part)):LuaValue.valueOf(part));
        }return value;
    }
}
