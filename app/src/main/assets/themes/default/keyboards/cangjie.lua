name = "仓颉 / 速成"
author = "nirenr"
key_width = 10
key_height = 25
lock = true
-- 字根按标准仓颉位置排列；西文状态恢复字母。
rows = {
    { keys = {
        {click="q",label="手",ascii="q"}, {click="w",label="田",ascii="w"},
        {click="e",label="水",ascii="e"}, {click="r",label="口",ascii="r"},
        {click="t",label="廿",ascii="t"}, {click="y",label="卜",ascii="y"},
        {click="u",label="山",ascii="u"}, {click="i",label="戈",ascii="i"},
        {click="o",label="人",ascii="o"}, {click="p",label="心",ascii="p"},
    }},
    { keys = {
        {width=5}, {click="a",label="日",ascii="a"}, {click="s",label="尸",ascii="s"},
        {click="d",label="木",ascii="d"}, {click="f",label="火",ascii="f"},
        {click="g",label="土",ascii="g"}, {click="h",label="竹",ascii="h"},
        {click="j",label="十",ascii="j"}, {click="k",label="大",ascii="k"},
        {click="l",label="中",ascii="l"},
    }},
    { keys = {
        {click="Shift_L",style="functional",width=15},
        {click="z",label="符",ascii="z"}, {click="x",label="難",ascii="x"},
        {click="c",label="金",ascii="c"}, {click="v",label="女",ascii="v"},
        {click="b",label="月",ascii="b"}, {click="n",label="弓",ascii="n"},
        {click="m",label="一",ascii="m"}, {click="BackSpace",style="functional",width=15},
    }},
    { keys = {
        {click="Keyboard_symbols",long_click="F4",style="functional",width=15},
        {click="Keyboard_number",style="functional"},
        {click="，",ascii=",",long_click="`",hint_long="拼音"},
        {click="space",label="schema_name",width=30,long_click="VOICE_ASSIST",swipe_left="Left",swipe_right="Right"},
        {click="。",ascii="."}, {click="Mode_switch",style="functional"},
        {click="Return",style="enter",width=15},
    }},
}
