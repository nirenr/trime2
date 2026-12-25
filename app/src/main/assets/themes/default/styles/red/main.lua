-- 公共布局由主题 main.lua 的 style_base 提供；此处保留颜色、资源及本配色的独立差异。
name = "雅白·中国红"
author = "Gemini"
version = "1.0"
description = "雅白与中国红搭配的键盘样式。"

style_inherit = true

background = 0xFFF5F5F5

-- 键盘
keyboard = { background = 0xFFF5F5F5 }

-- 普通按键
key = {
    background = 0xFFFFFFFF,
    text_color = 0xFF333333,
    text_size = 22,
    corner_radius = 8,
    elevation = 2,
    shadow_color = 0x22000000,
    margins = { top = 2, bottom = 3 },
    pressed = {
        background = 0xFFD32F2F,
        text_color = 0xFFFFFFFF,
        shadow_color = 0x44D32F2F,
        scale_x = 0.96,
        scale_y = 0.96,
        translation_z = 2,
        hint = { text_color = 0xFFEEEEEE },
        long_click = { text_color = 0xFFEEEEEE },
    },
    hint = { text_color = 0xFF999999, text_size = 11 },
    long_click = { text_color = 0xFF999999, text_size = 11 },
}

-- 空格键
space = table.clone(key)
space.background = 0xFFFAFAFA
space.text_size = 18

-- 回车键
enter = table.clone(space)
enter.background = 0xFFD32F2F
enter.text_color = 0xFFFFFFFF
enter.pressed.background = 0xFFB71C1C

-- 备用回车键
enter2 = table.clone(enter)
enter2.corner_radius = nil

-- 功能键
functional = table.clone(space)
functional.background = 0xFFEEEEEE

-- 候选栏
candidate = {
    background = 0xFFF5F5F5,
    text_color = 0xFF333333,
    text_size = 22,
    elevation = 0,
    height = 48,
    pressed = { background = 0x22D32F2F, text_color = 0xFFD32F2F, corner_radius = 4 },
    key = {
        background = 0xFFF5F5F5,
        text_color = 0xFF333333,
        text_size = 22,
        corner_radius = 8,
        elevation = 0,
        shadow_color = 0x22000000,
        margins = { left = 2, top = 2, right = 2, bottom = 3 },
        pressed = table.clone(key.pressed),
        hint = { text_color = 0xFF999999, text_size = 11 },
        long_click = { text_color = 0xFF999999, text_size = 11 },
    },
    comment = { text_color = 0xFF999999, text_size = 12 },
    expanded = {
        background = 0xFFFFFFFF,
        text_color = 0xFF333333,
        text_size = 22,
        elevation = 0,
        height = 48,
        pressed = { background = 0x22D32F2F, text_color = 0xFFD32F2F, corner_radius = 4 },
        key = {
            background = 0xFFF0F0F0,
            text_color = 0xFF333333,
            text_size = 22,
            corner_radius = 8,
            elevation = 1,
            shadow_color = 0x22000000,
            margins = { left = 2, top = 2, right = 2, bottom = 3 },
            pressed = table.clone(key.pressed),
            hint = { text_color = 0xFF999999, text_size = 11 },
            long_click = { text_color = 0xFF999999, text_size = 11 },
        },
        comment = { text_color = 0xFF999999, text_size = 12 },
    },
}

-- 工具栏
toolbar = table.clone(candidate)
toolbar.key.text_color = 0xFFD32F2F
toolbar.key.elevation = nil

-- 预编辑
preedit = { background = 0xFFFFFFFF, text_color = 0xFF333333, corner_radius = 8, inline = "none" }

-- 悬浮窗口
composition = {
    background = 0xFFFFFFFF,
    text_color = 0xFF333333,
    text_size = 18,
    padding = {},
    show = true,
    pressed = { background = 0xFFDEDEDE, text_color = 0xFF333333 },
    key = {
        background = 0x00000000,
        text_color = 0xFF333333,
        text_size = 18,
        pressed = { background = 0xFFDEDEDE, text_color = 0xFF333333, hint = { text_color = 0xFF333333, text_size = 12 } },
        hint = { text_color = 0xFF6C6C6C, text_size = 12 },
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
symbol = table.clone(candidate)
symbol.elevation = nil
symbol.height = nil
symbol.pressed = nil
symbol.key.background = 0xFFEEEEEE
symbol.key.elevation = 2
symbol.comment = nil
symbol.expanded = nil
symbol.indicator_color = 0xFFD32F2F

-- 剪贴板
clipboard = table.clone(toolbar.expanded)
clipboard.item = {
    background = 0xFFFFFFFF,
    text_color = 0xFF333333,
    corner_radius = 8,
    elevation = 2,
    shadow_color = 0x22000000,
    margins = { bottom = 3 },
    padding = { left = 4, top = 4, right = 4, bottom = 4 },
    pressed = table.clone(key.pressed),
    hint = { text_color = 0xFF999999, text_size = 11 },
    long_click = { text_color = 0xFF999999, text_size = 11 },
}

-- 菜单面板
menu = {
    background = 0xFFF5F5F5,
    key = { background = 0xFFFFFFFF, text_color = 0xFF333333, pressed = { background = 0xFFD32F2F, text_color = 0xFFFFFFFF } },

}

-- 总高度随公共键盘和候选栏尺寸重新计算。
height = (keyboard.height or 240) + (candidate.height or 48)
