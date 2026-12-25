-- 公共布局由主题 main.lua 的 style_base 提供；此处保留颜色、资源及本配色的独立差异。
name = "初夏和菓子"
author = "Gemini"
version = "1.0"
description = "初夏和菓子风格，采用清新的薄荷绿色。"

style_inherit = true

background = 0xFFF0F9F4

-- 键盘
keyboard = { background = 0xFFF0F9F4 }

-- 普通按键
key = {
    background = 0xFFFFFFFF,
    text_color = 0xFF6B8E8E,
    text_size = 22,
    corner_radius = 16,
    elevation = 2,
    shadow_color = 0x15000000,
    margins = { left = 4, top = 4, right = 4, bottom = 4 },
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = { background = 0xFFFDF2F4, text_color = 0xFFFFB7C5, scale_x = 0.85, scale_y = 0.85 },
    preview = {
        background = 0xFFFFFFFF,
        text_color = 0xFF6B8E8E,
        corner_radius = 30,
        stroke_color = 0xFFB2D8D8,
        stroke_width = 3,
        elevation = 10,
        shadow_color = 0x20000000,
    },
    hint = { text_color = 0xFFB2D8D8, text_size = 11, show = true, up = { text_color = 0xFFB2D8D8, text_size = 11 } },
    long_click = { text_color = 0xFFFFB7C5, text_size = 12, show = true, vibration_enabled = true },
}

-- 空格键
space = table.clone(key)
space.background = 0xFFFFF9E6

-- 回车键
enter = table.clone(key)
enter.background = 0xFFFFB7C5
enter.text_color = 0xFFFFFFFF
enter.text_size = 18
enter.pressed.background = 0xFFFFA1B3
enter.preview = nil

-- 功能键
functional = table.clone(enter)
functional.background = 0xFFD1EDE1
functional.text_color = 0xFF6B8E8E
functional.pressed.background = 0xFFBDE3D2

-- 候选栏
candidate = {
    background = 0xFFFFFFFF,
    text_color = 0xFF4F6F6F,
    text_size = 22,
    elevation = 1,
    pressed = { background = 0xFFFDF2F4, text_color = 0xFFFFB7C5, corner_radius = 25 },
    comment = { text_color = 0xFFB2D8D8, text_size = 12 },
}

-- 工具栏
toolbar = {
    background = 0xFFFFFFFF,
    text_color = 0xFF4F6F6F,
    text_size = 22,
    elevation = 1,
    pressed = table.clone(candidate.pressed),
    key = {
        background = 0x00000000,
        text_color = 0xFF6B8E8E,
        text_size = 22,
        corner_radius = 16,
        shadow_color = 0x15000000,
        margins = table.clone(key.margins),
        long_click_time = 1000,
        repeat_click_time = 200,
        pressed = table.clone(key.pressed),
        preview = table.clone(key.preview),
        hint = { text_color = 0xFFB2D8D8, text_size = 11, show = true, up = { text_color = 0xFFB2D8D8 } },
        long_click = table.clone(key.long_click),
    },
    comment = { text_color = 0xFFB2D8D8, text_size = 12 },

}

-- 预编辑
preedit = { background = 0xFFFFFFFF, text_color = 0xFF4C6666, corner_radius = 8, inline = "none" }

-- 悬浮窗口
composition = {
    background = 0xFFFFFFFF,
    text_color = 0xFF4C6666,
    text_size = 18,
    padding = {},
    show = true,
    pressed = { background = 0xFFE2E7E7, text_color = 0xFF4C6666 },
    key = {
        background = 0x00000000,
        text_color = 0xFF4C6666,
        text_size = 18,
        pressed = { background = 0xFFE2E7E7, text_color = 0xFF4C6666, hint = { text_color = 0xFF4C6666, text_size = 12 } },
        hint = { text_color = 0xFF7E9191, text_size = 12 },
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
    background = 0xFFF0F9F4,
    text_color = 0xFF6B8E8E,
    text_size = 22,
    key = { background = 0xFFFFFFFF, text_color = 0xFF6B8E8E, text_size = 18, elevation = 1, shadow_color = 0x10000000 },
    indicator_color = 0xFFFFB7C5,
}

-- 菜单面板
menu = {
    background = 0xFFF0F9F4,
    key = { background = 0xFFFFFFFF, text_color = 0xFF6B8E8E, pressed = { background = 0xFFFDF2F4, text_color = 0xFFFFB7C5 } },

}

-- 总高度随公共键盘和候选栏尺寸重新计算。
height = (keyboard.height or 240) + (candidate.height or 48)
