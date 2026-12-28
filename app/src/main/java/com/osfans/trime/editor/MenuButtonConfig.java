package com.osfans.trime.editor;

import org.luaj.LuaTable;
import org.luaj.LuaValue;
import java.util.*;

/** Menu form data and edits, shared by the visual manager and patch replay tests. */
final class MenuButtonConfig {
    static final String[] KINDS={"text","key","script","preset","keep","switch_group","switch_schema","switch_theme","switch_style","switch_keyboard"};
    static final String DEFAULT_ICON="@default";
    static final class Item {
        final String label,icon,kind,payload,catalogId;
        final int sourceIndex;
        final String configuredLabel,configuredIcon;final boolean defaultIcon,stateToggle;
        Item(String label,String icon,String kind,String payload,String catalogId,String configuredLabel,String configuredIcon,boolean defaultIcon,boolean stateToggle,int sourceIndex){this.sourceIndex=sourceIndex;this.label=label;this.icon=icon;this.kind=kind;this.payload=payload;this.catalogId=catalogId;this.configuredLabel=configuredLabel;this.configuredIcon=configuredIcon;this.defaultIcon=defaultIcon;this.stateToggle=stateToggle;}
    }
    static List<Item> orderedItems(LuaValue keys, LuaValue presets, com.osfans.trime.keyboard.MenuOrder order,
                                   List<com.osfans.trime.core.MenuSnapshot.Option> switches) {
        List<Item> custom = items(keys, presets);
        List<Item> result = new ArrayList<>();
        for (com.osfans.trime.keyboard.MenuOrder.Slot slot : order.items()) {
            if (slot.group || slot.switchIndex >= 0) {
                String label = slot.group ? "方案开关" : switches.get(slot.switchIndex).label;
                result.add(new Item(label, label, "schema_switch", "", "", "", "", false, true, 0));
            } else result.add(custom.get(slot.sourceIndex - 1));
        }
        return result;
    }
    static final class Choice {
        final String id,label,icon;
        final LuaValue event;
        Choice(String id,String label,String icon,LuaValue event){this.id=id;this.label=label;this.icon=icon;this.event=event;}
    }
    static final class Presentation {
        final String label,icon;
        Presentation(String label,String icon){this.label=label;this.icon=icon;}
    }
    static boolean targeted(String kind){return kind.startsWith("switch_");}
    static String targetKind(LuaValue action){
        if(!action.istable()||!action.get("commit").optjstring("").isEmpty()||!action.get("text").optjstring("").isEmpty()||action.get("select").optjstring("").isEmpty())return "";
        if(!action.get("send").optjstring("").equals("SETTINGS"))return "";
        switch(action.get("option").optjstring("")){case "group":return "switch_group";case "schema":return "switch_schema";case "theme":return "switch_theme";case "color":return "switch_style";case "keyboard":return "switch_keyboard";default:return "";}
    }
    static String targetTitle(String kind){switch(kind){case "switch_group":return "方案组";case "switch_schema":return "输入方案";case "switch_theme":return "主题";case "switch_style":return "样式";case "switch_keyboard":return "键盘";default:return "项目";}}
    static Presentation presentation(String kind,String payload,LuaValue presets){
        if(kind.equals("preset"))return presentation(payload,presets);
        if(targeted(kind))return new Presentation(payload.trim().isEmpty()?"切换到"+targetTitle(kind):payload.trim(),payload.trim());
        if(kind.equals("text"))return new Presentation("输入文本","输入文本");
        return presentation(payload,presets);
    }
    static boolean isStateToggle(String kind,String payload,LuaValue presets){
        return kind.equals("preset")&&presets.istable()
                &&!com.osfans.trime.keyboard.MenuKeyState.toggle(presets.get(payload.trim()),LuaValue.NIL).isEmpty();
    }
    /** Resolve display defaults while retaining the preset reference as the actual action. */
    static Presentation presentation(String reference,LuaValue presets){
        String raw=reference.trim();if(raw.isEmpty())return new Presentation("","");
        LuaValue action=presets.istable()?presets.get(raw):LuaValue.NIL;
        String label="",icon="";Choice known=null;
        if(action.istable()){
            label=action.get("label").optjstring("");icon=action.get("icon").optjstring("");
            if(label.isEmpty()&&action.get("states").istable())label=action.get("states").get(1).optjstring("");
            for(Choice choice:CATALOG)if(matches(action,choice.event)){known=choice;break;}
            if(known==null&&action.get("send").optjstring("").equals("PROG_RED"))known=choice("color");
            if(label.isEmpty())label=action.get("description").optjstring("");
        }else{
            String send=raw.startsWith("{")&&raw.endsWith("}")?raw.substring(1,raw.length()-1):raw;
            for(Choice choice:CATALOG)if(choice.event.get("send").optjstring("").equals(send)
                    &&choice.event.get("option").optjstring("").isEmpty()
                    &&choice.event.get("select").optjstring("").isEmpty()
                    &&choice.event.get("toggle").optjstring("").isEmpty()){known=choice;break;}
        }
        if(label.isEmpty()&&known!=null)label=known.label;
        if(label.isEmpty())label=raw.endsWith(".lua")?new java.io.File(raw).getName().replaceFirst("\\.lua$",""):raw;
        if(icon.isEmpty())icon=known==null?label:known.icon;
        if(!com.osfans.trime.keyboard.MenuKeyState.toggle(action,LuaValue.NIL).isEmpty()){
            LuaValue images=action.get("state_icons");
            if(images.istable()&&!images.get(1).optjstring("").isEmpty())icon=images.get(1).tojstring();
        }
        return new Presentation(com.osfans.trime.keyboard.MenuKeyState.caption(action,label),
                com.osfans.trime.keyboard.MenuKeyState.caption(action,icon));
    }
    static final List<Choice> CATALOG;
    static {
        List<Choice> all=new ArrayList<>();
        all.add(choice("theme","主题","主题","SETTINGS","theme",null,null));
        all.add(choice("color","样式","样式","SETTINGS","color",null,null));
        all.add(choice("group","方案组","方案组","SETTINGS","group",null,null));
        all.add(choice("schema","输入方案","输入方案","SETTINGS","schema",null,null));
        all.add(choice("clipboard","剪贴板","剪贴板","Eisu_toggle",null,"clipboard",null));
        all.add(choice("phrase","常用语","常用语","Eisu_toggle",null,"phrase",null));
        all.add(stateChoice("small","单手","small_mode","单手关","单手开"));
        all.add(stateChoice("float","悬浮","float_mode","悬浮关","悬浮开"));
        all.add(stateChoice("candidate","候选开关","_hide_candidate","有候选","无候选"));
        all.add(stateChoice("comment","注释开关","_hide_comment","有注释","无注释"));
        all.add(stateChoice("hint","助记开关","_hide_key_hint","有助记","无助记"));
        all.add(stateChoice("vibration","振动开关","_disable_vibration","振动开","振动关"));
        all.add(stateChoice("sound","音效开关","_disable_sound","音效开","音效关"));
        all.add(stateChoice("cloud","云输入开关","cloud_input","云输入关","云输入开"));
        all.add(stateChoice("ai_cloud","AI云输入开关","ai_cloud_input","AI云输入关","AI云输入开"));
        all.add(stateChoice("cloud_history","云词历史翻译器开关","cloud_history","云词历史关","云词历史开"));
        all.add(choice("cloud_settings","云输入设置","云输入设置","SETTINGS","cloud",null,null));
        all.add(choice("ai_handwriting","AI手写","AI手写","SETTINGS","ai_handwriting",null,null));
        all.add(choice("keyboard_effects","键盘特效","键盘特效","SETTINGS","keyboard_effects",null,null));
        all.add(stateChoice("effect_snow","飘雪","keyboard_effect_snow","飘雪关","飘雪开"));
        all.add(stateChoice("effect_rain","键盘下雨","keyboard_effect_rain","下雨关","下雨开"));
        all.add(stateChoice("effect_starlight","星光闪烁","keyboard_effect_starlight","星光关","星光开"));
        all.add(stateChoice("effect_meteor","流星划过","keyboard_effect_meteor","流星关","流星开"));
        all.add(stateChoice("effect_firefly","萤火虫","keyboard_effect_firefly","萤火虫关","萤火虫开"));
        all.add(stateChoice("effect_sakura","樱花飘落","keyboard_effect_sakura","樱花关","樱花开"));
        all.add(stateChoice("effect_fullscreen","全屏特效","keyboard_effect_fullscreen","全屏关","全屏开"));
        all.add(choice("symbols","符号","符号","Eisu_toggle",null,"symbols",null));
        all.add(choice("scripts","脚本","脚本","SETTINGS","scripts",null,null));
        all.add(choice("tools","工具","工具","SETTINGS","tools",null,null));
        all.add(choice("settings","设置","设置","SETTINGS",null,null,null));
        all.add(choice("voice","语音","语 音","VOICE_ASSIST",null,null,null));
        all.add(choice("paste","粘贴","粘贴","Control+v",null,null,null));
        all.add(choice("undo","撤销","撤销","Control+z",null,null,null));
        LuaTable date=new LuaTable();date.set("label","日期");date.set("command","date");date.set("option","yyyy-MM-dd");all.add(new Choice("date","日期","日期",date));
        all.add(choice("hide","收起","▽","Escape",null,null,null));
        CATALOG=Collections.unmodifiableList(all);
    }
    private static Choice choice(String id,String label,String icon,String send,String option,String select,String toggle){
        LuaTable value=new LuaTable();value.set("label",label);value.set("send",send);
        if(option!=null)value.set("option",option);if(select!=null)value.set("select",select);if(toggle!=null)value.set("toggle",toggle);
        return new Choice(id,label,icon,value);
    }
    private static Choice stateChoice(String id,String label,String toggle,String on,String off){
        Choice choice=choice(id,label,on,"Mode_switch",null,null,toggle);
        LuaTable states=new LuaTable();states.set(1,on);states.set(2,off);choice.event.set("states",states);
        return choice;
    }
    static Choice choice(String id){for(Choice c:CATALOG)if(c.id.equals(id))return c;throw new IllegalArgumentException("未知菜单功能");}
    private static LuaValue event(LuaValue entry,LuaValue presets){
        LuaValue e=entry.istable()&&!entry.get("click").isnil()?entry.get("click"):entry;
        if(e.type()==LuaValue.TSTRING&&presets.istable()&&presets.get(e).istable())return presets.get(e);
        return e;
    }
    static List<Item> items(LuaValue list,LuaValue presets){
        List<Item> out=new ArrayList<>();
        for(int i=1;i<=list.length();i++){
            LuaValue entry=list.get(i),action=event(entry,presets),raw=entry.istable()?entry.get("click"):entry;
            String label=entry.istable()?entry.get("label").optjstring(""):"";
            if(label.isEmpty()&&action.istable()){
                label=action.get("label").optjstring("");
                if(label.isEmpty()&&action.get("states").istable())label=action.get("states").get(1).optjstring("");
            }
            if(label.isEmpty())label=entry.istable()?entry.get("default_label").optjstring(""):"";
            if(label.isEmpty())label=raw.type()==LuaValue.TSTRING?presentation(raw.tojstring(),presets).label:"按钮 "+i;
            String image=entry.istable()?entry.get("icon").optjstring(label):label;
            String kind="keep",payload="",catalog="";
            if(raw.type()==LuaValue.TSTRING){kind="preset";payload=raw.tojstring();}
            else if(action.istable()){
                String target=targetKind(action);
                if(!target.isEmpty()){kind=target;payload=action.get("select").tojstring();}
                else if(!action.get("commit").isnil()){kind="text";payload=action.get("commit").tojstring();}
                else if(action.get("command").optjstring("").endsWith(".lua")&&action.get("option").optjstring("").isEmpty()){kind="script";payload=action.get("command").tojstring();}
                else if(!action.get("send").optjstring("").isEmpty()&&action.get("option").optjstring("").isEmpty()&&action.get("select").optjstring("").isEmpty()&&action.get("toggle").optjstring("").isEmpty()){kind="key";payload=action.get("send").tojstring();}
            }
            if(action.istable())for(Choice c:CATALOG)if(matches(action,c.event)){catalog=c.id;break;}
            com.osfans.trime.keyboard.MenuKeyState.Display display=com.osfans.trime.keyboard.MenuKeyState.resolve(entry,presets,presentation(kind,payload,presets).label,name->false);
            label=display.label;image=display.icon;
            String configuredLabel=entry.istable()?entry.get("label").optjstring(""):"",configuredIcon=entry.istable()?entry.get("icon").optjstring(""):"";
            boolean stateToggle=!com.osfans.trime.keyboard.MenuKeyState.toggle(entry,presets).isEmpty();
            out.add(new Item(label,image,kind,payload,catalog,configuredLabel,configuredIcon,entry.istable()&&entry.get("icon_default").optboolean(false),stateToggle,i));
        }return Collections.unmodifiableList(out);
    }
    private static boolean matches(LuaValue a,LuaValue b){
        for(String key:new String[]{"send","option","select","toggle","commit","text","command"})if(!a.get(key).optjstring("").equals(b.get(key).optjstring("")))return false;
        return true;
    }
    private static LuaTable copy(LuaValue entry){
        LuaTable out=new LuaTable();if(entry.istable()){
            for(LuaValue k:entry.checktable().keys())out.rawset(k,entry.rawget(k));
            LuaValue meta=entry.getmetatable();if(meta!=null&&!meta.isnil())out.setmetatable(meta);
        }else if(!entry.isnil())out.set("click",entry);return out;
    }
    static void add(LuaTable list,String id){
        Choice c=choice(id);LuaTable entry=copy(c.event);entry.set("icon",c.icon);
        if(!com.osfans.trime.keyboard.MenuKeyState.toggle(entry,LuaValue.NIL).isEmpty())entry.set("label_auto",LuaValue.TRUE);
        list.set(list.length()+1,entry);
    }
    static void add(LuaTable list,String id,LuaValue presets){
        Choice choice=choice(id);
        if(presets.istable()&&!com.osfans.trime.keyboard.MenuKeyState.toggle(choice.event,LuaValue.NIL).isEmpty()){
            for(LuaValue key:presets.checktable().keys()){
                LuaValue preset=presets.get(key);
                if(key.type()==LuaValue.TSTRING&&preset.istable()&&matches(preset,choice.event)){
                    LuaTable entry=new LuaTable();entry.set("click",key);
                    list.set(list.length()+1,entry);return;
                }
            }
        }
        add(list,id);
    }
    static void configure(LuaTable list,int index,boolean adding,String label,String icon,String kind,String payload){
        if(!Arrays.asList(KINDS).contains(kind))throw new IllegalArgumentException("请选择执行动作");
        if(!kind.equals("keep")&&payload.trim().isEmpty())throw new IllegalArgumentException("请输入执行内容");
        if(kind.equals("script")&&!payload.trim().endsWith(".lua"))throw new IllegalArgumentException("脚本名称必须以 .lua 结尾");
        if(index<1||index>(adding?list.length()+1:list.length()))throw new IllegalArgumentException("按钮位置已变化，请重新选择");
        if(adding&&kind.equals("keep"))throw new IllegalArgumentException("新按钮需要设置执行动作");
        LuaTable entry=copy(adding?LuaValue.NIL:list.get(index));
        if(!kind.equals("keep")){
            // Replace the executable part together; retain unrelated extension metadata.
            for(String key:new String[]{"click","send","commit","text","command","option","select","toggle","states","options","state_icons","label_auto","icon_auto","default_label"})entry.set(key,LuaValue.NIL);
            if(kind.equals("text"))entry.set("commit",payload);
            else if(kind.equals("key"))entry.set("send",payload.trim());
            else if(kind.equals("script"))entry.set("command",payload.trim());
            else if(targeted(kind)){
                String option=kind.substring(7);if(option.equals("style"))option="color";
                entry.set("send","SETTINGS");entry.set("option",option);entry.set("select",payload.trim());
            }else entry.set("click",payload.trim());
        }
        entry.set("label",label.trim().isEmpty()?LuaValue.NIL:LuaValue.valueOf(label.trim()));
        boolean defaultIcon=icon.equals(DEFAULT_ICON);entry.set("icon_default",defaultIcon?LuaValue.TRUE:LuaValue.NIL);
        entry.set("icon",defaultIcon||icon.trim().isEmpty()?LuaValue.NIL:LuaValue.valueOf(icon.trim()));
        if(adding){for(int i=list.length();i>=index;i--)list.set(i+1,list.get(i));}
        list.set(index,entry);
    }
    static void configure(LuaTable list,int index,boolean adding,String label,String icon,String kind,String payload,LuaValue presets){
        configure(list,index,adding,label,icon,kind,payload);
        LuaValue entry=list.get(index);
        if(!kind.equals("keep"))entry.set("default_label",presentation(kind,payload,presets).label);
        if(!com.osfans.trime.keyboard.MenuKeyState.toggle(entry,presets).isEmpty()){
            entry.set("label",LuaValue.NIL);
            entry.set("label_auto",LuaValue.TRUE);
            entry.set("default_label",LuaValue.NIL);
        }
        followEvent(entry,presets);
    }
    static void followEvent(LuaValue entry,LuaValue presets){
        if(com.osfans.trime.keyboard.MenuKeyState.toggle(entry,presets).isEmpty())return;
        LuaTable draft=copy(entry);draft.set("label_auto",LuaValue.NIL);draft.set("icon_auto",LuaValue.NIL);
        LuaValue action=com.osfans.trime.keyboard.MenuKeyState.action(draft,presets);
        entry.set("label_auto",LuaValue.valueOf(com.osfans.trime.keyboard.MenuKeyState.followsLabel(draft,action)));
        entry.set("icon_auto",LuaValue.valueOf(com.osfans.trime.keyboard.MenuKeyState.followsIcon(draft,action)));
    }
}
