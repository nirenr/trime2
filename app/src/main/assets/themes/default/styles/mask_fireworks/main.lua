-- 透明 GIF 按下遮罩；背景、导航区和单手侧边使用同一主色。
name = "夜宴 · 烟火"
author = "Trime"
version = "1.0"
description = "金粉烟火动态遮罩，轻触播放，松手柔和淡出。"
background = 0xFF151D31
keyboard = { height = 240, background = 0xFF151D31 }

key = {
    background = 0xFF252F45, text_color = 0xFFF4E8D0, text_size = 21,
    corner_radius = 10, elevation = 2, shadow_color = 0x50070C17,
    margins = { left = 2, top = 3, right = 2, bottom = 4 },
    press_animation_duration = 70, release_animation_duration = 150,
    long_click_time = 1000, repeat_click_time = 200,
    hint = { text_color = 0xFFA9ABC1, text_size = 10 },
    long_click = { text_color = 0xFFA9ABC1, text_size = 10 },
    pressed = {
        background = 0xFF3A4159, text_color = 0xFFF4E8D0,
        scale_x = 0.97, scale_y = 0.97, translation_z = 8,
        mask = {
            show = true, background = "fireworks.gif",
            width = 142, height = 142, scale_x = 1, scale_y = 1,
            translation_x = 0, translation_y = -24, translation_z = 2,
            press_animation_duration = 45, release_animation_duration = 1100
        }
    },
    preview = {
        background = 0xFF252F45, text_color = 0xFFF4E8D0, text_size = 27,
        corner_radius = 12, elevation = 5, shadow_color = 0x50070C17,
        scale_x = 1.15, scale_y = 1.15
    }
}
space = table.clone(key)
space.text_size = 16
space.background = 0xFF20293D
space.preview = nil
enter = table.clone(key)
enter.background = 0xFFBA8A4A
enter.text_color = 0xFFFFFFFF
enter.text_size = 16
enter.preview = nil
enter.pressed.background = 0xFFEBC27E
enter.pressed.text_color = 0xFFFFFFFF
enter2 = table.clone(enter)
functional = table.clone(key)
functional.text_size = 16
functional.background = 0xFF20293D
functional.preview = nil

-- 面板控件没有按下遮罩；面板按键沿用相同配色。
local function panelKey()
    local k = table.clone(key)
    k.preview = nil
    k.pressed.mask = { show = false }
    k.text_size = 16
    k.elevation = 0
    return k
end
candidate = {
    height = 48, background = 0xFF151D31, text_color = 0xFFF4E8D0, text_size = 20,
    comment = { text_color = 0xFFA9ABC1, text_size = 10 },
    pressed = { background = 0xFF3A4159, text_color = 0xFFF4E8D0, corner_radius = 8 },
    key = panelKey()
}
candidate.key.background = 0x00000000
candidate.expanded = table.clone(candidate)
candidate.expanded.key = panelKey()
candidate.expanded.tool_bar = { gravity = "right", key = panelKey() }
candidate.expanded.filter_bar = { gravity = "left", key = panelKey() }
symbol = {
    background = 0xFF151D31, text_color = 0xFFF4E8D0, text_size = 20,
    indicator_color = 0xFFEBC27E,
    key = panelKey(), text = panelKey(),
    tab_bar = { background = 0xFF151D31, text_color = 0xFFA9ABC1,
        pressed = { text_color = 0xFFEBC27E } },
    tool_bar = { gravity = "right", key = panelKey() }
}
clipboard = table.clone(symbol)
clipboard.item = panelKey()
clipboard.item.text_size = 15
clipboard.item.padding = { left = 10, top = 8, right = 10, bottom = 8 }
clipboard.phrase = table.clone(clipboard.item)
popup = { background = 0xFF151D31, corner_radius = 12, elevation = 6,
    column_count = 5, key = table.clone(key) }
toolbar = {
    height = 44, background = 0xFF151D31, schema_switches = false,
    keys = { { label = "菜单", send = "Menu" }, "Mode_switch", "Keyboard_clipboard" },
    key = panelKey(), hide = panelKey()
}
toolbar.key.background = 0x00000000
toolbar.hide.background = 0x00000000
toolbar.key.padding = { left = 8, top = 0, right = 8, bottom = 0 }
-- 预编辑文字与悬浮窗口共用不透明底色，避免受当前应用底色影响。
preedit = {
    text_size = 18, text_color = 0xFFF4E8D0, background = 0xFF252F45,
    corner_radius = 8, inline = "none"
}
composition = {
    show = true, text_size = preedit.text_size, text_color = preedit.text_color,
    background = preedit.background,
    position = "fixed", movable = "false",
    min_length = 8, max_length = 10, max_entries = -1, cloud_max_entries = 0,
    sticky_lines = 0, all_phrases = false, use_cursor = true,
    min_width = 40, min_height = 0, max_width = 230, max_height = 400,
    padding = { left = 5, top = 5, right = 5, bottom = 5 },
    line_spacing = 0, line_spacing_multiplier = 1.2, spacing = 1,
    border = 0, corner_radius = 8,
    pressed = { text_color = 0xFFF4E8D0, background = 0xFF464D5B },
    key = {
        text_color = preedit.text_color, text_size = 18, background = 0x00000000,
        hint = { text_color = 0xFFBAB4A9, text_size = 12 },
        pressed = { text_color = 0xFFF4E8D0, background = 0xFF464D5B,
            hint = { text_color = 0xFFF4E8D0, text_size = 12 } }
    },
    window = {
        { start = "", move = "✎ ", ["end"] = "" },
        { start = "", composition = "%s", ["end"] = "", letter_spacing = 0 },
        { start = "\n", label = "%s.", candidate = "%s", comment = " %s",
            ["end"] = "", sep = " " }
    }
}

height = keyboard.height + candidate.height
menu = {
    background = 0xFF151D31, column_count = 4, spacing = 4, padding = 6,
    item_height = 48, icon_size = 24, show_labels = true,
    expand_schema_switches = true,
    key = { background = 0xFF252F45, text_color = 0xFFF4E8D0, text_size = 12,
        corner_radius = 8, elevation = 2, shadow_color = 0x50070C17,
        pressed = { background = 0xFF3A4159, text_color = 0xFFF4E8D0 } },
    keys = {
        { label = "剪贴板", send = "Eisu_toggle", select = "clipboard" },
        { label = "常用语", send = "Eisu_toggle", select = "phrase" },
        { label = "符号", send = "Eisu_toggle", select = "symbols" },
        { label = "单手", send = "Mode_switch", toggle = "small_mode" },
        { label = "悬浮", send = "Mode_switch", toggle = "float_mode" },
        { label = "脚本", send = "SETTINGS", option = "scripts" },
        { label = "工具", send = "SETTINGS", option = "tools" },
        { label = "设置", send = "SETTINGS" }
    }
}
