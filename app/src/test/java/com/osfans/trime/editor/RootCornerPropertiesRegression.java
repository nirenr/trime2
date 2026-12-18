/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.editor;

import java.util.Collections;
import org.luaj.LuaTable;
import org.luaj.LuaValue;

/** Standalone checks against the compiled application classes; no Android runtime needed. */
public final class RootCornerPropertiesRegression {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        LuaTable root = new LuaTable();
        PaletteProperties schema = new PaletteProperties(root, Collections.emptyList());
        PaletteGroupSnapshot groups = new PaletteGroupSnapshot(root, schema);
        check(schema.fields.containsKey("corner_radius"), "scalar radius is an available root property");
        check(schema.fields.containsKey("corner_radii"), "advanced radii are an available root property");
        for (String property : new String[]{"corner_radius", "corner_radii"}) {
            check(groups.rows("基本信息", false).stream().anyMatch(row -> row.path.equals(property)),
                    "root corner controls are visible without enabling optional fields: " + property);
        }
        check(groups.rows("基本信息", false).stream().anyMatch(row -> row.path.equals("background_blur")),
                "root blur switch is available in basic info");
        root.set("background_blur", LuaValue.TRUE);
        schema = new PaletteProperties(root, Collections.emptyList());
        groups = new PaletteGroupSnapshot(root, schema);
        for (String property : new String[]{"background_blur_radius", "background_blur_fallback_color"}) {
            check(groups.rows("基本信息", false).stream().anyMatch(row -> row.path.equals(property)),
                    "enabled root blur exposes its settings: " + property);
        }
        root.set("background_blur", LuaValue.NIL);
        LuaTable radii = new LuaTable();
        for (int i = 1; i <= 8; i++) radii.set(i, LuaValue.valueOf(i * 2));
        root.set("corner_radii", radii);
        root.set("corner_radius", 20);
        schema = new PaletteProperties(root, Collections.emptyList());
        groups = new PaletteGroupSnapshot(root, schema);
        check(groups.field("corner_radii").actual == radii, "root radii remain a single editable table");
        check(!groups.names().contains("corner_radii"), "root radii do not become an editor group");
        check(schema.fields.keySet().stream().noneMatch(path -> path.startsWith("corner_radii.")),
                "root radii are not split into eight unrelated properties");
        check(PaletteProperties.isCornerRadii("corner_radii"), "root field uses the advanced editor");
        check(PaletteProperties.isCornerRadii("key.preview.corner_radii"), "component fields retain the advanced editor");
        check(!PaletteProperties.isCornerRadii("corner_radius"), "scalar field retains numeric editing");
        root.set("corner_radii", LuaValue.NIL);
        groups = new PaletteGroupSnapshot(root, new PaletteProperties(root, Collections.emptyList()));
        check(groups.field("corner_radii").actual.isnil(), "clearing advanced radii preserves scalar fallback");
        check(groups.field("corner_radius").actual.toint() == 20, "clearing advanced radii leaves scalar radius intact");
        check(groups.rows("composition", false).stream().anyMatch(row -> row.path.equals("composition.background_blur")),
                "floating window blur switch is available independently of root blur");
        check(groups.rows("composition", false).stream().noneMatch(row -> row.path.equals("composition.background_blur_radius")),
                "unset floating blur settings remain optional while off");
        LuaTable composition = new LuaTable();
        composition.set("background_blur", LuaValue.TRUE);
        root.set("composition", composition);
        groups = new PaletteGroupSnapshot(root, new PaletteProperties(root, Collections.emptyList()));
        for (String property : new String[]{"composition.background_blur_radius", "composition.background_blur_fallback_color"}) {
            check(groups.rows("composition", false).stream().anyMatch(row -> row.path.equals(property)),
                    "enabled floating blur exposes its settings: " + property);
        }
        check(groups.rows("基本信息", false).stream().noneMatch(row -> row.path.equals("background_blur_radius")),
                "enabling floating blur does not enable root blur settings");
        System.out.println("PASS " + checks + " root corner property and basic-info editor checks");
    }
}
