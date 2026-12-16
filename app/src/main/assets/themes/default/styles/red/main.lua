name = "雅白·中国红"
author = "Gemini"
version = "1.0"
description = "雅白与中国红搭配的键盘样式。"

-- 全局背景：雅白色（宣纸感）
background = 0xfff5f5f5

-- 1. 键盘基础配置
keyboard = {
    height = 240,
    background = 0xfff5f5f5
}

-- 2. 默认按键样式
key = {
    -- 文字颜色：深炭灰（比纯黑更高级）
    text_color = 0xff333333,
    text_size = 22,
    -- 按键背景：极浅灰（区分于大背景）
    background = 0xffffffff,
    elevation = 2,
    corner_radius = 8,
    -- 阴影颜色：浅灰色阴影
    shadow_color = 0x22000000
}

key.margins = {
    left=2, top=2, right=2, bottom=3
}

key.hint = {
    text_color = 0xff999999,
    text_size = 11
}

key.long_click = {
    text_color = 0xff999999,
    text_size = 11
}

-- 按键按下状态：激发出鲜艳的朱砂红
key.pressed = {
    scale_x = 0.96,
    scale_y = 0.96,
    translation_z = 2,
    -- 按下变为朱红色
    background = 0xffd32f2f,
    text_color = 0xffffffff,
    shadow_color = 0x44d32f2f,
    hint = { text_color = 0xffeeeeee },
    long_click = { text_color = 0xffeeeeee }
}

-- 3. 特殊按键派生
space = table.clone(key)
space.text_size = 18
-- 空格键略深一点点
space.background = 0xfffafafa

-- 回车键：核心红色点缀
enter = table.clone(key)
enter.text_size = 18
enter.background = 0xffd32f2f
enter.text_color = 0xffffffff
enter.pressed.background = 0xffb71c1c

enter2 = table.clone(enter)
enter2.corner_radius = 32

-- 功能键：使用浅灰色区分
functional = table.clone(key)
functional.text_size = 18
functional.background = 0xffeeeeee
functional.pressed.background = 0xffd32f2f

-- 4. 符号面板
symbol = {
    background = 0xfff5f5f5,
    text_size = 22,
    text_color = 0xff333333,
    indicator_color = 0xffd32f2f
}
symbol.key = table.clone(key)
symbol.key.background = 0xffeeeeee
symbol.key.pressed = table.clone(key.pressed)

-- 5. 候选栏与候选面板
candidate = {
    height = 48,
    background = 0xfff5f5f5,
    text_size = 22,
    text_color = 0xff333333,
    elevation = 0,
}

candidate.pressed = {
    background = 0x22d32f2f, -- 浅红色的选中反馈
    text_color = 0xffd32f2f, -- 文字变红
    corner_radius = 4,
}

candidate.comment = {
    text_size = 12,
    text_color = 0xff999999
}

-- 候选按键（数字键或展开按键）
candidate.key = table.clone(key)
candidate.key.background = 0xfff5f5f5
candidate.key.elevation = 0
candidate.key.pressed = table.clone(key.pressed)

-- 展开面板
candidate.expanded = table.clone(candidate)
candidate.expanded.background = 0xffffffff
candidate.expanded.key = table.clone(candidate.key)
candidate.expanded.key.background = 0xfff0f0f0
candidate.expanded.key.elevation = 1

-- 6. 扩展组件
clipboard = table.clone(candidate.expanded)
clipboard.item = table.clone(key)
clipboard.item.text_size = 14
clipboard.item.padding = { left=4, top=4, right=4, bottom=4 }

toolbar = table.clone(candidate)
toolbar.keys = {"F4", "Mode_switch", "Keyboard_clipboard"}
toolbar.key = table.clone(candidate.key)
toolbar.key.text_color = 0xffd32f2f -- 工具栏图标为朱砂红
toolbar.key.text_size = 22

-- 7. 预编辑区 (拼音串样式)
-- 预编辑文字与悬浮窗口共用不透明底色，避免受当前应用底色影响。
preedit = {
    text_size = 18, text_color = 0xFF333333, background = 0xFFFFFFFF,
    corner_radius = 8, inline = "none"
}
composition = {
    show = true, text_size = preedit.text_size, text_color = preedit.text_color,
    background = preedit.background,
    position = "fixed", movable = "false",
    min_length = 8, max_length = 10, max_entries = -1, cloud_max_entries = 0,
    sticky_lines = 0, all_phrases = false, use_cursor = true,
    min_width = 40, min_height = 0, max_width = 230, max_height = 400,
    padding = { left = 5, top = 5, right = 5, bottom = 5 },
    line_spacing = 0, line_spacing_multiplier = 1.2, spacing = 1,
    border = 0, corner_radius = 8,
    pressed = { text_color = 0xFF333333, background = 0xFFDEDEDE },
    key = {
        text_color = preedit.text_color, text_size = 18, background = 0x00000000,
        hint = { text_color = 0xFF6C6C6C, text_size = 12 },
        pressed = { text_color = 0xFF333333, background = 0xFFDEDEDE,
            hint = { text_color = 0xFF333333, text_size = 12 } }
    },
    window = {
        { start = "", move = "✎ ", ["end"] = "" },
        { start = "", composition = "%s", ["end"] = "", letter_spacing = 0 },
        { start = "\n", label = "%s.", candidate = "%s", comment = " %s",
            ["end"] = "", sep = " " }
    }
}

-- 8. 布局计算
height = keyboard.height + candidate.height

-- 方案开关与自定义按钮共用 menu.key，位置可在菜单按钮管理中调整。
menu = {
    background = keyboard.background or background,
    column_count = 4,
    spacing = 4,
    padding = 6,
    item_height = 48,
    icon_size = 24,
    show_labels = true,
    expand_schema_switches = true,
    key = {
        background = key.background,
        text_color = key.text_color,
        text_size = 12,
        corner_radius = 6,
        pressed = { background = key.pressed.background, text_color = key.pressed.text_color },
    },
    keys = {
        { label = "剪贴板", send = "Eisu_toggle", select = "clipboard" },
        { label = "常用语", send = "Eisu_toggle", select = "phrase" },
        { label = "符号", send = "Eisu_toggle", select = "symbols" },
        { label = "单手", send = "Mode_switch", toggle = "small_mode" },
        { label = "悬浮", send = "Mode_switch", toggle = "float_mode" },
        { label = "脚本", send = "SETTINGS", option = "scripts" },
        { label = "工具", send = "SETTINGS", option = "tools" },
        { label = "设置", send = "SETTINGS" },
    },
}
