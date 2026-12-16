-- 轻量毛玻璃：背景资源已离线执行高斯模糊，运行时只绘制普通半透明按键。
-- 不启用 AGSL、动态帧缓存或逐键模糊；沿用原生输入及预览逻辑。
name = "青雾 · 毛玻璃（轻量）"
author = "Trime"
version = "1.1"
description = "静态高斯模糊背景与更通透的半透明键面，适合低性能设备。"
background = 0xFFDCD4B7 -- 底部导航栏与青雾背景下沿的浅橄榄砂色衔接
keyboard = { height = 240, background = "frost_keyboard.png" }
-- 普通键面不透明度约 60%，按压约 78%，保留清晰的状态反馈。
key = {
    liquid_glass = false,
    text_color = 0xFF304538, text_size = 20,
    background = 0x99F5FFF2, corner_radius = 11, elevation = 0,
    margins = { left = 1, top = 1, right = 1, bottom = 1 },
    long_click_time = 1000, repeat_click_time = 200,
    hint = { text_color = 0xFF536B59, text_size = 9 },
    long_click = { text_color = 0xFF536B59, text_size = 9 },
    pressed = { background = 0xC7F0FAEB, text_color = 0xFF304538, scale_x = 0.97, scale_y = 0.97 },
    preview = { glass_preview = false, background = 0xE8E7F0E4, text_color = 0xFF304538,
        text_size = 28, corner_radius = 14, elevation = 4, scale_x = 1.5, scale_y = 1.35 }
}
-- 功能键使用独立按压表，避免改变普通键的配置。
local function special(size, color)
    local k = table.clone(key)
    k.text_size = size
    k.background = color
    k.pressed = table.clone(key.pressed)
    k.preview = nil
    return k
end
space = special(16, 0x99F5FFF2)
enter = special(16, 0xB8E7F0E4)
enter2 = table.clone(enter)
enter2.corner_radius = 18
functional = special(16, 0xA8E7F0E4)
-- 栏内普通项目透明，仅选中或按下显示轻量高亮。
candidate = { height = 50, background = "frost_bar.png", elevation = 0,
    liquid_glass = false, glass_items = false,
    text_color = 0xFF304538, text_size = 19,
    pressed = { background = 0xC7F0FAEB, text_color = 0xFF304538, corner_radius = 12 },
    comment = { text_size = 10, text_color = 0xFF536B59 } }
local function barKey()
    local k = special(16, 0x00000000)
    k.margins = { left = 3, top = 5, right = 3, bottom = 5 }
    k.pressed.scale_x = 1.0
    k.pressed.scale_y = 1.0
    return k
end
candidate.key = barKey()
candidate.expanded = { height = 50, background = 0xFFE7F0E4, text_color = 0xFF304538, text_size = 19,
    pressed = table.clone(candidate.pressed), comment = table.clone(candidate.comment),
    key = special(16, 0x99F5FFF2) }
symbol = table.clone(candidate.expanded)
symbol.key = table.clone(key)
symbol.text = table.clone(key)
clipboard = table.clone(candidate.expanded)
clipboard.item = { background = 0xFFE7F0E4, text_color = 0xFF304538, text_size = 14 }
toolbar = table.clone(candidate)
toolbar.key = barKey()
toolbar.schema_switches = false
toolbar.keys = { { label = "菜单", send = "F4" }, "Mode_switch", "Keyboard_clipboard" }
-- 预编辑文字与悬浮窗口共用不透明底色，避免受当前应用底色影响。
preedit = {
    text_size = 18, text_color = 0xFF304538, background = 0xFFE7F0E4,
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
    pressed = { text_color = 0xFF304538, background = 0xFFCAD5C8 },
    key = {
        text_color = preedit.text_color, text_size = 18, background = 0x00000000,
        hint = { text_color = 0xFF637568, text_size = 12 },
        pressed = { text_color = 0xFF304538, background = 0xFFCAD5C8,
            hint = { text_color = 0xFF304538, text_size = 12 } }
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
