/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.editor;

import java.util.List;
import java.util.ArrayList;

/** Update only schema_list, preserving other upstream patch fields and comments. */
public final class OnlineSchemaSelection {
    public static String apply(String source,List<String> ids){
        if(ids.isEmpty())throw new IllegalArgumentException("请至少选择一个方案");
        for(String id:ids)if(!id.matches("[A-Za-z0-9_.-]+"))throw new IllegalArgumentException("方案 ID 无效");
        SchemaDocument d=new SchemaDocument(source.isEmpty()?"patch: {}\n":source);
        if(d.root.child("patch")==null)d=new SchemaDocument(d.add(d.root,"patch","",SchemaDocument.Kind.MAP));
        SchemaDocument.Node patch=d.root.child("patch");if(patch.kind!=SchemaDocument.Kind.MAP)throw new IllegalArgumentException("patch 不是可编辑的映射");
        List<String> keys=new ArrayList<>();for(SchemaDocument.Node node:patch.children)if(node.key.equals("schema_list")||node.key.startsWith("schema_list/"))keys.add(node.key);
        for(String key:keys){SchemaDocument.Node old=d.root.child("patch").child(key);d=new SchemaDocument(d.remove(old));}
        d=new SchemaDocument(d.add(d.root.child("patch"),"schema_list","",SchemaDocument.Kind.LIST));
        for(String id:ids){
            d=new SchemaDocument(d.add(d.root.child("patch").child("schema_list"),"","",SchemaDocument.Kind.MAP));
            SchemaDocument.Node list=d.root.child("patch").child("schema_list");
            d=new SchemaDocument(d.add(list.children.get(list.children.size()-1),"schema",id,SchemaDocument.Kind.STRING));
        }
        return d.source;
    }
}
