name = "终端键盘"
key_width = 10
key_height = 20
lock = true
--终端键盘，Esc/Ctrl/Alt/Tab 与方向键常驻，方便在 Termux 等终端里操作
rows = {
    --第一行：终端功能键
    {
        height = 15,
        keys = {
            { click = "Escape", style = "functional" },
            { click = "Control_L", style = "functional" },
            { click = "Alt_L", style = "functional" },
            { click = "Tab" },
            { click = "Left" },
            { click = "Up" },
            { click = "Down" },
            { click = "Right" },
            { click = "Delete", style = "functional" },
            { click = "Home" },
        }
    },
    --第二行
    {
        keys = {
            { click = "q", long_click = "!" },
            { click = "w", long_click = "@" },
            { click = "e", long_click = "#" },
            { click = "r", long_click = "$" },
            { click = "t", long_click = "%" },
            { click = "y", long_click = "^" },
            { click = "u", long_click = "&" },
            { click = "i", long_click = "*" },
            { click = "o", long_click = "(){Left}", swipe_left = "(", swipe_right = ")" },
            { click = "p", long_click = "?" },
        }
    },
    --第三行
    {
        keys = {
            { width = 5 },
            { click = "a", long_click = "select_all" },
            { click = "s", long_click = "~" },
            { click = "d", long_click = "-" },
            { click = "f", long_click = "+" },
            { click = "g", long_click = "\\" },
            { click = "h", long_click = "[]{Left}", swipe_left = "[", swipe_right = "]" },
            { click = "j", long_click = "{}{Left}", swipe_left = "{", swipe_right = "}" },
            { click = "k", long_click = ":" },
            { click = "l", long_click = ";" },
        }
    },
    --第四行
    {
        keys = {
            { click = "Shift_L", style = "functional", width = 15 },
            { click = "z", long_click = "`" },
            { click = "x", long_click = "cut" },
            { click = "c", long_click = "copy" },
            { click = "v", long_click = "paste" },
            { click = "b", long_click = "/" },
            { click = "n", long_click = "\"" },
            { click = "m", long_click = "'" },
            { click = "BackSpace", style = "functional", label = " ⌫", width = 15 },
        }
    },
    --第五行
    {
        height = 25,
        keys = {
            { click = "Keyboard_symbols", long_click = "F4", style = "functional", width = 15 },
            { click = "Keyboard_number", style = "functional" },
            { click = "，", ascii = ",", long_click = "<" },
            { click = "space", label = "schema_name", width = 30, swipe_repeatable = true, swipe_left = "Left", swipe_right = "Right", swipe_up = "Up", swipe_down = "Down" },
            { click = "。", ascii = ".", long_click = ">" },
            { click = "Mode_switch", style = "functional", composing = "CommitScriptText" },
            { click = "Return", style = "enter", label = "Enter", width = 15 },
        }
    },
}
