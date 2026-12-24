/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.editor;

import java.util.Locale;
import org.luaj.LuaValue;

/** Fixed runtime values offered by the style editor, without changing their saved type. */
final class PaletteChoices {
    private static final PaletteChoices POSITION = new PaletteChoices(
            new String[]{"fixed","bottom_left","bottom_right","top_left","top_right","left","right","left_up","right_up","drag"},
            new String[]{"键盘上方 · 默认固定","候选栏上方靠左","候选栏上方靠右","窗口顶部靠左","窗口顶部靠右","光标下方靠左","光标下方靠右","光标上方靠左","光标上方靠右","手动拖动定位"});
    private static final PaletteChoices INLINE = new PaletteChoices(
            new String[]{"none","preview","composition","input"},
            new String[]{"不嵌入","嵌入候选预览","嵌入预编辑文字","嵌入原始编码"});
    final String[] values, labels;
    private PaletteChoices(String[] values,String[] captions){
        this.values=values;labels=new String[values.length];
        for(int i=0;i<values.length;i++)labels[i]=captions[i]+"（"+values[i]+"）";
    }
    static PaletteChoices forPath(String path){
        return "composition.position".equals(path)?POSITION:"preedit.inline".equals(path)?INLINE:null;
    }
    int index(LuaValue current){
        if(current.type()!=LuaValue.TSTRING)return -1;
        String value=current.tojstring();
        if(this==POSITION)value=value.toLowerCase(Locale.ROOT);
        if(this==INLINE){if(value.equals("true"))value="preview";else if(value.equals("preedit"))value="composition";}
        for(int i=0;i<values.length;i++)if(values[i].equals(value))return i;
        return -1;
    }
    String display(LuaValue current){
        int selected=index(current);if(selected<0)return current.tojstring();
        String label=labels[selected];
        return current.tojstring().equals(values[selected])?label:label+" · 当前值："+current.tojstring();
    }
    String selectedValue(int selected,LuaValue previous){
        if(selected<0||selected>=values.length)throw new IllegalArgumentException("请选择一个内置值");
        // Opening and applying an unchanged alias must not silently rewrite the source.
        return index(previous)==selected?previous.tojstring():values[selected];
    }
}
