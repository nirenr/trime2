-- 公共布局由主题 main.lua 的 style_base 提供；此处保留颜色、资源及本配色的独立差异。
name = "青森 · 流萤"
author = "Trime"
version = "1.0"
description = "流萤微光动态遮罩，轻触播放，松手柔和淡出。"

style_inherit = true

background = 0xFF142B29

-- 键盘
keyboard = { background = 0xFF142B29 }

-- 普通按键
key = {
    background = 0xFF23413B,
    text_color = 0xFFE4EBD4,
    text_size = 21,
    corner_radius = 10,
    elevation = 2,
    shadow_color = 0x44070F0D,
    margins = { bottom = 4 },
    press_animation_duration = 70,
    release_animation_duration = 150,
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = {
        background = 0xFF36544A,
        text_color = 0xFFE4EBD4,
        translation_z = 8,
        mask = { background = "fireflies.gif", width = 122, height = 128, translation_y = -18 },
    },
    preview = {
        background = 0xFF23413B,
        text_color = 0xFFE4EBD4,
        text_size = 27,
        elevation = 5,
        shadow_color = 0x44070F0D,
        scale_x = 1.15,
        scale_y = 1.15,
    },
    hint = { text_color = 0xFF9CAF9D, text_size = 10 },
    long_click = { text_color = 0xFF9CAF9D, text_size = 10 },
}

-- 空格键
space = table.clone(key)
space.background = 0xFF1E3733
space.text_size = nil
space.corner_radius = nil
space.preview = nil

-- 回车键
enter = table.clone(space)
enter.background = 0xFF647C50
enter.text_color = 0xFFFFFFFF
enter.corner_radius = 10
enter.pressed.background = 0xFFD0D998
enter.pressed.text_color = 0xFFFFFFFF

-- 备用回车键
enter2 = table.clone(enter)

-- 功能键
functional = table.clone(space)
functional.corner_radius = 10

-- 弹出键盘
popup = {
    background = 0xFF142B29,
    key = {
        background = 0xFF23413B,
        text_color = 0xFFE4EBD4,
        shadow_color = 0x44070F0D,
        margins = {},
        press_animation_duration = 70,
        release_animation_duration = 150,
        pressed = { background = 0xFF36544A, text_color = 0xFFE4EBD4, mask = table.clone(key.pressed.mask) },
        preview = { background = 0xFF23413B, text_color = 0xFFE4EBD4, shadow_color = 0x44070F0D },
        hint = { text_color = 0xFF9CAF9D },
        long_click = { text_color = 0xFF9CAF9D },
    },
}

-- 候选栏
candidate = {
    background = 0xFF142B29,
    text_color = 0xFFE4EBD4,
    text_size = 20,
    height = 48,
    pressed = { background = 0xFF36544A, text_color = 0xFFE4EBD4, corner_radius = 8 },
    key = {
        background = 0x00000000,
        text_color = 0xFFE4EBD4,
        text_size = 16,
        corner_radius = 10,
        elevation = 0,
        shadow_color = 0x44070F0D,
        margins = { left = 2, top = 3, right = 2, bottom = 4 },
        press_animation_duration = 70,
        release_animation_duration = 150,
        long_click_time = 1000,
        repeat_click_time = 200,
        pressed = {
            background = 0xFF36544A,
            text_color = 0xFFE4EBD4,
            scale_x = 0.97,
            scale_y = 0.97,
            translation_z = 8,
            mask = { show = false },
        },
        hint = { text_color = 0xFF9CAF9D, text_size = 10 },
        long_click = { text_color = 0xFF9CAF9D, text_size = 10 },
    },
    comment = { text_color = 0xFF9CAF9D },
    expanded = {
        background = 0xFF142B29,
        text_color = 0xFFE4EBD4,
        text_size = 20,
        height = 48,
        pressed = { background = 0xFF36544A, text_color = 0xFFE4EBD4, corner_radius = 8 },
        key = {
            background = 0xFF23413B,
            text_color = 0xFFE4EBD4,
            text_size = 16,
            corner_radius = 10,
            elevation = 0,
            shadow_color = 0x44070F0D,
            margins = { left = 2, top = 3, right = 2, bottom = 4 },
            press_animation_duration = 70,
            release_animation_duration = 150,
            long_click_time = 1000,
            repeat_click_time = 200,
            pressed = {
                background = 0xFF36544A,
                text_color = 0xFFE4EBD4,
                scale_x = 0.97,
                scale_y = 0.97,
                translation_z = 8,
                mask = { show = false },
            },
            hint = { text_color = 0xFF9CAF9D, text_size = 10 },
            long_click = { text_color = 0xFF9CAF9D, text_size = 10 },
        },
        comment = { text_color = 0xFF9CAF9D, text_size = 10 },
        filter_bar = {
            key = {
                background = 0xFF23413B,
                text_color = 0xFFE4EBD4,
                text_size = 16,
                corner_radius = 10,
                elevation = 0,
                shadow_color = 0x44070F0D,
                margins = { left = 2, top = 3, right = 2, bottom = 4 },
                press_animation_duration = 70,
                release_animation_duration = 150,
                long_click_time = 1000,
                repeat_click_time = 200,
                pressed = {
                    background = 0xFF36544A,
                    text_color = 0xFFE4EBD4,
                    scale_x = 0.97,
                    scale_y = 0.97,
                    translation_z = 8,
                    mask = { show = false },
                },
                hint = { text_color = 0xFF9CAF9D, text_size = 10 },
                long_click = { text_color = 0xFF9CAF9D, text_size = 10 },
            },
            gravity = "left",
        },
        tool_bar = {
            key = {
                background = 0xFF23413B,
                text_color = 0xFFE4EBD4,
                text_size = 16,
                corner_radius = 10,
                elevation = 0,
                shadow_color = 0x44070F0D,
                margins = { left = 2, top = 3, right = 2, bottom = 4 },
                press_animation_duration = 70,
                release_animation_duration = 150,
                long_click_time = 1000,
                repeat_click_time = 200,
                pressed = {
                    background = 0xFF36544A,
                    text_color = 0xFFE4EBD4,
                    scale_x = 0.97,
                    scale_y = 0.97,
                    translation_z = 8,
                    mask = { show = false },
                },
                hint = { text_color = 0xFF9CAF9D, text_size = 10 },
                long_click = { text_color = 0xFF9CAF9D, text_size = 10 },
            },
            gravity = "right",
        },
    },
}

-- 工具栏
toolbar = {
    background = 0xFF142B29,
    height = 44,
    key = {
        background = 0x00000000,
        text_color = 0xFFE4EBD4,
        shadow_color = 0x44070F0D,
        margins = table.clone(candidate.key.margins),
        padding = { left = 8, top = 0, right = 8, bottom = 0 },
        press_animation_duration = 70,
        release_animation_duration = 150,
        long_click_time = 1000,
        repeat_click_time = 200,
        pressed = { background = 0xFF36544A, text_color = 0xFFE4EBD4, scale_x = 0.97, scale_y = 0.97, translation_z = 8, mask = {} },
        hint = { text_color = 0xFF9CAF9D, text_size = 10 },
        long_click = { text_color = 0xFF9CAF9D, text_size = 10 },
    },
    hide = table.clone(candidate.key),
    schema_switches = false,

}

-- 预编辑
preedit = { background = 0xFF23413B, text_color = 0xFFE4EBD4, corner_radius = 8, inline = "none" }

-- 悬浮窗口
composition = {
    background = 0xFF23413B,
    text_color = 0xFFE4EBD4,
    text_size = 18,
    padding = {},
    show = true,
    pressed = { background = 0xFF425C53, text_color = 0xFFE4EBD4 },
    key = {
        background = 0x00000000,
        text_color = 0xFFE4EBD4,
        text_size = 18,
        pressed = { background = 0xFF425C53, text_color = 0xFFE4EBD4, hint = { text_color = 0xFFE4EBD4, text_size = 12 } },
        hint = { text_color = 0xFFAEBBA9, text_size = 12 },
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
symbol.height = nil
symbol.pressed = nil
symbol.key.text_size = nil
symbol.key.elevation = nil
symbol.key.pressed.scale_x = nil
symbol.key.pressed.scale_y = nil
symbol.key.pressed.mask.show = nil
symbol.key.hint.text_size = nil
symbol.key.long_click.text_size = nil
symbol.comment = nil
symbol.filter_bar = nil
symbol.tab_bar = { background = 0xFF142B29, text_color = 0xFF9CAF9D, pressed = { text_color = 0xFFD0D998 } }
symbol.indicator_color = 0xFFD0D998
symbol.text = table.clone(candidate.expanded.tool_bar.key)

-- 剪贴板
clipboard = table.clone(symbol)
clipboard.item = {
    background = 0xFF23413B,
    text_color = 0xFFE4EBD4,
    text_size = 15,
    shadow_color = 0x44070F0D,
    margins = { top = 3, bottom = 4 },
    padding = { left = 10, top = 8, right = 10, bottom = 8 },
    press_animation_duration = 70,
    release_animation_duration = 150,
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = table.clone(symbol.key.pressed),
    hint = { text_color = 0xFF9CAF9D, text_size = 10 },
    long_click = { text_color = 0xFF9CAF9D },
}
clipboard.phrase = {
    background = 0xFF23413B,
    text_color = 0xFFE4EBD4,
    text_size = 15,
    corner_radius = 10,
    elevation = 0,
    shadow_color = 0x44070F0D,
    margins = table.clone(candidate.key.margins),
    padding = { left = 10, top = 8, right = 10, bottom = 8 },
    press_animation_duration = 70,
    release_animation_duration = 150,
    long_click_time = 1000,
    repeat_click_time = 200,
    pressed = table.clone(candidate.key.pressed),
    hint = { text_color = 0xFF9CAF9D, text_size = 10 },
    long_click = { text_color = 0xFF9CAF9D, text_size = 10 },
}

-- 菜单面板
menu = {
    background = 0xFF142B29,
    key = {
        background = 0xFF23413B,
        text_color = 0xFFE4EBD4,
        corner_radius = 8,
        elevation = 2,
        shadow_color = 0x44070F0D,
        pressed = { background = 0xFF36544A, text_color = 0xFFE4EBD4 },
    },

}

-- 总高度随公共键盘和候选栏尺寸重新计算。
height = (keyboard.height or 240) + (candidate.height or 48)
