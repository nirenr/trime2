/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.theme;

import java.util.*;
import org.luaj.LuaTable;
import org.luaj.LuaValue;

/** Opt-in theme geometry. Does not change LuaJ, metatables, colors or resource lookup. */
public final class StyleBase {
    private StyleBase() {}
    private static final List<String> ROOTS = Arrays.asList("keyboard", "key", "space", "enter", "enter2", "functional", "popup", "candidate", "toolbar", "preedit", "composition", "symbol", "clipboard", "menu");
    private static final Set<String> STRUCTURAL = new HashSet<>(Arrays.asList("keys", "window", "options", "states", "click", "send", "command", "commit", "text", "label", "icon", "style", "select", "toggle", "option", "style_base", "style_inherit", "style_overrides", "name", "author", "version", "description"));
    private static final Set<String> OPTIONAL = new HashSet<>(Arrays.asList("preview","mask","pressed","hint","long_click","up","down","left","right","glass_item"));
    private static final Set<String> COMMON = new LinkedHashSet<>(Arrays.asList("font", "text_size", "corner_radius", "corner_radii", "stroke_width", "elevation", "press_animation_duration", "release_animation_duration", "sound_enabled", "sound_effect", "vibration_enabled", "vibration_effect"));
    // Values here contain only paths and detached scalar/array values, never the owning environment.
    private static final Map<LuaValue, Map<String, Origin>> ORIGINS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final class Origin {
        final String path; final LuaValue value,previous;
        Origin(String path,LuaValue value){this(path,value,LuaValue.NIL);}
        Origin(String path,LuaValue value,LuaValue previous){this.path=path;this.value=copyAll(value,0);this.previous=copyAll(previous,0);}
    }

    public static boolean enabled(LuaValue style) {
        if (style == null || !style.istable()) return false;
        LuaValue flag=style.rawget("style_inherit");
        return flag.isboolean() && flag.toboolean();
    }
    public static boolean allowed(String field) {
        return !STRUCTURAL.contains(field) && !field.equals("background") && !field.equals("color")
                && !field.endsWith("_color") && !field.endsWith("_image") && !field.endsWith("_icon");
    }
    private static boolean atomic(String field) { return field.equals("font") || field.equals("corner_radii") || field.equals("vibration_effect"); }
    public static LuaValue at(LuaValue table,String path) {
        if(table==null)return LuaValue.NIL;
        for(String part:path.split("\\.")){if(!table.istable())return LuaValue.NIL;table=table.get(part);}
        return table;
    }
    private static boolean blocked(LuaValue style,String path) {
        LuaValue flags=style.rawget("style_overrides");
        while(flags.istable()) {
            LuaValue flag=flags.rawget(path);
            if(flag.isboolean() && flag.toboolean())return true;
            int dot=path.lastIndexOf('.'); if(dot<0)break; path=path.substring(0,dot);
        }
        return false;
    }
    public static boolean apply(LuaValue style,LuaValue theme) { return merge(style,theme,false); }
    /** Patch scalars win; deleting an override restores its inherited value on every reload. */
    public static boolean fillMissing(LuaValue style,LuaValue theme) { return merge(style,theme,true); }
    private static boolean merge(LuaValue style,LuaValue theme,boolean missingOnly) {
        if(!enabled(style)) {
            if(missingOnly && style!=null && style.istable())clearInherited(style);
            return false;
        }
        LuaValue base=theme==null?LuaValue.NIL:theme.get("style_base");
        if(!base.istable() || !valid(base,new IdentityHashMap<>(),0,new int[]{8192}))return false;
        double beforeKeyboard=at(style,"keyboard.height").optdouble(240),beforeCandidate=at(style,"candidate.height").optdouble(48);
        LuaValue total=style.rawget("height");
        Map<String,Origin> origins;
        synchronized(ORIGINS){origins=missingOnly?ORIGINS.get(style):null;}
        if(origins==null)origins=new HashMap<>();
        for(String name:ROOTS) {
            LuaValue own=style.rawget(name),source=base.get(name);
            // Missing components and disabled optional branches keep the renderer's original fallback.
            // In particular, never write through an __index table belonging to the theme.
            if(own.istable() && !blocked(style,name))fill(style,own,source,base.get("common"),name,missingOnly,origins,new IdentityHashMap<>(),0);
        }
        for(String name:Arrays.asList("corner_radius","corner_radii")) {
            LuaValue value=base.get(name);
            if(!value.isnil() && !blocked(style,name) && style.get(name).isnil()) {
                style.rawset(name,copy(value,0));origins.put(name,new Origin("style_base."+name,value));
            }
        }
        if(total.isnumber() && total.todouble()==beforeKeyboard+beforeCandidate) {
            double next=at(style,"keyboard.height").optdouble(240)+at(style,"candidate.height").optdouble(48);
            if(next!=total.todouble()){
                LuaValue height=LuaValue.valueOf(next);style.rawset("height",height);
                origins.put("height",new Origin(null,height,total));
            }
        }
        synchronized(ORIGINS){ORIGINS.put(style,origins);}
        return true;
    }
    private static void fill(LuaValue style,LuaValue target,LuaValue source,LuaValue common,String path,boolean missingOnly,Map<String,Origin> origins,IdentityHashMap<LuaValue,Boolean> stack,int depth) {
        if(depth>24 || stack.put(target,true)!=null)return;
        Set<String> names=new LinkedHashSet<>();
        if(common.istable())for(String name:COMMON)if(!common.get(name).isnil())names.add(name);
        if(source.istable())for(LuaValue key:source.checktable().keys())if(key.type()==LuaValue.TSTRING&&(allowed(key.tojstring())||key.tojstring().equals("keys")&&(path.equals("menu")||path.equals("toolbar"))))names.add(key.tojstring());
        for(String name:names) {
            String child=path+"."+name;if(blocked(style,child))continue;
            LuaValue value=source.istable()?source.get(name):LuaValue.NIL;
            boolean specific=!value.isnil();
            if(!specific)value=common.istable()&&COMMON.contains(name)?common.get(name):LuaValue.NIL;
            if(value.isnil())continue;
            boolean buttons=name.equals("keys")&&(path.equals("menu")||path.equals("toolbar"));
            if(value.istable()&&!atomic(name)&&!buttons) {
                LuaValue own=target.rawget(name);
                // Structural geometry can inherit into an empty component. Do not create disabled states/previews.
                if(own.isnil() && target.get(name).isnil() && !OPTIONAL.contains(name)){
                    own=new LuaTable();target.rawset(name,own);origins.put(child,new Origin(null,own));
                }
                if(own.istable())fill(style,own,value,LuaValue.NIL,child,missingOnly,origins,stack,depth+1);
            } else if(target.get(name).isnil()) {
                target.rawset(name,buttons?copyAll(value,0):copy(value,0));origins.put(child,new Origin(specific?"style_base."+child:"style_base.common."+name,value));
            }
        }
        stack.remove(target);
    }
    private static void clearInherited(LuaValue style) {
        Map<String,Origin> origins;
        synchronized(ORIGINS){origins=ORIGINS.remove(style);}
        if(origins==null)return;
        List<String> paths=new ArrayList<>(origins.keySet());
        paths.sort(Comparator.comparingInt(String::length).reversed());
        for(String path:paths) {
            Origin origin=origins.get(path);
            if(blocked(style,path))continue;int dot=path.lastIndexOf('.');
            LuaValue parent=dot<0?style:at(style,path.substring(0,dot));
            String leaf=path.substring(dot+1);
            if(parent.istable()&&same(parent.rawget(leaf),origin.value))parent.rawset(leaf,origin.previous);
        }
    }
    public static String sourcePath(LuaValue style,String path) {
        if(!enabled(style)||blocked(style,path))return null;
        Origin origin;
        synchronized(ORIGINS){Map<String,Origin> origins=ORIGINS.get(style);origin=origins==null?null:origins.get(path);}
        return origin!=null&&same(at(style,path),origin.value)?origin.path:null;
    }
    /** Editor edits explicitly detach a scalar; clearing it resumes inheritance. */
    public static void override(LuaValue style,String path,boolean enabled) {
        if(!StyleBase.enabled(style))return;
        String leaf=path.substring(path.lastIndexOf('.')+1);
        if((!allowed(leaf)&&!path.equals("menu.keys")&&!path.equals("toolbar.keys"))||path.startsWith("style_base."))return;
        LuaValue flags=style.rawget("style_overrides");
        if(!flags.istable()){if(!enabled)return;flags=new LuaTable();style.rawset("style_overrides",flags);}
        flags.rawset(path,enabled?LuaValue.TRUE:LuaValue.NIL);
    }
    public static List<String> paths(LuaValue base) {
        List<String> out=new ArrayList<>();collect(base,"",out,new IdentityHashMap<>(),0);Collections.sort(out);return out;
    }
    private static void collect(LuaValue table,String path,List<String> out,IdentityHashMap<LuaValue,Boolean> stack,int depth) {
        if(!table.istable()||depth>24||out.size()>8192||stack.put(table,true)!=null)return;
        for(LuaValue key:table.checktable().keys()) {
            if(key.type()==LuaValue.TSTRING?!allowed(key.tojstring()):!key.isint()||key.toint()<1)continue;
            String name=key.tojstring(),child=path.isEmpty()?name:path+"."+name;LuaValue value=table.rawget(key);
            if(value.istable()&&!name.equals("font")&&!name.equals("corner_radii"))collect(value,child,out,stack,depth+1);
            else if(value.isnumber()||value.type()==LuaValue.TSTRING||value.isboolean()||value.istable()&&atomic(name))out.add(child);
        }
        stack.remove(table);
    }
    private static boolean same(LuaValue a,LuaValue b) {
        if(a.type()!=b.type())return false;
        if(!a.istable())return a.raweq(b);
        if(a.checktable().keys().length!=b.checktable().keys().length)return false;
        for(LuaValue key:a.checktable().keys())if(!same(a.rawget(key),b.rawget(key)))return false;
        return true;
    }
    private static boolean valid(LuaValue table,IdentityHashMap<LuaValue,Boolean> stack,int depth,int[] budget) {
        if(depth>24||--budget[0]<0||stack.put(table,true)!=null)return false;
        for(LuaValue key:table.checktable().keys()) {
            if(--budget[0]<0)return false;
            LuaValue value=table.rawget(key);
            if(value.istable()&&!valid(value,stack,depth+1,budget))return false;
            if(value.isfunction()||value.isuserdata()||value.isthread())return false;
        }
        stack.remove(table);return true;
    }
    private static LuaValue copyAll(LuaValue value,int depth) {
        if(!value.istable()||depth>24)return value;
        LuaTable out=new LuaTable();
        for(LuaValue key:value.checktable().keys())out.rawset(key,copyAll(value.rawget(key),depth+1));
        return out;
    }
    private static LuaValue copy(LuaValue value,int depth) {
        if(!value.istable()||depth>24)return value;
        LuaTable out=new LuaTable();for(LuaValue key:value.checktable().keys())if(key.type()!=LuaValue.TSTRING||allowed(key.tojstring()))out.rawset(key,copy(value.rawget(key),depth+1));return out;
    }
}
