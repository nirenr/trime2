name = "复古打字机"
author = "Gemini"
version = "1.0"
description = "复古打字机风格，采用深炭黑背景。"
background = 0xff2c2c2c -- 深炭黑背景

--键盘
keyboard = {
    height = 240,
    background = 0xff2c2c2c
}

--默认按键样式
key = {
    text_color = 0xffe8e8e8, -- 近白色文字
    text_size = 22,
    background = 0xff3d3d3d, -- 深灰按键
    elevation = 6,
    corner_radius = 4, -- 较硬朗的圆角
    shadow_color = 0xff000000,
    long_click_time = 1000,
    repeat_click_time = 200
}
key.margins = { left = 4, top = 4, right = 4, bottom = 6 }
key.hint = {
    show = true,
    text_color = 0xff888888,
    text_size = 12
}
key.hint.up = { show=true, text_color = 0xff888888, text_size = 12 }

key.long_click = {
    show = true,
    text_color = 0xffd4af37, -- 古铜金
    text_size = 12,
    vibration_enabled = true,
}
key.pressed = {
    scale_x = 0.92,
    scale_y = 0.92,
    translation_z = 1,
    background = 0xff1a1a1a,
    text_color = 0xffd4af37,
}
key.preview = {
    text_color = 0xffffffff,
    text_size = 28,
    background = 0xff3d3d3d,
    elevation = 20,
    corner_radius = 4,
    stroke_color = 0xffd4af37,
    stroke_width = 2,
    shadow_color = 0xff000000
}

space = table.clone(key)
space.text_size = 18

--回车键（工业红）
enter = table.clone(key)
enter.text_size = 18
enter.background = 0xffa91b0d
enter.text_color = 0xffffffff
enter.pressed.background = 0xff7f140a
enter.preview = nil

--功能键（深灰褐）
functional = table.clone(key)
functional.text_size = 18
functional.background = 0xff1f1f1f
functional.text_color = 0xff888888
functional.pressed.background = 0xff000000
functional.preview = nil

--符号面板
symbol = {
    background = 0xff2c2c2c,
    text_size = 22,
    text_color = 0xffe8e8e8,
    indicator_color = 0xffd4af37
}
symbol.key = {
    text_color = 0xffe8e8e8,
    text_size = 18,
    background = 0xff333333,
    elevation = 2,
    corner_radius = 4,
    shadow_color = 0xff000000
}

--候选栏
candidate = {
    height = 48,
    background = 0xff1a1a1a,
    text_size = 22,
    text_color = 0xffd4af37, -- 选人用金色高亮
    elevation = 4,
}
candidate.pressed = {
    background = 0xff3d3d3d,
    text_color = 0xffffffff,
    corner_radius = 4,
}
candidate.comment = { text_size = 12, text_color = 0xff666666 }

--工具栏
toolbar = table.clone(candidate)
toolbar.keys = { { label = "菜单", send = "Control+grave" }, "Mode_switch", "Keyboard_clipboard" }
toolbar.key = table.clone(key)
toolbar.key.background = 0x00000000
toolbar.key.elevation = 0

-- 预编辑文字与悬浮窗口共用不透明底色，避免受当前应用底色影响。
preedit = {
    text_size = 18, text_color = 0xFFE8E8E8, background = 0xFF3D3D3D,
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
    pressed = { text_color = 0xFFE8E8E8, background = 0xFF585858 },
    key = {
        text_color = preedit.text_color, text_size = 18, background = 0x00000000,
        hint = { text_color = 0xFFB8B8B8, text_size = 12 },
        pressed = { text_color = 0xFFE8E8E8, background = 0xFF585858,
            hint = { text_color = 0xFFE8E8E8, text_size = 12 } }
    },
    window = {
        { start = "", move = "✎ ", ["end"] = "" },
        { start = "", composition = "%s", ["end"] = "", letter_spacing = 0 },
        { start = "\n", label = "%s.", candidate = "%s", comment = " %s",
            ["end"] = "", sep = " " }
    }
}

height = keyboard.height + candidate.height

-- 方案开关与自定义按钮共用 menu.key，位置可在菜单按钮管理中调整。
menu = {
    background = keyboard.background or background,
    column_count = 4,
    spacing = 4,
    padding = 6,
    item_height = 48,
    icon_size = 24,
    show_labels = true,
    expand_schema_switches = true,
    key = {
        background = key.background,
        text_color = key.text_color,
        text_size = 12,
        corner_radius = 6,
        pressed = { background = key.pressed.background, text_color = key.pressed.text_color },
    },
    keys = {
        { label = "剪贴板", send = "Eisu_toggle", select = "clipboard" },
        { label = "常用语", send = "Eisu_toggle", select = "phrase" },
        { label = "符号", send = "Eisu_toggle", select = "symbols" },
        { label = "单手", send = "Mode_switch", toggle = "small_mode" },
        { label = "悬浮", send = "Mode_switch", toggle = "float_mode" },
        { label = "脚本", send = "SETTINGS", option = "scripts" },
        { label = "工具", send = "SETTINGS", option = "tools" },
        { label = "设置", send = "SETTINGS" },
    },
}
