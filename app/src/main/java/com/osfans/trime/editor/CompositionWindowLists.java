package com.osfans.trime.editor;

import org.luaj.LuaTable;
import org.luaj.LuaValue;

/** Ordered, typed editor operations for composition.window's runtime component list. */
final class CompositionWindowLists {
    static final String PATH = "composition.window";
    static final String MOVE = "move";
    static final String PREEDIT = "composition";
    static final String CANDIDATES = "candidate";
    static final String BUTTON = "click";

    interface Edit { void apply(LuaTable list); }

    private CompositionWindowLists() {}

    static LuaValue configured(LuaValue root) { return new PaletteResolver(root).value(PATH); }

    static LuaTable read(LuaValue root) {
        LuaValue value = configured(root);
        return value.istable() ? value.checktable() : new LuaTable();
    }

    /** Match Composition.setWindow's first matching marker order. */
    static String type(LuaValue component) {
        if (!component.istable()) return "";
        if (!component.get(MOVE).isnil()) return MOVE;
        if (!component.get(PREEDIT).isnil()) return PREEDIT;
        if (!component.get(CANDIDATES).isnil()) return CANDIDATES;
        if (!component.get(BUTTON).isnil()) return BUTTON;
        return "";
    }

    static String title(String type) {
        switch (type) {
            case MOVE: return "光标手柄";
            case PREEDIT: return "预编辑文字";
            case CANDIDATES: return "候选列表";
            case BUTTON: return "点击按钮";
            default: return "未知组件";
        }
    }

    static LuaTable create(String type) {
        LuaTable component = new LuaTable();
        component.set("start", "");
        component.set("end", "");
        switch (type) {
            case MOVE:
                component.set(MOVE, "✎ ");
                break;
            case PREEDIT:
                component.set(PREEDIT, "%s");
                component.set("letter_spacing", 0);
                break;
            case CANDIDATES:
                component.set("start", "\n");
                component.set("label", "%s.");
                component.set(CANDIDATES, "%s");
                component.set("comment", " %s");
                component.set("sep", " ");
                break;
            case BUTTON:
                component.set(BUTTON, "Keyboard_default");
                break;
            default:
                throw new IllegalArgumentException("未知悬浮窗口组件类型");
        }
        return component;
    }

    static LuaTable copyComponent(LuaValue component) {
        if (!component.istable()) throw new IllegalArgumentException("组件数据不是 Lua table");
        LuaTable copy = new LuaTable();
        for (LuaValue key : component.checktable().keys()) copy.rawset(key, component.rawget(key));
        LuaValue meta = component.getmetatable();
        if (meta != null && !meta.isnil()) {
            if (!meta.istable()) throw new IllegalArgumentException("组件包含受保护的 Lua metatable");
            copy.setmetatable(meta);
        }
        return copy;
    }

    static void apply(LuaValue root, Edit edit) {
        PaletteResolver resolver = new PaletteResolver(root);
        LuaValue effective = resolver.value(PATH);
        if (!effective.isnil() && !effective.istable())
            throw new IllegalArgumentException("composition.window 不是 Lua table，请切换源码模式修复");
        LuaTable seed = copyList(effective);
        checkSequence(seed);

        String[] parts = PATH.split("\\.");
        LuaValue parent = root;
        boolean detached = false;
        String prefix = "";
        for (int i = 0; i < parts.length - 1; i++) {
            prefix = prefix.isEmpty() ? parts[i] : prefix + "." + parts[i];
            LuaValue own = parent.rawget(parts[i]);
            if (!own.isnil() && !own.istable())
                throw new IllegalArgumentException("样式路径不是 Lua table：" + parts[i]);
            if (own.isnil() || detached) {
                LuaValue inherited = own.isnil() ? resolver.value(prefix) : own;
                LuaTable local = copyTable(inherited);
                parent.rawset(parts[i], local);
                parent = local;
                detached = true;
            } else {
                parent = own.checktable();
            }
        }

        String field = parts[parts.length - 1];
        LuaValue own = parent.rawget(field);
        LuaTable list;
        if (!detached && own.istable()) {
            list = own.checktable();
        } else {
            list = seed;
            parent.rawset(field, list);
        }
        edit.apply(list);
        checkSequence(list);
    }

    static void insert(LuaTable list, int index, LuaTable component) {
        int count = list.length();
        if (index < 1 || index > count + 1) throw new IllegalArgumentException("组件位置已变化，请重试");
        for (int i = count; i >= index; i--) list.rawset(i + 1, list.rawget(i));
        list.rawset(index, copyComponent(component));
    }

    static void replace(LuaTable list, int index, LuaTable component) {
        checkIndex(list, index);
        list.rawset(index, copyComponent(component));
    }

    static void remove(LuaTable list, int index) {
        checkIndex(list, index);
        int count = list.length();
        for (int i = index; i < count; i++) list.rawset(i, list.rawget(i + 1));
        list.rawset(count, LuaValue.NIL);
    }

    static void swap(LuaTable list, int first, int second) {
        checkIndex(list, first);
        checkIndex(list, second);
        LuaValue value = list.rawget(first);
        list.rawset(first, list.rawget(second));
        list.rawset(second, value);
    }

    private static LuaTable copyList(LuaValue value) {
        LuaTable result = new LuaTable();
        if (!value.istable()) return result;
        for (LuaValue key : value.checktable().keys()) {
            LuaValue component = value.rawget(key);
            result.rawset(key, key.isint() && component.istable() ? copyComponent(component) : component);
        }
        LuaValue meta=value.getmetatable();if(meta!=null&&!meta.isnil()){if(!meta.istable())throw new IllegalArgumentException("组件列表包含受保护的 Lua metatable");result.setmetatable(meta);}
        return result;
    }

    private static LuaTable copyTable(LuaValue value) {
        LuaTable result = new LuaTable();
        if (!value.istable()) return result;
        for (LuaValue key : value.checktable().keys()) result.rawset(key, value.rawget(key));
        LuaValue meta = value.getmetatable();
        if (meta != null && meta.istable()) result.setmetatable(meta);
        return result;
    }

    private static void checkSequence(LuaTable list) {
        int count = list.length();
        for (int i = 1; i <= count; i++) {
            if (list.rawget(i).isnil()) throw new IllegalArgumentException("组件列表有空位，请切换源码模式修复");
        }
        for (LuaValue key : list.keys()) {
            if (key.isint() && key.toint() > count)
                throw new IllegalArgumentException("组件列表不是连续数组，请切换源码模式修复");
        }
    }

    private static void checkIndex(LuaTable list, int index) {
        if (index < 1 || index > list.length()) throw new IllegalArgumentException("组件位置已变化，请重试");
    }
}
