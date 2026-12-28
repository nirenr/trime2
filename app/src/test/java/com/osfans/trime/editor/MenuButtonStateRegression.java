/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.editor;

import com.osfans.trime.keyboard.MenuKeyState;
import com.osfans.trime.keyboard.MenuOrder;
import com.osfans.trime.keyboard.MenuStyle;
import com.osfans.trime.core.MenuSnapshot;
import com.osfans.trime.core.MenuSwitches;
import com.osfans.trime.core.RimeSchema;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.luaj.Globals;
import org.luaj.LoadState;
import org.luaj.LuaTable;
import org.luaj.LuaValue;
import org.luaj.compiler.LuaC;
import org.luaj.lib.BaseLib;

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

    private static Globals evaluate(String text) {
        Globals globals = new Globals();
        globals.load(new BaseLib());
        LoadState.install(globals);
        LuaC.install(globals);
        globals.load(text, "menu test").call();
        return globals;
    }

    private static void patchFormat(LuaTable presets) throws Exception {
        String base = "menu = { keys = { { label = \"设置\", send = \"SETTINGS\" } } }\n";
        PaletteEditSession session = new PaletteEditSession(() -> evaluate(""));
        String message = "含有 \"引号\" 和 \\ 路径\n第二行";
        String patch = session.editButtons(base, "", StyleButtonLists.MENU, list -> {
            MenuButtonConfig.add(list, "sound", presets);
            MenuButtonConfig.add(list, "date", presets);
            MenuButtonConfig.add(list, "hint", presets);
            MenuButtonConfig.configure(list, 5, true, "问候", "问候.png", "text", message, presets);
            MenuButtonConfig.configure(list, 6, true, "白昼", "@default", "switch_style", "light", presets);
            MenuButtonConfig.configure(list, 7, true, "脚本", "@default", "script", "clock.lua", presets);
        }).patch;
        check(patch.contains("[2] = { click = \"Sound_switch\" }"), "preset is readable at its final slot");
        check(patch.contains("[3] = { label = \"日期\", icon = \"日期\", command = \"date\", option = \"yyyy-MM-dd\" }"),
                "short actions keep their label, icon and payload together");
        check(patch.contains("states = { \"有助记\", \"无助记\" }"), "inline state names retain array order");
        check(patch.contains("[6] = {\n        label = \"白昼\","), "long actions have indented fields");
        check(!patch.contains("objects.") && !patch.contains("apply(root.menu.keys["), "no split objects for plain entries");
        LuaValue keys = session.evaluate(base, patch).get("menu").get("keys");
        check(keys.length() == 7 && keys.get(1).get("label").tojstring().equals("设置"), "base slots survive");
        check(keys.get(5).get("commit").tojstring().equals(message), "text escapes round-trip");
        check(keys.get(6).get("icon_default").toboolean() && keys.get(6).get("select").tojstring().equals("light"),
                "default icon and selected target survive");
        check(keys.get(7).get("command").tojstring().equals("clock.lua"), "script action survives");
        display(keys.get(2), presets, "音效开", "音效关", "saved switch follows preset");
        String again = session.editButtons(base, patch, StyleButtonLists.MENU, list -> {}).patch;
        check(again.equals(patch), "formatting a second time is stable");
        String oldBody = LuaPatchManager.body(patch).split("apply\\(root\\.menu\\.keys,")[0]
                + "local objects = {}\nobjects.menu_keys_2_ = {}\n"
                + "apply(root.menu.keys, { [2] = objects.menu_keys_2_ })\n"
                + "apply(root.menu.keys[2], { click = \"Sound_switch\" })\n";
        String reformatted = session.editButtons(base, oldBody, StyleButtonLists.MENU,
                list -> MenuButtonConfig.add(list, "date")).patch;
        check(reformatted.contains("[2] = { click = \"Sound_switch\" }") && !reformatted.contains("objects."),
                "editing an older split patch brings existing custom buttons into the new layout");
        String defaults = session.editButtons("menu = {}\n", "", StyleButtonLists.MENU,
                list -> MenuButtonConfig.add(list, "sound", presets)).patch;
        check(defaults.contains("[10] = { click = \"Sound_switch\" }")
                        && session.evaluate("menu = {}\n", defaults).get("menu").get("keys").length() == 10,
                "style with implicit default buttons gains one readable custom button");
        String moved = session.editButtons(base, patch, StyleButtonLists.MENU, list -> {
            StyleButtonLists.swap(list, 1, 2);
            StyleButtonLists.remove(list, 3);
        }).patch;
        keys = session.evaluate(base, moved).get("menu").get("keys");
        check(keys.length() == 6 && keys.get(1).get("click").tojstring().equals("Sound_switch")
                && keys.get(2).get("label").tojstring().equals("设置"), "reorder and remove preserve final slots");
        LuaSourceMerger.Result merged = LuaSourceMerger.merge(base, moved, MenuButtonStateRegression::evaluate);
        LuaSourceMerger.verifyEquivalent(base, moved, merged.source, MenuButtonStateRegression::evaluate);
        check(evaluate(merged.source).get("menu").get("keys").get(4).get("commit").tojstring().equals(message),
                "merged menu retains escaped payload");
        String dynamic = patch.replace("click = \"Sound_switch\"", "click = unexpected()");
        try {
            LuaSourceMerger.merge(base, dynamic, MenuButtonStateRegression::evaluate);
            throw new AssertionError("dynamic calls in menu literals must be rejected");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("补丁值"), "merge rejects calls before executing the patch");
        }

        Globals edited = evaluate(base);
        LuaPatchManager.Snapshot before = new LuaPatchManager.Snapshot(edited);
        edited.load("local buttons = menu.keys\n"
                + "buttons[2] = { click = 'Sound_switch' }\n"
                + "buttons[3] = { states = { '甲', '乙' } }\n"
                + "shared = buttons[3].states\n"
                + "buttons[4] = setmetatable({}, { __index = buttons[1] })\n"
                + "buttons[5] = { label = '循环' }\n"
                + "buttons[5].self = buttons[5]\n"
                + "buttons[6] = buttons[2]\n", "menu aliases").call();
        Globals replay = session.evaluate(base, before.delta());
        keys = replay.get("menu").get("keys");
        check(keys.get(2) == keys.get(6), "shared button retains identity");
        check(keys.get(3).get("states") == replay.get("shared"), "external references to nested tables survive");
        check(keys.get(4).get("label").tojstring().equals("设置"), "inherited action retains metatable");
        check(keys.get(5).get("self") == keys.get(5), "cyclic button remains cyclic");
    }

    private static String order(LuaValue keys, List<String> ids, boolean expanded) {
        List<String> names = new java.util.ArrayList<>();
        for (MenuOrder.Slot slot : new MenuOrder(keys, ids, expanded).items())
            names.add(slot.group ? "group" : slot.switchIndex >= 0 ? ids.get(slot.switchIndex) : slot.entry.tojstring());
        return String.join("/", names);
    }

    private static void schemaSwitchOrder() throws Exception {
        String base = "menu = { keys = { 'A', 'B' } }";
        PaletteEditSession session = new PaletteEditSession(() -> evaluate(""));
        List<String> ids = Arrays.asList("ascii_mode", "full_shape");
        LuaValue root = evaluate(base), keys = root.get("menu").get("keys");
        check(MenuStyle.resolve(root).get("expand_schema_switches").toboolean(), "old styles expand switches by default");
        check(order(keys, ids, true).equals("ascii_mode/full_shape/A/B"), "old lists display both switch types");
        check(order(keys, ids, false).equals("group/A/B") && keys.length() == 2, "implicit folder does not mutate old lists");
        String patch = session.editButtons(base, "", StyleButtonLists.MENU,
                list -> new MenuOrder(list, ids, true).move(list, 2, 3)).patch;
        keys = session.evaluate(base, patch).get("menu").get("keys");
        check(order(keys, ids, true).equals("ascii_mode/A/full_shape/B"), "individual switch can cross a custom button");
        check(order(keys, ids, false).equals("group/A/B"), "folding hides all individual switches");
        check(order(keys, Collections.singletonList("full_shape"), true).equals("A/full_shape/B"), "absent switch does not leave a cell");
        check(order(keys, Collections.singletonList("new"), true).equals("new/A/B"), "new schema contributes its own switches");
        check(order(keys, Collections.emptyList(), false).equals("group/A/B"), "folded page remains accessible with no switches");
        check(order(keys, Collections.emptyList(), true).equals("A/B"), "empty schema preserves custom buttons");
        String moved = session.editButtons(base, patch, StyleButtonLists.MENU,
                list -> new MenuOrder(list, ids, false).move(list, 1, 2)).patch;
        keys = session.evaluate(base, moved).get("menu").get("keys");
        check(order(keys, ids, false).equals("A/group/B"), "folder is sortable");
        check(new MenuOrder(keys, ids, true).items().stream().filter(s -> s.switchIndex >= 0).count() == 2,
                "moving the folded folder preserves individual switches");
        LuaValue off = evaluate("menu = {expand_schema_switches=false, keys={{schema_switch=true},{schema_switch=true},{schema_switch='x'},{schema_switch='x'}}}");
        check(!MenuStyle.resolve(off).get("expand_schema_switches").toboolean(), "explicit false survives defaults");
        check(order(off.get("menu").get("keys"), Collections.singletonList("x"), false).equals("group"), "duplicate folders suppressed");
        check(order(off.get("menu").get("keys"), Collections.singletonList("x"), true).equals("x"), "duplicate switch markers suppressed");

        List<RimeSchema.Switch> schema = Arrays.asList(
                new RimeSchema.Switch(),
                new RimeSchema.Switch("ascii_mode", Collections.emptyList(), 0, Arrays.asList("中文","英文")),
                new RimeSchema.Switch("", Arrays.asList("a","b","c"), 0, Arrays.asList("甲","乙","丙")));
        java.util.Map<String,Boolean> flags = new java.util.HashMap<>();
        flags.put("b",true);
        MenuSnapshot live = new MenuSnapshot("sample", null, schema, name -> Boolean.TRUE.equals(flags.get(name)));
        List<String> liveIds = MenuSnapshot.switchIds(live.switches);
        MenuSnapshot.Option choice = live.switches.get(1);
        check(choice.index == 2 && choice.label.equals("乙") && choice.nextLabel.equals("丙"), "multi-state tile keeps the Rime index");
        MenuSwitches.toggle(schema.get(choice.index), name -> Boolean.TRUE.equals(flags.get(name)), flags::put);
        MenuSnapshot next = new MenuSnapshot("sample", null, schema, name -> Boolean.TRUE.equals(flags.get(name)));
        check(MenuSnapshot.switchIds(next.switches).equals(liveIds) && next.switches.get(1).nextLabel.equals("甲"),
                "multi-state switch retains its slot when cycling");
        List<MenuButtonConfig.Item> visible = MenuButtonConfig.orderedItems(keys, LuaValue.NIL, new MenuOrder(keys, liveIds, true), next.switches);
        check(visible.stream().anyMatch(item -> item.label.equals("丙") && item.kind.equals("schema_switch")),
                "visual manager displays current schema state");
        check(new PaletteCapabilities(root).supports("menu.expand_schema_switches") && !new PaletteCapabilities(root).supports("menu.switch.height"),
                "editor exposes the shared appearance and expansion setting");
    }

    public static void main(String[] args) throws Exception {
        schemaSwitchOrder();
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
        patchFormat(presets);
        check(list.get(1).get("click").tojstring().equals("Sound_switch"), "quick-add saves preset reference");
        display(list.get(1), presets, "音效开", "音效关", "new quick-add");
        presets.get("Sound_switch").set("states", states("播放", "静音"));
        display(list.get(1), presets, "播放", "静音", "quick-add follows later theme update");
        check(MenuButtonConfig.items(list, presets).get(0).label.equals("播放"), "editor uses updated preset");
        presets.set("Cloud_switch", action("cloud_input", "云输入关", "云输入开"));
        LuaTable cloud = new LuaTable(); MenuButtonConfig.add(cloud, "cloud", presets);
        check(cloud.get(1).get("click").tojstring().equals("Cloud_switch"), "cloud quick-add uses preset reference");
        display(cloud.get(1), presets, "云输入关", "云输入开", "cloud menu state");
        check(MenuButtonConfig.isStateToggle("preset", "Cloud_switch", presets), "cloud caption follows live state");
        LuaTable oldTheme = new LuaTable(), inlineCloud = new LuaTable();
        MenuButtonConfig.add(inlineCloud, "cloud", oldTheme);
        display(inlineCloud.get(1), oldTheme, "云输入关", "云输入开", "cloud quick-add works with an existing custom theme");
        presets.set("AI_cloud_switch", action("ai_cloud_input", "AI云输入关", "AI云输入开"));
        LuaTable aiCloud = new LuaTable(); MenuButtonConfig.add(aiCloud, "ai_cloud", presets);
        check(aiCloud.get(1).get("click").tojstring().equals("AI_cloud_switch"), "AI cloud quick-add uses its own preset");
        display(aiCloud.get(1), presets, "AI云输入关", "AI云输入开", "AI cloud menu state");
        LuaTable inlineAi = new LuaTable();MenuButtonConfig.add(inlineAi,"ai_cloud",oldTheme);
        display(inlineAi.get(1), oldTheme, "AI云输入关", "AI云输入开", "AI cloud works in existing custom themes");
        presets.set("Cloud_history_switch", action("cloud_history", "云词历史关", "云词历史开"));
        LuaTable history = new LuaTable(); MenuButtonConfig.add(history, "cloud_history", presets);
        check(history.get(1).get("click").tojstring().equals("Cloud_history_switch"), "history quick-add uses its preset");
        display(history.get(1), presets, "云词历史关", "云词历史开", "history translator menu state");
        LuaTable inlineHistory = new LuaTable(); MenuButtonConfig.add(inlineHistory, "cloud_history", oldTheme);
        display(inlineHistory.get(1), oldTheme, "云词历史关", "云词历史开", "history works with existing custom themes");
        LuaTable settings = new LuaTable(); MenuButtonConfig.add(settings, "cloud_settings", oldTheme);
        LuaValue settingsAction = com.osfans.trime.keyboard.MenuKeyState.action(settings.get(1), oldTheme);
        check(settingsAction.get("send").tojstring().equals("SETTINGS") && settingsAction.get("option").tojstring().equals("cloud"), "cloud settings action retained");
        LuaTable handwriting = new LuaTable(); MenuButtonConfig.add(handwriting, "ai_handwriting", oldTheme);
        LuaValue handwritingAction = MenuKeyState.action(handwriting.get(1), oldTheme);
        check(handwritingAction.get("send").tojstring().equals("SETTINGS")
                        && handwritingAction.get("option").tojstring().equals("ai_handwriting"),
                "AI handwriting quick-add opens the test keyboard");
        check(MenuButtonConfig.items(handwriting, oldTheme).get(0).label.equals("AI手写"),
                "AI handwriting quick-add keeps its menu label");
        LuaTable legacyHandwriting = new LuaTable();
        legacyHandwriting.set("label", "AI手写识别（测试）");
        legacyHandwriting.set("icon", "AI手写识别（测试）");
        legacyHandwriting.set("send", "SETTINGS"); legacyHandwriting.set("option", "ai_handwriting");
        MenuKeyState.Display updated = MenuKeyState.resolve(legacyHandwriting, oldTheme, "", name -> false);
        check(updated.label.equals("AI手写") && updated.icon.equals("AI手写")
                && updated.fallback.equals("AI手写"), "saved built-in handwriting names and icons follow the short name");
        presets.set("AI_handwriting", legacyHandwriting);
        updated = MenuKeyState.resolve(reference("AI_handwriting"), presets, "", name -> false);
        check(updated.label.equals("AI手写") && updated.icon.equals("AI手写"),
                "old theme handwriting presets also use the short display name");
        check(MenuButtonConfig.presentation("AI_handwriting", presets).label.equals("AI手写"),
                "the event picker previews the same short name");
        legacyHandwriting.set("label", "我的手写入口"); legacyHandwriting.set("icon", "my_handwriting.png");
        updated = MenuKeyState.resolve(legacyHandwriting, presets, "", name -> false);
        check(updated.label.equals("我的手写入口") && updated.icon.equals("my_handwriting.png"),
                "custom handwriting labels and images are preserved");
        System.out.println("PASS " + checks + " menu button checks");
    }
}
