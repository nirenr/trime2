package com.osfans.trime.editor;

import java.util.LinkedHashMap;
import java.util.Map;
import org.luaj.LuaValue;
import org.luaj.LuaTable;
import com.osfans.trime.theme.Style;

/** 玻璃属性的统一定义；仅生成预览用样式，不修改原 Lua 表或继承链。 */
final class GlassFields {
    static final class Field {
        final String title; final double def, min, max, step;
        Field(String title,double def,double min,double max,double step){this.title=title;this.def=def;this.min=min;this.max=max;this.step=step;}
    }
    static final Map<String,Field> MATERIAL=new LinkedHashMap<>();
    static final Map<String,Field> PERFORMANCE=new LinkedHashMap<>();
    static final Map<String,Field> ANIMATION=new LinkedHashMap<>();
    static final Map<String,String> FLAGS=new LinkedHashMap<>();
    static {
        ANIMATION.put("press_animation_duration",new Field("按下动画时长（ms）",50,0,2000,1));
        ANIMATION.put("release_animation_duration",new Field("松开动画时长（ms）",50,0,2000,1));
        ANIMATION.put("animation_duration",new Field("预览弹出动画时长（ms）",100,0,2000,1));
        MATERIAL.put("glass_refraction",new Field("折射强度（dp）",12,0,64,.5));
        MATERIAL.put("glass_bevel",new Field("曲面宽度（dp）",6,1,24,.5));
        MATERIAL.put("glass_edge_smoothness",new Field("边缘圆滑度（0 折边，1 透镜）",0,0,1,.01));
        MATERIAL.put("glass_thickness",new Field("玻璃厚度（dp）",8,0,32,.5));
        MATERIAL.put("glass_ior",new Field("光学折射率",1.46,1,2.5,.01));
        MATERIAL.put("glass_tint",new Field("玻璃基调",.12,0,1,.005));
        MATERIAL.put("glass_highlight",new Field("曲面高光",.30,0,1,.005));
        MATERIAL.put("glass_inner_shadow",new Field("内部阴影",.15,0,1,.005));
        MATERIAL.put("glass_softness",new Field("背景柔化比例",.65,0,1,.01));
        MATERIAL.put("glass_corner_power",new Field("圆角曲率",3.5,2,6,.05));
        MATERIAL.put("glass_press_depth",new Field("按压厚度变化",.25,0,.8,.01));
        MATERIAL.put("glass_rest_inset",new Field("玻璃内部留白（dp）",2.5,0,6,.1));
        PERFORMANCE.put("glass_dynamic_fps",new Field("动态折射帧率上限",30,1,60,1));
        PERFORMANCE.put("glass_render_scale",new Field("动态采样分辨率比例",.75,.25,1,.05));
        FLAGS.put("liquid_glass","启用液体玻璃");FLAGS.put("glass_highlight_only","仅高亮显示玻璃");
        FLAGS.put("glass_preview","预览玻璃折射");FLAGS.put("glass_items","候选词独立玻璃");
        FLAGS.put("glass_panel_effect","栏底板折射");FLAGS.put("glass_dynamic","动态背景折射");
        FLAGS.put("glass_item","候选词玻璃材质");
        FLAGS.put("glass_panel_styles","独立扩展面板样式");
    }
    static Field field(String name){Field f=MATERIAL.get(name);return f==null?(PERFORMANCE.containsKey(name)?PERFORMANCE.get(name):ANIMATION.get(name)):f;}
    static String title(String name){Field f=field(name);return f==null?FLAGS.get(name):f.title;}
    static boolean previewMaterial(String name){return MATERIAL.containsKey(name)&&!name.equals("glass_press_depth")&&!name.equals("glass_rest_inset");}
    static Style style(PaletteResolver resolver,String path){
        LuaTable table=new LuaTable();
        for(String name:MATERIAL.keySet())copy(resolver,path,table,name);
        for(String name:PERFORMANCE.keySet())copy(resolver,path,table,name);
        for(String name:ANIMATION.keySet())copy(resolver,path,table,name);
        for(String name:FLAGS.keySet())if(!name.equals("glass_item"))copy(resolver,path,table,name);
        copy(resolver,path,table,"corner_radius");
        copy(resolver,path,table,"background");
        LuaTable pressed=new LuaTable();copy(resolver,path+".pressed",pressed,"background");
        if(!pressed.get("background").isnil())table.set("pressed",pressed);
        return new Style(table);
    }
    private static void copy(PaletteResolver r,String path,LuaTable t,String name){LuaValue v=r.value(path+"."+name);if(!v.isnil())t.set(name,v);}
}
