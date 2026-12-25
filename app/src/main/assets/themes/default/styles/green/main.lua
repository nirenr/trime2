-- 公共布局由主题 main.lua 的 style_base 提供；此处保留颜色、资源及本配色的独立差异。
name = "薄荷森林"
author = "nirenr & Gemini"
version = "1.0"
description = "薄荷森林主题色，采用柔和的绿色配色。"

style_inherit = true

background = 0xFFE8F5E9

-- 键盘
keyboard = { background = 0xFFE8F5E9 }

-- 普通按键
key = {
    background = 0xFFFFFFFF,
    text_color = 0xFF1B5E20,
    text_size = 22,
    corner_radius = 10,
    elevation = 2,
    shadow_color = 0x332E7D32,
    margins = { left = 3, right = 3, bottom = 5 },
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = {
        background = 0xFFC8E6C9,
        text_color = 0xFFFFFFFF,
        shadow_color = 0xFF81C784,
        scale_x = 0.95,
        scale_y = 0.95,
        translation_z = 4,
        hint = { text_color = 0xFFFFFFFF },
        long_click = { text_color = 0xFFFFFFFF },
    },
    preview = {
        background = 0xFFFFFFFF,
        text_color = 0xFF1B5E20,
        stroke_color = 0x444CAF50,
        stroke_width = 1,
        elevation = 12,
        shadow_color = 0x44000000,
    },
    hint = { text_color = 0xFF4CAF50, text_size = 12 },
    long_click = { text_color = 0xFF2E7D32, text_size = 12 },
}

-- 空格键
space = table.clone(key)
space.background = 0xFFF1F8E9
space.text_size = 18
space.corner_radius = nil
space.preview.elevation = nil

-- 回车键
enter = table.clone(key)
enter.background = 0xFF66BB6A
enter.text_color = 0xFFFFFFFF
enter.text_size = 18
enter.pressed.background = 0xFF43A047
enter.preview = nil

-- 备用回车键
enter2 = table.clone(enter)
enter2.corner_radius = nil

-- 功能键
functional = table.clone(enter)
functional.background = 0xFFC8E6C9
functional.text_color = 0xFF2E7D32
functional.pressed.background = 0xFFA5D6A7

-- 候选栏
candidate = {
    background = 0xFFE8F5E9,
    text_color = 0xFF1B5E20,
    text_size = 22,
    elevation = 0,
    shadow_color = 0x00000000,
    pressed = { background = 0x334CAF50, text_color = 0xFF2E7D32, corner_radius = 6 },
    comment = { text_color = 0xFF66BB6A, text_size = 12, pressed = { text_color = 0xFF1B5E20 } },
    expanded = {
        background = 0xFFE8F5E9,
        text_color = 0xFF1B5E20,
        text_size = 22,
        elevation = 0,
        shadow_color = 0x00000000,
        height = 50,
        pressed = { background = 0xFFFFFFFF, ripple_color = 0x404CAF50 },
        key = {
            background = 0xFFFFFFFF,
            text_color = 0xFF2E7D32,
            text_size = 18,
            corner_radius = 8,
            elevation = 1,
            shadow_color = 0x22000000,
            pressed = table.clone(key.pressed),
        },
        comment = { text_color = 0xFF66BB6A, text_size = 12, pressed = { text_color = 0xFF1B5E20, text_size = 12 } },
    },
}

-- 工具栏
toolbar = table.clone(candidate)
toolbar.background = 0xFFC8E6C9
toolbar.key = {
    background = 0x00000000,
    text_color = 0xFF1B5E20,
    text_size = 20,
    elevation = 2,
    shadow_color = 0x332E7D32,
    margins = { left = 3, top = 3, right = 3, bottom = 5 },
    padding = { left = 8, top = 0, right = 8, bottom = 0 },
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = table.clone(key.pressed),
    preview = { background = 0xFFFFFFFF, text_color = 0xFF1B5E20, stroke_color = 0x444CAF50, shadow_color = 0x44000000 },
    hint = { text_color = 0xFF4CAF50, text_size = 12 },
    long_click = { text_color = 0xFF2E7D32, text_size = 12 },
}
toolbar.comment.pressed.text_size = 12
toolbar.schema_switches = false

-- 预编辑
preedit = { background = 0xFFFFFFFF, text_color = 0xFF1B5E20, corner_radius = 8, inline = "none" }

-- 悬浮窗口
composition = {
    background = 0xFFFFFFFF,
    text_color = 0xFF1B5E20,
    text_size = 18,
    padding = {},
    show = true,
    pressed = { background = 0xFFDBE5DB, text_color = 0xFF1B5E20 },
    key = {
        background = 0x00000000,
        text_color = 0xFF1B5E20,
        text_size = 18,
        pressed = { background = 0xFFDBE5DB, text_color = 0xFF1B5E20, hint = { text_color = 0xFF1B5E20, text_size = 12 } },
        hint = { text_color = 0xFF5B8B5E, text_size = 12 },
    },
    cloud_max_entries = 0,
    use_cursor = true,
    window = {
        { ["end"] = "", move = "✎ ", start = "" },
        { composition = "%s", ["end"] = "", letter_spacing = 0, start = "" },
        { comment = " %s", candidate = "%s", ["end"] = "", label = "%s.", sep = " ", start = "\n" },
    },
}

-- 符号面板
symbol = {
    background = 0xFFE8F5E9,
    text_color = 0xFF1B5E20,
    text_size = 22,
    key = {
        background = 0xFFF1F8E9,
        text_color = 0xFF2E7D32,
        text_size = 18,
        corner_radius = 8,
        elevation = 1,
        shadow_color = 0x22000000,
        pressed = table.clone(key.pressed),
    },
    indicator_color = 0xFF43A047,
    text = {
        background = 0xFFFFFFFF,
        text_color = 0xFF1B5E20,
        text_size = 22,
        corner_radius = 10,
        elevation = 2,
        shadow_color = 0x332E7D32,
        margins = table.clone(toolbar.key.margins),
        long_click_time = 1000,
        repeat_click_time = 200,
        pressed = table.clone(key.pressed),
        preview = {
            background = 0xFFFFFFFF,
            text_color = 0xFF1B5E20,
            text_size = 28,
            corner_radius = 12,
            stroke_color = 0x444CAF50,
            stroke_width = 1,
            elevation = 12,
            shadow_color = 0x44000000,
        },
        hint = { text_color = 0xFF4CAF50, text_size = 12 },
        long_click = { text_color = 0xFF2E7D32, text_size = 12 },
    },
}

-- 剪贴板
clipboard = table.clone(toolbar.expanded)
clipboard.item = {
    background = 0xFFFFFFFF,
    text_color = 0xFF1B5E20,
    elevation = 2,
    shadow_color = 0x332E7D32,
    margins = table.clone(toolbar.key.margins),
    padding = { left = 6, top = 6, right = 6, bottom = 6 },
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = table.clone(key.pressed),
    preview = table.clone(toolbar.key.preview),
    hint = { text_color = 0xFF4CAF50 },
    long_click = { text_color = 0xFF2E7D32, text_size = 12 },
}

-- 菜单面板
menu = {
    background = 0xFFE8F5E9,
    key = { background = 0xFFFFFFFF, text_color = 0xFF1B5E20, pressed = { background = 0xFFC8E6C9, text_color = 0xFFFFFFFF } },

}

-- 总高度随公共键盘和候选栏尺寸重新计算。
height = (keyboard.height or 240) + (candidate.height or 48)
