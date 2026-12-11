/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.editor;

import com.osfans.trime.keyboard.MenuKeyState;
import org.luaj.LuaTable;
import org.luaj.LuaValue;

/** Regression checks for saved menu buttons following updated theme presets. */
public final class MenuButtonStateRegression {
    private static int checks;

    private static void check(boolean condition, String label) {
        checks++;
        if (!condition) throw new AssertionError(label);
    }

    private static LuaTable states(String first, String second) {
        LuaTable out = new LuaTable();
        out.set(1, first); out.set(2, second);
        return out;
    }

    private static LuaTable action(String toggle, String first, String second) {
        LuaTable out = new LuaTable();
        out.set("send", "Mode_switch"); out.set("toggle", toggle);
        out.set("states", states(first, second));
        return out;
    }

    private static LuaTable reference(String name) {
        LuaTable out = new LuaTable(); out.set("click", name); return out;
    }

    private static void display(LuaValue entry, LuaValue presets, String first, String second, String label) {
        for (boolean disabled : new boolean[]{false, true}) {
            String current = disabled ? second : first, next = disabled ? first : second;
            MenuKeyState.Display result = MenuKeyState.resolve(entry, presets, "", name -> disabled);
            check(result.label.equals(current), label + ": label " + disabled);
            check(result.icon.equals(current), label + ": icon " + disabled);
            check(result.current.equals(current) && result.next.equals(next), label + ": states " + disabled);
            check(result.fallback.equals("state:" + current), label + ": native icon " + disabled);
        }
    }

    public static void main(String[] args) {
        LuaTable presets = new LuaTable();
        presets.set("Sound_switch", action("_disable_sound", "音效开", "音效关"));
        presets.set("Vibration_switch", action("_disable_vibration", "振动开", "振动关"));

        LuaTable saved = reference("Sound_switch");
        saved.set("label", "有音效"); saved.set("icon", "有音效");
        saved.set("label_auto", LuaValue.FALSE); saved.set("icon_auto", LuaValue.FALSE);
        display(saved, presets, "音效开", "音效关", "old preset reference with saved fixed flags");
        LuaTable oldList = new LuaTable(); oldList.set(1, saved);
        check(MenuButtonConfig.items(oldList, presets).get(0).label.equals("音效开"), "editor displays migrated preset label");
        check(saved.get("label").tojstring().equals("有音效"), "reading does not rewrite saved source");
        MenuButtonConfig.followEvent(saved, presets);
        check(saved.get("label_auto").toboolean() && saved.get("icon_auto").toboolean(), "saving migrates old default fields to auto-follow");

        for (String[] old : new String[][]{{"有音效", "无音效"}, {"有震动", "无震动"}, {"有振动", "无振动"}}) {
            boolean sound = old[0].equals("有音效");
            String toggle = sound ? "_disable_sound" : "_disable_vibration";
            String first = sound ? "音效开" : "振动开", second = sound ? "音效关" : "振动关";
            LuaTable legacy = action(toggle, old[0], old[1]);
            legacy.set("label", sound ? "音效开关" : "震动开关");
            legacy.set("icon", old[0]); legacy.set("label_auto", LuaValue.TRUE);
            display(legacy, presets, first, second, "old inline quick-add " + old[0]);
            check(legacy.get("states").get(1).tojstring().equals(old[0]), "old inline source remains intact");
            LuaTable oldRef = reference(sound ? "Sound_switch" : "Vibration_switch");
            oldRef.set("label", old[0]); oldRef.set("icon", old[0]);
            display(oldRef, presets, first, second, "old unmarked reference " + old[0]);
            oldRef.set("label_auto", LuaValue.FALSE); oldRef.set("icon_auto", LuaValue.FALSE);
            display(oldRef, presets, first, second, "legacy defaults migrate despite saved fixed flags");
            oldRef.set("label", "我的自定义开关"); oldRef.set("icon", "custom.png");
            MenuKeyState.Display dynamic = MenuKeyState.resolve(oldRef, presets, "", name -> true);
            check(dynamic.label.equals(second) && dynamic.icon.equals("custom.png"), "predefined switch label follows state while custom icon remains");
        }

        check(MenuButtonConfig.isStateToggle("preset", "Sound_switch", presets), "predefined state switch is recognized by editor");
        check(!MenuButtonConfig.isStateToggle("preset", "missing", presets), "ordinary preset is not treated as a switch");
        LuaTable locked = new LuaTable(); locked.set(1, reference("Sound_switch"));
        MenuButtonConfig.configure(locked, 1, false, "我的自定义名称", "custom.png", "keep", "", presets);
        check(locked.get(1).get("label").isnil() && locked.get(1).get("label_auto").toboolean(), "saving a switch removes its fixed name");
        check(locked.get(1).get("icon").tojstring().equals("custom.png"), "saving a switch preserves a custom icon");

        LuaTable custom = action("_disable_sound", "响铃", "静音");
        custom.set("label_auto", LuaValue.TRUE);
        display(custom, presets, "响铃", "静音", "custom inline state names");
        LuaTable ordinaryPreset = new LuaTable(); ordinaryPreset.set("send", "Control+z");
        ordinaryPreset.set("label", "撤销"); presets.set("Undo", ordinaryPreset);
        custom = reference("Undo"); custom.set("label", "我的声音"); custom.set("icon", "custom.png");
        for (boolean disabled : new boolean[]{false, true}) {
            MenuKeyState.Display result = MenuKeyState.resolve(custom, presets, "", name -> disabled);
            check(result.label.equals("我的声音") && result.icon.equals("custom.png"), "ordinary preset custom values retained");
        }

        LuaTable generated = reference("Sound_switch"); generated.set("label", "旧开"); generated.set("icon", "旧开");
        generated.set("default_label", "旧开");
        display(generated, presets, "音效开", "音效关", "saved automatic default");
        MenuButtonConfig.followEvent(generated, presets);
        check(generated.get("label_auto").toboolean() && generated.get("icon_auto").toboolean(), "editing retains automatic defaults");

        LuaTable list = new LuaTable(); MenuButtonConfig.add(list, "sound", presets);
        check(list.get(1).get("click").tojstring().equals("Sound_switch"), "quick-add saves preset reference");
        display(list.get(1), presets, "音效开", "音效关", "new quick-add");
        presets.get("Sound_switch").set("states", states("播放", "静音"));
        display(list.get(1), presets, "播放", "静音", "quick-add follows later theme update");
        check(MenuButtonConfig.items(list, presets).get(0).label.equals("播放"), "editor uses updated preset");
        System.out.println("PASS " + checks + " menu preset update checks");
    }
}
