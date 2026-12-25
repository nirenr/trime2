-- 公共布局由主题 main.lua 的 style_base 提供；此处保留颜色、资源及本配色的独立差异。
name = "莫奈花园"
author = "Gemini"
version = "1.0"
description = "莫奈花园风格，采用浅蓝与柔和色彩。"

style_inherit = true

background = 0xFFE8F1F2

-- 键盘
keyboard = { background = 0xFFE8F1F2 }

-- 普通按键
key = {
    background = 0xFFFEF9E7,
    text_color = 0xFF4A5568,
    text_size = 22,
    elevation = 3,
    shadow_color = 0x30A3B18A,
    margins = { left = 3, right = 3, bottom = 5 },
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = { background = 0xFFFCF3CF, text_color = 0xFF5E548E, scale_x = 0.9, scale_y = 0.9, translation_z = 2 },
    preview = {
        background = 0xFFFEF9E7,
        text_color = 0xFF4A5568,
        corner_radius = 20,
        stroke_color = 0xFFDCD3FF,
        stroke_width = 2,
        elevation = 16,
        shadow_color = 0x40A3B18A,
    },
    hint = { text_color = 0xFFA3B18A, text_size = 11, show = true, up = { text_color = 0xFFA3B18A, text_size = 11 } },
    long_click = { text_color = 0xFF5E548E, text_size = 12, show = true, vibration_enabled = true },
}

-- 空格键
space = table.clone(key)
space.text_size = 18
space.corner_radius = 12

-- 回车键
enter = table.clone(key)
enter.background = 0xFFA3B18A
enter.text_color = 0xFFFFFFFF
enter.text_size = 18
enter.pressed.background = 0xFF84A59D
enter.preview = nil

-- 功能键
functional = table.clone(enter)
functional.background = 0xFFDCD3FF
functional.text_color = 0xFF5E548E
functional.pressed.background = 0xFFC9BBFF

-- 候选栏
candidate = {
    background = 0xFFF8F9FA,
    text_color = 0xFF2F3E46,
    text_size = 22,
    elevation = 2,
    pressed = { background = 0xFFDCD3FF, text_color = 0xFF5E548E, corner_radius = 8 },
    comment = { text_color = 0xFFA3B18A, text_size = 12 },
}

-- 工具栏
toolbar = {
    background = 0xFFF8F9FA,
    text_color = 0xFF2F3E46,
    text_size = 22,
    elevation = 2,
    pressed = table.clone(candidate.pressed),
    key = {
        background = 0x00000000,
        text_color = 0xFF4A5568,
        text_size = 22,
        corner_radius = 12,
        shadow_color = 0x30A3B18A,
        margins = { left = 3, top = 3, right = 3, bottom = 5 },
        long_click_time = 1000,
        repeat_click_time = 200,
        pressed = table.clone(key.pressed),
        preview = table.clone(key.preview),
        hint = { text_color = 0xFFA3B18A, text_size = 11, show = true, up = { text_color = 0xFFA3B18A } },
        long_click = table.clone(key.long_click),
    },
    comment = { text_color = 0xFFA3B18A, text_size = 12 },

}

-- 预编辑
preedit = { background = 0xFFFEF9E7, text_color = 0xFF4A5568, corner_radius = 8, inline = "none" }

-- 悬浮窗口
composition = {
    background = 0xFFFEF9E7,
    text_color = 0xFF4A5568,
    text_size = 18,
    padding = {},
    show = true,
    pressed = { background = 0xFFE1DFD3, text_color = 0xFF4A5568 },
    key = {
        background = 0x00000000,
        text_color = 0xFF4A5568,
        text_size = 18,
        pressed = { background = 0xFFE1DFD3, text_color = 0xFF4A5568, hint = { text_color = 0xFF4A5568, text_size = 12 } },
        hint = { text_color = 0xFF7C838C, text_size = 12 },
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
    background = 0xFFE8F1F2,
    text_color = 0xFF4A5568,
    text_size = 22,
    key = {
        background = 0xFFF4F9F9,
        text_color = 0xFF4A5568,
        text_size = 18,
        corner_radius = 10,
        elevation = 2,
        shadow_color = 0x20A3B18A,
    },
    indicator_color = 0xFFDCD3FF,
}

-- 菜单面板
menu = {
    background = 0xFFE8F1F2,
    key = { background = 0xFFFEF9E7, text_color = 0xFF4A5568, pressed = { background = 0xFFFCF3CF, text_color = 0xFF5E548E } },

}

-- 总高度随公共键盘和候选栏尺寸重新计算。
height = (keyboard.height or 240) + (candidate.height or 48)
