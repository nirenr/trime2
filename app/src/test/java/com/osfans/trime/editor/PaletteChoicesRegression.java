/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.editor;

import com.osfans.trime.enums.WindowsPositionType;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import org.luaj.Globals;
import org.luaj.LoadState;
import org.luaj.LuaTable;
import org.luaj.LuaValue;
import org.luaj.compiler.LuaC;
import org.luaj.lib.BaseLib;

/** Fixed-choice discovery and Lua patch replay, independent of Android UI. */
public final class PaletteChoicesRegression {
    private static int checks;
    private static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    private static Globals globals(){Globals g=new Globals();g.load(new BaseLib());LoadState.install(g);LuaC.install(g);return g;}
    public static void main(String[] args)throws Exception{
        LuaTable root=new LuaTable();PaletteProperties schema=new PaletteProperties(root,Collections.emptyList());
        PaletteGroupSnapshot groups=new PaletteGroupSnapshot(root,schema);
        for(String path:new String[]{"composition.position","preedit.inline"}){
            check(schema.fields.containsKey(path),"choice field is supported: "+path);
            String group=path.substring(0,path.indexOf('.'));
            check(groups.rows(group,false).stream().anyMatch(row->row.path.equals(path)),"unset choice is visible without optional fields: "+path);
            check(groups.field(path).actual.isnil(),"displaying default does not create override: "+path);
            PaletteChoices choices=PaletteChoices.forPath(path);
            check(choices.index(schema.fields.get(path))==0,"default choice is selected: "+path);
            Set<String> unique=new HashSet<>(Arrays.asList(choices.values));check(unique.size()==choices.values.length,"values are unique: "+path);
            for(int i=0;i<choices.values.length;i++){
                String raw=choices.values[i];
                check(choices.index(LuaValue.valueOf(raw))==i,"raw value selects its option: "+raw);
                check(choices.labels[i].contains(raw)&&!choices.labels[i].equals(raw),"option has Chinese description and raw value: "+raw);
                PaletteEditSession session=new PaletteEditSession(PaletteChoicesRegression::globals);
                String patch=session.edit("name = \"test\"\n","",path,"\""+raw+"\"",false).patch;
                Globals model=session.evaluate("name = \"test\"\n",patch);
                LuaValue value=new PaletteResolver(model).value(path);
                check(value.type()==LuaValue.TSTRING&&value.tojstring().equals(raw),"chosen value round-trips as a Lua string: "+raw);
                check(session.edit("name = \"test\"\n",patch,path,"nil",true).model!=null,"clear action removes the override: "+raw);
            }
            check(choices.index(LuaValue.valueOf("custom_extension"))<0,"unknown value is not silently remapped");
            check(choices.display(LuaValue.valueOf("custom_extension")).equals("custom_extension"),"unknown source remains readable");
        }
        PaletteChoices position=PaletteChoices.forPath("composition.position");
        Globals sample=globals();sample.load("composition = { position = \"right\" }; preedit = { inline = \"input\" }").call();
        PaletteProperties sampled=new PaletteProperties(new LuaTable(),Collections.singletonList(sample));
        check(sampled.fields.get("composition.position").tojstring().equals("fixed"),"sample styles do not change an unset position default");
        check(sampled.fields.get("preedit.inline").tojstring().equals("none"),"sample styles do not change an unset inline default");
        check(position.values.length==WindowsPositionType.values().length,"positions cover every runtime enum");
        for(WindowsPositionType type:WindowsPositionType.values()){String raw=type.name().toLowerCase(Locale.ROOT);check(position.index(LuaValue.valueOf(raw))>=0,"runtime position is selectable: "+raw);check(position.index(LuaValue.valueOf(type.name()))>=0,"uppercase runtime spelling stays selected");}
        PaletteChoices inline=PaletteChoices.forPath("preedit.inline");
        check(inline.values.length==4,"inline editor presents four distinct modes");
        check(inline.index(LuaValue.valueOf("true"))==inline.index(LuaValue.valueOf("preview")),"true alias selects preview");
        check(inline.index(LuaValue.valueOf("preedit"))==inline.index(LuaValue.valueOf("composition")),"preedit alias selects composition");
        check(inline.selectedValue(1,LuaValue.valueOf("true")).equals("true"),"unchanged alias is preserved");
        check(inline.selectedValue(2,LuaValue.valueOf("preedit")).equals("preedit"),"unchanged preedit alias is preserved");
        check(inline.selectedValue(3,LuaValue.valueOf("preedit")).equals("input"),"explicit new selection uses its runtime value");
        check(PaletteChoices.forPath("custom.position")==null&&PaletteChoices.forPath("composition.window.1.position")==null,"unrelated extension fields retain normal editing");
        System.out.println("PASS "+checks+" fixed style choices, defaults and patch replay checks");
    }
}
