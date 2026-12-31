# 中文兔

**一款基于 Rime 输入法引擎、支持 Lua 高度定制和可视化编辑的 Android 输入法。**

开发者：[nirenr](https://github.com/nirenr)

[项目仓库](https://github.com/nirenr/trime2) · [版本下载](https://github.com/nirenr/trime2/releases) · [更新日志](CHANGELOG.zh-CN.md) · [Rime 输入法引擎](https://github.com/rime/librime)

中文兔将 Rime 的输入方案与 Android 键盘的外观、布局和交互相结合。输入规则由 Rime 管理，主题、配色及键盘布局则由 Lua 配置控制。既可以直接使用内置配置，也可以通过可视化编辑器打造自己的输入法，无需从头编写主题代码。

## 软件特性

- **Rime 输入引擎**：支持 Rime 输入方案、词典、用户词典、简繁转换及方案定制，可按需安装拼音、双拼、五笔等兼容方案。
- **独立方案组**：按目录管理不同的 Rime 配置，方便组织多套输入方案。
- **Lua 主题系统**：主题、配色和键盘布局相互独立，支持动态选择键盘、预设按键、脚本以及图片、字体、声音资源。
- **灵活的键盘布局**：支持行布局、弹性布局、绝对坐标布局及符号面板；可配置单击、长按、四方向滑动、组合事件及弹出键盘。
- **丰富的外观定制**：按键背景、圆角、描边、阴影、字体、助记、按下状态、悬浮提示、工具栏、候选栏、剪贴板及 Composition 悬浮窗口均可按实际组件支持的属性配置。
- **四大可视化编辑器**：主题、配色、键盘和 Rime 方案均可在应用内编辑；配色与键盘支持即时预览。
- **独立补丁保存**：Lua 可视化编辑默认保存到 `.custom.lua`，保留原始配置；支持编辑补丁、清除补丁及主动合并到源码。
- **内置代码编辑器**：支持 Lua、YAML 语法高亮、行号、查找、撤销、重做；YAML 支持空白符显示和 Rime 常用属性补全。
- **AI 与语音识别**：支持配置自定义 AI 和 ASR 服务，包括模型、API 地址、鉴权和提示词。
- **AI 回答编辑**：结果窗口的“更多”菜单支持编辑源码、重新生成、精简及扩写，同一调用携带此前问答继续请求。结果及源码编辑框支持手指拖动滚动条或点击轨道快速定位，宽表格也可通过底部滚动条横向查看。
- **数学文字预览**：AI 回答中的常见 LaTeX 公式可转成 Unicode 符号、上下标及字符排版的分式、矩阵和分段函数。在 EditText 中可编辑、复制并按相同文字上屏，通过“更多 > 编辑源码”查看和修改原文；无法转换的公式保留源码。多行公式使用等宽字体和空格对齐，按窗口宽度将长等式分段，单个过宽公式调整字号，避免预览自动折行破坏结构。目标应用的字体与自动换行仍可能影响上屏后的排版。
- **文字表格预览**：Markdown 表格可转换为制表字符组成的文字表格，支持中英文对齐及单元格公式，可编辑、复制和上屏。含表格的回答关闭整个编辑框的自动折行，超宽内容横向滚动，保留正常字号和列宽；无表格时恢复正常折行。通过“更多 > 编辑源码”编辑原始 Markdown。目标应用的字体与折行规则仍可能影响上屏后的对齐。
- **现代 Android 界面**：卡片式首页、矢量图标、深色模式及高版本 Android 边到边显示适配；支持异步文件解析与资源加载。

## 快速开始

1. 从 [Releases](https://github.com/nirenr/trime2/releases) 下载适合设备的安装包（如已有发布版本）。
2. 在 Android 系统输入法设置中启用中文兔，并将其选为当前输入法。应用内部名称可能随版本变化。
3. 在应用首页选择方案组、输入方案、键盘主题、颜色样式和默认键盘。
4. 安装或修改 Rime 方案后，点击「部署」，在测试输入框中检查输入效果。
5. 需要个性化配置时，进入相应的编辑器，修改并保存；必要时重新选择主题或配色以刷新配置。

## 配置目录

用户数据目录为 Android 公共文档目录下的 `rime`，通常是 `/storage/emulated/0/Documents/rime/`。实际路径以设备为准。

```text
Documents/rime/
├── schemas/                         # Rime 方案组
│   └── default/
│       ├── default.yaml
│       ├── default.custom.yaml
│       ├── example.schema.yaml
│       └── example.dict.yaml
├── themes/                          # 主题目录
│   └── my_theme/
│       ├── main.lua                 # 主题入口
│       ├── main.custom.lua          # 可选：主题补丁
│       ├── styles/
│       │   └── light/
│       │       ├── main.lua         # 配色入口
│       │       └── main.custom.lua  # 可选：配色补丁
│       ├── keyboards/
│       │   ├── qwerty26.lua
│       │   └── qwerty26.custom.lua  # 可选：键盘补丁
│       ├── images/                  # 主题图片、图标
│       ├── fonts/                   # 字体文件
│       ├── sounds/                  # 按键声音
│       └── scripts/                 # 主题脚本
├── images/                          # 公共图片
├── fonts/                           # 公共字体
├── logs/                            # 崩溃、部署与同步日志，合计最多保留 100 份
└── scripts/                         # 公共脚本
```

以上是配置结构示例，并非所有文件和目录都会自动创建。内置默认主题位于源码的 [`assets/themes/default/`](assets/themes/default/)（标准 Android 工程中对应 `app/src/main/assets/themes/default/`）。建议复制完整默认主题到用户主题目录，改名后再编辑，不直接改动内置资源。

部署和同步期间会持续将执行步骤、原始引擎日志（含时间、级别和源码位置）及最终结果保存到 `logs/`，每次操作生成一个 `deploy-*.log` 或 `sync-*.log` 文件。它们与 `crash-*.log` 共用最多 100 份的保留上限，超出后按文件修改时间删除最旧记录；正在写入的任务日志会保留。主界面菜单的“查看日志 → 文件日志”可查看、复制和分享这些文件。日志写入在后台进行，保存失败不影响部署本身。

## 主题配置

每个主题使用一个独立目录，包含 `main.lua`、`styles/` 和 `keyboards/`。主题负责定义默认配色、键盘选择逻辑、预设按键及服务配置，不负责定义 Rime 的编码和词典。

主题可以在 `main.lua` 定义公共非颜色样式，配色文件写 `style_inherit = true` 后会使用它。公共样式负责字号、字体、圆角、描边宽度、阴影高度、动画时长、边距、菜单列数和工具栏尺寸；各配色仍独立保留背景、文字颜色、阴影颜色、描边颜色、图片和音效。默认主题的 26 个配色已接入，并把重复属性提取到公共表；各配色有意保留的尺寸和形状差异仍可独立覆盖。

```lua
style_base = {
    common = { text_size = 20, corner_radius = 8, elevation = 2 },
    key = {
        text_size = 20,
        margins = { left = 2, top = 2, right = 2, bottom = 3 },
        pressed = { scale_x = 0.9, scale_y = 0.9 },
    },
    toolbar = { height = 48, key = { text_size = 16 } },
    menu = { column_count = 4, spacing = 4, item_height = 48, icon_size = 24 },
}
```

继承按属性递归补齐，优先级从低到高为：运行时默认值 → `style_base.common` → 公共组件配置 → 配色自身配置 → 配色补丁。配色中仍显式写出的同名值优先；想让它随主题统一变化，就删除该独立值。主题补丁可以修改 `style_base`，配色补丁只影响当前配色。编辑器会标明“继承自主题公共样式”，单独修改后保存覆盖，清除覆盖后恢复继承。

公共表不继承配色的颜色和背景；菜单、工具栏的按钮列表分别使用 style_base.menu.keys、style_base.toolbar.keys 共享，列表包含的名称、图标和按键事件完整保留；样式编辑器仍可为单个配色保存自己的菜单或工具栏列表。音效与振动也可按组件共享；默认配色的玻璃材质参数也保留独立设置。字体数组与八值 `corner_radii` 整体复制，不改动原表。已缺失或禁用的预览、遮罩等可选节点不会被自动创建，需要继承时先定义对应空表。旧主题没有 `style_inherit = true` 时沿用原加载路径。

主题编辑器的“公共样式”中，“菜单”和“工具栏”提供共享项目管理。样式编辑器的按钮列表及菜单项目管理页会显示“继承自主题公共样式”或“当前样式独立列表”；“继承与覆盖操作”支持编辑当前样式、跳转主题公共列表、解除继承保留当前列表，以及清除覆盖恢复继承。候选栏与展开候选支持音效开关、音效资源、振动开关和振动波形；普通候选、预编辑候选和云候选点击时按配置播放反馈，并遵守音效与振动状态开关。

主题编辑器的“公共样式”可按组件切换；通用字体、各组件字号、圆角、边距、菜单和工具栏等属性均可修改。编辑器生成的 `style_overrides` 是配色独立覆盖的标记，无需手工维护；旧格式的手写补丁仍然有效。

### 基本信息与动态键盘

`themes/my_theme/main.lua` 示例：

```lua
name = "我的主题"
author = "nirenr"
style = "light"
local def_keyboard = "qwerty26"

function get_keyboard(id, alphabet)
    if id == "" then
        return def_keyboard
    end
    if string.find(alphabet, "%d") then
        return "qwerty36"
    end
    if string.find(alphabet, "/") then
        return "qwerty27"
    end
    return def_keyboard
end
```

| 属性 | 说明 |
| --- | --- |
| `name` | 主题显示名称 |
| `author` | 作者 |
| `style` | 默认配色目录名，不含路径 |
| 局部变量 `def_keyboard` | 供示例中的 `get_keyboard()` 返回的默认布局名；变量名可自定，使用局部变量避免与样式中的 `keyboard` 表冲突 |
| `get_keyboard(id, alphabet)` | 根据方案 ID 和编码字符集选择键盘；用户手动指定的键盘优先 |
| `action_labels` | 输入框不同动作对应的回车键标签 |
| `preset_keys` | 可被键盘及工具栏引用的预设事件 |
| `ai_config` / `asr_config` / `ahw_config` | 自定义 AI / 语音识别 / AI 手写识别服务 |

示例依赖主题内已有 `qwerty26.lua`、`qwerty27.lua`、`qwerty36.lua` 和 `styles/light/main.lua`，因此建议从完整默认主题副本开始修改。

### 按方案指定默认键盘

首页「默认键盘 → 高级选项」可扫描所有本地方案组；主题编辑器也提供「方案默认键盘」节点。主题在 `main.lua` 的 `keyboards` 表中定义映射，用户修改与其他主题属性一起保存到 `main.custom.lua`。可选布局来自该主题 `keyboards/` 中设置了 `lock = true` 的键盘。

```lua
keyboards = {
    cangjie5 = "cangjie",
    t9 = "t9",
    luna_pinyin = {
        ["default"] = "qwerty26",
        ["landscape"] = "qwerty36",
        ["float"] = "qwerty27",
    },
}
```

模式键为 `default`、`float`、`small`、`landscape`、`landscape_float`、`landscape_small`。未指定的模式沿用现有继承链；空字符串表示使用主题的自动匹配。有效的方案映射优先于旧版手动设置、同名键盘和 `get_keyboard()`；显式打开数字、符号等临时键盘仍正常工作。不存在或不允许锁定的键盘会回退到原有设置。

首页默认键盘会显示实际匹配出的布局名，自动选择时显示「自动匹配 · 布局名」；引擎未启动时按当前方案组的历史方案读取。数字、电话、日期和密码／邮箱输入框使用对应的专用键盘，旋转屏幕或重新加载主题后仍遵循输入框类型。

同一方案 ID 在不同方案组共用本主题的映射。高级选项只修改主题补丁中的 `keyboards` 节点，保留其他主题修改；主题编辑器中修改映射会更新当前草稿，在主题编辑器点击保存后写入补丁。默认主题附带仓颉／速成、数字编码九宫拼音、大千式注音和五笔画布局；编码不同的方案可自行改选键盘。

### 预设按键（Preset keys）

预设按键集中定义事件，再由不同键盘引用。内置预设可作为回退，同名主题定义优先。

```lua
preset_keys = preset_keys or {}
preset_keys.CopyText = {
    label = "复制",
    send = "Control+c",
    description = "复制选中文本",
    functional = true,
}
preset_keys.MyBackSpace = {
    label = "⌫",
    send = "BackSpace",
    repeatable = true,
}
```

常用字段：`label`（标签）、`description`（描述）、`send`（按键事件）、`text`（事件文本）、`commit`（直接上屏）、`command` / `option`（命令及参数）、`toggle` / `states`（状态切换及标签）、`repeatable`（重复触发）、`sticky`（粘滞状态）、`functional`（功能键）。具体事件及命令以内置 `main.lua` 和 `Event.java` 为准。

在键盘中使用 `{ click = "CopyText" }` 即可引用该事件，无需复制整个预设定义。主题编辑器支持搜索、新增、修改和删除预设按键；删除前应检查键盘和工具栏中是否仍有引用。

### AI 与 ASR 服务

可在主题编辑器中填写，也可以通过 Lua 配置：

```lua
ai_config = {
    base_url = "",       -- 服务 API 地址
    model = "",          -- 模型名称
    key = "",            -- API Key
    system_prompt = "请润色以下文本，保留原意。",
    extra_params = { stream = false },
}

asr_config = {
    base_url = "",
    model = "",
    key = "",
    prompt = "",
    system_prompt = "请将语音准确转写为中文。",
    extra_params = { stream = false },
}

-- 独立于对话 AI；需使用支持图片输入的多模态模型。留空时使用内置蓝心识别。
ahw_config = {
    base_url = "",
    model = "",
    key = "",
    prompt = "识别这次书写，只返回约定的候选 JSON。",
    system_prompt = "你是输入法的手写识别器。请只识别图片中的字，不要解释或回答问题。",
    extra_params = { stream = false },
}
```

请根据服务商文档填写真实地址和模型。当前内置客户端不支持流式输出；ASR 自定义服务需要支持 `input_audio` 多模态输入，`ahw_config` 需要支持图片输入的多模态模型。`ahw_config` 与对话 `ai_config` 分开，避免普通对话模型被误用于手写识别；留空 API、模型和密钥时使用内置蓝心识别。`extra_params` 可以使用 JSON 字符串或 Lua table。API Key 可能以明文保存在源码、补丁及备份中，请勿将包含密钥的主题上传至公开仓库。使用外部 AI、语音或图片识别服务时，相关文本、音频或手写图片可能发送至所配置的服务端。

## 配色配置

配色文件位于 `themes/<主题>/styles/<配色>/main.lua`。每个配色独立成目录，可包含专属图片及字体。

建议复制内置 `light` 配色作为基础，在其原有定义中修改以下内容，而不是用简化示例替换完整配色文件。配色文件可以读取主题中定义的全局变量；应避免修改主题共享的全局表。

### 基础外观

```lua
name = "清蓝"
author = "nirenr"
background = 0xffe6edf7

keyboard = {
    height = 240,
    background = 0xffe6edf7,
}

key = {
    background = 0xffffffff,
    text_color = 0xff263449,
    text_size = 22,
    corner_radius = 8,
    elevation = 2,
    shadow_color = 0xff000000,
    margins = { left = 2, top = 2, right = 2, bottom = 3 },
    pressed = {
        background = 0xffb9cdec,
        text_color = 0xff263449,
        scale_x = 0.95,
        scale_y = 0.95,
    },
}
```

颜色使用 Android ARGB 格式 `0xAARRGGBB`，其中 `AA` 表示透明度（`00` 完全透明，`FF` 完全不透明）。例如 `0xffffffff` 为白色，`0xff000000` 为黑色，`0x80000000` 为半透明黑色。

启用 `liquid_glass = true` 后，按键的纯色 `background` 同时为折射画面染色，高光和阴影仍在颜色层上方绘制。例如 `key.background = 0x4862AEF5` 为淡蓝玻璃，`key.pressed.background = 0x80458FE8` 在按下时加深。透明度越大染色越强，完全透明时不染色，完全不透明时会遮住背景纹理；图片文件名不作为染色值。`glass_tint` 仍控制原有白色基调，按键预览使用自身 `preview.background`。可选择内置“彩虹试色 · 液体玻璃”对比不同按键颜色。

常见样式属性包括 `background`、`text_color`、`text_size`、`font`、`corner_radius`、`stroke_color`、`stroke_width`、`elevation`、`shadow_color`、`padding` 和 `margins`。不同组件实际读取的属性并不完全相同，不应将普通按键的全部属性套用到候选文字或工具栏按钮。

在配色根节点设置 `corner_radius = 16`，可按圆角裁剪整个输入区域的背景、候选栏、键盘和菜单；单手模式的中间面板同时使用该圆角。`corner_radii = {16, 16, 16, 16, 0, 0, 0, 0}` 可分别设置左上、右上、右下、左下四角的 X/Y 半径（dp），优先于统一圆角。未设置时保持直角。样式编辑器的“基本信息”提供“整体圆角”和“整体高级圆角”编辑入口；按键预览与长按弹出面板在独立层显示，可以越出圆角边界。

根节点还可设置跨应用背景模糊，仅作用于整个 `mRoot` 区域（单手模式包含侧边区域），悬浮时随键盘移动。需要 Android 12+ 且系统启用窗口模糊；关闭或不支持时使用不透明回退底色。候选栏、键盘及共享背景应按需要设为透明或半透明，不透明背景会遮住该效果；各组件原有的液体玻璃属性仍独立配置。系统窗口模糊只支持统一圆角，根节点使用八值圆角时，模糊区域采用最大半径向内收圆，内容仍按八值精确裁剪。

```lua
background = 0x66F0F3F8
background_blur = true
background_blur_radius = 24             -- dp，最终最多 150 px
background_blur_fallback_color = 0xFFF0F3F8
```

这几个属性位于“样式编辑器 → 基本信息”，编辑器显示配置与背景预览，跨应用模糊需在实际输入法窗口查看。

悬浮预编辑窗口及独立云候选窗口使用 `composition` 节点的圆角，同时裁剪背景、文字高亮与候选内容。它们的毛玻璃独立于根节点配置，编辑入口位于“样式编辑器 → 悬浮窗口（composition）”：

```lua
composition = {
    -- 保留原有 window 等设置，在此节点添加以下属性
    corner_radius = 16,                 -- 也可用 corner_radii 设置八值圆角
    background = 0x66F0F3F8,
    background_blur = true,             -- 默认关闭，需要 Android 12+ 系统支持
    background_blur_radius = 24,
    background_blur_fallback_color = 0xFFF0F3F8,
}
```

模糊区域随悬浮窗口移动、增减候选和换行而更新，窗口隐藏时移除；不支持时使用回退底色。八值圆角的模糊区域限制与根节点相同。

样式编辑器中，“悬浮窗口”的“悬浮窗口位置”和“预编辑”的“预编辑显示模式”使用内置单选列表。窗口位置对应 `fixed`、`bottom_left`、`bottom_right`、`top_left`、`top_right`、`left`、`right`、`left_up`、`right_up`、`drag`；嵌入模式对应 `none`、`preview`、`composition`、`input`。中文说明旁显示实际保存值，Lua 中仍使用这些原始字符串；未单独定义的位置默认为 `fixed`，嵌入模式默认为 `none`。历史字符串别名 `"true"`／`"preedit"` 会映射到相应列表项，原值保持不变直到用户选择别的项目。

### 键盘粒子特效

键盘菜单的“键盘特效”页可独立切换飘雪、下雨、星光、流星、萤火虫和樱花，支持同时开启及“全部关闭”。已有自定义菜单可在“添加功能”中添加入口或单项开关。运行开关全局保存，优先于样式中的默认值；没有保存过开关状态时使用样式定义。默认主题的六种效果均关闭，全屏默认关闭。

在配色文件的根节点配置 `keyboard_effects`，也可通过样式编辑器的“键盘粒子特效”节点编辑。例如：

```lua
keyboard_effects = {
    fullscreen = false,       -- true 时越过键盘，覆盖输入法窗口的可视区域
    touch_disturbance = true, -- 收到点击、滑动时让附近粒子直接向外弹开
    touch_radius = 126,       -- 扰动半径，dp
    touch_strength = 145,     -- 扰动强度，0 为不推动
    frame_rate = 30,          -- 15～45 帧，默认 30
    density = 0.55,           -- 0～2，0 为不生成粒子
    speed = 1.0,             -- 整体速度倍数，0.1～3
    wind = 0.10,             -- -1～1，负数向左
    opacity = 0.72,          -- 整体透明度，0～1
    snow = { enabled = false, color = 0xffeff7ff, size = 2.5, speed = 0.75 },
    rain = { enabled = false, color = 0xff8acbff, size = 2.2, speed = 1.0 },
    starlight = { enabled = false, color = 0xfff6e9ac, size = 2.2, speed = 1.0 },
    meteor = { enabled = false, color = 0xffffefb0, size = 2.2, speed = 0.75 },
    firefly = { enabled = false, color = 0xffffd985, size = 3.2, speed = 0.65 },
    sakura = { enabled = false, color = 0xfff5b8d1, size = 6.4, speed = 0.75 },
}
```

单项 `enabled` 为默认开关，`color` 为 ARGB 颜色，`size` 单位为 dp，单项 `speed` 与整体速度相乘。触摸扰动采用一次性径向爆发：按下或滑动经过时，附近粒子立即向外弹开，随后惯性减速，继续原有运动，不绘制扩散圆环；键盘外直接传给应用的触摸，输入法收不到，因此不会触发扰动。全屏仅扩展绘制，不改变窗口原有触摸区域。普通模式遵守键盘区域及整体圆角裁剪，单手、悬浮和横竖屏切换时重新适配。多效果共用最多 180 个粒子；隐藏输入法或全部关闭后不再安排动画帧。

可在主题中使用 `Keyboard_effects` 预定义键打开该页面，或定义 `{ send = "SETTINGS", option = "keyboard_effects", label = "键盘特效" }`。六种效果的开关名为 `keyboard_effect_snow`、`keyboard_effect_rain`、`keyboard_effect_starlight`、`keyboard_effect_meteor`、`keyboard_effect_firefly`、`keyboard_effect_sakura`，全屏开关为 `keyboard_effect_fullscreen`，事件类型使用 `Mode_switch`。

### 云输入

主界面右上角菜单的“云输入设置”集中管理普通云输入、AI 云输入和云输入翻译器。键盘菜单的“添加功能”中也可添加“云输入设置”入口或各自的快捷开关。

在键盘菜单的配置按钮中打开“添加功能”，选择“云输入开关”，或在自定义按键事件中选择 `Cloud_switch`。开关显示“云输入关／云输入开”，状态全局保存，默认关闭；现有自定义主题没有预定义键时，快速添加仍能创建可用的按钮。

```lua
Cloud_switch = {
    toggle = "cloud_input",
    send = "Mode_switch",
    states = { "云输入关", "云输入开" },
}
```

开启后，停止输入约 400 毫秒会将当前预编辑拼音发送至 Google 输入工具查询，支持预编辑中已转换为全拼的双拼方案。云候选在候选栏或预编辑窗上方独立显示，带 `☁` 标记，点击上屏，不替换 Rime 本地候选，也不占用笔画过滤提示窗口。密码框、禁止个性化学习的输入框、英文模式及非拼音字符不发起查询。

云候选使用 `composition` 的背景、字体、圆角和背景模糊配置；`composition.cloud_max_entries` 为正数时限制显示数量（最多 8 条），`0` 或未设置时显示最多 3 条，负数显示最多 8 条。网络失败不影响本地输入；内存缓存最多 128 个拼音查询、有效期 5 分钟，服务销毁时清空。切换编码、方案或输入框，以及关闭云输入时，旧请求结果不会应用到新输入。

“添加功能”中另有独立的“AI云输入开关”，对应预定义键 `AI_cloud_switch`，也可写成：

```lua
AI_cloud_switch = {
    toggle = "ai_cloud_input",
    send = "Mode_switch",
    states = { "AI云输入关", "AI云输入开" },
}
```

AI 云输入默认关闭，和普通云输入分别保存状态，两者可以同时启用。停止输入约 800 毫秒后，将当前方案、编码、预编辑和最多 24 条本地候选发送给 AI，返回最多 3 条建议；不发送聊天历史或输入框前文。它支持拼音、形码、数字编码等方案，通过本地候选帮助模型理解当前编码；自定义编码和新增词句的解码准确性仍取决于模型，需由用户选词确认。

优先使用主题现有 `ai_config` 的 `base_url`、`model`、`key` 和兼容的 `extra_params`，未配置有效 AI 时使用内置蓝心小 V（自编译版本需要提供原有的蓝心构建密钥）。AI 云输入使用独立提示词、取消控制和最多 10 秒的请求时限，强制关闭流式输出；不会修改聊天功能的提示词和超时。已经配置的服务请求失败时保留本地输入，不自动将内容转发至其他服务。

显示区域中 `☁` 表示普通云输入，`AI ·` 表示 AI 云输入。AI 推荐的本地候选通过 Rime 原有选词流程处理，保留学习及分段输入；模型补充的词句点击后直接上屏。两种来源的开关、过期响应校验、缓存及隐藏清理相互独立，密码框、英文模式和禁止个性化学习的输入框均不查询。

“云输入翻译器”默认关闭。开启后，在普通云候选区或 AI 云候选区点选的词会按当前方案的**原始输入编码**立即记录，包括 AI 推荐的已有本地候选；本地候选仍保留原方案的学习流程。之后离线也可在 Rime 候选栏中显示，注释为“云词”，并沿用方案现有过滤器。无需修改方案文件或重新部署；关闭后停止学习和出词，保留已有词库。密码框、英文模式和禁止个性化学习的输入框不使用云词历史。

云词使用 Rime 原生 LevelDB 用户词库，按方案组和方案分别保存于 `Documents/rime/schemas/<方案组>/cloud_<方案ID>.userdb/`，例如 `cloud_luna_pinyin.userdb`；仅路径特殊字符会转义，不兼容未发布时的旧十六进制名称。它是数据库目录，内部 `.log`、`.ldb` 等文件由 LevelDB 管理，参与原有用户词库同步。选词后立即提交数据库，使用 LevelDB 常规事务及日志写入机制；打开设置页会重新读取，页面已打开时也自动刷新。

应用通过 `EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING` 请求不记录词频时（例如支持该标志的浏览器隐私窗口），输入法自动停止自造词、词频学习和云历史自动记录；密码输入框也采用这一限制。返回普通输入框后恢复方案原有学习规则，不强制开启方案已关闭的用户词库或覆盖 `private_mode`。限制切换时清理未提交组合及引擎内存中的上屏历史，防止后续跨词造词包含隐私输入；方案切换和引擎重建后仍会应用当前输入框的限制。此功能依赖应用正确声明输入框属性，不根据浏览器名称猜测隐私窗口。

设置页可切换方案，搜索、新增、编辑、删除词条，也可导入、导出 UTF-8 文本。每行格式为 `词条<Tab>原始编码<Tab>次数`，次数可省略；原始编码保留大小写、数字和内部空格。相同编码和词条合并并保留较大次数；导出的文件含所属方案信息，避免误导入其他编码方案。单次最多导入 10,000 条、文件最大 8 MiB，导入后立即生效。

```lua
Cloud_history_switch = {
    toggle = "cloud_history",
    send = "Mode_switch",
    states = { "云词历史关", "云词历史开" },
}
Cloud_settings = { label = "云输入设置", send = "SETTINGS", option = "cloud" }
```

### 长按文字、助记与弹出提示

```lua
key.long_click = {
    show = true,
    text_color = 0xff64748b,
    text_size = 10,
    pressed = { text_color = 0xff315da8 },
}
key.hint = {
    show = true,
    text_color = 0xff64748b,
    text_size = 12,
    pressed = { text_color = 0xff315da8 },
    up = { show = true },
    down = { show = true },
    left = { show = true },
    right = { show = true },
}
key.preview = {
    width = 64,
    height = 64,
    background = 0xffffffff,
    text_color = 0xff263449,
    text_size = 28,
    corner_radius = 12,
    elevation = 8,
}
```

助记内容来自键盘中的 `hint`、`hint_long`、`hint_up`、`hint_down`、`hint_left`、`hint_right` 及对应事件。配色决定其显示状态、大小、颜色和位置。长按文字、单助记和四方向助记的按下颜色均可通过各自的 `pressed.text_color` 配置；助记本身是文字或图片标签，不具有独立按键背景、圆角等外观属性。

### 样式复用与独立覆盖

```lua
-- 共享同一个表，修改其中一个也会影响另一个
shared_key = key

-- 使用工程内置的 table.clone 创建样式副本
functional = table.clone(key)
functional.background = 0xffcdd9eb

enter = table.clone(key)
enter.background = 0xff315da8
enter.text_color = 0xffffffff
```

`table.clone` 是工程内置 Lua 扩展，不应假设其对任意嵌套对象都进行深复制。样式解析还可能通过 Lua 元表继承缺失字段。配色编辑器可查看属性来源、修改共享来源或创建独立覆盖；对复杂动态 Lua 配置，建议直接编辑源码并验证实际效果。

### 候选栏、工具栏与悬浮窗口

以下是可在完整配色基础上调整的片段：

```lua
candidate.height = 48
candidate.background = 0xffe6edf7
candidate.text_color = 0xff263449
candidate.text_size = 20
candidate.pressed.background = 0xffb9cdec
candidate.comment.text_size = 12
candidate.comment.text_color = 0xff64748b

-- 工具栏按钮可引用 preset_keys 或直接定义事件表
toolbar.keys = {
    { label = "菜单", send = "Control+grave" },
    "Mode_switch", "Keyboard_clipboard",
}
toolbar.hide.text = "bunny.png" -- 需存在对应图片

composition.show = true
composition.max_width = 230
composition.round_corner = 8
composition.background = 0xeeffffff
height = keyboard.height + candidate.height
```

| 配色分组 | 控制范围 |
| --- | --- |
| `keyboard` | 键盘背景及高度 |
| `key`、`functional`、`space`、`enter`、`enter2` | 普通按键及特殊按键样式 |
| `popup` | 弹出键盘 |
| `toolbar`、`toolbar.key`、`toolbar.hide` | 工具栏、普通按钮及收起按钮 |
| `candidate`、`candidate.comment`、`candidate.key` | 横向候选栏、注释及更多候选按钮 |
| `candidate.expanded` | 展开候选面板 |
| `preedit` | 预编辑区 |
| `composition` | 独立悬浮窗口，包含编码、候选、序号等组件 |
| `symbol`、`clipboard` | 符号及剪贴板面板 |

完整字段及组合方式请参考内置 `styles/light/main.lua` 和对应 Java 渲染源码。横向候选栏与 Composition 是不同组件，应分别配置。

### 图片、字体与配色引用

- 背景可使用颜色或图片文件名，例如 `background = "keyboard.png"`。
- 按键标签可使用对应 PNG 图片名称，支持的单色图标可按文字颜色着色；找不到图标时回退为文字。
- `font = "myfont.ttf"` 指定字体，支持的样式也可使用字体列表。
- 图片、字体优先查找当前配色目录，其次查找当前主题的 `images/` 或 `fonts/`，最后查找公共数据目录中的对应资源。
- 可使用 `require "styles.light"` 引用其他配色入口，或 `require "styles.light.a"` 引用该配色中的 `a.lua`；具体用法参考内置配色目录说明。

## 键盘布局配置

键盘文件存放于 `themes/<主题>/keyboards/`，例如 `qwerty26.lua`。按键的事件和外观分别通过 `click` 等事件属性及 `style` 引用配置。

### 行布局（RowKeyboardView）

宽高使用键盘总宽高的百分比。行和按键均不使用 `grow`。

```lua
name = "示例行键盘"
key_width = 25
key_height = 50
rows = {
    {
        height = 50,
        keys = {
            { click = "a", long_click = "1" },
            { click = "b", swipe_up = "copy", hint_up = "复制" },
            { click = "c", hint = "注" },
            { click = "BackSpace", style = "functional" },
        },
    },
    {
        height = 50,
        keys = {
            { click = "Shift_L", style = "functional" },
            { click = "space", width = 50 },
            { click = "Return", style = "enter" },
        },
    },
}
```

行可设置 `width`（默认按键宽度）、`height` 和 `style`（行容器背景样式）。按键宽高优先使用自身配置，其次行配置，再使用键盘默认宽高。各行及各按键的百分比应合理分配，避免超出画布。

### 弹性布局（FlexboxKeyboardView）

使用 `flex_box`，支持嵌套行列、固定尺寸（dp）及 `grow` 权重。

```lua
name = "示例弹性键盘"
flex_box = {
    direction = "row",
    { grow = 1, direction = "column", keys = {
        { click = "copy" }, { click = "paste" },
    } },
    { grow = 2, direction = "column", keys = {
        { click = "space" }, { click = "Return" },
    } },
}
```

### 绝对布局（AbsKeyboardView）

使用 `keys`，`x`、`y`、`width` 和 `height` 均为百分比。

```lua
name = "方向键盘"
key_width = 25
key_height = 50
keys = {
    { click = "Left",  x = 0,  y = 50 },
    { click = "Up",    x = 25, y = 0 },
    { click = "Down",  x = 25, y = 50 },
    { click = "Right", x = 50, y = 50 },
    { click = "Return", x = 75, y = 0, height = 100 },
}
```

此外，`key_maps` 用于符号键盘，可参考内置 `symbols_ext.lua`；复杂符号布局可通过源码模式编辑。

## 主题、配色与键盘开发参考（详细）

本章以当前工程的 Java 渲染器和内置默认主题为依据。示例中的 Lua 配置属于中文兔，不是 Rime 原生 YAML 字段。建议复制默认主题后逐项修改；下文的片段不是要求用不完整的配置替换原文件。

### 1. Lua 配置约定

| 写法 | 含义 |
|---|---|
| `name = "清蓝"` | 定义全局配置项 |
| `key = { text_size = 22 }` | 定义具名样式表 |
| `key.text_size = 24` | 修改已有表的字段 |
| `{ "a", "b" }` | 数组，Lua 下标从 1 开始 |
| `true` / `false` | 布尔值，不要加引号 |
| `nil` | 删除字段；有继承时可能继续取得父级值 |
| `-- 注释` | 单行注释 |
| `["end"] = ""` | 使用 Lua 保留字作为表键时的写法 |

颜色使用 `0xAARRGGBB`，不是 CSS 的 `#RRGGBB` 字符串。普通按键字号、宽高样式、边距、阴影及位移通常使用 dp，许多读取方法要求整数；缩放和行距倍数使用小数。键盘布局的宽高单位另见下文。`composition.line_spacing` 直接传给 Android 的 `setLineSpacing()`，单位为 px。不要把所有数值都理解为百分比或 sp。

### 2. 主题入口的完整使用方法

主题目录名是配置 ID，`name` 是面向用户的名称。`style` 对应 `styles/` 下的目录。`get_keyboard(id, alphabet)` 是根据 Rime 方案选择布局的函数，不用于修改方案本身；其返回值对应 `keyboards/` 下不带 `.lua` 的文件名。上例中的 `def_keyboard` 是该函数使用的局部默认值变量，引擎不直接读取它；不要用全局 `keyboard` 字符串保存默认布局，以免与样式中的 `keyboard` 配置表冲突。例如返回 `number` 时，应存在 `keyboards/number.lua` 或相应内置布局。

回车标签由 `action_labels` 定义：

```lua
action_labels = {
    none = "回车", send = "发送", go = "前往",
    done = "完成", search = "搜索",
    previous = "上一个", next = "下一个",
}
preset_keys.Return = { label = "action_labels", send = "Return" }
```

`label = "action_labels"` 是内置回车标签机制；实际显示取决于 Android 输入框的 IME action。一般按钮的 `label` 则为普通文本或图片标签。

#### 2.1 预设事件字段参考

| 字段 | 类型 | 含义 |
|---|---|---|
| `label` | 字符串 | 显示标签，不等于上屏内容 |
| `description` | 字符串 | 描述，用于辅助访问等 |
| `send` | 字符串 | 按键名或组合键，如 `BackSpace`、`Control+c` |
| `text` | 字符串 | 事件文本，由事件处理流程解释 |
| `commit` | 字符串 | 直接提交文字 |
| `command` | 字符串 | 内置命令或支持的脚本名称 |
| `option` | 字符串 | 命令参数 |
| `select` | 字符串 | 切换目标，如键盘 ID |
| `toggle` | 字符串 | Rime 状态开关名称 |
| `states` | 字符串数组 | 状态对应的显示标签 |
| `preview` | 字符串 | 事件的弹出提示文本，不是配色中的 preview 表 |
| `shift_lock` | 字符串 | Shift 锁定方式，内置示例为 `click`、`double`、`long` |
| `sticky` | 布尔 | 粘滞事件标志，默认 false |
| `repeatable` | 布尔 | 按住重复执行，默认 false |
| `functional` | 布尔 | 功能事件标志；Event 表读取默认 true，不等同于配色 `style = "functional"` |
| `index` | 整数 | Event 表支持的索引参数，实际含义取决于事件处理分支 |

以下片段可加入已有主题的 `preset_keys` 表：

```lua
preset_keys.MySymbols = { label = "符号", send = "Eisu_toggle", select = "symbols_ext" }
preset_keys.MyReturn = { label = "返回", send = "Eisu_toggle", select = ".default" }
preset_keys.MyDate = { label = "日期", command = "date", option = "yyyy-MM-dd" }
preset_keys.MyPhrase = { label = "问候", commit = "你好！" }
preset_keys.MyCopy = { label = "复制", send = "Control+c" }
```

常用内置事件包括 `Keyboard_symbols`、`Keyboard_number`、`Keyboard_clipboard`、`Keyboard_editor`、`Keyboard_default`、`Keyboard_switch`、`BackSpace`、`Return`、`space`、`Shift_L`。`.default` 表示返回默认键盘，`.next` 用于键盘切换。内置命令示例包括 `date`、`deploy`、`commit`、`add_phrase`、`filter`、`gpt`、`run`；参数格式应参照内置主题中同类事件，不宜自行假定任意命令都可用。执行 Lua 脚本、网络请求或打开外部应用可能涉及隐私及设备操作，只使用可信主题。

### 3. 配色属性逐项参考

#### 3.1 全局与普通按键

| 属性 | 类型/单位 | 含义 |
|---|---|---|
| `name`、`author` | 字符串 | 配色名称、作者 |
| `background` | ARGB 或资源名 | 输入区域主背景 |
| `height` | dp | 输入界面的总高度，通常为键盘高度加候选栏高度 |
| `keyboard.height` | dp | 键盘主体高度，实际还受用户高度缩放影响 |
| `keyboard.background` | ARGB 或资源名 | 键盘主体背景 |
| `key.background` | ARGB 或资源名 | 普通按键背景 |
| `key.text_color` | ARGB | 主标签颜色 |
| `key.text_size` | dp 整数 | 主标签字号 |
| `key.font` | 字符串或数组 | 字体文件或字体集 |
| `key.corner_radius` | dp | 纯色背景圆角 |
| `key.stroke_color` | ARGB | 纯色背景描边颜色 |
| `key.stroke_width` | dp | 描边宽度，0 表示无描边 |
| `key.elevation` | dp | 阴影高度 |
| `key.shadow_color` | ARGB | 阴影颜色，着色效果依赖 Android 版本 |
| `key.gravity` | 字符串 | 主标签对齐，如 `center`、`top\|left` |
| `key.offset_x`、`key.offset_y` | dp | 标签水平、垂直偏移，正值向右、向下 |
| `key.padding` | 表 | 按键内容内边距 |
| `key.margins` | 表 | 按键外边距，影响背景之间的间隔 |

`padding` 与 `margins` 的字段均为 `left`、`top`、`right`、`bottom`，单位 dp。背景是图片时，不能假设数值背景的圆角、描边处理同样作用到图片。字体、背景和阴影也取决于具体组件是否调用相应读取方法。

```lua
key.gravity = "center"
key.offset_x = 0
key.offset_y = 2
key.padding = { left = 2, top = 2, right = 2, bottom = 2 }
key.margins = { left = 2, top = 2, right = 2, bottom = 3 }
```

#### 3.2 按下状态、动画与遮罩

| 属性（相对 `key.pressed`） | 含义 |
|---|---|
| `background` | 按下背景，可使用颜色或图片 |
| `text_color` | 按下文字颜色 |
| `corner_radius`、`stroke_width`、`stroke_color` | 按下背景为颜色时的形状与边框 |
| `scale_x`、`scale_y` | 宽高缩放倍数，1 为原尺寸，0.9 为缩小 10% |
| `translation_x`、`translation_y` | 按下时水平和垂直移动，dp |
| `translation_z` | 按下时 Z 轴位移，影响叠放和阴影 |
| `shadow_color` | 按下阴影颜色 |
| `mask` | 按下遮罩样式表 |

普通按键按下时不重新设置字号、字体、内外边距，因此不应配置 `pressed.text_size` 等作为普通按键按下效果。遮罩的正确路径为 `key.pressed.mask`，不是旧示例中的 `key.mask`。

```lua
key.pressed.mask = {
    show = true, background = 0x330000ff,
    width = 32, height = 32, corner_radius = 16,
    scale_x = 1.2, scale_y = 1.2,
    translation_x = 0, translation_y = 0, translation_z = 1,
}
```

遮罩宽高为 dp，未指定时使用匹配按键的布局尺寸；`show = false` 禁止创建可见遮罩。非键盘组件是否出现遮罩取决于其交互路径，不能只看是否创建 View。

#### 3.3 六种助记

| 键盘内容字段 | 配色样式路径 | 位置 |
|---|---|---|
| `hint_long` 或长按事件标签 | `key.long_click` | 可配置 gravity |
| `hint` | `key.hint` | 可配置 gravity |
| `hint_up` | `key.hint.up` | 顶部 |
| `hint_down` | `key.hint.down` | 底部 |
| `hint_left` | `key.hint.left` | 左侧 |
| `hint_right` | `key.hint.right` | 右侧 |

六种助记均支持 `show`、`text_color`、`text_size`、`font`、`offset_x`、`offset_y`、`pressed.text_color`。方向助记的位置由代码固定；必须存在相应方向样式表才会创建对应控件，缺少内容时也不会凭空生成标签。方向助记可按对应滑动事件标签回退，位置冲突时存在隐藏其他助记的逻辑。长按和单助记与四方向助记统一由 `mHints` / `mHintStyles` 管理按下颜色。

```lua
key.hint = { show = true, text_size = 10, text_color = 0xff666666, gravity = "bottom" }
key.hint.up = { show = true, offset_y = 1, pressed = { text_color = 0xffff0000 } }
key.hint.down = { show = true }
key.hint.left = { show = true }
key.hint.right = { show = true }
key.long_click = { show = true, gravity = "top|right", text_size = 10,
    pressed = { text_color = 0xff315da8 } }
```

正确的单助记按下颜色为 `key.hint.pressed.text_color`，长按为 `key.long_click.pressed.text_color`，不是 `key.pressed.hint.text_color` 或 `key.pressed.long_click.text_color`。助记是 TextView/ImageSpan，不支持独立背景、圆角、阴影及边框；图片助记按下时不会仅凭 TextView 的颜色变化重新着色。

#### 3.4 Preview 与弹出键盘

`key.preview` 是按键上方的临时提示，`popup` 是多按键选择面板，两者不同。Preview 由 `hasKey("preview")` 判断是否创建，移除实际样式表的该字段可关闭（注意继承与共享关系），不依赖 `preview.show`。

| Preview 属性 | 含义 |
|---|---|
| `width`、`height` | 提示框尺寸，dp |
| `background` | 背景颜色或图片 |
| `text_size`、`text_color` | 提示文字字号与颜色 |
| `show_raw_label` | 显示图标匹配前的原始文字标签，默认 `false`；开启后预览不替换为图标，按键本身仍按原规则显示 |
| `corner_radius`、`stroke_width`、`stroke_color` | 纯色背景形状 |
| `elevation`、`shadow_color` | 阴影 |
| `scale_x`、`scale_y` | 提示动画缩放 |

Preview 固定居中布局并悬浮定位，不是普通键盘中的一行；初始化未单独设置 `preview.font` 或 `preview.gravity`。事件中的 `preview` 可指定提示内容。工具栏和候选按钮即使复用 KeyView，也不因此保证具有键盘内的 Preview 行为。

在现有 `key.preview` 表中加入 `show_raw_label = true`，即可让普通按下、长按和滑动预览显示文字，字号、颜色、背景和动画仍使用原预览样式。主题统一设置可放在 `style_base.key.preview` 中，由开启 `style_inherit = true` 的配色继承；配色可用同名属性单独覆盖，显式设为 `false` 恢复图标预览。样式编辑器的“按键预览”节点也提供“显示原始标签”开关。

```lua
popup.column_count = 5
popup.background = 0xffeeeeee
popup.corner_radius = 8
popup.elevation = 8
popup.key.text_size = 18
popup.key.width = 10
popup.key.height = 15
```

`popup.key` 是弹出面板按键样式，宽高与普通 KeyView 的样式尺寸不能直接类比；建议以默认配置为起点，并结合实际面板验证。键盘按键 `popup = { "ā", "á", "ǎ", "à" }` 提供选择内容，触发方式还受软件长按弹出设置影响。

#### 3.5 声音、振动和重复触发

| 字段 | 类型 | 含义 |
|---|---|---|
| `long_click_time` | 毫秒 | 长按阈值，KeyStyle 默认 1000 |
| `repeat_click_time` | 毫秒 | 重复事件间隔，默认 200 |
| `sound_enabled` | 布尔 | 开启声音 |
| `sound_effect` | 字符串 | 声音资源文件名 |
| `vibration_enabled` | 布尔 | 开启振动 |
| `vibration_effect` | 二维数组 | 时间序列及振幅序列，振幅限制 0–255 |

```lua
key.vibration_enabled = true
key.vibration_effect = { { 0, 18 }, { 0, 100 } }
key.long_click.vibration_enabled = true
-- key.sound_effect = "click.wav"  -- 需存在资源
-- key.sound_enabled = true
```

声音先查找配色目录，再查找主题 `sounds/`。振动波形的两个数组应等长且时间非负；自定义波形依赖 Android API 26 及设备支持。反馈是否触发还取决于具体事件和全局设置。

可在键盘或工具栏引用预设按键 `Vibration_switch`、`Sound_switch`，分别切换禁用震动、禁用音效；也可通过菜单按钮的“按键事件”选择这两个预设。对应运行时选项为 `_disable_vibration`、`_disable_sound`，设为 `true` 时禁用普通按键、长按和连发的反馈。恢复后沿用样式的 `vibration_enabled`、`sound_enabled` 设置。

主界面右上角菜单的“使用 Rime 状态管理”默认关闭。开启后，候选栏、注释、助记（含长按及四向滑动标签）、震动和音效的开关仅由 `_hide_candidate`、`_hide_comment`、`_hide_key_hint`、`_disable_vibration`、`_disable_sound` 决定，忽略相应样式的 `show`、`vibration_enabled`、`sound_enabled` 状态；仍使用样式的颜色、尺寸、图标、自定义音效及振动波形。缺少自定义音效或波形时使用系统反馈。关闭此选项后恢复样式控制，无需重新部署。

#### 3.6 特殊样式与继承

`space`、`enter`、`enter2`、`functional` 是命名样式，不是自动识别所有按键用途的开关。键盘可显式引用 `style = "enter"`。`Key` 未指定 style 时通常使用 click 字符串作为查找名称，找不到则回退到基础 key 样式。

```lua
number_key = table.clone(key)
number_key.background = 0xffedf3fc
number_key.text_size = 20
-- 在键盘中：{ click = "1", style = "number_key" }
```

`functional = key` 表示共享引用，改变任一表都会改变同一对象；`table.clone(key)` 创建副本，不应把它当作任何复杂对象都可无条件深复制的机制；Java `getKeyStyle(name, parent)` 还会为缺失字段设置继承。`pressed` 默认继承自身普通样式、方向助记继承 `hint`，`toolbar.key` 回退到全局 `key`，`toolbar.hide` 回退到 `toolbar.key`，`composition.key` 回退到全局 `key`。独立组件不一定继承路径的上一级；嵌套表也不一定逐字段合并。修改后重新加载，避免样式缓存保留旧值。

### 4. 输入区域及扩展面板

#### 4.1 横向候选栏

| 路径 | 作用 |
|---|---|
| `candidate.height` | 横向候选栏高度（dp） |
| `candidate.background` | 整体背景 |
| `candidate.text_size`、`text_color`、`font` | 候选正文样式 |
| `candidate.elevation`、`shadow_color` | 候选栏阴影 |
| `candidate.pressed.background`、`text_color` | 高亮候选背景和文字 |
| `candidate.comment.text_size`、`text_color`、`font` | 候选注释样式 |
| `candidate.comment.pressed.text_color` | 高亮注释颜色 |
| `candidate.key.text` | 更多候选按钮的文字或 PNG 图标名 |
| `candidate.key` | 更多按钮的普通外观与按下样式 |

候选项并不是普通键盘 KeyView，长按忘词也不是 `long_click` 助记样式；更多候选按钮不加载键盘助记。候选文字与注释的实际布局参考 `CandidateAdapter.java`，不要将 Composition 的窗口样式当成横向候选栏样式。

#### 4.2 工具栏

`toolbar` 控制背景、阴影等容器样式；`toolbar.key` 控制按钮，`toolbar.hide` 控制收起按钮，`toolbar.hide.text` 是标签；`toolbar.schema_switches` 控制是否显示方案开关；`toolbar.keys` 是有序按钮列表。

```lua
toolbar.schema_switches = true
toolbar.keys = {
    "Mode_switch", "Keyboard_clipboard",
    { label = "菜单", send = "Control+grave" },
    { click = "Keyboard_symbols", long_click = "Keyboard_symbols_ext", style = "functional" },
    { name = "ascii_mode", options = { "ascii_mode" }, states = { "中", "英" }, reset = 0 },
}
toolbar.hide.text = "bunny.png"
```

最后一个开关示例展示源码支持的 `options` / `states` / `name` / `reset` 表形式；具体开关应与方案中实际选项匹配。普通事件按钮、方案开关、收起按钮并不都具有完整 Key 的助记能力；完整事件表才可能加载对应助记。`toolbar.hide` 不支持键盘长按文字与方向助记。

##### 键盘菜单

键盘菜单的方案开关和自定义按钮共用 `menu.key` 卡片样式、`menu.column_count` 列数和 `menu.item_height` 高度。在样式编辑器的「菜单」节点可以设置「展开方案开关」，也可以在「管理按钮列表」中前移、后移项目。

- `menu.expand_schema_switches = true`（默认）时，当前方案的开关直接排入 `menu.keys` 的按钮网格。
- 设为 `false` 时，主页显示一个可排序的「方案开关」入口。点开后可在键盘内切换状态，再用返回键回到菜单。
- 手写 `menu.keys` 时，`{ schema_switch = "ascii_mode" }` 指定单个开关的位置，`{ schema_switch = true }` 指定其余开关或折叠入口的位置。省略后者时，菜单将它放在自定义按钮之前。

#### 4.3 展开候选、符号和剪贴板

| 样式路径 | 含义 |
|---|---|
| `candidate.expanded` | 展开候选面板背景及文字样式 |
| `candidate.expanded.pressed` | 高亮样式，内置示例包含 ripple_color |
| `candidate.expanded.comment` | 展开候选注释 |
| `candidate.expanded.key` | 面板功能按钮 |
| `candidate.expanded.filter_bar.show` | 笔画筛选栏是否显示 |
| `candidate.expanded.filter_bar.gravity` | 筛选栏方位 |
| `candidate.expanded.tool_bar.gravity`、`keys` | 工具栏方位及按钮顺序 |
| `symbol` | 符号面板整体样式 |
| `symbol.text` | 符号内容项样式 |
| `symbol.key` | 符号面板功能按钮 |
| `symbol.tab_bar` | 分类标签栏，含 gravity、indicator_color、height |
| `symbol.tool_bar` | 工具栏，含 gravity、keys、height |
| `clipboard` | 剪贴板整体样式 |
| `clipboard.item` | 剪贴板内容项样式及 padding |
| `clipboard.key` | 剪贴板功能按钮 |
| `clipboard.tab_bar`、`clipboard.tool_bar` | 分类标签与工具栏 |

`tab_bar.gravity` 常用 top/bottom；工具栏常用 left/top/right/bottom。工具栏内置标识 `hide`、`page_up`、`page_down` 与普通预设事件名称不同，由面板代码处理。不能对这些面板按钮套用普通按键全部助记属性。

#### 4.4 预编辑与 Composition

`preedit` 用于预编辑文字区域，可配置 `text_size`、`text_color`、`background`；`inline` 的四种嵌入模式为 `"none"`（不嵌入）、`"preview"`（候选预览）、`"composition"`（预编辑文字）、`"input"`（原始编码）。`"preedit"` 是 `"composition"` 的兼容别名，字符串 `"true"` 是 `"preview"` 的兼容别名。`composition` 节点则配置独立悬浮窗口。

| Composition 属性 | 含义 |
|---|---|
| `show` | 是否显示悬浮预编辑窗口 |
| `text_color`、`text_size` | 编码文字样式 |
| `background` | 窗口背景颜色或资源 |
| `position` | 窗口位置，如 fixed、left、right、left_up、right_up、bottom_left、bottom_right、top_left、top_right |
| `min_length` | 候选进入窗口的最小长度条件 |
| `max_length` | 候选换行长度条件 |
| `sticky_lines` | 固顶行相关布局设置 |
| `max_entries` | 最大候选条目数，-1 表示不限制 |
| `all_phrases` | 是否继续收集满足条件的词语 |
| `use_cursor` | 是否使用候选光标高亮 |
| `min_width`、`max_width`、`min_height`、`max_height` | 窗口尺寸限制，dp |
| `padding` | 四边内边距，dp |
| `line_spacing` | 附加行距，px |
| `line_spacing_multiplier` | 行距倍数 |
| `spacing` | 与预编辑区或边缘的距离 |
| `border`、`round_corner`、`elevation` | 内置窗口边框、圆角、阴影相关配置；具体效果以窗口实现为准 |
| `movable` | 字符串 true/false/once，控制窗口移动 |
| `pressed.text_color`、`pressed.background` | 高亮编码样式 |
| `key` | 窗口功能键文字样式 |
| `key.hint` | 候选序号样式 |
| `key.pressed.hint.text_color` | 高亮候选序号颜色（特殊路径） |
| `window` | 有序窗口组件表 |

窗口的候选正文和注释还复用全局 `candidate`、`candidate.pressed`、`candidate.comment`、`candidate.comment.pressed`。`composition.key.pressed.hint.text_color` 是 Composition 的专用读取方式，不能推广到普通键盘助记。

```lua
composition.window = {
    { start = "", move = "✎ ", ["end"] = "" },
    { start = "", composition = "%s", ["end"] = "", letter_spacing = 0 },
    { start = "\n", label = "%s.", candidate = "%s", comment = " %s", sep = " ", ["end"] = "" },
}
```

组件 `start` / `end` 是前后文本，`sep` 是条目分隔符，`composition` / `label` / `candidate` / `comment` 使用格式字符串，`move` 是拖动标记。源码还处理 `click`、`when`、`align` 等组件字段，复杂条件建议参考 `Composition.java` 中对应分支。整体配色预览只展示一个 Composition 候选是编辑器策略，并不会修改真正窗口的 `max_entries`。

### 5. 键盘自定义深入说明

#### 5.1 按键字段

| 字段 | 类型 | 含义 |
|---|---|---|
| `click` | 字符串或事件表 | 单击 |
| `long_click` | 同上 | 长按 |
| `swipe_up` / `swipe_down` | 同上 | 上滑 / 下滑 |
| `swipe_left` / `swipe_right` | 同上 | 左滑 / 右滑 |
| `combo` | 同上 | 组合事件 |
| `label` | 字符串 | 主标签覆盖 |
| `description` | 字符串 | 按键描述 |
| `hint` / `hint_long` | 字符串 | 单助记 / 长按助记 |
| `hint_up/down/left/right` | 字符串 | 对应方向助记（完整字段名分别为 hint_up 等） |
| `style` | 字符串 | 配色中的样式名称 |
| `ascii` | 字符串或表 | ASCII 模式事件，含 click 的表可定义独立 ASCII 按键 |
| `composing` | 字符串 | 组合输入状态下的事件 |
| `has_menu` | 字符串 | 存在候选菜单时的事件 |
| `paging` | 字符串 | 翻页状态下的事件 |
| `send_bindings` | 布尔 | 是否按绑定事件逻辑处理；未设置且无状态事件时为 false |
| `swipe_repeatable` | 布尔 | 滑动重复触发标志 |
| `popup` | 字符串数组 | 弹出键盘内容 |
| `commit` | 字符串 | 在未指定 click 时可作为直接上屏事件定义 |

布局字段 `width`、`height`、`grow`、`x`、`y` 的含义必须按布局区分。

```lua
{
    click = "a", label = "A", ascii = "A",
    long_click = "1", hint_long = "1",
    swipe_up = "MyCopy", hint_up = "复制",
    swipe_down = { commit = "@" }, hint_down = "@",
    swipe_left = "Left", hint_left = "←",
    swipe_right = "Right", hint_right = "→",
    style = "number_key",
}
```

这是单个按键表，需放在对应布局数组中；`MyCopy`、`number_key` 需先在主题、配色中定义。标签和助记只负责显示，实际执行由事件决定。字符串事件可引用预设名、按键名或输入文本，复杂事件建议明确写成表。可视化编辑器支持从预设中选择或直接输入事件。

#### 5.2 三种通用布局及符号布局的差别

| 字段 | Row | Flexbox | Abs |
|---|---|---|---|
| 根配置 | rows | flex_box | keys |
| 尺寸单位 | 百分比 | dp | 百分比 |
| 行/容器 | 行表 keys | 嵌套行列或 keys | 无 |
| `key_width` / `key_height` | 支持 | 不读取 | 支持 |
| `width` / `height` | 行及按键 | 子容器及按键 | 按键 |
| `grow` | 不支持 | 支持 | 不支持 |
| `direction` | 不支持 | row/column | 不支持 |
| `x` / `y` | 不支持 | 不支持 | 支持 |
| `style` | 键盘、行、按键 | 键盘、容器、按键 | 键盘、按键 |

加载器按 `rows` → `flex_box` → `keys` → `key_maps` 的顺序判断布局，建议每个文件只定义一种。Row/Abs 的 `layout` 虽被读取，但当前按键坐标计算没有使用它。

**Row**：默认行高为总高度除以行数，默认键宽为总宽度除以首行按键数；`key_height`、`key_width` 可覆盖。每个按键优先自身 width/height，再行 width/height，再全局默认。行高控制下一行 Y 坐标；单键高度变化不自动改变下一行起点。行 `style` 只绘制行背景，不覆盖行内按键的样式。各行宽度合计可以不足 100%，超出则可能被裁切；无自动权重压缩。

```lua
name = "混合宽度"
key_width = 25
key_height = 50
rows = {
    { style = "number_row", width = 20, keys = {
        { click = "1" }, { click = "2" }, { click = "3" },
        { click = "BackSpace", width = 40, style = "functional" },
    } },
    { keys = {
        { click = "Keyboard_default" }, { click = "space", width = 50 },
        { click = "Return", style = "enter" },
    } },
}
```

**Flexbox**：默认 direction=row，默认 grow=1。父容器为 row 时，正数 width 固定主轴宽度并取消 grow；为 column 时，正数 height 固定主轴高度并取消 grow。另一轴不指定正数尺寸时填满。固定尺寸的项目不参与收缩，容器默认不换行。根 `flex_box` 的 width/height/grow 不通过子项 LayoutParams 生效；可配置 direction 和 style。

```lua
name = "数字编辑区"
flex_box = {
    direction = "row",
    { width = 60, direction = "column", keys = {
        { click = "Left" }, { click = "Right" },
    } },
    { grow = 2, direction = "column",
        { direction = "row", keys = { { click = "1" }, { click = "2" }, { click = "3" } } },
        { direction = "row", keys = { { click = "4" }, { click = "5" }, { click = "6" } } },
    },
    { grow = 1, direction = "column", keys = {
        { click = "BackSpace", style = "functional" }, { click = "Return", style = "enter" },
    } },
}
```

**Abs**：左上角为 (0,0)，右下角为 (100,100)。默认 x/y=0、key_width=20、key_height=10。实际像素坐标为总宽或总高乘以百分比再除以 100。重叠是允许的，数组顺序影响叠放，删除或插入不自动移动其他按键。注意不要让 x+width 或 y+height 超出预期画布。

**分类符号布局**：

```lua
name = "常用符号"
key_maps = {
    { name = "中文", keys = { "，", "。", "？", "！", "……" } },
    { name = "数学", keys = { "+", "−", "×", "÷", "=" } },
}
```

该格式由 `SymbolsKeyboardView` 创建分类标签及符号列表，样式来自 `symbol` 分组。目前通过源码编辑，不使用 Row/Flexbox/Abs 的按键结构编辑功能。

### 6. 资源、调试与源码索引

背景和 PNG 标签首先查找当前配色目录，其次主题 `images/`，最后公共 `images/`；字体采用对应的 `fonts/` 查找顺序。图标标签可写 `bunny` 或 `bunny.png`，`getSpan()` 会尝试加载 PNG 并依据颜色和字号生成 ImageSpan；找不到则显示文字。图片背景与图片标签的处理方式不同。请勿把 Android 应用首页的 VectorDrawable XML 当作 Lua 主题 PNG 标签直接使用。

修改配置后先保存补丁、重新加载主题或配色，再用实际键盘验证。若不生效，检查文件名与配置 ID、补丁是否有效、组件是否读取该属性、样式是否共享、方向助记是否定义、资源路径和事件名是否正确。Lua 配置通常不需要 Rime 重新部署；修改 Rime YAML 或词典才需要部署。不要把 API Key 或私人词典提交到公开仓库。

| 源码（相对 `java/com/osfans/trime/`） | 用途 |
|---|---|
| `theme/ThemeManager.java` | 主题、配色、键盘选择与服务配置 |
| `theme/Style.java`、`theme/KeyStyle.java` | 样式读取、单位转换、继承、图标与反馈 |
| `Key.java`、`Event.java` | 按键、状态、事件字段 |
| `keyboard/KeyView.java` | 主标签、mHints、按下状态、遮罩和 Preview |
| `keyboard/RowKeyboardView.java` | 行布局与行样式 |
| `keyboard/FlexboxKeyboardView.java` | 弹性布局 |
| `keyboard/AbsKeyboardView.java` | 绝对坐标布局 |
| `keyboard/SymbolsKeyboardView.java` | 分类符号布局 |
| `candidate/ToolbarView.java`、`candidate/CandidateView.java`、`candidate/CandidateAdapter.java` | 工具栏与横向候选栏 |
| `Composition.java` | 悬浮窗口组件及样式 |
| `editor/PaletteProperties.java`、`editor/PaletteCapabilities.java` | 可视化属性目录及过滤规则 |

内置示例位于 `assets/themes/default/main.lua`、`assets/themes/default/styles/light/main.lua` 及 `assets/themes/default/keyboards/`。标准 Android 工程通常在 `app/src/main/` 下包含上述目录。以实际渲染器为最终依据：内置配置中也可能残留历史字段，编辑器的模拟预览不能证明任意字段都在运行时生效。

## 内置编辑器

| 编辑器 | 功能 |
| --- | --- |
| 主题编辑器 | 基本信息、默认配色与键盘、AI/ASR、Preset keys 管理及 Lua 源码编辑 |
| 配色编辑器 | 按组件组织属性，HSV 调色板、透明度、数值滑动条、继承和共享关系管理、即时预览 |
| 键盘编辑器 | 三种布局可视化、加载当前配色与助记、行和容器属性、长按插入或删除按键、预设事件选择与手动输入 |
| 方案编辑器 | YAML 结构化编辑、属性中文说明、引擎组件管理、源码高亮、空白符及常用属性补全 |

可视化预览采用模拟渲染，复杂动态 Lua、运行时输入状态和部分布局效果可能与实际输入法有所差异。修改后请在实际输入环境测试。

## 独立补丁与源码合并

主题、配色及键盘的可视化修改默认保存为对应的 `.custom.lua` 文件。例如 `qwerty26.lua` 对应 `qwerty26.custom.lua`，`main.lua` 对应 `main.custom.lua`。

加载时先执行原始配置，再应用对应补丁；保存时重新计算最终差异，避免不断向原始源码追加历史修改。键盘的添加、删除和重排以最终结构为准。

更多菜单提供原始源码编辑、补丁源码编辑、清除补丁及合并补丁到源码。普通保存不会主动合并；合并操作需预览、确认和校验，并备份相关文件。对于无法安全合并的动态 Lua 结构，编辑器可能拒绝合并。

主题、样式源文件更新后仍会尝试加载旧补丁。同一份源码与补丁只自动提醒一次；编辑器顶部可选择“保留补丁，关闭提醒”。如显示异常，可选择“备份并清除补丁”，确认后立即保存并刷新当前外观，无需再点保存。备份位于原补丁同一目录，文件名以 `.editor.bak` 结尾。

补丁开头使用专用 Lua 注释区保存校验及提醒信息，与正文分开，不创建独立 `ver` 文件。例如（摘要为示意值）：

```lua
-- Trime patch info begin
-- format: 1
-- base-sha256: <最初绑定的源码 SHA-256>
-- notified: <当前源码 SHA-256>:<补丁正文 SHA-256>
-- confirmed: <当前源码 SHA-256>:<补丁正文 SHA-256>
-- Trime patch info end
-- 下方是补丁正文
```

`notified` 和 `confirmed` 仅在有对应状态时写入，分别表示已自动提醒、已在编辑器确认。正文校验排除整个信息区；关闭提醒只更新这几个固定字段，不修改正文，也不改变最初绑定的源码校验值。重启后状态仍有效，记录覆盖保存，不按版本累积。源码或补丁正文再次变化时会重新提醒，回退旧版本也可能再次提醒。旧版 `-- Trime editor base-sha256:` 注释及无信息头的手写补丁仍可读取，保存时写入新格式。键盘结构补丁和源码合并仍要求原始文件校验一致，关闭提醒不会放宽这些校验。

Lua 补丁由中文兔实现，与 Rime 原生 `.custom.yaml` 定制机制不同，不可混用。编辑和保存源码前建议备份整个主题或方案组。

## Rime 输入方案配置

中文兔的主题配置负责显示和交互，Rime 方案负责输入编码、词典、候选转换及选词等逻辑。将所需方案、词典和依赖文件放入对应 `schemas/<方案组>/`，通过管理方案启用，然后重新部署。

推荐使用 Rime 原生用户定制文件，避免直接修改上游方案。例如 `default.custom.yaml`：

```yaml
patch:
  menu/page_size: 7
```

方案专属修改可保存为 `<schema_id>.custom.yaml`。例如对已安装的朙月拼音配置 `luna_pinyin.custom.yaml`：

```yaml
patch:
  translator/enable_completion: true
```

配置是否生效取决于实际方案、组件及 librime 版本。更多字段说明、方案编写方式和补丁语法请参阅 Rime 官方文档。

## Rime 相关资源

| 项目 | 链接 |
| --- | --- |
| Rime GitHub 组织 | <https://github.com/rime> |
| Rime 官网 | <https://rime.im/> |
| librime 核心引擎 | <https://github.com/rime/librime> |
| Rime 社区及文档 | <https://github.com/rime/home> |
| 输入方案设计书 | <https://github.com/rime/home/wiki/RimeWithSchemata> |
| 定制指南 | <https://github.com/rime/home/wiki/CustomizationGuide> |
| 默认配置及基础资源 | <https://github.com/rime/rime-prelude> |
| 朙月拼音 | <https://github.com/rime/rime-luna-pinyin> |
| 双拼方案 | <https://github.com/rime/rime-double-pinyin> |
| 五笔方案 | <https://github.com/rime/rime-wubi> |
| Rime 配方管理工具 plum | <https://github.com/rime/plum> |
| librime-lua 扩展 | <https://github.com/hchunhui/librime-lua> |
| 同文输入法 | <https://github.com/osfans/trime> |

上述为相关上游项目及学习资料，不代表所有插件和方案均已内置或适配当前版本。

## 反馈与贡献

欢迎通过 [Issues](https://github.com/nirenr/trime2/issues) 提交问题、功能建议、主题与配色使用反馈。反馈问题时建议附上 Android 版本、软件版本、复现步骤、相关配置及错误日志，并移除 API Key、私人词典和个人输入内容。

## 致谢

感谢 Rime 社区、同文输入法及 LuaJ、AndroLua、TextWarrior 等相关项目的开发者与贡献者，以及所有参与输入方案、词典、主题和配色制作的用户。

开发者：**[nirenr](https://github.com/nirenr)**
