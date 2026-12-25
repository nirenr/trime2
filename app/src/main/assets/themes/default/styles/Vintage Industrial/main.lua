-- 公共布局由主题 main.lua 的 style_base 提供；此处保留颜色、资源及本配色的独立差异。
name = "复古打字机"
author = "Gemini"
version = "1.0"
description = "复古打字机风格，采用深炭黑背景。"

style_inherit = true

background = 0xFF2C2C2C

-- 键盘
keyboard = { background = 0xFF2C2C2C }

-- 普通按键
key = {
    background = 0xFF3D3D3D,
    text_color = 0xFFE8E8E8,
    text_size = 22,
    corner_radius = 4,
    elevation = 6,
    shadow_color = 0xFF000000,
    margins = { left = 4, top = 4, right = 4, bottom = 6 },
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = { background = 0xFF1A1A1A, text_color = 0xFFD4AF37, scale_x = 0.92, scale_y = 0.92, translation_z = 1 },
    preview = {
        background = 0xFF3D3D3D,
        text_color = 0xFFFFFFFF,
        corner_radius = 4,
        stroke_color = 0xFFD4AF37,
        stroke_width = 2,
        elevation = 20,
        shadow_color = 0xFF000000,
    },
    hint = { text_color = 0xFF888888, text_size = 12, show = true, up = { text_color = 0xFF888888 } },
    long_click = { text_color = 0xFFD4AF37, text_size = 12, show = true, vibration_enabled = true },
}

-- 空格键
space = table.clone(key)
space.text_size = 18

-- 回车键
enter = table.clone(space)
enter.background = 0xFFA91B0D
enter.text_color = 0xFFFFFFFF
enter.pressed.background = 0xFF7F140A
enter.preview = nil

-- 功能键
functional = table.clone(enter)
functional.background = 0xFF1F1F1F
functional.text_color = 0xFF888888
functional.pressed.background = 0xFF000000

-- 候选栏
candidate = {
    background = 0xFF1A1A1A,
    text_color = 0xFFD4AF37,
    text_size = 22,
    elevation = 4,
    height = 48,
    pressed = { background = 0xFF3D3D3D, text_color = 0xFFFFFFFF, corner_radius = 4 },
    comment = { text_color = 0xFF666666, text_size = 12 },
}

-- 工具栏
toolbar = {
    background = 0xFF1A1A1A,
    text_color = 0xFFD4AF37,
    text_size = 22,
    elevation = 4,
    height = 48,
    pressed = table.clone(candidate.pressed),
    key = {
        background = 0x00000000,
        text_color = 0xFFE8E8E8,
        text_size = 22,
        corner_radius = 4,
        shadow_color = 0xFF000000,
        margins = table.clone(key.margins),
        long_click_time = 1000,
        repeat_click_time = 200,
        pressed = table.clone(key.pressed),
        preview = table.clone(key.preview),
        hint = { text_color = 0xFF888888, text_size = 12, show = true, up = { text_color = 0xFF888888, text_size = 12 } },
        long_click = table.clone(key.long_click),
    },
    comment = { text_color = 0xFF666666, text_size = 12 },

}

-- 预编辑
preedit = { background = 0xFF3D3D3D, text_color = 0xFFE8E8E8, corner_radius = 8, inline = "none" }

-- 悬浮窗口
composition = {
    background = 0xFF3D3D3D,
    text_color = 0xFFE8E8E8,
    text_size = 18,
    padding = {},
    show = true,
    pressed = { background = 0xFF585858, text_color = 0xFFE8E8E8 },
    key = {
        background = 0x00000000,
        text_color = 0xFFE8E8E8,
        text_size = 18,
        pressed = { background = 0xFF585858, text_color = 0xFFE8E8E8, hint = { text_color = 0xFFE8E8E8, text_size = 12 } },
        hint = { text_color = 0xFFB8B8B8, text_size = 12 },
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
    background = 0xFF2C2C2C,
    text_color = 0xFFE8E8E8,
    text_size = 22,
    key = {
        background = 0xFF333333,
        text_color = 0xFFE8E8E8,
        text_size = 18,
        corner_radius = 4,
        elevation = 2,
        shadow_color = 0xFF000000,
    },
    indicator_color = 0xFFD4AF37,
}

-- 菜单面板
menu = {
    background = 0xFF2C2C2C,
    key = { background = 0xFF3D3D3D, text_color = 0xFFE8E8E8, pressed = { background = 0xFF1A1A1A, text_color = 0xFFD4AF37 } },

}

-- 总高度随公共键盘和候选栏尺寸重新计算。
height = (keyboard.height or 240) + (candidate.height or 48)
