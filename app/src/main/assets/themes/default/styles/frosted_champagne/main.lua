-- 公共布局由主题 main.lua 的 style_base 提供；此处保留颜色、资源及本配色的独立差异。
name = "暖砂 · 毛玻璃（轻量）"
author = "Trime"
version = "1.1"
description = "静态高斯模糊背景与更通透的半透明键面，适合低性能设备。"

style_inherit = true

background = 0xFFD3CCBA
shared_background = true
shared_background_image = "shared_background.png"

-- 键盘
keyboard = { background = "frost_keyboard.png" }

-- 普通按键
key = {
    background = 0x99FFFAF2,
    text_color = 0xFF493B32,
    corner_radius = 11,
    liquid_glass = false,
    margins = { left = 1, top = 1, right = 1, bottom = 1 },
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = { background = 0xC7FFF8EC, text_color = 0xFF493B32 },
    preview = {
        background = 0xE8FFF4E6,
        text_color = 0xFF493B32,
        corner_radius = 14,
        elevation = 4,
        glass_preview = false,
        scale_x = 1.5,
        scale_y = 1.35,
    },
    hint = { text_color = 0xFF756457 },
    long_click = { text_color = 0xFF756457 },
}

-- 空格键
space = table.clone(key)
space.preview = nil

-- 回车键
enter = table.clone(space)
enter.background = 0xB8FFF4E6

-- 备用回车键
enter2 = table.clone(enter)
enter2.corner_radius = 18

-- 功能键
functional = table.clone(enter)
functional.background = 0xA8FFF4E6

-- 候选栏
candidate = {
    background = "frost_bar.png",
    text_color = 0xFF493B32,
    elevation = 0,
    liquid_glass = false,
    pressed = { background = 0xC7FFF8EC, text_color = 0xFF493B32, corner_radius = 12 },
    key = {
        background = 0x00000000,
        text_color = 0xFF493B32,
        text_size = 16,
        corner_radius = 11,
        elevation = 0,
        liquid_glass = false,
        margins = { left = 3, top = 5, right = 3, bottom = 5 },
        long_click_time = 1000,
        repeat_click_time = 200,
        pressed = { background = 0xC7FFF8EC, text_color = 0xFF493B32, scale_x = 1, scale_y = 1 },
        hint = { text_color = 0xFF756457, text_size = 9 },
        long_click = { text_color = 0xFF756457, text_size = 9 },
    },
    comment = { text_color = 0xFF756457 },
    expanded = {
        background = "frost_keyboard.png",
        text_color = 0xFF493B32,
        text_size = 19,
        liquid_glass = false,
        glass_highlight_only = true,
        height = 50,
        pressed = { background = 0xC7FFF8EC, text_color = 0xFF493B32, corner_radius = 12 },
        key = {
            background = 0x00000000,
            text_color = 0xFF493B32,
            text_size = 16,
            corner_radius = 11,
            elevation = 0,
            liquid_glass = false,
            glass_highlight_only = true,
            margins = table.clone(key.margins),
            long_click_time = 1000,
            repeat_click_time = 200,
            pressed = { background = 0xC7FFF8EC, text_color = 0xFF493B32, scale_x = 0.97, scale_y = 0.97 },
        },
        comment = { text_color = 0xFF756457, text_size = 10 },
        filter_bar = {
            show = true,
            key = {
                background = 0x00000000,
                text_color = 0xFF493B32,
                text_size = 16,
                corner_radius = 11,
                elevation = 0,
                liquid_glass = false,
                glass_highlight_only = true,
                margins = table.clone(key.margins),
                long_click_time = 1000,
                repeat_click_time = 200,
                pressed = { background = 0xC7FFF8EC, text_color = 0xFF493B32, scale_x = 0.97, scale_y = 0.97 },
            },
            gravity = "left",
        },
        tool_bar = {
            key = {
                background = 0x00000000,
                text_color = 0xFF493B32,
                text_size = 16,
                corner_radius = 11,
                elevation = 0,
                liquid_glass = false,
                glass_highlight_only = true,
                margins = table.clone(key.margins),
                long_click_time = 1000,
                repeat_click_time = 200,
                pressed = { background = 0xC7FFF8EC, text_color = 0xFF493B32, scale_x = 0.97, scale_y = 0.97 },
            },
            gravity = "right",
        },
        glass_item = { corner_radius = 12 },
        glass_items = false,
        glass_panel_styles = true,
    },
    glass_items = false,
}

-- 工具栏
toolbar = table.clone(candidate)
toolbar.text_size = 19
toolbar.key.text_size = nil
toolbar.key.elevation = nil
toolbar.key.pressed.scale_x = nil
toolbar.key.pressed.scale_y = nil
toolbar.key.hint.text_size = nil
toolbar.key.long_click.text_size = nil
toolbar.comment.text_size = 10
toolbar.expanded.background = 0xFFFFF4E6
toolbar.expanded.liquid_glass = nil
toolbar.expanded.glass_highlight_only = nil
toolbar.expanded.key.background = 0x99FFFAF2
toolbar.expanded.key.glass_highlight_only = nil
toolbar.expanded.key.hint = { text_color = 0xFF756457, text_size = 9 }
toolbar.expanded.key.long_click = { text_color = 0xFF756457, text_size = 9 }
toolbar.expanded.filter_bar = nil
toolbar.expanded.tool_bar = nil
toolbar.expanded.glass_item = nil
toolbar.expanded.glass_items = nil
toolbar.expanded.glass_panel_styles = nil
toolbar.schema_switches = false

-- 预编辑
preedit = { background = 0xFFFFF4E6, text_color = 0xFF493B32, corner_radius = 8, inline = "none" }

-- 悬浮窗口
composition = {
    background = 0xFFFFF4E6,
    text_color = 0xFF493B32,
    text_size = 18,
    padding = {},
    show = true,
    pressed = { background = 0xFFE2D6C9, text_color = 0xFF493B32 },
    key = {
        background = 0x00000000,
        text_color = 0xFF493B32,
        text_size = 18,
        pressed = { background = 0xFFE2D6C9, text_color = 0xFF493B32, hint = { text_color = 0xFF493B32, text_size = 12 } },
        hint = { text_color = 0xFF7C6F64, text_size = 12 },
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
symbol = table.clone(candidate.expanded)
symbol.text_size = nil
symbol.liquid_glass = nil
symbol.glass_highlight_only = nil
symbol.key.text_size = nil
symbol.key.elevation = nil
symbol.key.pressed.scale_x = nil
symbol.key.pressed.scale_y = nil
symbol.filter_bar = nil
symbol.tab_bar = {
    background = 0x00000000,
    text_color = 0xFF493B32,
    height = 40,
    pressed = { text_color = 0xFF493B32 },
    gravity = "top",
    indicator_color = 0xFF493B32,
}
symbol.glass_item = nil
symbol.glass_items = nil
symbol.text = {
    background = 0x99FFFAF2,
    text_color = 0xFF493B32,
    text_size = 20,
    corner_radius = 11,
    elevation = 0,
    liquid_glass = false,
    margins = table.clone(key.margins),
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = table.clone(candidate.expanded.tool_bar.key.pressed),
}

-- 剪贴板
clipboard = table.clone(symbol)
clipboard.item = {
    background = 0x99FFFAF2,
    text_color = 0xFF493B32,
    liquid_glass = false,
    margins = {},
    padding = {},
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = { background = 0xC7FFF8EC, text_color = 0xFF493B32 },
}
clipboard.phrase = {
    background = 0x99FFFAF2,
    text_color = 0xFF493B32,
    text_size = 14,
    corner_radius = 10,
    elevation = 0,
    liquid_glass = false,
    margins = { left = 2, top = 2, right = 2, bottom = 2 },
    padding = { left = 8, top = 10, right = 8, bottom = 10 },
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = table.clone(candidate.expanded.tool_bar.key.pressed),
}
clipboard.text = nil

-- 菜单面板
menu = {
    background = "frost_keyboard.png",
    key = { background = 0x99FFFAF2, text_color = 0xFF493B32, pressed = { background = 0xC7FFF8EC, text_color = 0xFF493B32 } },

}

-- 总高度随公共键盘和候选栏尺寸重新计算。
height = (keyboard.height or 240) + (candidate.height or 48)
