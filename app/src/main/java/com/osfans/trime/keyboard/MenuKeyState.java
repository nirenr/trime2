package com.osfans.trime.keyboard;

import org.luaj.LuaValue;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;

/** Shared menu display resolution; runtime options are supplied from a copied snapshot. */
public final class MenuKeyState {
    private MenuKeyState() {}
    public static boolean isHandwriting(LuaValue action) {
        return action.istable() && "SETTINGS".equals(string(action, "send"))
                && "ai_handwriting".equals(string(action, "option"));
    }
    /** Update a saved built-in caption while preserving user-written names. */
    public static String caption(LuaValue action, String text) {
        return isHandwriting(action) && "AI手写识别（测试）".equals(text) ? "AI手写" : text;
    }
    private static LuaValue reference(LuaValue entry){
        return entry.istable()&&!entry.get("click").isnil()?entry.get("click"):entry;
    }
    public static LuaValue action(LuaValue entry,LuaValue presets){
        LuaValue value=reference(entry);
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
    private static boolean matchesCaption(String text,LuaValue value){
        String caption=text.replaceFirst("开关$","");
        return !caption.isEmpty()&&state(value,"states",0).contains(caption)&&state(value,"states",1).contains(caption);
    }
    private static boolean defaultState(String text,String name,int index){
        switch(name){
            case "_disable_sound":return text.equals(index==0?"有音效":"无音效")||text.equals(index==0?"音效开":"音效关");
            case "_disable_vibration":return text.equals(index==0?"有震动":"无震动")||text.equals(index==0?"有振动":"无振动")||text.equals(index==0?"振动开":"振动关");
            case "_hide_candidate":return text.equals(index==0?"有候选":"无候选");
            case "_hide_comment":return text.equals(index==0?"有注释":"无注释");
            case "_hide_key_hint":return text.equals(index==0?"有助记":"无助记");
            case "small_mode":return text.equals(index==0?"单手关":"单手开");
            case "float_mode":return text.equals(index==0?"悬浮关":"悬浮开");
            case "cloud_input":return text.equals(index==0?"云输入关":"云输入开");
            case "ai_cloud_input":return text.equals(index==0?"AI云输入关":"AI云输入开");
            case "cloud_history":return text.equals(index==0?"云词历史关":"云词历史开");
            case "keyboard_effect_snow":return text.equals(index==0?"飘雪关":"飘雪开");
            case "keyboard_effect_rain":return text.equals(index==0?"下雨关":"下雨开");
            case "keyboard_effect_starlight":return text.equals(index==0?"星光关":"星光开");
            case "keyboard_effect_meteor":return text.equals(index==0?"流星关":"流星开");
            case "keyboard_effect_firefly":return text.equals(index==0?"萤火虫关":"萤火虫开");
            case "keyboard_effect_sakura":return text.equals(index==0?"樱花关":"樱花开");
            case "keyboard_effect_fullscreen":return text.equals(index==0?"全屏关":"全屏开");
            default:return false;
        }
    }
    private static boolean matchesDefaultText(String text,LuaValue value){
        String name=toggle(value,LuaValue.NIL);
        if(defaultState(text,name,0)||defaultState(text,name,1))return true;
        String caption=text.replaceFirst("开关$","");
        // Both spellings were used by the vibration quick-add catalog.
        return name.equals("_disable_vibration")&&(caption.equals("震动")||caption.equals("振动"));
    }
    private static boolean matchesLegacyDefaultText(String text,LuaValue value){
        String name=toggle(value,LuaValue.NIL);
        if(name.equals("_disable_sound"))return text.equals("有音效")||text.equals("无音效");
        return name.equals("_disable_vibration")&&(text.equals("有震动")||text.equals("无震动")
                ||text.equals("有振动")||text.equals("无振动"));
    }
    public static boolean followsLabel(LuaValue entry,LuaValue value){
        LuaValue flag=entry.istable()?entry.get("label_auto"):LuaValue.NIL;
        String label=string(entry,"label");
        if(flag.isboolean())return flag.toboolean()||matchesLegacyDefaultText(label,value);
        // Inline actions own their caption; auto-generated entries mark it explicitly.
        return label.isEmpty()||matchesState(label,value)||entry!=value&&label.equals(string(value,"label"))
                ||matchesCaption(label,value)||matchesDefaultText(label,value)||label.equals(string(entry,"default_label"));
    }
    public static boolean followsIcon(LuaValue entry,LuaValue value){
        LuaValue flag=entry.istable()?entry.get("icon_auto"):LuaValue.NIL;
        String icon=string(entry,"icon");
        if(flag.isboolean())return flag.toboolean()||matchesLegacyDefaultText(icon,value);
        return icon.isEmpty()||matchesState(icon,value)||entry!=value&&icon.equals(string(value,"icon"))||icon.equals(string(value,"label"))
                ||icon.equals(string(entry,"label"))||matchesCaption(icon,value)||matchesDefaultText(icon,value)||icon.equals(string(entry,"default_label"));
    }
    public static final class Display {
        public final String label,icon,fallback,current,next;
        Display(String label,String icon,String fallback,String current,String next){this.label=label;this.icon=icon;this.fallback=fallback;this.current=current;this.next=next;}
    }
    private static String defaultLabel(LuaValue action,String fallback){
        String send=string(action,"send"),select=string(action,"select"),option=string(action,"option"),toggle=string(action,"toggle");
        if(send.equals("SETTINGS")){
            if(!select.isEmpty())return select;
            switch(option){case "theme":return "主题";case "color":return "样式";case "schema":return "输入方案";case "group":return "方案组";case "keyboard":return "键盘";case "scripts":return "脚本";case "tools":return "工具";case "cloud":return "云输入设置";case "ai_handwriting":return "AI手写";case "keyboard_effects":return "键盘特效";default:return "设置";}
        }
        if(send.equals("Eisu_toggle")){switch(select){case "clipboard":return "剪贴板";case "phrase":return "常用语";case "symbols":return "符号";default:if(!select.isEmpty())return select;}}
        if(toggle.equals("small_mode"))return "单手";if(toggle.equals("float_mode"))return "悬浮";
        switch(toggle){case "keyboard_effect_snow":return "飘雪";case "keyboard_effect_rain":return "键盘下雨";
            case "keyboard_effect_starlight":return "星光闪烁";case "keyboard_effect_meteor":return "流星划过";
            case "keyboard_effect_firefly":return "萤火虫";case "keyboard_effect_sakura":return "樱花飘落";
            case "keyboard_effect_fullscreen":return "全屏特效";}
        if(send.equals("VOICE_ASSIST"))return "语音";if(send.equals("Control+z"))return "撤销";if(send.equals("Control+v"))return "粘贴";if(send.equals("Escape"))return "收起";
        if(!string(action,"commit").isEmpty()||!string(action,"text").isEmpty())return "输入文本";
        String command=string(action,"command");if(command.endsWith(".lua"))return new java.io.File(command).getName().replaceFirst("\\.lua$","");
        return fallback==null||fallback.isEmpty()?"按钮":fallback;
    }
    private static LuaValue stateOwner(LuaValue entry,LuaValue value,LuaValue presets,String name){
        if(name.isEmpty()||!presets.istable())return value;
        // Old quick-add entries copied built-in states. Keep custom inline states,
        // while letting those snapshots inherit the theme's current definition.
        if(value.get("states").istable()&&(reference(entry).type()==LuaValue.TSTRING
                ||!defaultState(state(value,"states",0),name,0)||!defaultState(state(value,"states",1),name,1)))return value;
        for(LuaValue key:presets.checktable().keys()){
            LuaValue preset=presets.get(key);
            if(preset.istable()&&preset.get("states").istable()&&name.equals(toggle(preset,LuaValue.NIL)))return preset;
        }
        return value;
    }
    public static Display resolve(LuaValue entry,LuaValue presets,String fallback,Predicate<String> read){
        LuaValue value=action(entry,presets);String name=toggle(entry,presets);
        Boolean option=name.isEmpty()?null:read.test(name);int index=Boolean.TRUE.equals(option)?1:0;
        LuaValue owner=value.istable()?stateOwner(entry,value,presets,name):value;
        String current=option==null?"":state(owner,"states",index),next=option==null?"":state(owner,"states",1-index),label=string(entry,"label");
        if(label.isEmpty())label=string(value,"label");
        if(option!=null&&current.isEmpty()){
            String base=label.isEmpty()?defaultLabel(value,fallback):label;
            current=base+(option?"开":"关");next=base+(option?"关":"开");
        }
        LuaValue presetReference=reference(entry);
        boolean predefinedToggle=option!=null&&presetReference.type()==LuaValue.TSTRING
                &&presets.istable()&&presets.get(presetReference).istable();
        boolean autoLabel=predefinedToggle||followsLabel(entry,value);
        if(owner!=value&&!(entry.istable()&&entry.get("label_auto").isboolean())&&matchesCaption(string(entry,"label"),owner))autoLabel=true;
        if(!current.isEmpty()&&autoLabel)label=current;
        if(label.isEmpty())label=string(entry,"default_label");
        if(label.isEmpty())label=current.isEmpty()?defaultLabel(value,fallback):current;
        String icon=string(entry,"icon"),nativeIcon=icon;
        if(option!=null&&(followsIcon(entry,value)||owner!=value&&!(entry.istable()&&entry.get("icon_auto").isboolean())&&matchesCaption(icon,owner))){
            String image=state(entry,"state_icons",index);if(image.isEmpty())image=state(value,"state_icons",index);
            if(image.isEmpty())image=state(owner,"state_icons",index);
            if(image.isEmpty())image=current;
            if(!image.isEmpty()){icon=image;nativeIcon="state:"+(current.isEmpty()?label:current);}
        }
        if(icon.isEmpty())icon=string(value,"icon");
        if(icon.isEmpty())icon=label;
        if(nativeIcon.isEmpty())nativeIcon=icon;
        if(option==null&&entry.istable()&&entry.get("icon_default").optboolean(false))nativeIcon="initial:"+label;
        return new Display(caption(value,label),caption(value,icon),caption(value,nativeIcon),current,current.equals(next)?"":next);
    }
}
