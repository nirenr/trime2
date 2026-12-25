-- 公共布局由主题 main.lua 的 style_base 提供；此处保留颜色、资源及本配色的独立差异。
name = "白昼"
author = "nirenr"
version = "1.0"
description = "明亮的浅色键盘样式，适合日间使用。"

style_inherit = true

background = 0xFFDDDDDD

-- 键盘
keyboard = { background = 0xFFDDDDDD }

-- 普通按键
key = {
    background = 0xFFFFFFFF,
    text_color = 0xFF000000,
    text_size = 22,
    corner_radius = 8,
    elevation = 4,
    shadow_color = 0xFF000000,
    margins = { top = 2, bottom = 3 },
    long_click_time = 1000,
    repeat_click_time = 200,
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
    preview = {
        background = "bunny.png",
        text_color = 0xFF000000,
        text_size = 18,
        corner_radius = 16,
        stroke_color = 0x88DDDDDD,
        stroke_width = 1,
        elevation = 16,
        shadow_color = 0xFFFF0000,
        width = 64,
        height = 64,
        scale_x = 1.2,
        scale_y = 1.2,
    },
    mask = {
        background = 0x33000000,
        corner_radius = 16,
        width = 32,
        height = 32,
        show = false,
        scale_x = 2,
        scale_y = 2,
        translation_x = 0,
        translation_y = 0,
        translation_z = 1,
    },
    hint = {
        text_color = 0xFF444444,
        text_size = 12,
        left = { text_color = 0xFF444444 },
        right = { text_color = 0xFF444444 },
        show = true,
        up = { text_color = 0xFF444444 },
        down = { text_color = 0xFF444444 },
    },
    long_click = { text_color = 0xFF444444, text_size = 10, show = true, vibration_enabled = true },
}

-- 空格键
space = table.clone(key)
space.text_size = 18
space.preview.text_size = 16
space.preview.width = 112
space.preview.height = 112

-- 回车键
enter = table.clone(space)
enter.background = 0xFF1976D2
enter.pressed.background = 0xFF1565C0
enter.pressed.text_color = 0xFF000000
enter.preview = nil

-- 备用回车键
enter2 = table.clone(enter)
enter2.corner_radius = nil

-- 功能键
functional = table.clone(space)
functional.background = 0xFFAAAAAA
functional.preview = nil

-- 弹出键盘
popup = {
    background = 0xFFDDDDDD,
    corner_radius = 8,
    stroke_color = 0x88DDDDDD,
    stroke_width = 1,
    elevation = 16,
    shadow_color = 0xFF000000,
    key = {
        background = 0xFFFFFFFF,
        text_color = 0xFF000000,
        text_size = 18,
        corner_radius = 8,
        elevation = 4,
        shadow_color = 0xFF000000,
        width = 10,
        height = 15,
        margins = { top = 2, bottom = 3 },
        pressed = {
            background = 0xFF888888,
            text_color = 0xFFFFFFFF,
            shadow_color = 0xFF00FFFF,
            scale_x = 0.9,
            scale_y = 0.9,
            translation_x = 0,
            translation_y = 0,
            hint = { text_color = 0xFF444444 },
            long_click = { text_color = 0xFF444444 },
        },
        mask = table.clone(key.mask),
        hint = {
            text_color = 0xFF444444,
            text_size = 12,
            left = { text_color = 0xFF444444, text_size = 12, show = true },
            right = { text_color = 0xFF444444, text_size = 12, show = true },
            show = true,
            up = { text_color = 0xFF444444, text_size = 12, show = true },
            down = { text_color = 0xFF444444, text_size = 12, show = true },
        },
        long_click = { text_color = 0xFF444444, show = true, vibration_enabled = true },
    },
}

-- 候选栏
candidate = {
    background = 0xFFDDDDDD,
    text_color = 0xFF000000,
    text_size = 20,
    elevation = 2,
    shadow_color = 0xFF000000,
    height = 48,
    pressed = { background = 0x44888888, text_color = 0xFF000000, corner_radius = 0 },
    key = {
        background = 0xFFDDDDDD,
        text_color = 0xFF000000,
        text_size = 22,
        corner_radius = 8,
        elevation = 0,
        shadow_color = 0x800000FF,
        padding = { left = 8, top = 0, right = 8, bottom = 0 },
        pressed = {
            background = 0xFFAAAAAA,
            shadow_color = 0xFF00FFFF,
            scale_x = 0.9,
            scale_y = 0.9,
            translation_x = 0,
            translation_y = 0,
            translation_z = 2,
        },
        text = "bunny.png",
    },
    comment = { text_color = 0xFF444444, text_size = 12, pressed = { text_color = 0xFF444444 } },
    expanded = {
        background = 0xFFDDDDDD,
        text_color = 0xFF000000,
        text_size = 22,
        pressed = { background = 0xFFFFFFFF, ripple_color = 0x40000000 },
        key = {
            background = 0xFFEEEEEE,
            text_color = 0xFF000000,
            text_size = 18,
            corner_radius = 8,
            elevation = 2,
            shadow_color = 0x800000FF,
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
        filter_bar = { show = true, gravity = "bottom" },
        tool_bar = { keys = { "hide", "page_up", "page_down", "char_filter", "BackSpace" }, gravity = "right" },
    },
}

-- 工具栏
toolbar = table.clone(candidate)
toolbar.key.text_size = 20
toolbar.key.elevation = nil
toolbar.hide = table.clone(candidate.key)
toolbar.comment.pressed.text_size = 12
toolbar.schema_switches = false

-- 预编辑
preedit = { background = 0xAAFFFFFF, text_color = 0xFF222222, inline = "none" }

-- 悬浮窗口
composition = {
    background = 0xAAAAAAAA,
    text_color = 0xFF222222,
    elevation = 5,
    padding = {},
    show = true,
    pressed = { background = 0xCCCCCCCC, text_color = 0xFF222222 },
    border = 2,
    window = {
        { ["end"] = "", move = "✎ ", start = "" },
        { composition = "%s", ["end"] = "", letter_spacing = 0, start = "" },
        { comment = " %s", candidate = "%s", ["end"] = "", label = "%s.", sep = " ", start = "\n" },
    },
}

-- 符号面板
symbol = {
    background = 0xFFDDDDDD,
    text_color = 0xFF000000,
    text_size = 22,
    key = table.clone(candidate.expanded.key),
    tab_bar = { height = 48, gravity = "top", indicator_color = 0xFF0055FF },
    tool_bar = { height = 48, keys = { "hide", "page_up", "page_down", "BackSpace" }, gravity = "right" },
    indicator_color = 0xFF0055FF,
    text = {
        background = 0xFFFFFFFF,
        text_color = 0xFF000000,
        text_size = 22,
        corner_radius = 8,
        elevation = 4,
        shadow_color = 0xFF000000,
        margins = { left = 2, top = 2, right = 2, bottom = 3 },
        long_click_time = 1000,
        repeat_click_time = 200,
        pressed = table.clone(key.pressed),
        preview = table.clone(key.preview),
        mask = table.clone(key.mask),
        hint = table.clone(popup.key.hint),
        long_click = table.clone(key.long_click),
    },
}

-- 剪贴板
clipboard = {
    background = 0xFFDDDDDD,
    text_color = 0xFF000000,
    text_size = 22,
    pressed = { background = 0xFFFFFFFF, ripple_color = 0x40000000 },
    key = table.clone(candidate.expanded.key),
    comment = { text_color = 0xFF444444, text_size = 12 },
    filter_bar = { show = true, gravity = "bottom" },
    tab_bar = table.clone(symbol.tab_bar),
    tool_bar = { height = 48, keys = { "hide", "page_up", "page_down", "undo" }, gravity = "right" },
    item = {
        background = 0xFFFFFFFF,
        text_color = 0xFF000000,
        corner_radius = 8,
        elevation = 4,
        shadow_color = 0xFF000000,
        margins = { bottom = 3 },
        padding = { left = 4, top = 4, right = 4, bottom = 4 },
        long_click_time = 1000,
        repeat_click_time = 200,
        pressed = table.clone(key.pressed),
        preview = {
            background = "bunny.png",
            text_color = 0xFF000000,
            text_size = 18,
            corner_radius = 16,
            stroke_color = 0x88DDDDDD,
            elevation = 16,
            shadow_color = 0xFFFF0000,
            width = 64,
            height = 64,
            scale_x = 1.2,
            scale_y = 1.2,
        },
        mask = table.clone(key.mask),
        hint = {
            text_color = 0xFF444444,
            left = table.clone(popup.key.hint.up),
            right = table.clone(popup.key.hint.up),
            show = true,
            up = table.clone(popup.key.hint.up),
            down = table.clone(popup.key.hint.up),
        },
        long_click = table.clone(popup.key.long_click),
    },
}

-- 菜单面板
menu = {
    background = 0xFFDDDDDD,
    key = { background = 0xFFFFFFFF, text_color = 0xFF000000, pressed = { background = 0xFF888888, text_color = 0xFFFFFFFF } },

}

-- 总高度随公共键盘和候选栏尺寸重新计算。
height = (keyboard.height or 240) + (candidate.height or 48)
