package com.osfans.trime.keyboard;

import org.luaj.LuaTable;
import org.luaj.LuaValue;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Projects menu.keys onto the switches available in the current Rime schema. */
public final class MenuOrder {
    public static final class Slot {
        public final LuaValue entry;
        public final int sourceIndex, switchIndex;
        public final boolean group;

        private Slot(LuaValue entry, int sourceIndex, int switchIndex, boolean group) {
            this.entry = entry;
            this.sourceIndex = sourceIndex;
            this.switchIndex = switchIndex;
            this.group = group;
        }
    }

    private final List<Slot> all = new ArrayList<>();
    private final List<Slot> visible = new ArrayList<>();
    public List<Slot> items() { return Collections.unmodifiableList(visible); }

    private static LuaValue marker(LuaValue entry) {
        return entry.istable() ? entry.get("schema_switch") : LuaValue.NIL;
    }

    private static LuaTable entry(LuaValue marker) {
        LuaTable entry = new LuaTable();
        entry.set("schema_switch", marker);
        return entry;
    }

    public MenuOrder(LuaValue keys, List<String> switches, boolean expanded) {
        int count = keys.istable() ? keys.length() : 0;
        Set<String> pinned = new HashSet<>();
        int groupAt = 0;
        for (int i = 1; i <= count; i++) {
            LuaValue mark = marker(keys.get(i));
            if (mark == LuaValue.TRUE && groupAt == 0) groupAt = i;
            if (mark.type() == LuaValue.TSTRING) pinned.add(mark.tojstring());
        }
        Set<String> placed = new HashSet<>();
        for (int i = groupAt == 0 ? 0 : 1; i <= count; i++) {
            LuaValue key = i == 0 ? entry(LuaValue.TRUE) : keys.get(i);
            LuaValue mark = marker(key);
            if (i == groupAt) {
                add(new Slot(key, i, -1, true), !expanded);
                if (expanded) {
                    for (int s = 0; s < switches.size(); s++) {
                        String id = switches.get(s);
                        if (!pinned.contains(id))
                            add(new Slot(entry(LuaValue.valueOf(id)), 0, s, false), true);
                    }
                }
            } else if (mark.type() == LuaValue.TSTRING) {
                String id = mark.tojstring();
                int s = switches.indexOf(id);
                add(new Slot(key, i, s, false), expanded && s >= 0 && placed.add(id));
            } else if (mark != LuaValue.TRUE) {
                add(new Slot(key, i, -1, false), true);
            }
        }
    }

    private void add(Slot slot, boolean show) {
        all.add(slot);
        if (show) visible.add(slot);
    }

    /** Keep other schemas' positions and original Lua button objects when reordering. */
    public void move(LuaTable keys, int from, int to) {
        Slot first = visible.get(from - 1), second = visible.get(to - 1);
        if (first.sourceIndex > 0 && second.sourceIndex > 0) {
            keys.rawset(first.sourceIndex, second.entry);
            keys.rawset(second.sourceIndex, first.entry);
            return;
        }
        Collections.swap(all, all.indexOf(first), all.indexOf(second));
        int length = keys.length(), index = 0;
        for (Slot slot : all) keys.rawset(++index, slot.entry);
        while (length > index) keys.rawset(length--, LuaValue.NIL);
    }
}
