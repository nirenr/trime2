-- 公共布局由主题 main.lua 的 style_base 提供；此处保留颜色、资源及本配色的独立差异。
name = "暗夜"
author = "nirenr"
version = "1.0"
description = "深色键盘样式，适合暗光环境使用。"

style_inherit = true

background = 0xFF222222

-- 键盘
keyboard = { background = 0xFF222222 }

-- 普通按键
key = {
    background = 0xFF666666,
    text_color = 0xFFFFFFFF,
    text_size = 22,
    corner_radius = 8,
    elevation = 4,
    shadow_color = 0xFFFFFFFF,
    margins = { top = 2, bottom = 3 },
    pressed = {
        background = 0xFF888888,
        text_color = 0xFFFFFFFF,
        shadow_color = 0xFF00FFFF,
        scale_x = 0.9,
        scale_y = 0.9,
        translation_x = 0,
        translation_y = 0,
        translation_z = 8,
        hint = { text_color = 0xFF444444 },
        long_click = { text_color = 0xFF444444 },
    },
    hint = { text_color = 0xFFDDDDDD, text_size = 12 },
    long_click = { text_color = 0xFFDDDDDD, text_size = 10, vibration_enabled = true },
}

-- 空格键
space = table.clone(key)
space.text_size = 18

-- 回车键
enter = table.clone(space)
enter.background = 0xFF1976D2
enter.pressed.background = 0xFF1565C0

-- 备用回车键
enter2 = table.clone(enter)
enter2.corner_radius = nil

-- 功能键
functional = table.clone(space)
functional.background = 0xFF222222
functional.pressed.text_color = 0xFF000000

-- 候选栏
candidate = {
    background = 0xFF222222,
    text_color = 0xFFFFFFFF,
    text_size = 20,
    elevation = 2,
    shadow_color = 0xFFFFFFFF,
    height = 48,
    pressed = { background = 0x44888888, text_color = 0xFFFFFFFF, corner_radius = 0 },
    key = {
        background = 0xFF222222,
        text_color = 0xFFFFFFFF,
        text_size = 22,
        corner_radius = 8,
        elevation = 0,
        shadow_color = 0xFFFFFFFF,
        pressed = {
            background = 0xFF444444,
            shadow_color = 0xFF00FFFF,
            scale_x = 0.9,
            scale_y = 0.9,
            translation_x = 0,
            translation_y = 0,
            translation_z = 2,
        },
        text = "bunny.png",
    },
    comment = { text_color = 0xFF888888, text_size = 12, pressed = { text_color = 0xFF888888 } },
    expanded = {
        background = 0xFF222222,
        text_color = 0xFFFFFFFF,
        text_size = 22,
        pressed = { background = 0xFF222222, ripple_color = 0x40000000 },
        key = {
            background = 0xFF222222,
            text_color = 0xFFFFFFFF,
            text_size = 18,
            corner_radius = 8,
            elevation = 2,
            shadow_color = 0xFFFFFFFF,
            pressed = {
                background = 0xFF444444,
                text_color = 0xFFDDDDDD,
                shadow_color = 0xFF00FFFF,
                scale_x = 0.9,
                scale_y = 0.9,
                translation_x = 0,
                translation_y = 0,
                translation_z = 10,
            },
        },
        comment = { text_color = 0xFF888888, text_size = 12 },
    },
}

-- 工具栏
toolbar = table.clone(candidate)
toolbar.key.text_size = 20
toolbar.key.elevation = nil
toolbar.key.padding = { left = 8, top = 0, right = 8, bottom = 0 }
toolbar.hide = table.clone(candidate.key)
toolbar.comment.pressed.text_size = 12

-- 预编辑
preedit = { background = 0xFF444444, text_color = 0xFFDDDDDD }

-- 悬浮窗口
composition = {
    background = 0xAA222222,
    text_color = 0xFFDDDDDD,
    elevation = 5,
    padding = {},
    pressed = { background = 0xFF555555, text_color = 0xFFFFFFFF },
    border = 2,
    window = {
        { ["end"] = "", move = "✎ ", start = "" },
        { composition = "%s", ["end"] = "", letter_spacing = 0, start = "" },
        { comment = " %s", candidate = "%s", ["end"] = "", label = "%s.", sep = " ", start = "\n" },
    },
}

-- 符号面板
symbol = table.clone(toolbar.expanded)
symbol.pressed = nil
symbol.key.pressed.background = 0xFF888888
symbol.key.pressed.text_color = 0xFFFFFFFF
symbol.key.pressed.translation_z = -1
symbol.comment = nil
symbol.indicator_color = 1099494904319

-- 剪贴板
clipboard = table.clone(toolbar.expanded)
clipboard.item = {
    background = 0xFF666666,
    text_color = 0xFFFFFFFF,
    corner_radius = 8,
    elevation = 4,
    shadow_color = 0xFFFFFFFF,
    margins = { bottom = 3 },
    padding = { left = 4, top = 4, right = 4, bottom = 4 },
    pressed = table.clone(key.pressed),
    hint = { text_color = 0xFFDDDDDD },
    long_click = { text_color = 0xFFDDDDDD, vibration_enabled = true },
}

-- 菜单面板
menu = {
    background = 0xFF222222,
    key = { background = 0xFF666666, text_color = 0xFFFFFFFF, pressed = { background = 0xFF888888, text_color = 0xFFFFFFFF } },

}

-- 总高度随公共键盘和候选栏尺寸重新计算。
height = (keyboard.height or 240) + (candidate.height or 48)
