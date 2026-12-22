-- 彩色玻璃实验：直接用 background 的 ARGB 颜色为折射画面染色。
-- 前两位控制染色透明度；设为 0x00xxxxxx 可对比无染色效果。
name = "彩虹试色 · 液体玻璃"
author = "Trime"
version = "1.0"
description = "蓝色字母键、青绿空格、紫色功能键、暖橙回车；半透明底色叠在折射画面与高光之间，按下时加深。"
background = 0xFFC5CBD9 -- 底部导航栏与背景丝带的灰蓝色衔接
keyboard = { height = 240, background = "lens_keyboard.png" }

key = {
    liquid_glass = true,
    glass_refraction = 32, -- dp，折射位移尺度
    glass_tint = 0.025,
    glass_bevel = 6, glass_edge_smoothness = 0.75,
    glass_thickness = 15, glass_ior = 1.46,
    glass_highlight = 0.20, glass_inner_shadow = 0.045,
    glass_corner_power = 3.5, glass_press_depth = 0.38,
    glass_softness = 0.10, -- 共享柔化纹理混合比例
    text_color = 0xFF343C48, text_size = 20,
    background = 0x4862AEF5, corner_radius = 12,
    -- 减少布局留白和玻璃内缩，增大可见键面，保留按压摊展空间。
    glass_rest_inset = 0.9,
    elevation = 0, margins = { left = 0, top = 0, right = 0, bottom = 0 },
    long_click_time = 1000, repeat_click_time = 200,
    hint = { text_color = 0xFF596474, text_size = 9 },
    long_click = { text_color = 0xFF596474, text_size = 9 },
    pressed = {
        scale_x = 1.0, scale_y = 1.0,
        background = 0x80458FE8, text_color = 0xFF172D4A,
        hint = { text_color = 0xFF343C48 }, long_click = { text_color = 0xFF343C48 }
    },
    -- 恢复原生向上预览动画；放大时使用当前位置未放大的背景区域。
    preview = { glass_preview = true,
        scale_x = 1.50, scale_y = 1.35, text_color = 0xFF343C48, text_size = 28,
        -- 超出可采样背景或低版本时，继续使用原生半透明背景。
        background = 0x7062AEF5, corner_radius = 16, elevation = 8 }
}
space = table.clone(key)
space.text_size = 16
space.corner_radius = 17
space.background = 0x4849C4AA
space.pressed = table.clone(key.pressed)
space.pressed.background = 0x8028AB8C
enter = table.clone(key)
enter.text_size = 16
enter.glass_tint = 0.025
enter.background = 0x58FFB65A
enter.pressed = table.clone(key.pressed)
enter.pressed.background = 0x90F59A36
enter2 = table.clone(enter)
enter2.corner_radius = 22
enter2.background = 0x50F291B7
enter2.pressed = table.clone(enter.pressed)
enter2.pressed.background = 0x88E570A2
functional = table.clone(key)
functional.text_size = 16
functional.glass_tint = 0.04
functional.background = 0x48AF8BEA
functional.pressed = table.clone(key.pressed)
functional.pressed.background = 0x807F62CE
space.preview = nil
enter.preview = nil
enter2.preview = nil
functional.preview = nil

-- 栏底板只显示背景，普通项目透明，高亮项目单独折射。
candidate = {
    height = 50, background = "lens_bar.png", elevation = 0,
    liquid_glass = true, glass_panel_effect = false, corner_radius = 14,
    glass_refraction = 8, glass_tint = 0.015,
    glass_bevel = 4, glass_thickness = 4, glass_highlight = 0.12,
    glass_items = true, glass_highlight_only = true,
    glass_item = { corner_radius = 14, glass_refraction = 28, glass_tint = 0.035,
        glass_bevel = 4, glass_thickness = 13, glass_press_depth = 0.38, glass_highlight = 0.20, glass_softness = 0.10 },
    text_color = 0xFF343C48, text_size = 19,
    pressed = { background = 0x24FFFFFF, text_color = 0xFF343C48, corner_radius = 14 },
    comment = { text_size = 10, text_color = 0xFF596474 }
}

-- 独立按压表，避免修改共享 key.pressed 或影响普通键盘按键。
local function barKey()
    local k = table.clone(key)
    k.glass_highlight_only = true
    k.background = 0x00000000
    k.text_size = 16
    k.corner_radius = 14
    k.glass_refraction = 28
    k.glass_tint = 0.035
    k.margins = { left = 3, top = 5, right = 3, bottom = 5 }
    k.glass_rest_inset = 2.5 -- 两栏维持原有高亮尺寸
    k.pressed = table.clone(key.pressed)
    k.pressed.background = 0x24FFFFFF
    k.pressed.scale_x = 1.0
    k.pressed.scale_y = 1.0
    k.preview = nil -- 工具按钮不需要键盘字符预览
    return k
end
candidate.key = barKey()
-- 展开面板保留普通背景，不接入主候选栏的高亮玻璃策略。
candidate.expanded = { height = 50, background = 0xFFF2F4F8,
    text_color = 0xFF343C48, text_size = 19,
    pressed = { background = 0xFFD2D8D7, text_color = 0xFF343C48 },
    comment = table.clone(candidate.comment),
    key = { background = 0xFFF2F4F8, text_color = 0xFF343C48, corner_radius = 10 } }
symbol = table.clone(candidate.expanded)
symbol.key = table.clone(key)
symbol.text = table.clone(key)
clipboard = table.clone(candidate.expanded)
clipboard.item = { background = 0xFFF2F4F8, text_color = 0xFF343C48, text_size = 14 }
toolbar = table.clone(candidate)
-- 候选词高亮的独立曲面宽度，不影响工具栏。
candidate.glass_item = table.clone(candidate.glass_item)
candidate.glass_item.glass_bevel = 2
toolbar.key = barKey()
toolbar.schema_switches = false
-- 保留上一版工具事件配置，不改变 Rime 输入模式。
toolbar.keys = { { label = "菜单", send = "F4" }, "Mode_switch", "Keyboard_clipboard" }
-- 预编辑文字与悬浮窗口共用不透明底色，避免受当前应用底色影响。
preedit = {
    text_size = 18, text_color = 0xFF343C48, background = 0xFFF2F4F8,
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
    pressed = { text_color = 0xFF343C48, background = 0xFFD4D7DC },
    key = {
        text_color = preedit.text_color, text_size = 18, background = 0x00000000,
        hint = { text_color = 0xFF697079, text_size = 12 },
        pressed = { text_color = 0xFF343C48, background = 0xFFD4D7DC,
            hint = { text_color = 0xFF343C48, text_size = 12 } }
    },
    window = {
        { start = "", move = "✎ ", ["end"] = "" },
        { start = "", composition = "%s", ["end"] = "", letter_spacing = 0 },
        { start = "\n", label = "%s.", candidate = "%s", comment = " %s",
            ["end"] = "", sep = " " }
    }
}

height = keyboard.height + candidate.height

-- 扩展面板：更多符号、剪贴板/短语和展开候选统一继承本主题。
-- 短语可单独配置 clipboard.phrase，缺省时继承 clipboard.item。
local function panelKey(size, transparent)
    local k = table.clone(key)
    k.pressed = table.clone(key.pressed)
    k.text_size = size
    k.preview = nil
    k.hint = nil
    k.long_click = nil
    if transparent then
        k.background = 0x00000000
        k.glass_highlight_only = true
    end
    return k
end
local function panelStyle(p)
    p.background = keyboard.background
    p.glass_panel_styles = true
    p.glass_dynamic = keyboard.glass_dynamic
    p.glass_dynamic_fps = keyboard.glass_dynamic_fps
    p.glass_render_scale = keyboard.glass_render_scale
    p.key = panelKey(16, true)
    p.tool_bar = { gravity = "right", key = panelKey(16, true) }
end
panelStyle(symbol)
symbol.text = panelKey(20, false)
symbol.tab_bar = { gravity = "top", height = 40, background = 0x00000000,
    text_color = key.text_color, indicator_color = key.text_color,
    pressed = { text_color = key.pressed.text_color or key.text_color } }
panelStyle(clipboard)
clipboard.item = panelKey(14, false)
clipboard.item.corner_radius = 10
-- 增大卡片内部留白，保持原有紧凑外间距，不影响主键盘。
clipboard.item.margins = { left = 2, right = 2, top = 2, bottom = 2 }
clipboard.item.padding = { left = 8, right = 8, top = 10, bottom = 10 }
-- 短语列表可独立编辑；未配置时沿用 clipboard.item。
clipboard.phrase = table.clone(clipboard.item)
clipboard.phrase.pressed = table.clone(clipboard.item.pressed)
clipboard.phrase.margins = table.clone(clipboard.item.margins)
clipboard.phrase.padding = table.clone(clipboard.item.padding)
clipboard.tab_bar = table.clone(symbol.tab_bar)
clipboard.tab_bar.pressed = table.clone(symbol.tab_bar.pressed)
panelStyle(candidate.expanded)
candidate.expanded.filter_bar = { gravity = "left", show = true, key = panelKey(16, true) }
candidate.expanded.liquid_glass = key.liquid_glass
candidate.expanded.glass_items = key.liquid_glass
candidate.expanded.glass_highlight_only = true
candidate.expanded.glass_item = { corner_radius = 12 }
for field, value in pairs(key) do
    if type(field) == "string" and field:sub(1, 6) == "glass_" then
        candidate.expanded.glass_item[field] = value
    end
end
candidate.expanded.pressed = table.clone(candidate.pressed)
candidate.expanded.comment = table.clone(candidate.comment)

-- 共享模式：候选栏、工具栏、键盘及扩展面板由同一底图连续绘制。
shared_background = true
shared_background_image = "shared_background.png"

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
