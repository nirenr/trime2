-- 公共布局由主题 main.lua 的 style_base 提供；此处保留颜色、资源及本配色的独立差异。
name = "莫兰迪"
author = "Gemini"
version = "1.0"
description = "莫兰迪风格，采用低饱和度色彩。"

style_inherit = true

background = 0xFFE2E2E2

-- 键盘
keyboard = { background = 0xFFE2E2E2 }

-- 普通按键
key = {
    background = 0xFFF5F5F5,
    text_color = 0xFF5B5B5B,
    text_size = 22,
    corner_radius = 8,
    elevation = 2,
    shadow_color = 0x20000000,
    margins = { left = 3, right = 3, bottom = 4 },
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = { background = 0xFFDCDCDC, text_color = 0xFF5B5B5B, scale_x = 0.95, scale_y = 0.95, translation_z = 4 },
    preview = {
        background = 0xFFF5F5F5,
        text_color = 0xFF5B5B5B,
        text_size = 26,
        stroke_color = 0xFF8CA6B8,
        stroke_width = 1,
        elevation = 12,
        shadow_color = 0x40000000,
    },
    hint = {
        text_color = 0xFF999999,
        text_size = 12,
        left = { text_color = 0xFF999999 },
        right = { text_color = 0xFF999999 },
        show = true,
        up = { text_color = 0xFF999999 },
        down = { text_color = 0xFF999999 },
    },
    long_click = { text_color = 0xFF8CA6B8, text_size = 12, show = true, vibration_enabled = true },
}

-- 空格键
space = table.clone(key)
space.text_size = 18
space.preview.elevation = nil

-- 回车键
enter = table.clone(space)
enter.background = 0xFF94A684
enter.text_color = 0xFFFFFFFF
enter.pressed.background = 0xFF849674
enter.preview = nil

-- 备用回车键
enter2 = table.clone(enter)
enter2.corner_radius = nil

-- 功能键
functional = table.clone(enter)
functional.background = 0xFFD4A5A5
functional.pressed.background = 0xFFC49595

-- 候选栏
candidate = {
    background = 0xFFE2E2E2,
    text_color = 0xFF4A4A4A,
    text_size = 22,
    elevation = 0,
    height = 48,
    pressed = { background = 0xFFD4A5A5, text_color = 0xFFFFFFFF, corner_radius = 4 },
    comment = { text_color = 0xFF888888, text_size = 12 },
}

-- 工具栏
toolbar = {
    background = 0xFFE2E2E2,
    text_color = 0xFF4A4A4A,
    text_size = 22,
    elevation = 0,
    height = 48,
    pressed = table.clone(candidate.pressed),
    key = {
        background = 0x00000000,
        text_color = 0xFF5B5B5B,
        text_size = 22,
        corner_radius = 8,
        shadow_color = 0x20000000,
        margins = { left = 3, top = 3, right = 3, bottom = 4 },
        long_click_time = 1000,
        repeat_click_time = 200,
        pressed = table.clone(key.pressed),
        preview = { background = 0xFFF5F5F5, text_color = 0xFF5B5B5B, text_size = 26, stroke_color = 0xFF8CA6B8, shadow_color = 0x40000000 },
        hint = {
            text_color = 0xFF999999,
            text_size = 12,
            left = { text_color = 0xFF999999, text_size = 12, show = true },
            right = { text_color = 0xFF999999, text_size = 12, show = true },
            show = true,
            up = { text_color = 0xFF999999, text_size = 12 },
            down = { text_color = 0xFF999999, text_size = 12, show = true },
        },
        long_click = table.clone(key.long_click),
    },
    comment = { text_color = 0xFF888888, text_size = 12 },

}

-- 预编辑
preedit = { background = 0xFFF5F5F5, text_color = 0xFF5B5B5B, corner_radius = 8, inline = "none" }

-- 悬浮窗口
composition = {
    background = 0xFFF5F5F5,
    text_color = 0xFF5B5B5B,
    text_size = 18,
    padding = {},
    show = true,
    pressed = { background = 0xFFDCDCDC, text_color = 0xFF5B5B5B },
    key = {
        background = 0x00000000,
        text_color = 0xFF5B5B5B,
        text_size = 18,
        pressed = { background = 0xFFDCDCDC, text_color = 0xFF5B5B5B, hint = { text_color = 0xFF5B5B5B, text_size = 12 } },
        hint = { text_color = 0xFF868686, text_size = 12 },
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
    background = 0xFFE2E2E2,
    text_color = 0xFF5B5B5B,
    text_size = 22,
    key = {
        background = 0xFFEEEEEE,
        text_color = 0xFF5B5B5B,
        text_size = 18,
        corner_radius = 6,
        elevation = 1,
        shadow_color = 0x20000000,
    },
    indicator_color = 0xFF8CA6B8,
}

-- 菜单面板
menu = {
    background = 0xFFE2E2E2,
    key = { background = 0xFFF5F5F5, text_color = 0xFF5B5B5B, pressed = { background = 0xFFDCDCDC, text_color = 0xFF5B5B5B } },

}

-- 总高度随公共键盘和候选栏尺寸重新计算。
height = (keyboard.height or 240) + (candidate.height or 48)
