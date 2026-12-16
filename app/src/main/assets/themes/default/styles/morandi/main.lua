name = "莫兰迪"
author = "Gemini"
version = "1.0"
description = "莫兰迪风格，采用低饱和度色彩。"
background = 0xffe2e2e2 -- 燕麦色背景

--键盘
keyboard = {
    height = 240,
    background = 0xffe2e2e2
}

--默认按键样式
key = {
    text_color = 0xff5b5b5b,
    text_size = 22,
    background = 0xfff5f5f5, -- 浅燕麦色
    elevation = 2,
    corner_radius = 8,
    shadow_color = 0x20000000,
    long_click_time = 1000,
    repeat_click_time = 200
}
key.margins = { left = 3, top = 3, right = 3, bottom = 4 }
key.hint = {
    show = true,
    text_color = 0xff999999,
    text_size = 12
}
key.hint.up = { show=true, text_color = 0xff999999, text_size = 12 }
key.hint.down = { show=true, text_color = 0xff999999, text_size = 12 }
key.hint.left = { show=true, text_color = 0xff999999, text_size = 12 }
key.hint.right = { show=true, text_color = 0xff999999, text_size = 12 }

key.long_click = {
    show = true,
    text_color = 0xff8ca6b8, -- 雾霾蓝提示
    text_size = 12,
    vibration_enabled = true,
}
key.pressed = {
    scale_x = 0.95,
    scale_y = 0.95,
    translation_z = 4,
    background = 0xffdcdcdc,
    text_color = 0xff5b5b5b,
}
key.preview = {
    text_color = 0xff5b5b5b,
    text_size = 26,
    background = 0xfff5f5f5,
    elevation = 12,
    corner_radius = 12,
    stroke_color = 0xff8ca6b8,
    stroke_width = 1,
    shadow_color = 0x40000000
}

space = table.clone(key)
space.text_size = 18

--回车键（灰绿）
enter = table.clone(key)
enter.text_size = 18
enter.background = 0xff94a684
enter.text_color = 0xffffffff
enter.pressed.background = 0xff849674
enter.preview = nil

enter2 = table.clone(enter)
enter2.corner_radius = 32

--功能键（烟粉）
functional = table.clone(key)
functional.text_size = 18
functional.background = 0xffd4a5a5
functional.text_color = 0xffffffff
functional.pressed.background = 0xffc49595
functional.preview = nil

--符号面板
symbol = {
    background = 0xffe2e2e2,
    text_size = 22,
    text_color = 0xff5b5b5b,
    indicator_color = 0xff8ca6b8
}
symbol.key = {
    text_color = 0xff5b5b5b,
    text_size = 18,
    background = 0xffeeeeee,
    elevation = 1,
    corner_radius = 6,
    shadow_color = 0x20000000
}

--候选栏
candidate = {
    height = 48,
    background = 0xffe2e2e2,
    text_size = 22,
    text_color = 0xff4a4a4a,
    elevation = 0,
}
candidate.pressed = {
    background = 0xffd4a5a5, -- 选中变为烟粉色
    text_color = 0xffffffff,
    corner_radius = 4,
}
candidate.comment = { text_size = 12, text_color = 0xff888888 }

--工具栏
toolbar = table.clone(candidate)
toolbar.keys = { { label = "菜单", send = "Control+grave" }, "Mode_switch", "Keyboard_clipboard" }
toolbar.key = table.clone(key)
toolbar.key.background = 0x00000000
toolbar.key.elevation = 0

-- 预编辑文字与悬浮窗口共用不透明底色，避免受当前应用底色影响。
preedit = {
    text_size = 18, text_color = 0xFF5B5B5B, background = 0xFFF5F5F5,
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
    pressed = { text_color = 0xFF5B5B5B, background = 0xFFDCDCDC },
    key = {
        text_color = preedit.text_color, text_size = 18, background = 0x00000000,
        hint = { text_color = 0xFF868686, text_size = 12 },
        pressed = { text_color = 0xFF5B5B5B, background = 0xFFDCDCDC,
            hint = { text_color = 0xFF5B5B5B, text_size = 12 } }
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
