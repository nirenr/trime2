/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.editor;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.util.*;

/** Data-only bridge for Plum recipes; repository text is never evaluated as code. */
public final class OnlineRecipeYaml {
    private static final Gson JSON=new GsonBuilder().disableHtmlEscaping().create();
    private OnlineRecipeYaml(){}
    public static Object read(String source){return value(new SchemaDocument(source),null);}
    private static Object value(SchemaDocument d,SchemaDocument.Node input){
        SchemaDocument.Node n=input==null?d.root:input;
        switch(n.kind){
            case MAP:Map<String,Object> map=new LinkedHashMap<>();for(SchemaDocument.Node c:n.children)map.put(c.key,value(d,c));return map;
            case LIST:List<Object> list=new ArrayList<>();for(SchemaDocument.Node c:n.children)list.add(value(d,c));return list;
            case NULL:case EMPTY:return null;
            case BOOL:return Boolean.valueOf(n.value);
            case INT:case NUMBER:try{return new java.math.BigDecimal(n.value);}catch(NumberFormatException e){throw new IllegalArgumentException("配方数值格式不支持");}
            case STRING:return n.value;
            default:
                if(n.value!=null&&n.value.matches(">[-+]?")){
                    int start=d.source.indexOf('\n',n.valueEnd);if(start<0)return "";
                    StringBuilder text=new StringBuilder();for(String line:d.source.substring(start+1,n.end).split("\\r?\\n")){if(text.length()>0)text.append('\n');text.append(line.trim());}return text.toString();
                }
                throw new IllegalArgumentException("配方包含尚不支持的 YAML 结构");
        }
    }
    public static String render(Object data){return JSON.toJson(data);}
    /** Adapt only the schema metadata dependency list; leave engine/OpenCC rules verbatim. */
    public static String dependencies(String source,List<String> ids){
        for(String id:ids)if(!id.matches("[A-Za-z0-9_.-]+"))throw new IllegalArgumentException("方案依赖 ID 无效");
        java.util.regex.Matcher start=java.util.regex.Pattern.compile("(?m)^schema:[ \\t]*(?:#.*)?\\r?$").matcher(source);
        if(!start.find())throw new IllegalArgumentException("无法定位方案元数据");int begin=start.start(),end=source.length();
        java.util.regex.Matcher next=java.util.regex.Pattern.compile("(?m)^[^\\s#].*").matcher(source);if(next.find(start.end()+1))end=next.start();
        SchemaDocument document=new SchemaDocument(source.substring(begin,end));SchemaDocument.Node schema=document.root.child("schema");if(schema==null||schema.kind!=SchemaDocument.Kind.MAP)throw new IllegalArgumentException("方案元数据格式不支持");
        SchemaDocument.Node old=schema.child("dependencies");if(old!=null)document=new SchemaDocument(document.remove(old));
        document=new SchemaDocument(document.add(document.root.child("schema"),"dependencies","",SchemaDocument.Kind.LIST));
        for(String id:ids)document=new SchemaDocument(document.add(document.root.child("schema").child("dependencies"),"",id,SchemaDocument.Kind.STRING));
        return source.substring(0,begin)+document.source+source.substring(end);
    }
    /** Add a direct key in patch:, retaining unrelated upstream text and comments. */
    public static String patch(String source,String key,Object data){
        SchemaDocument d=new SchemaDocument(source.isEmpty()?"patch: {}\n":source);
        if(d.root.child("patch")==null)d=new SchemaDocument(d.add(d.root,"patch","",SchemaDocument.Kind.MAP));
        SchemaDocument.Node p=d.root.child("patch");if(p.kind!=SchemaDocument.Kind.MAP)throw new IllegalArgumentException("配方目标的 patch 不是映射");
        SchemaDocument.Node old=p.child(key);if(old!=null){d=new SchemaDocument(d.remove(old));p=d.root.child("patch");}
        // SchemaDocument parses a JSON value as a YAML flow value without reserializing the file.
        d=new SchemaDocument(d.add(p,key,"",SchemaDocument.Kind.STRING));
        SchemaDocument.Node node=d.root.child("patch").child(key);
        return d.source.substring(0,node.valueStart)+render(data)+d.source.substring(node.valueEnd);
    }
    /** Legacy patch_files entries are Rime __patch operations, in their original order. */
    public static String append(String source,Object operation){
        SchemaDocument d=new SchemaDocument(source);SchemaDocument.Node old=d.root.child("__patch");List<Object> operations=new ArrayList<>();
        if(old!=null){Object previous=value(d,old);if(previous instanceof List)operations.addAll((List<?>)previous);else if(previous!=null)operations.add(previous);}
        if(operation instanceof List)operations.addAll((List<?>)operation);else operations.add(operation);
        String text="__patch: "+render(operations)+d.newline;
        if(old!=null)return source.substring(0,old.start)+text+source.substring(old.end);
        int end=d.root.end;String before=source.substring(0,end);return before+(before.isEmpty()||before.endsWith("\n")?"":d.newline)+text+source.substring(end);
    }
}
