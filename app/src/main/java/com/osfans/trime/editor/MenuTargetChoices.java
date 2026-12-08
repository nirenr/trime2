package com.osfans.trime.editor;

import com.osfans.trime.Config;
import com.osfans.trime.core.Rime;
import com.osfans.trime.core.SchemaItem;
import com.osfans.trime.dialog.MenuAppearanceChoices;
import com.osfans.trime.dialog.MenuGroupChoices;
import java.io.File;
import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Installed targets, scoped to the theme currently being edited. */
final class MenuTargetChoices {
    static final class Item {
        final String id,label;
        Item(String id,String label){this.id=id;this.label=label;}
        String title(){return label.equals(id)?id:label+" ("+id+")";}
    }
    final List<Item> items;
    MenuTargetChoices(String kind,File theme,Rime rime){
        Map<String,Item> found=new TreeMap<>();
        if(kind.equals("switch_group")){
            for(String id:Config.getGroups())if(new File(Config.getDataDir(),"schemas/"+id).isDirectory())found.put(id,new Item(id,MenuGroupChoices.displayName(id)));
        }else if(kind.equals("switch_schema")){
            if(rime!=null&&rime.isReady()){
                SchemaItem[] schemes=rime.selectedSchemata();
                if(schemes!=null)for(SchemaItem item:schemes)if(item!=null)found.put(item.getId(),new Item(item.getId(),item.getName()));
            }
            if(found.isEmpty()){
                File folder=new File(Config.getUserDataDir());File[] files=folder.listFiles((dir,name)->name.endsWith(".schema.yaml"));
                if(files!=null)for(File file:files){
                    String id=file.getName().substring(0,file.getName().length()-12),label=id;
                    try(FileInputStream in=new FileInputStream(file);ByteArrayOutputStream out=new ByteArrayOutputStream()){
                        byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
                        SchemaDocument doc=new SchemaDocument(new String(out.toByteArray(),StandardCharsets.UTF_8));SchemaDocument.Node schema=doc.root.child("schema"),node=schema==null?null:schema.child("name");if(node!=null&&!node.value.isEmpty())label=node.value;
                    }catch(Exception ignored){}
                    found.put(id,new Item(id,label));
                }
            }
        }else if(kind.equals("switch_theme")){
            for(String id:Config.getThemes())found.put(id,new Item(id,MenuAppearanceChoices.resourceName(id,new File(Config.getThemeDir(id),"main.lua"),id)));
        }else if(kind.equals("switch_style")){
            File[] folders=new File(theme,"styles").listFiles();
            if(folders!=null)for(File folder:folders){File main=new File(folder,"main.lua");if(folder.isDirectory()&&main.isFile())found.put(folder.getName(),new Item(folder.getName(),MenuAppearanceChoices.resourceName(theme.getName(),main,folder.getName())));}
        }else if(kind.equals("switch_keyboard")){
            File[] files=new File(theme,"keyboards").listFiles((dir,name)->name.endsWith(".lua")&&!LuaPatchManager.isPatch(name));
            if(files!=null)for(File file:files)if(file.isFile()){
                String id=file.getName().substring(0,file.getName().length()-4);
                found.put(id,new Item(id,MenuAppearanceChoices.resourceName(theme.getName(),file,id)));
            }
        }
        List<Item> result=new ArrayList<>(found.values());Collator order=Collator.getInstance();result.sort((a,b)->{int c=order.compare(a.label,b.label);return c!=0?c:a.id.compareTo(b.id);});items=Collections.unmodifiableList(result);
    }
}
