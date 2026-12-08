package com.osfans.trime.dialog;

import com.androlua.LuaApplication;
import com.osfans.trime.Config;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Lists installed resources without evaluating scripts or tool metadata. */
public final class MenuResourceChoices {
    public static final class Item {
        public final String name,label;
        public final File file,icon;
        private Item(String name,String label,File file,File icon){this.name=name;this.label=label;this.file=file;this.icon=icon;}
    }
    public final boolean tools;
    public final List<Item> items;
    private final String theme;
    private final File toolRoot;

    public MenuResourceChoices(boolean tools){
        this.tools=tools;theme=Config.getTheme();
        toolRoot=tools?new File(LuaApplication.getInstance().getLuaExtDir("tools")):null;
        Map<String,Item> found=new TreeMap<>();
        if(tools){
            File[] folders=toolRoot.listFiles();
            if(folders!=null)for(File folder:folders){
                File main=new File(folder,"main.lua");
                if(!folder.isDirectory()||folder.isHidden()||!main.isFile())continue;
                File icon=new File(folder,"icon.png");
                found.put(folder.getName(),new Item(folder.getName(),folder.getName(),main,icon.isFile()?icon:null));
            }
        }else{
            scripts(found,new File(Config.getScriptsDir()));
            // Match Config.getScriptsPath: a theme script overrides a public script.
            scripts(found,new File(Config.getThemeDir(theme),"scripts"));
            found.values().removeIf(item->!same(item.file,new File(Config.getScriptsPath(item.name))));
        }
        items=Collections.unmodifiableList(new ArrayList<>(found.values()));
    }
    private static void scripts(Map<String,Item> found,File folder){
        File[] files=folder.listFiles();if(files==null)return;
        for(File file:files){
            String name=file.getName();
            if(file.isHidden()||!file.isFile()||!name.endsWith(".lua"))continue;
            String label=name.substring(0,name.length()-4);
            if(!label.trim().isEmpty())found.put(name,new Item(name,label,file,null));
        }
    }
    public boolean isCurrent(Item item){
        if(!items.contains(item)||!item.file.isFile())return false;
        if(tools)return same(toolRoot,new File(LuaApplication.getInstance().getLuaExtDir("tools")));
        return theme.equals(Config.getTheme())&&same(item.file,new File(Config.getScriptsPath(item.name)));
    }
    private static boolean same(File a,File b){
        try{return a.getCanonicalFile().equals(b.getCanonicalFile());}catch(IOException error){return false;}
    }
}
