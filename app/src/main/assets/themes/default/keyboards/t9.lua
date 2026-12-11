name = "九宫拼音"
author = "nirenr"
key_width = 26
key_height = 25
lock = true
-- 数字编码方案：按键直接发送 2–9，不将字母串当作已提交文本。
rows = {
    {keys={
        {click="1",label="1",long_click="'"},
        {click="2",label="2 ABC"}, {click="3",label="3 DEF"},
        {click="BackSpace",style="functional",width=22},
    }},
    {keys={
        {click="4",label="4 GHI"}, {click="5",label="5 JKL"}, {click="6",label="6 MNO"},
        {click="Mode_switch",style="functional",width=22},
    }},
    {keys={
        {click="7",label="7 PQRS"}, {click="8",label="8 TUV"}, {click="9",label="9 WXYZ"},
        {click="Return",style="enter",width=22},
    }},
    {keys={
        {click="Keyboard_symbols",long_click="F4",style="functional",width=22},
        {click="，",ascii=",",width=13},
        {click="space",label="schema_name",long_click="0",width=30},
        {click="。",ascii=".",width=13},
        {click="Keyboard_number",style="functional",width=22},
    }},
}
