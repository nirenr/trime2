/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.editor;

import com.osfans.trime.keyboard.KeyboardEffectConfig;
import com.osfans.trime.keyboard.MenuKeyState;
import java.util.Collections;
import org.luaj.Globals;
import org.luaj.LoadState;
import org.luaj.LuaTable;
import org.luaj.LuaValue;
import org.luaj.compiler.LuaC;
import org.luaj.lib.BaseLib;

/** Old themes, editor discovery and serialized patch replay without Android stubs. */
public final class KeyboardEffectsPropertiesRegression {
    private static int checks;
    private static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    private static Globals globals(){Globals g=new Globals();g.load(new BaseLib());LoadState.install(g);LuaC.install(g);return g;}
    public static void main(String[] args)throws Exception{
        LuaTable root=new LuaTable();PaletteProperties properties=new PaletteProperties(root,Collections.emptyList());
        PaletteGroupSnapshot groups=new PaletteGroupSnapshot(root,properties);PaletteCapabilities capabilities=new PaletteCapabilities(root);
        for(String name:new String[]{"fullscreen","touch_disturbance","touch_radius","touch_strength","frame_rate","density","speed","wind","opacity"}){
            String path="keyboard_effects."+name;
            check(capabilities.supports(path),"editor supports "+path);
            check(groups.rows("keyboard_effects",false).stream().anyMatch(row->row.path.equals(path)),"old style exposes "+path+" without optional fields");
        }
        for(int i=0;i<KeyboardEffectConfig.NAMES.length;i++){
            String toggle=KeyboardEffectConfig.toggleNames()[i];
            check(!KeyboardEffectConfig.defaultEnabled(root,toggle),"missing style effect defaults off");
            LuaValue action=KeyboardEffectConfig.action(i);
            for(boolean enabled:new boolean[]{false,true}){
                MenuKeyState.Display display=MenuKeyState.resolve(action,LuaValue.NIL,"",name->enabled);
                check(display.label.equals(KeyboardEffectConfig.LABELS[i]+(enabled?"开":"关")),"inline action has live caption in old themes");
                check(display.fallback.equals("state:"+display.label),"inline action has matching state icon");
                check(!display.next.equals(display.current),"each action exposes both states");
            }
            if(i<6)for(String field:new String[]{"enabled","color","size","speed"})check(capabilities.supports("keyboard_effects."+KeyboardEffectConfig.NAMES[i]+"."+field),"per-effect style field is supported");
        }
        check(!capabilities.supports("keyboard_effects.snow.unused"),"unsupported field is not advertised");
        PaletteEditSession session=new PaletteEditSession(KeyboardEffectsPropertiesRegression::globals);
        String base="name = \"Existing custom style\"\n";String patch="";
        for(String[] edit:new String[][]{{"fullscreen","true"},{"snow.enabled","true"},{"snow.color","0xffdcecff"},{"touch_strength","220"}})
            patch=session.edit(base,patch,"keyboard_effects."+edit[0],edit[1],false).patch;
        Globals model=session.evaluate(base,patch);LuaValue effects=model.get("keyboard_effects");
        check(effects.get("fullscreen").toboolean()&&effects.get("snow").get("enabled").toboolean(),"new subtree saves and replays on old styles");
        check(effects.get("snow").get("color").tolong()==0xffdcecffL&&effects.get("touch_strength").toint()==220,"numeric color and disturbance values survive patch replay");
        check(KeyboardEffectConfig.defaultEnabled(model,"keyboard_effect_snow"),"renderer state default reads edited style");
        check(!KeyboardEffectConfig.defaultEnabled(model,"keyboard_effect_rain"),"unconfigured effect remains disabled");
        System.out.println("PASS "+checks+" particle editor, menu and patch replay checks");
    }
}
