-- 公共布局由主题 main.lua 的 style_base 提供；此处保留颜色、资源及本配色的独立差异。
name = "樱落粉"
author = "nirenr & Gemini"
version = "1.0"
description = "樱落粉主题色，采用柔和的粉色配色。"

style_inherit = true

background = 0xFFFCE4EC

-- 键盘
keyboard = { background = 0xFFFCE4EC }

-- 普通按键
key = {
    background = 0xFFFFFFFF,
    text_color = 0xFF880E4F,
    text_size = 22,
    corner_radius = 10,
    elevation = 2,
    shadow_color = 0x33AD1457,
    margins = { left = 3, right = 3, bottom = 5 },
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = {
        background = 0xFFF8BBD0,
        text_color = 0xFFFFFFFF,
        shadow_color = 0xFFF48FB1,
        scale_x = 0.95,
        scale_y = 0.95,
        translation_z = 4,
        hint = { text_color = 0xFFFFFFFF },
        long_click = { text_color = 0xFFFFFFFF },
    },
    preview = {
        background = 0xFFFFFFFF,
        text_color = 0xFF880E4F,
        stroke_color = 0x44F06292,
        stroke_width = 1,
        elevation = 12,
        shadow_color = 0x44000000,
    },
    hint = { text_color = 0xFFF06292, text_size = 12 },
    long_click = { text_color = 0xFFC2185B, text_size = 12 },
}

-- 空格键
space = table.clone(key)
space.background = 0xFFFFF1F1
space.text_size = 18
space.corner_radius = nil
space.preview.elevation = nil

-- 回车键
enter = table.clone(key)
enter.background = 0xFFFF80AB
enter.text_color = 0xFFFFFFFF
enter.text_size = 18
enter.pressed.background = 0xFFF50057
enter.preview = nil

-- 备用回车键
enter2 = table.clone(enter)
enter2.corner_radius = nil

-- 功能键
functional = table.clone(enter)
functional.background = 0xFFF8BBD0
functional.text_color = 0xFFAD1457
functional.pressed.background = 0xFFF48FB1

-- 候选栏
candidate = {
    background = 0xFFFCE4EC,
    text_color = 0xFF880E4F,
    text_size = 22,
    elevation = 0,
    shadow_color = 0x00000000,
    pressed = { background = 0x33F06292, text_color = 0xFFC2185B, corner_radius = 6 },
    comment = { text_color = 0xFFF06292, text_size = 12, pressed = { text_color = 0xFFAD1457 } },
    expanded = {
        background = 0xFFFCE4EC,
        text_color = 0xFF880E4F,
        text_size = 22,
        elevation = 0,
        shadow_color = 0x00000000,
        height = 50,
        pressed = { background = 0xFFFFFFFF, ripple_color = 0x40F06292 },
        key = {
            background = 0xFFFFFFFF,
            text_color = 0xFFAD1457,
            text_size = 18,
            corner_radius = 8,
            elevation = 1,
            shadow_color = 0x22000000,
            pressed = table.clone(key.pressed),
        },
        comment = { text_color = 0xFFF06292, text_size = 12, pressed = { text_color = 0xFFAD1457, text_size = 12 } },
    },
}

-- 工具栏
toolbar = table.clone(candidate)
toolbar.background = 0xFFF8BBD0
toolbar.key = {
    background = 0x00000000,
    text_color = 0xFF880E4F,
    text_size = 20,
    elevation = 2,
    shadow_color = 0x33AD1457,
    margins = { left = 3, top = 3, right = 3, bottom = 5 },
    padding = { left = 8, top = 0, right = 8, bottom = 0 },
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = table.clone(key.pressed),
    preview = { background = 0xFFFFFFFF, text_color = 0xFF880E4F, stroke_color = 0x44F06292, shadow_color = 0x44000000 },
    hint = { text_color = 0xFFF06292, text_size = 12 },
    long_click = { text_color = 0xFFC2185B, text_size = 12 },
}
toolbar.comment.pressed.text_size = 12
toolbar.schema_switches = false

-- 预编辑
preedit = { background = 0xFFFFFFFF, text_color = 0xFF880E4F, corner_radius = 8, inline = "none" }

-- 悬浮窗口
composition = {
    background = 0xFFFFFFFF,
    text_color = 0xFF880E4F,
    text_size = 18,
    padding = {},
    show = true,
    pressed = { background = 0xFFECD8E3, text_color = 0xFF880E4F },
    key = {
        background = 0x00000000,
        text_color = 0xFF880E4F,
        text_size = 18,
        pressed = { background = 0xFFECD8E3, text_color = 0xFF880E4F, hint = { text_color = 0xFF880E4F, text_size = 12 } },
        hint = { text_color = 0xFFA95180, text_size = 12 },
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
    background = 0xFFFCE4EC,
    text_color = 0xFF880E4F,
    text_size = 22,
    key = {
        background = 0xFFFDF2F4,
        text_color = 0xFFAD1457,
        text_size = 18,
        corner_radius = 8,
        elevation = 1,
        shadow_color = 0x22000000,
        pressed = table.clone(key.pressed),
    },
    indicator_color = 0xFFFF4081,
    text = {
        background = 0xFFFFFFFF,
        text_color = 0xFF880E4F,
        text_size = 22,
        corner_radius = 10,
        elevation = 2,
        shadow_color = 0x33AD1457,
        margins = table.clone(toolbar.key.margins),
        long_click_time = 1000,
        repeat_click_time = 200,
        pressed = table.clone(key.pressed),
        preview = {
            background = 0xFFFFFFFF,
            text_color = 0xFF880E4F,
            text_size = 28,
            corner_radius = 12,
            stroke_color = 0x44F06292,
            stroke_width = 1,
            elevation = 12,
            shadow_color = 0x44000000,
        },
        hint = { text_color = 0xFFF06292, text_size = 12 },
        long_click = { text_color = 0xFFC2185B, text_size = 12 },
    },
}

-- 剪贴板
clipboard = table.clone(toolbar.expanded)
clipboard.item = {
    background = 0xFFFFFFFF,
    text_color = 0xFF880E4F,
    elevation = 2,
    shadow_color = 0x33AD1457,
    margins = table.clone(toolbar.key.margins),
    padding = { left = 6, top = 6, right = 6, bottom = 6 },
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = table.clone(key.pressed),
    preview = table.clone(toolbar.key.preview),
    hint = { text_color = 0xFFF06292 },
    long_click = { text_color = 0xFFC2185B, text_size = 12 },
}

-- 菜单面板
menu = {
    background = 0xFFFCE4EC,
    key = { background = 0xFFFFFFFF, text_color = 0xFF880E4F, pressed = { background = 0xFFF8BBD0, text_color = 0xFFFFFFFF } },

}

-- 总高度随公共键盘和候选栏尺寸重新计算。
height = (keyboard.height or 240) + (candidate.height or 48)
