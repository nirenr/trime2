/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.editor;

import com.osfans.trime.theme.StyleBase;
import java.util.*;
import org.luaj.*;
import org.luaj.compiler.LuaC;
import org.luaj.lib.*;

public final class StyleBaseEditorRegression {
    private static int checks;
    private static int size=20;
    private static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    private static Globals globals(){Globals g=new Globals();g.load(new BaseLib());g.load(new PackageLib());g.load(new TableLib());g.load(new StringLib());LoadState.install(g);LuaC.install(g);return g;}
    private static Globals themed(){
        Globals theme=globals();theme.load("style_base={key={text_size="+size+",corner_radius=8,margins={left=2,right=2,top=2,bottom=3}},menu={keys={'F4'},key={text_size=12}},toolbar={keys={'Mode_switch'}},composition={position='fixed'}}","theme").call();
        Globals g=globals();LuaTable meta=new LuaTable();meta.set("__index",theme);g.setmetatable(meta);return g;
    }
    public static void main(String[] args)throws Exception{
        String source="style_inherit=true;key={background=0xff123456,margins={}};menu={key={background=0xff444444}};composition={};preedit={inline='none'};";
        PaletteEditSession session=new PaletteEditSession(StyleBaseEditorRegression::themed);
        Globals first=session.evaluate(source,"");PaletteResolver resolver=new PaletteResolver(first);
        check(resolver.origin("key.text_size").contains("主题公共样式"),"shared field explains its source");
        PaletteProperties schema=new PaletteProperties(first,Collections.emptyList());
        check(schema.fields.keySet().stream().noneMatch(p->p.startsWith("style_base.")||p.startsWith("style_overrides.")),"theme base and override bookkeeping stay out of palette property lists");
        PaletteEditSession.Result edit=session.edit(source,"","key.text_size","26",false);
        check(StyleBase.at(edit.model,"key.text_size").toint()==26,"edited size applies immediately");
        check(!new PaletteResolver(edit.model).origin("key.text_size").contains("主题公共样式"),"local edit has independent origin");
        check(edit.patch.contains("text_size")&&!edit.patch.contains("margins"),"patch saves only edited property and explicit override");
        size=29;Globals replay=session.evaluate(source,edit.patch);
        check(StyleBase.at(replay,"key.text_size").toint()==26,"patch survives a theme baseline update");
        PaletteEditSession.Result cleared=session.edit(source,edit.patch,"key.text_size","nil",true);
        check(StyleBase.at(cleared.model,"key.text_size").toint()==29,"clear restores current theme value");
        check(new PaletteResolver(cleared.model).origin("key.text_size").contains("主题公共样式"),"cleared override reports inheritance again");
        PaletteEditSession.Result same=session.edit(source,"","key.text_size","29",true);
        check(same.model!=null&&same.patch.contains("style_overrides"),"explicit detach can pin a matching inherited value");
        size=33;check(StyleBase.at(session.evaluate(source,same.patch),"key.text_size").toint()==29,"matching-value detach remains pinned across theme edits");
        String manual="key.text_size=35";check(StyleBase.at(session.evaluate(source,manual),"key.text_size").toint()==35,"legacy handwritten patch wins without flags");
        Globals disabled=session.evaluate(source,"style_inherit=false");check(disabled.get("key").get("text_size").isnil(),"patch can disable inheritance without retaining injected values");
        PaletteEditSession.Result menu=session.edit(source,"","menu.key.text_size","17",false);
        Globals after=session.evaluate(source,menu.patch);check(StyleBase.at(after,"menu.key.text_size").toint()==17,"menu properties round trip");
        check(StyleBase.at(after,"key.background").tolong()==0xff123456L,"unrelated colors survive editing");
        check(StyleBase.at(themed(),"style_base.menu.key.text_size").toint()==12,"style edits cannot mutate the theme base");
        for(String path:StyleBase.paths(themed().get("style_base")))check(!PaletteProperties.color(path),"public style list excludes colors");
        String themeSource="name='shared';style_base={menu={keys={'F4'}},toolbar={keys={'Mode_switch'}}}";
        PaletteEditSession.Result sharedMenu=session.editButtons(themeSource,"","style_base.menu.keys",list->StyleButtonLists.insert(list,2,"Settings","设置"));
        check(sharedMenu.model.get("style_base").get("menu").get("keys").length()==2,"theme menu buttons use the same list editor");
        check(sharedMenu.model.rawget("menu").isnil(),"shared list editor writes only style_base");
        PaletteEditSession.Result sharedToolbar=session.editButtons(themeSource,sharedMenu.patch,"style_base.toolbar.keys",list->StyleButtonLists.insert(list,2,"Hide",""));
        check(sharedToolbar.model.get("style_base").get("toolbar").get("keys").get(2).tojstring().equals("Hide"),"theme toolbar edit replays from sidecar");
        check(sharedToolbar.model.get("style_base").get("menu").get("keys").length()==2,"toolbar edit preserves prior menu edit");
        PaletteGroupSnapshot feedback=new PaletteGroupSnapshot(first,schema);
        String paletteSource="style_inherit=true;menu={};toolbar={};";
        PaletteEditSession.Result paletteButton=session.editButtons(paletteSource,"","menu.keys",list->StyleButtonLists.insert(list,2,"Settings","本样式设置"));
        check(paletteButton.model.get("menu").get("keys").length()==2,"a palette can add its own menu item");
        check(paletteButton.model.get("menu").get("keys").get(2).get("label").tojstring().equals("本样式设置"),"palette-only menu label is retained");
        check(paletteButton.model.get("style_base").get("menu").get("keys").length()==1,"palette button edit does not mutate shared base");
        PaletteEditSession.Result paletteToolbar=session.editButtons(paletteSource,paletteButton.patch,"toolbar.keys",list->StyleButtonLists.insert(list,2,"Hide",""));
        check(paletteToolbar.model.get("toolbar").get("keys").get(1).tojstring().equals("Mode_switch"),"palette inherits the rest of the shared toolbar list");
        check(paletteToolbar.model.get("toolbar").get("keys").get(2).tojstring().equals("Hide"),"palette toolbar item is a local override");
        check(paletteToolbar.model.get("style_base").get("toolbar").get("keys").length()==1,"palette toolbar edit does not mutate shared base");
        for(String owner:new String[]{"candidate","candidate.expanded"})for(String field:new String[]{"sound_enabled","sound_effect","vibration_enabled","vibration_effect.1.1","vibration_effect.2.1"}){
            check(schema.fields.containsKey(owner+"."+field),"candidate feedback is exposed: "+owner+"."+field);
            check(feedback.rows("candidate",false).stream().anyMatch(row->row.path.equals(owner+"."+field)),"candidate feedback is visible in the editor: "+owner+"."+field);
        }
        String[] listVersion={"style_base={menu={keys={{label='共同',send='Menu'}}},toolbar={keys={'F4'}}}"};
        PaletteEditSession listSession=new PaletteEditSession(()->{
            Globals g=globals(),theme=globals();theme.load(listVersion[0],"list theme").call();
            LuaTable mt=new LuaTable();mt.set("__index",theme);g.setmetatable(mt);return g;
        });
        String lists="style_inherit=true;menu={};toolbar={};key={text_size=18}";
        Globals inheritedList=listSession.evaluate(lists,"");
        check(StyleButtonLists.origin(inheritedList,"menu.keys").contains("继承自主题公共样式"),"inherited menu list shows public theme source");
        check(StyleButtonLists.origin(inheritedList,"toolbar.keys").contains("继承自主题公共样式"),"inherited toolbar list shows public theme source");
        PaletteEditSession.Result frozen=listSession.editButtons(lists,"","menu.keys",list->{});
        check(frozen.model!=null&&!frozen.patch.isEmpty(),"detach unchanged list persists an independent copy");
        check(StyleButtonLists.origin(frozen.model,"menu.keys").contains("独立列表"),"detached list reports a local override");
        check(StyleBase.sourcePath(frozen.model,"menu.keys")==null,"detached matching list is not mislabeled inherited");
        PaletteEditSession.Result frozenToolbar=listSession.editButtons(lists,frozen.patch,"toolbar.keys",list->{});
        listVersion[0]="style_base={menu={keys={{label='新共同',send='Menu'},'Settings'}},toolbar={keys={'F4','Hide'}}}";
        Globals frozenReload=listSession.evaluate(lists,frozenToolbar.patch);
        check(frozenReload.get("menu").get("keys").length()==1,"detached menu does not absorb newly added shared items");
        check(frozenReload.get("menu").get("keys").get(1).get("label").tojstring().equals("共同"),"detached menu preserves full current button data");
        check(frozenReload.get("toolbar").get("keys").length()==1,"detached toolbar preserves its full current list");
        PaletteEditSession.Result resumed=listSession.edit(lists,frozenToolbar.patch,"menu.keys","nil",true);
        check(resumed.model.get("menu").get("keys").length()==2,"restore inheritance uses the current theme menu");
        check(StyleButtonLists.origin(resumed.model,"menu.keys").contains("继承自主题公共样式"),"restored menu origin becomes shared immediately");
        check(resumed.model.get("toolbar").get("keys").length()==1,"restoring menu does not clear independent toolbar");
        check(resumed.model.get("key").get("text_size").toint()==18,"restoring list preserves unrelated style fields");
        PaletteEditSession.Result changedList=listSession.editButtons(lists,"","menu.keys",list->StyleButtonLists.label(list,1,"本样式"));
        check(StyleButtonLists.origin(changedList.model,"menu.keys").contains("独立列表"),"normal menu edits automatically create independent override");
        listVersion[0]="style_base={menu={keys={{label='第三版',send='Menu'},'Hide','Settings'}},toolbar={keys={'F4'}}}";
        Globals changedReload=listSession.evaluate(lists,changedList.patch);
        check(changedReload.get("menu").get("keys").length()==2&&changedReload.get("menu").get("keys").get(1).get("label").tojstring().equals("本样式"),"edited list remains complete and stable after theme changes");
        System.out.println("PASS "+checks+" public style editor, origin, patch replay and override checks");
    }
}

