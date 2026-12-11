name = "五笔画"
author = "nirenr"
key_width = 25
key_height = 25
lock = true
-- 官方 stroke 编码：横 h、竖 s、撇 p、点捺 n、折 z。
rows = {
    {keys={
        {click="h",label="一",ascii="h"}, {click="s",label="丨",ascii="s"},
        {click="p",label="丿",ascii="p"}, {click="BackSpace",style="functional"},
    }},
    {keys={
        {click="n",label="丶",ascii="n"}, {click="z",label="乙",ascii="z"},
        {click="`",label="拼音",style="functional"}, {click="Return",style="enter"},
    }},
    {keys={
        {click="1",width=20}, {click="2",width=20}, {click="3",width=20},
        {click="4",width=20}, {click="5",width=20},
    }},
    {keys={
        {click="Keyboard_symbols",long_click="F4",style="functional",width=15},
        {click="Keyboard_number",style="functional",width=15},
        {click="，",ascii=",",width=10},
        {click="space",label="schema_name",width=30},
        {click="。",ascii=".",width=10}, {click="Mode_switch",style="functional",width=20},
    }},
}
