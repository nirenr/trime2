package com.osfans.trime.dialog;

import com.osfans.trime.Config;
import com.osfans.trime.TrimeService;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Existing schema groups, selected inside the keyboard area. */
public final class MenuGroupChoices {
    public static final class Item {
        public final String id,label;
        public final boolean selected;
        private Item(String id,boolean selected){this.id=id;label=displayName(id);this.selected=selected;}
    }
    private final String current=Config.getGroup();
    public final List<Item> items;
    public MenuGroupChoices(){
        List<Item> choices=new ArrayList<>();
        for(String id:Config.getGroups())if(directory(id)!=null)choices.add(new Item(id,id.equals(current)));
        OptionsDialog.LocaleComparator comparator=new OptionsDialog.LocaleComparator();
        choices.sort((a,b)->comparator.compare(a.label,b.label));
        items=Collections.unmodifiableList(choices);
    }
    public static String displayName(String id){return "default".equals(id)?"默认方案组":id;}
    private static File directory(String id){
        if(id==null||id.isEmpty()||id.equals(".")||id.equals("..")||id.contains("/")||id.contains("\\"))return null;
        try{
            File root=new File(Config.getDataDir(),"schemas").getCanonicalFile();
            File dir=new File(root,id).getCanonicalFile();
            return root.equals(dir.getParentFile())&&dir.isDirectory()?dir:null;
        }catch(IOException e){return null;}
    }
    public boolean apply(Item item,TrimeService service){
        if(!items.contains(item)||!current.equals(Config.getGroup())||directory(item.id)==null)return false;
        if(item.selected)return true;
        if(service==null||service.getRime()==null||!service.getRime().isReady())return false;
        Config.setGroup(item.id);
        // Match the existing schema-group dialog: restart with the selected user-data directory.
        service.restart();
        return true;
    }
}
