<!--
SPDX-FileCopyrightText: 2015 - 2024 Rime community

SPDX-License-Identifier: GPL-3.0-or-later
-->

# Liquid Keyboard 參數

(3.2.17), 只有使用 `single_width` 。其餘的還未有作用。

- `single_width` : 在 `SINGLE` 類別中，每項的闊度 (和高度相等)。

新增一些参数 `fixed_key_bar:` 用于自定义液态键盘中的固定按键条：

例：
```yaml
liquid_keyboard:
  fixed_key_bar:  # 固定按键条
    position: bottom  # 摆放位置（在滚动区域的……） top|bottom|left|right （上/下/左/右）
    keys:  # 按键（显示名称为对应的label，不能放太多）
      - liquid_keyboard_exit  # 返回键（在preset_keys内定义，同下）
      - space1  # 空格键
      - BackSpace  # 退格键
      - Return2  # 回车键
      - liquid_keyboard_clipboard  # “剪贴板”跳转按键
      - liquid_keyboard_switch  # “更多”跳转按键
```

# 藍芽鍵盤問題
https://github.com/osfans/trime/issues/1058#issuecomment-1672635413

# 獨立修飾鍵

`preset_keys` 中的 `Control_L`、`Alt_L` 可作為獨立修飾鍵放在任意鍵盤或工具列上：

- 單擊：只對下一次按鍵生效，按鍵上屏後自動清除。
- 長按：鎖定修飾鍵，之後的按鍵都帶上修飾狀態，再次單擊解除。
- Ctrl、Alt 可同時鎖定，也可以和 Shift 疊加。

例：
```lua
rows = {
    {
        keys = {
            { click = "Escape" },
            { click = "Control_L" },
            { click = "Alt_L" },
            { click = "Tab" },
            { click = "Left" },
            { click = "space", width = 40 },
            { click = "Return" },
        }
    },
}
```

`themes/default/keyboards/terminal.lua` 是內建的終端鍵盤，Esc、Ctrl、Alt、Tab 與方向鍵常駐，
適合在 Termux 等終端裡使用。

# 終端（Termux）

Termux 的終端視圖只聲明 `TYPE_NULL` 輸入框，以往實體鍵盤的按鍵不會進入 Rime，
只能輸出英文；現在 `com.termux` 的編輯框會按可組字處理，實體鍵盤也能正常輸入中文。

終端中的 Esc 直接發給應用，不會再收起鍵盤；其他應用仍保持 Esc 收起鍵盤的行為。


# 橫屏鍵盤

(3.2.17) 新增兩個參數到 `preset_keyboards` :

- `landscape_keyboard`: 橫屏時轉用的 keyboard id。當判定需顯示橫屏鍵盤時，會顯示此值代表的鍵盤。該 id 需包含在 `style/keyboards`中。
- `landscape_split_percent`:  0 - 200。此值只在橫屏時生效，優先等級高於「鍵盤設定」>「自動分割鍵盤比例」。此值代表鍵盤自動分割時中間的空白闊度比例。如：
	- `100` 代表 100%，即空白的闊度與鍵盤的總闊度比例為 1:1。
	- `150` 的話，代表空白的闊度與鍵盤的總闊度比例為 1.5:1。
	- `0` 代表不做自動分割。

例：
```
patch:
  "style/keyboard": [my_keyboard, my_landscape_keyboard, mini, .....]
  "preset_keyboards/my_keyboard":
    name: My Keyboard
    landscape_keyboard: my_landscape_keyboard
    ...
    keys:
      - ......
  "preset_keyboards/my_landscape_keyboard":
    name: My Landscape Keyboard
    landscape_split_percent: 0
    ...
    keys:
      - ......
```
以上例子代表：
直屏時使用 `my_keyboard` 
橫屏時使用 `my_landscape_keyboard`，並且不做自動分割。若 `landscape_split_percent` > 0，則會分割顯示。
