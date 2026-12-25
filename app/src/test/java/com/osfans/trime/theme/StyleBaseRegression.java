/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.theme;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.luaj.*;
import org.luaj.compiler.LuaC;
import org.luaj.lib.*;

/** Run by script/test-style-base.ps1 without Android stubs or a live engine. */
public final class StyleBaseRegression {
    private static int checks;
    private static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    private static Globals globals(){Globals g=new Globals();g.load(new BaseLib());g.load(new PackageLib());g.load(new TableLib());g.load(new StringLib());LoadState.install(g);LuaC.install(g);return g;}
    private static Globals load(String source){Globals g=globals();g.load(source,"style").call();return g;}
    private static void unit(){
        Globals theme=load("style_base={common={font={'a.ttf','b.ttf'},elevation=2},key={text_size=21,corner_radius=9,margins={left=2,right=2,top=1,bottom=3},preview={width=64}},candidate={height=48},menu={column_count=4,spacing=4,key={text_size=12,corner_radius=6}}}");
        Globals style=load("style_inherit=true;key={background=0xff123456};candidate={height=100,text_color=0xffabcdef};menu={key={text_size=44}};");
        check(StyleBase.apply(style,theme),"explicitly marked style inherits");
        check(StyleBase.at(style,"key.text_size").toint()==21,"missing key size comes from component base");
        check(StyleBase.at(style,"key.corner_radius").toint()==9,"shared key radius");
        check(StyleBase.at(style,"key.margins.top").toint()==1,"empty key inherits a detached margins table");
        check(StyleBase.at(style,"key.background").tolong()==0xff123456L,"color remains local");
        check(StyleBase.at(style,"candidate.height").toint()==100,"explicit local geometry wins");
        check(StyleBase.at(style,"candidate.text_color").tolong()==0xffabcdefL,"candidate color remains local");
        check(StyleBase.at(style,"menu.column_count").toint()==4,"menu columns inherit");
        check(StyleBase.at(style,"menu.key.text_size").toint()==44,"menu exception remains local");
        check(StyleBase.at(style,"key.preview").isnil(),"disabled preview stays disabled");
        check(style.rawget("popup").isnil(),"absent components keep original fallback");
        check(StyleBase.at(style,"key.font").istable(),"font arrays supported");
        StyleBase.at(style,"key.font").set(1,LuaValue.valueOf("changed.ttf"));
        check(StyleBase.at(theme,"style_base.common.font").get(1).tojstring().equals("a.ttf"),"copied font array cannot change theme");
        check(StyleBase.sourcePath(style,"key.text_size").equals("style_base.key.text_size"),"editor reports actual inherited origin");
        style.get("key").set("text_size",31);StyleBase.fillMissing(style,theme);
        check(StyleBase.at(style,"key.text_size").toint()==31&&StyleBase.sourcePath(style,"key.text_size")==null,"manual patch is final and reports independent source");
        style.get("key").set("text_size",LuaValue.NIL);StyleBase.fillMissing(style,theme);
        check(StyleBase.at(style,"key.text_size").toint()==21,"nil override restores inheritance");
        Globals buttonsTheme=load("style_base={menu={keys={{label='工具',send='SETTINGS',option='tools',icon='tool.png'}}},toolbar={keys={'F4','Mode_switch'}},candidate={sound_enabled=true,vibration_enabled=true,vibration_effect={{0,12},{0,128}}}}"),buttonsStyle=load("style_inherit=true;menu={};toolbar={};candidate={}");
        StyleBase.apply(buttonsStyle,buttonsTheme);
        check(buttonsStyle.get("menu").get("keys").get(1).get("option").tojstring().equals("tools"),"shared actions preserve event payload");
        check(buttonsStyle.get("menu").get("keys").get(1).get("icon").tojstring().equals("tool.png"),"shared actions preserve custom icons");
        check(buttonsStyle.get("toolbar").get("keys").length()==2,"toolbar list is inherited atomically");
        buttonsStyle.get("menu").get("keys").get(1).set("label","local");
        check(buttonsTheme.get("style_base").get("menu").get("keys").get(1).get("label").tojstring().equals("工具"),"editing shared list copy cannot mutate theme");
        check(buttonsStyle.get("candidate").get("sound_enabled").toboolean(),"candidate sound can be shared");
        check(buttonsStyle.get("candidate").get("vibration_effect").get(2).get(2).toint()==128,"candidate vibration waveform preserves numeric arrays");
        Globals empty=load("style_inherit=true;menu={keys={}};toolbar={keys={'Hide'}}");StyleBase.apply(empty,buttonsTheme);
        check(empty.get("menu").get("keys").length()==0&&empty.get("toolbar").get("keys").length()==1,"local button lists replace shared lists including empty lists");
        Globals old=load("key={text_size=99};");check(!StyleBase.apply(old,theme)&&old.get("key").get("text_size").toint()==99,"unmarked styles unchanged");
        Globals disabled=load("style_inherit=false;key={};");check(!StyleBase.apply(disabled,theme)&&disabled.get("key").get("text_size").isnil(),"false disables inheritance");
        LuaTable meta=new LuaTable();meta.set("__index",load("style_inherit=true"));old.setmetatable(meta);
        check(!StyleBase.apply(old,theme),"opt in must be declared by the style itself");
        Globals cyclic=load("style_base={};style_base.loop=style_base;style_inherit=true;key={};");check(!StyleBase.apply(cyclic,cyclic),"cyclic base rejected without recursion crash");
        Globals invalid=load("style_base={bad=function()end};style_inherit=true;key={};");check(!StyleBase.apply(invalid,invalid),"executable base rejected");
        Globals protectedTheme=load("style_base={key={text_size=22,background=0,text_color=0,shadow_color=0,sound_effect='bad',vibration_enabled=true,keys={'bad'},pressed={background=0,scale_x=0.9}}}");
        Globals protectedStyle=load("style_inherit=true;key={pressed={}}");StyleBase.apply(protectedStyle,protectedTheme);
        for(String field:new String[]{"background","text_color","shadow_color","keys"})check(protectedStyle.get("key").get(field).isnil(),"isolate visual resources/events/feedback: "+field);
        check(protectedStyle.get("key").get("pressed").get("scale_x").todouble()==.9,"state geometry supported");
        Globals inherited=load("style_inherit=true;key={};");LuaTable mt=new LuaTable();Globals owner=load("key={text_size=55}");mt.set("__index",owner);inherited.setmetatable(mt);StyleBase.apply(inherited,theme);
        check(owner.get("key").get("text_size").toint()==55,"theme fallback tables never mutated");
        Globals optOut=load("style_inherit=true;key={};");StyleBase.apply(optOut,theme);optOut.set("style_inherit",LuaValue.FALSE);StyleBase.fillMissing(optOut,theme);
        check(optOut.get("key").get("text_size").isnil(),"patch can turn inheritance off");
        Globals heightStyle=load("style_inherit=true;keyboard={};candidate={};height=288"),heightTheme=load("style_base={keyboard={height=270},candidate={height=48}}");
        StyleBase.apply(heightStyle,heightTheme);check(heightStyle.get("height").toint()==318,"shared height updates derived total");
        heightStyle.set("style_inherit",LuaValue.FALSE);StyleBase.fillMissing(heightStyle,heightTheme);
        check(heightStyle.get("height").toint()==288,"patch opt out restores original derived height");
        Globals minimal=load("style_inherit=true;key={};menu={}");StyleBase.apply(minimal,theme);
        check(StyleBase.at(minimal,"menu.key.text_size").toint()==12,"empty menu inherits structural key style");
        minimal.set("style_inherit",LuaValue.FALSE);StyleBase.fillMissing(minimal,theme);
        check(minimal.get("menu").get("key").isnil()&&minimal.get("key").get("margins").isnil(),"opt out removes inherited structural tables as well as scalar values");
        Globals radii=load("style_inherit=true;key={}");Globals radiusBase=load("style_base={key={corner_radius=8,corner_radii={1,2,3,4,5,6,7,8}}}");StyleBase.apply(radii,radiusBase);
        check(radii.get("key").get("corner_radii").get(8).toint()==8,"eight radius values stay atomic and ordered");
        check(StyleBase.paths(radiusBase.get("style_base")).contains("key.corner_radii"),"editor exposes advanced radius as one field");
    }
    private static void dump(String path,LuaValue value,SortedMap<String,String> rows,IdentityHashMap<LuaValue,Boolean> stack){
        String data=value.istable()?"":value.tojstring();rows.put(path,value.typename()+"\t"+data);
        if(value.istable()){
            if(stack.put(value,true)!=null)throw new AssertionError("unexpected cycle");
            for(LuaValue key:value.checktable().keys())dump(path.isEmpty()?key.tojstring():path+"."+key.tojstring(),value.rawget(key),rows,stack);
            stack.remove(value);
        }
    }
    private static String fingerprint(Globals value)throws Exception{
        Globals blank=globals();LuaTable data=new LuaTable();
        for(LuaValue key:value.keys())if(blank.rawget(key).isnil()&&!key.tojstring().equals("style_inherit"))data.rawset(key,value.rawget(key));
        SortedMap<String,String> rows=new TreeMap<>();dump("",data,rows,new IdentityHashMap<>());
        StringBuilder text=new StringBuilder();rows.forEach((p,v)->text.append(p).append('\t').append(v).append('\n'));
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8));StringBuilder hex=new StringBuilder();for(byte b:digest)hex.append(String.format(Locale.ROOT,"%02x",b&255));return hex.toString();
    }
    private static void assets(Path project)throws Exception{
        Path root=project.resolve("app/src/main/assets/themes/default");String themeSource=Files.readString(root.resolve("main.lua"));
        int styles=0;
        for(String line:Files.readAllLines(project.resolve("app/src/test/resources/style-base-baselines.tsv"))){
            String[] row=line.split("\t");Globals theme=load(themeSource),style=load(Files.readString(root.resolve("styles").resolve(row[0]).resolve("main.lua")));
            check(StyleBase.apply(style,theme),"default style is opted in: "+row[0]);
            check(fingerprint(style).equals(row[2]),"palette properties preserved with intentionally unified button lists: "+row[0]);
            check(style.get("menu").get("key").get("text_size").toint()==12,"shared menu size: "+row[0]);
            Globals changed=load(themeSource);StyleBase.at(changed,"style_base.menu.key").set("text_size",17);StyleBase.at(changed,"style_base.keyboard").set("height",270);
            LuaValue sharedToolbar=StyleBase.at(changed,"style_base.toolbar.keys"),sharedMenu=StyleBase.at(changed,"style_base.menu.keys");
            sharedToolbar.set(sharedToolbar.length()+1,LuaValue.valueOf("Hide"));sharedMenu.set(sharedMenu.length()+1,LuaValue.valueOf("Settings"));
            Globals next=load(Files.readString(root.resolve("styles").resolve(row[0]).resolve("main.lua")));StyleBase.apply(next,changed);
            check(next.get("menu").get("key").get("text_size").toint()==17,"theme edits affect every default menu: "+row[0]);
            check(next.get("toolbar").get("keys").length()==6,"theme item edits reach every default toolbar: "+row[0]);
            check(next.get("menu").get("keys").length()==9,"theme item edits reach every default menu: "+row[0]);
            check(next.get("keyboard").get("height").toint()==270,"theme edits affect every default keyboard: "+row[0]);
            check(next.get("height").toint()==270+next.get("candidate").get("height").toint(),"derived height follows base: "+row[0]);
            check(style.get("menu").get("key").get("text_size").toint()==12,"environments are isolated: "+row[0]);styles++;
        }
        check(styles==26,"all 26 bundled styles checked");
    }
    public static void main(String[] args)throws Exception{unit();assets(Paths.get(args.length>0?args[0]:"."));System.out.println("PASS "+checks+" shared style, default palette equivalence, isolation and compatibility checks");}
}
