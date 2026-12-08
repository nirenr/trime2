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
        public final String nextLabel;
        Option(int index,String label,String name,String nextLabel){this.index=index;this.label=label;this.name=name;this.nextLabel=nextLabel;}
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
        if(configured!=null)for(int i=0;i<configured.size();i++){
            RimeSchema.Switch item=configured.get(i);
            if(MenuSwitches.visible(item))options.add(new Option(i,MenuSwitches.label(item,read),item.getName(),MenuSwitches.nextLabel(item,read)));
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
