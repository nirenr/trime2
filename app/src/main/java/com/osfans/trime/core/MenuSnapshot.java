package com.osfans.trime.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Collection;
import java.util.function.Predicate;

/** UI data copied on rime-main while the session lock is held. */
public final class MenuSnapshot {
    public final String schemaId;
    public final String schemaName;
    public final List<SchemaItem> schemes;
    public final List<Option> switches;
    public final boolean smallMode,floatMode;
    public final Map<String,Boolean> options;
    public static final class Option {
        public final int index;
        public final String label;
        public final String name;
        public final String nextLabel, orderKey;
        public final List<String> states;
        public final int selected;

        public Option(int index, String orderKey, String name, List<String> states, int selected) {
            this.index = index;
            this.orderKey = orderKey;
            this.name = name;
            this.states = Collections.unmodifiableList(new ArrayList<>(states));
            this.selected = selected;
            label = states.get(selected);
            String next = states.get((selected + 1) % states.size());
            nextLabel = next.equals(label) ? "" : next;
        }
    }
    public static List<String> switchIds(List<Option> switches) {
        List<String> ids = new ArrayList<>(switches.size());
        for (Option option : switches) ids.add(option.orderKey);
        return ids;
    }
    public MenuSnapshot(String id,SchemaItem[] available,List<RimeSchema.Switch> configured,Predicate<String> read){
        this(id,available,configured,Collections.emptySet(),read);
    }
    public MenuSnapshot(String id,SchemaItem[] available,List<RimeSchema.Switch> configured,Collection<String> requested,Predicate<String> read){
        schemaId=id;smallMode=read.test("small_mode");floatMode=read.test("float_mode");
        Map<String,Boolean> copied=new LinkedHashMap<>();copied.put("small_mode",smallMode);copied.put("float_mode",floatMode);
        for(String name:requested)if(name!=null&&!name.isEmpty()&&!copied.containsKey(name))copied.put(name,read.test(name));
        options=Collections.unmodifiableMap(copied);
        ArrayList<SchemaItem> items=new ArrayList<>();String title=id;
        if(available!=null)for(SchemaItem item:available)if(item!=null){items.add(item);if(id.equals(item.getId()))title=item.getName();}
        schemaName=title;schemes=Collections.unmodifiableList(items);
        ArrayList<Option> options=new ArrayList<>();
        java.util.Set<String> usedKeys = new java.util.HashSet<>();
        if(configured!=null)for(int i=0;i<configured.size();i++){
            RimeSchema.Switch item=configured.get(i);
            if (!MenuSwitches.visible(item)) continue;
            boolean grouped = !item.getOptions().isEmpty();
            String key = grouped ? "options:" + item.getOptions().get(0) : item.getName();
            String unique = key;
            for (int n = 2; !usedKeys.add(unique); n++) unique = key + "#" + n;
            int count = grouped ? item.getOptions().size() : 2;
            List<String> labels = new ArrayList<>(count);
            for (int n = 0; n < count; n++) labels.add(MenuSwitches.labelAt(item, n));
            options.add(new Option(i, unique, item.getName(), labels, MenuSwitches.index(item, read)));
        }
        switches=Collections.unmodifiableList(options);
    }
    public Boolean mode(String toggle){
        if("small_mode".equals(toggle))return smallMode;
        if("float_mode".equals(toggle))return floatMode;
        return null;
    }
    public boolean option(String name){return Boolean.TRUE.equals(options.get(name));}
}
