package com.osfans.trime.keyboard;

import org.luaj.LuaValue;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;

/** Shared menu display resolution; runtime options are supplied from a copied snapshot. */
public final class MenuKeyState {
    private MenuKeyState() {}
    public static LuaValue action(LuaValue entry,LuaValue presets){
        LuaValue value=entry.istable()&&!entry.get("click").isnil()?entry.get("click"):entry;
        if(value.type()==LuaValue.TSTRING&&presets.istable())value=presets.get(value);
        return value;
    }
    private static String string(LuaValue table,String key){return table.istable()?table.get(key).optjstring(""):"";}
    public static String toggle(LuaValue entry,LuaValue presets){
        LuaValue value=action(entry,presets);
        if(!value.istable()||!string(value,"commit").isEmpty()||!string(value,"text").isEmpty())return "";
        String send=string(value,"send");
        if(!send.equals("Mode_switch")&&!send.equals("SWITCH_CHARSET"))return "";
        String name=string(value,"toggle");return name.isEmpty()?"ascii_mode":name;
    }
    public static Set<String> toggles(LuaValue keys,LuaValue presets){
        Set<String> out=new LinkedHashSet<>();
        if(keys.istable())for(int i=1;i<=keys.length();i++){String name=toggle(keys.get(i),presets);if(!name.isEmpty())out.add(name);}
        return out;
    }
    private static String state(LuaValue owner,String field,int index){
        LuaValue list=owner.istable()?owner.get(field):LuaValue.NIL;
        return list.istable()?list.get(index+1).optjstring(""):"";
    }
    private static boolean matchesState(String text,LuaValue value){
        return !text.isEmpty()&&(text.equals(state(value,"states",0))||text.equals(state(value,"states",1)));
    }
    public static boolean followsLabel(LuaValue entry,LuaValue value){
        LuaValue flag=entry.istable()?entry.get("label_auto"):LuaValue.NIL;
        if(flag.isboolean())return flag.toboolean();
        String label=string(entry,"label");
        return label.isEmpty()||matchesState(label,value)||label.equals(string(value,"label"));
    }
    public static boolean followsIcon(LuaValue entry,LuaValue value){
        LuaValue flag=entry.istable()?entry.get("icon_auto"):LuaValue.NIL;
        if(flag.isboolean())return flag.toboolean();
        String icon=string(entry,"icon"),toggle=string(value,"toggle");
        return icon.isEmpty()||matchesState(icon,value)||icon.equals(string(value,"icon"))||icon.equals(string(value,"label"))
                ||icon.equals(string(entry,"label"))||toggle.equals("small_mode")&&icon.equals("单手")||toggle.equals("float_mode")&&icon.equals("悬浮");
    }
    public static final class Display {
        public final String label,icon,fallback,toggle;
        public final Boolean enabled;
        Display(String label,String icon,String fallback,String toggle,Boolean enabled){this.label=label;this.icon=icon;this.fallback=fallback;this.toggle=toggle;this.enabled=enabled;}
    }
    private static String defaultLabel(LuaValue action,String fallback){
        String send=string(action,"send"),select=string(action,"select"),option=string(action,"option"),toggle=string(action,"toggle");
        if(send.equals("SETTINGS")){
            if(!select.isEmpty())return select;
            switch(option){case "theme":return "主题";case "color":return "样式";case "schema":return "输入方案";case "group":return "方案组";case "keyboard":return "键盘";case "scripts":return "脚本";case "tools":return "工具";default:return "设置";}
        }
        if(send.equals("Eisu_toggle")){switch(select){case "clipboard":return "剪贴板";case "phrase":return "常用语";case "symbols":return "符号";default:if(!select.isEmpty())return select;}}
        if(toggle.equals("small_mode"))return "单手";if(toggle.equals("float_mode"))return "悬浮";
        if(send.equals("VOICE_ASSIST"))return "语音";if(send.equals("Control+z"))return "撤销";if(send.equals("Control+v"))return "粘贴";if(send.equals("Escape"))return "收起";
        if(!string(action,"commit").isEmpty()||!string(action,"text").isEmpty())return "输入文本";
        String command=string(action,"command");if(command.endsWith(".lua"))return new java.io.File(command).getName().replaceFirst("\\.lua$","");
        return fallback==null||fallback.isEmpty()?"按钮":fallback;
    }
    public static Display resolve(LuaValue entry,LuaValue presets,String fallback,Predicate<String> read){
        LuaValue value=action(entry,presets);String name=toggle(entry,presets);
        Boolean enabled=name.isEmpty()?null:read.test(name);int index=Boolean.TRUE.equals(enabled)?1:0;
        String current=state(value,"states",index),label=string(entry,"label");
        if(label.isEmpty())label=string(value,"label");
        if(enabled!=null&&!current.isEmpty()&&followsLabel(entry,value))label=current;
        if(label.isEmpty())label=string(entry,"default_label");
        if(label.isEmpty())label=current.isEmpty()?defaultLabel(value,fallback):current;
        String icon=string(entry,"icon"),nativeIcon=icon;
        if(enabled!=null&&followsIcon(entry,value)){
            String image=state(entry,"state_icons",index);if(image.isEmpty())image=state(value,"state_icons",index);
            if(image.isEmpty())image=current;
            if(!image.isEmpty()){icon=image;nativeIcon=enabled?"state-on":"state-off";}
        }
        if(icon.isEmpty())icon=string(value,"icon");
        if(icon.isEmpty())icon=label;
        if(nativeIcon.isEmpty())nativeIcon=icon;
        if(entry.istable()&&entry.get("icon_default").optboolean(false))nativeIcon="initial:"+label;
        return new Display(label,icon,nativeIcon,name,enabled);
    }
}
