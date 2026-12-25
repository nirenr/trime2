-- 公共布局由主题 main.lua 的 style_base 提供；此处保留颜色、资源及本配色的独立差异。
name = "动态光影 30FPS · 液体玻璃"
author = "Trime"
version = "4.0"
description = "30FPS GIF 动态折射测试，经典透镜参数不变。"

style_inherit = true

background = 0xFFB2CBC6
shared_background = true
shared_background_image = "shared_background.gif"

-- 键盘
keyboard = { background = "motion_keyboard.gif", glass_dynamic = true, glass_dynamic_fps = 30, glass_render_scale = 0.75 }

-- 普通按键
key = {
    background = 0x10FFFFFF,
    text_color = 0xFF304639,
    liquid_glass = true,
    margins = { left = 0, top = 0, right = 0 },
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = {
        background = 0x18FFFFFF,
        text_color = 0xFF304639,
        scale_x = 1,
        scale_y = 1,
        hint = { text_color = 0xFF304639 },
        long_click = { text_color = 0xFF304639 },
    },
    preview = { background = 0xE8EFF7EB, text_color = 0xFF304639, corner_radius = 16, glass_preview = true, scale_x = 1.5, scale_y = 1.35 },
    hint = { text_color = 0xFF526B57 },
    long_click = { text_color = 0xFF526B57 },
    glass_bevel = 4,
    glass_corner_power = 3.5,
    glass_highlight = 0.2,
    glass_inner_shadow = 0.045,
    glass_ior = 1.46,
    glass_press_depth = 0.38,
    glass_refraction = 32,
    glass_rest_inset = 0.9,
    glass_softness = 0.1,
    glass_thickness = 15,
    glass_tint = 0.025,
}

-- 空格键
space = table.clone(key)
space.corner_radius = 17
space.preview = nil

-- 回车键
enter = table.clone(key)
enter.background = 0x18FFFFFF
enter.preview = nil
enter.glass_tint = 0.09

-- 备用回车键
enter2 = table.clone(enter)
enter2.corner_radius = 22

-- 功能键
functional = table.clone(key)
functional.preview = nil
functional.glass_tint = 0.04

-- 候选栏
candidate = {
    background = "motion_bar.gif",
    text_color = 0xFF304639,
    corner_radius = 14,
    elevation = 0,
    liquid_glass = true,
    glass_dynamic = true,
    glass_highlight_only = true,
    pressed = { background = 0x24FFFFFF, text_color = 0xFF304639, corner_radius = 14 },
    key = {
        background = 0x00000000,
        text_color = 0xFF304639,
        text_size = 16,
        corner_radius = 14,
        elevation = 0,
        liquid_glass = true,
        glass_highlight_only = true,
        margins = { left = 3, top = 5, right = 3, bottom = 5 },
        long_click_time = 1000,
        repeat_click_time = 200,
        pressed = {
            background = 0x24FFFFFF,
            text_color = 0xFF304639,
            scale_x = 1,
            scale_y = 1,
            hint = { text_color = 0xFF304639 },
            long_click = { text_color = 0xFF304639 },
        },
        hint = { text_color = 0xFF526B57, text_size = 9 },
        long_click = { text_color = 0xFF526B57, text_size = 9 },
        glass_bevel = 4,
        glass_corner_power = 3.5,
        glass_highlight = 0.2,
        glass_inner_shadow = 0.045,
        glass_ior = 1.46,
        glass_press_depth = 0.38,
        glass_refraction = 28,
        glass_rest_inset = 2.5,
        glass_softness = 0.1,
        glass_thickness = 15,
        glass_tint = 0.035,
    },
    comment = { text_color = 0xFF526B57 },
    expanded = {
        background = "motion_keyboard.gif",
        text_color = 0xFF304639,
        text_size = 19,
        liquid_glass = true,
        glass_dynamic = true,
        glass_highlight_only = true,
        height = 50,
        pressed = { background = 0x24FFFFFF, text_color = 0xFF304639, corner_radius = 14 },
        key = {
            background = 0x00000000,
            text_color = 0xFF304639,
            text_size = 16,
            corner_radius = 12,
            elevation = 0,
            liquid_glass = true,
            glass_highlight_only = true,
            margins = { left = 0, top = 0, right = 0, bottom = 0 },
            long_click_time = 1000,
            repeat_click_time = 200,
            pressed = table.clone(key.pressed),
            glass_bevel = 4,
            glass_corner_power = 3.5,
            glass_highlight = 0.2,
            glass_inner_shadow = 0.045,
            glass_ior = 1.46,
            glass_press_depth = 0.38,
            glass_refraction = 32,
            glass_rest_inset = 0.9,
            glass_softness = 0.1,
            glass_thickness = 15,
            glass_tint = 0.025,
        },
        comment = { text_color = 0xFF526B57, text_size = 10 },
        filter_bar = {
            show = true,
            key = {
                background = 0x00000000,
                text_color = 0xFF304639,
                text_size = 16,
                corner_radius = 12,
                elevation = 0,
                liquid_glass = true,
                glass_highlight_only = true,
                margins = { left = 0, top = 0, right = 0, bottom = 0 },
                long_click_time = 1000,
                repeat_click_time = 200,
                pressed = table.clone(key.pressed),
                glass_bevel = 4,
                glass_corner_power = 3.5,
                glass_highlight = 0.2,
                glass_inner_shadow = 0.045,
                glass_ior = 1.46,
                glass_press_depth = 0.38,
                glass_refraction = 32,
                glass_rest_inset = 0.9,
                glass_softness = 0.1,
                glass_thickness = 15,
                glass_tint = 0.025,
            },
            gravity = "left",
        },
        tool_bar = {
            key = {
                background = 0x00000000,
                text_color = 0xFF304639,
                text_size = 16,
                corner_radius = 12,
                elevation = 0,
                liquid_glass = true,
                glass_highlight_only = true,
                margins = { left = 0, top = 0, right = 0, bottom = 0 },
                long_click_time = 1000,
                repeat_click_time = 200,
                pressed = table.clone(key.pressed),
                glass_bevel = 4,
                glass_corner_power = 3.5,
                glass_highlight = 0.2,
                glass_inner_shadow = 0.045,
                glass_ior = 1.46,
                glass_press_depth = 0.38,
                glass_refraction = 32,
                glass_rest_inset = 0.9,
                glass_softness = 0.1,
                glass_thickness = 15,
                glass_tint = 0.025,
            },
            gravity = "right",
        },
        glass_dynamic_fps = 30,
        glass_item = {
            corner_radius = 12,
            glass_bevel = 4,
            glass_corner_power = 3.5,
            glass_highlight = 0.2,
            glass_inner_shadow = 0.045,
            glass_ior = 1.46,
            glass_press_depth = 0.38,
            glass_refraction = 32,
            glass_rest_inset = 0.9,
            glass_softness = 0.1,
            glass_thickness = 15,
            glass_tint = 0.025,
        },
        glass_items = true,
        glass_panel_styles = true,
        glass_render_scale = 0.75,
    },
    glass_bevel = 4,
    glass_dynamic_fps = 30,
    glass_highlight = 0.12,
    glass_item = {
        glass_bevel = 2,
        glass_highlight = 0.2,
        glass_press_depth = 0.38,
        glass_refraction = 28,
        glass_softness = 0.1,
        glass_thickness = 13,
        glass_tint = 0.035,
    },
    glass_items = true,
    glass_panel_effect = false,
    glass_refraction = 8,
    glass_render_scale = 0.75,
    glass_thickness = 4,
    glass_tint = 0.015,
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
toolbar.expanded.background = 0xFFEFF7EB
toolbar.expanded.liquid_glass = nil
toolbar.expanded.glass_dynamic = nil
toolbar.expanded.glass_highlight_only = nil
toolbar.expanded.pressed.background = 0xFFD2D8D7
toolbar.expanded.pressed.corner_radius = nil
toolbar.expanded.key.background = 0xFFEFF7EB
toolbar.expanded.key.text_size = nil
toolbar.expanded.key.corner_radius = 10
toolbar.expanded.key.elevation = nil
toolbar.expanded.key.liquid_glass = nil
toolbar.expanded.key.glass_highlight_only = nil
toolbar.expanded.key.margins = nil
toolbar.expanded.key.long_click_time = nil
toolbar.expanded.key.repeat_click_time = nil
toolbar.expanded.key.pressed = nil
toolbar.expanded.key.glass_bevel = nil
toolbar.expanded.key.glass_corner_power = nil
toolbar.expanded.key.glass_highlight = nil
toolbar.expanded.key.glass_inner_shadow = nil
toolbar.expanded.key.glass_ior = nil
toolbar.expanded.key.glass_press_depth = nil
toolbar.expanded.key.glass_refraction = nil
toolbar.expanded.key.glass_rest_inset = nil
toolbar.expanded.key.glass_softness = nil
toolbar.expanded.key.glass_thickness = nil
toolbar.expanded.key.glass_tint = nil
toolbar.expanded.filter_bar = nil
toolbar.expanded.tool_bar = nil
toolbar.expanded.glass_dynamic_fps = nil
toolbar.expanded.glass_item = nil
toolbar.expanded.glass_items = nil
toolbar.expanded.glass_panel_styles = nil
toolbar.expanded.glass_render_scale = nil
toolbar.schema_switches = false
toolbar.glass_item.glass_bevel = 4

-- 预编辑
preedit = { background = 0xFFEFF7EB, text_color = 0xFF304639, corner_radius = 8, inline = "none" }

-- 悬浮窗口
composition = {
    background = 0xFFEFF7EB,
    text_color = 0xFF304639,
    text_size = 18,
    padding = {},
    show = true,
    pressed = { background = 0xFFD0DBCF, text_color = 0xFF304639 },
    key = {
        background = 0x00000000,
        text_color = 0xFF304639,
        text_size = 18,
        pressed = { background = 0xFFD0DBCF, text_color = 0xFF304639, hint = { text_color = 0xFF304639, text_size = 12 } },
        hint = { text_color = 0xFF65786B, text_size = 12 },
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
symbol.pressed.background = 0xFFD2D8D7
symbol.pressed.corner_radius = nil
symbol.key.text_size = nil
symbol.key.corner_radius = nil
symbol.key.elevation = nil
symbol.filter_bar = nil
symbol.tab_bar = {
    background = 0x00000000,
    text_color = 0xFF304639,
    height = 40,
    pressed = { text_color = 0xFF304639 },
    gravity = "top",
    indicator_color = 0xFF304639,
}
symbol.glass_item = nil
symbol.glass_items = nil
symbol.text = {
    background = 0x10FFFFFF,
    text_color = 0xFF304639,
    text_size = 20,
    corner_radius = 12,
    elevation = 0,
    liquid_glass = true,
    margins = table.clone(candidate.expanded.tool_bar.key.margins),
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = table.clone(key.pressed),
    glass_bevel = 4,
    glass_corner_power = 3.5,
    glass_highlight = 0.2,
    glass_inner_shadow = 0.045,
    glass_ior = 1.46,
    glass_press_depth = 0.38,
    glass_refraction = 32,
    glass_rest_inset = 0.9,
    glass_softness = 0.1,
    glass_thickness = 15,
    glass_tint = 0.025,
}

-- 剪贴板
clipboard = table.clone(symbol)
clipboard.item = {
    background = 0x10FFFFFF,
    text_color = 0xFF304639,
    liquid_glass = true,
    margins = {},
    padding = {},
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = table.clone(key.pressed),
    glass_bevel = 4,
    glass_corner_power = 3.5,
    glass_highlight = 0.2,
    glass_inner_shadow = 0.045,
    glass_ior = 1.46,
    glass_press_depth = 0.38,
    glass_refraction = 32,
    glass_rest_inset = 0.9,
    glass_softness = 0.1,
    glass_thickness = 15,
    glass_tint = 0.025,
}
clipboard.phrase = {
    background = 0x10FFFFFF,
    text_color = 0xFF304639,
    text_size = 14,
    corner_radius = 10,
    elevation = 0,
    liquid_glass = true,
    margins = { left = 2, top = 2, right = 2, bottom = 2 },
    padding = { left = 8, top = 10, right = 8, bottom = 10 },
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = table.clone(key.pressed),
    glass_bevel = 4,
    glass_corner_power = 3.5,
    glass_highlight = 0.2,
    glass_inner_shadow = 0.045,
    glass_ior = 1.46,
    glass_press_depth = 0.38,
    glass_refraction = 32,
    glass_rest_inset = 0.9,
    glass_softness = 0.1,
    glass_thickness = 15,
    glass_tint = 0.025,
}
clipboard.text = nil

-- 菜单面板
menu = {
    background = "motion_keyboard.gif",
    key = { background = 0x10FFFFFF, text_color = 0xFF304639, pressed = { background = 0x18FFFFFF, text_color = 0xFF304639 } },

}

-- 总高度随公共键盘和候选栏尺寸重新计算。
height = (keyboard.height or 240) + (candidate.height or 48)
