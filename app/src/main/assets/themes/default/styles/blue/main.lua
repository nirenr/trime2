-- 公共布局由主题 main.lua 的 style_base 提供；此处保留颜色、资源及本配色的独立差异。
name = "深蓝"
author = "nirenr"
version = "1.0"
description = "以深蓝和深灰为主的键盘样式。"

style_inherit = true

background = 0xFF333333

-- 键盘
keyboard = { background = 0xFF333333 }

-- 普通按键
key = {
    background = 0xFF2D2D2D,
    text_color = 0xAA00A1E4,
    text_size = 22,
    corner_radius = 8,
    elevation = 4,
    shadow_color = 0xDD00A1E4,
    margins = { top = 2, bottom = 3 },
    pressed = {
        background = 0xFF004E6E,
        text_color = 0xFF00A1E4,
        shadow_color = 0xFF00A1E4,
        scale_x = 0.9,
        scale_y = 0.9,
        translation_x = 0,
        translation_y = 0,
        translation_z = 8,
        hint = { text_color = 0xFF444444 },
        long_click = { text_color = 0xFF444444 },
    },
    hint = { text_color = 0xFF444444, text_size = 12 },
    long_click = {
        text_color = 0xFF444444,
        text_size = 10,
        sound_effect = "click.ogg",
        sound_enabled = true,
        vibration_effect = { { 0, 12, 10, 20 }, { 0, 80, 0, 160 } },
        vibration_enabled = true,
    },
    sound_effect = "click.ogg",
    sound_enabled = true,
    vibration_effect = { { 0, 12, 10, 20 }, { 0, 80, 0, 160 } },
    vibration_enabled = true,
}

-- 空格键
space = table.clone(key)
space.text_size = 18
space.sound_effect = "space.ogg"

-- 回车键
enter = table.clone(space)
enter.background = 0xFF004E6E
enter.pressed.background = 0xFF006174
enter.sound_effect = "enter.ogg"

-- 备用回车键
enter2 = table.clone(enter)
enter2.corner_radius = nil

-- 功能键
functional = table.clone(key)
functional.background = 0xFF1A1A1A
functional.text_size = 18
functional.pressed.background = 0xFF222222

-- 候选栏
candidate = {
    background = 0xFF333333,
    text_color = 0xFFA9B2BC,
    text_size = 20,
    elevation = 2,
    shadow_color = 0xFF00A1E4,
    height = 48,
    pressed = { background = 294348425352, text_color = 0xFFA9B2BC },
    key = {
        background = 0xFF333333,
        text_color = 0xFFA9B2BC,
        text_size = 22,
        corner_radius = 8,
        elevation = 0,
        shadow_color = 0xFF333333,
        pressed = {
            background = 0xFF444444,
            shadow_color = 0xFF333333,
            scale_x = 0.9,
            scale_y = 0.9,
            translation_x = 0,
            translation_y = 0,
            translation_z = 2,
        },
    },
    comment = { text_color = 0xFF888888, text_size = 12, pressed = { text_color = 0xFF888888 } },
    expanded = {
        background = 0xFF333333,
        text_color = 0xFFA9B2BC,
        text_size = 22,
        pressed = { background = 0xFFFFFFFF, ripple_color = 0x40000000 },
        key = {
            background = 0xFF444444,
            text_color = 0xFFA9B2BC,
            text_size = 18,
            corner_radius = 8,
            elevation = 2,
            shadow_color = 0xFF00A1E4,
            pressed = {
                background = 0xFFAAAAAA,
                shadow_color = 0xFF00FFFF,
                scale_x = 0.9,
                scale_y = 0.9,
                translation_x = 0,
                translation_y = 0,
                translation_z = -1,
            },
        },
        comment = { text_color = 0xFF444444, text_size = 12 },
    },
}

-- 工具栏
toolbar = table.clone(candidate)
toolbar.key.text_size = 20
toolbar.key.elevation = nil
toolbar.key.padding = { left = 8, top = 0, right = 8, bottom = 0 }
toolbar.comment.pressed.text_size = 12

-- 预编辑
preedit = { background = 0xFF222222, text_color = 0xFFAAAAAA, corner_radius = 8, inline = "none" }

-- 悬浮窗口
composition = {
    background = 0xFF222222,
    text_color = 0xFFAAAAAA,
    text_size = 18,
    padding = {},
    show = true,
    pressed = { background = 0xFF383838, text_color = 0xFFAAAAAA },
    key = {
        background = 0x00000000,
        text_color = 0xFFAAAAAA,
        text_size = 18,
        pressed = { background = 0xFF383838, text_color = 0xFFAAAAAA, hint = { text_color = 0xFFAAAAAA, text_size = 12 } },
        hint = { text_color = 0xFF848484, text_size = 12 },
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
symbol = table.clone(toolbar.expanded)
symbol.pressed = nil
symbol.key.text_color = 0xFF00A1E4
symbol.key.shadow_color = 0x800000FF
symbol.key.pressed.background = 0xFF555555
symbol.key.pressed.shadow_color = 0xFF00A1E4
symbol.comment = nil
symbol.indicator_color = 0xFF00A1E4

-- 剪贴板
clipboard = {
    background = 0xFF333333,
    text_color = 0xFFA9B2BC,
    text_size = 22,
    pressed = { background = 0xFFFFFFFF, ripple_color = 0x40000000 },
    key = table.clone(candidate.expanded.key),
    comment = { text_color = 0xFF444444, text_size = 12 },
    item = {
        background = 0xFF2D2D2D,
        text_color = 0xAA00A1E4,
        corner_radius = 8,
        elevation = 4,
        shadow_color = 0xDD00A1E4,
        margins = { bottom = 3 },
        padding = { left = 4, top = 4, right = 4, bottom = 4 },
        pressed = table.clone(key.pressed),
        hint = { text_color = 0xFF444444 },
        long_click = {
            text_color = 0xFF444444,
            sound_effect = "click.ogg",
            sound_enabled = true,
            vibration_effect = table.clone(key.long_click.vibration_effect),
            vibration_enabled = true,
        },
        sound_effect = "click.ogg",
        sound_enabled = true,
        vibration_effect = table.clone(key.long_click.vibration_effect),
        vibration_enabled = true,
    },
}

-- 菜单面板
menu = {
    background = 0xFF333333,
    key = { background = 0xFF2D2D2D, text_color = 0xAA00A1E4, pressed = { background = 0xFF004E6E, text_color = 0xFF00A1E4 } },

}

-- 总高度随公共键盘和候选栏尺寸重新计算。
height = (keyboard.height or 240) + (candidate.height or 48)
BackSpace = table.clone(key)
BackSpace.margins.left = 2
BackSpace.margins.right = 2
BackSpace.sound_effect = "del.ogg"
