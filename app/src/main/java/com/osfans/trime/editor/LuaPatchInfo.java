package com.osfans.trime.editor;

import java.util.LinkedHashMap;
import java.util.Map;

/** A bounded, inert comment envelope. Metadata is never evaluated as Lua. */
final class LuaPatchInfo {
    static final String START="-- Trime patch info begin";
    static final String END="-- Trime patch info end";
    static final String LEGACY="-- Trime editor base-sha256: ";
    final String body,baseHash,notified,confirmed;

    LuaPatchInfo(String body,String baseHash,String notified,String confirmed){
        this.body=body;this.baseHash=baseHash;this.notified=token(notified);this.confirmed=token(confirmed);
    }
    static String token(String value){return value!=null&&value.matches("[0-9a-f]{64}:[0-9a-f]{64}")?value:"";}
    private static String hash(String value){
        if(!value.isEmpty()&&!value.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("补丁头部的源码校验值无效");
        return value;
    }
    static LuaPatchInfo parse(String patch){
        int offset=patch.startsWith("\ufeff")?1:0;
        String text=patch.substring(offset);
        int firstEnd=text.indexOf('\n');
        String first=(firstEnd<0?text:text.substring(0,firstEnd)).replace("\r","");
        if(first.equals(START)){
            Map<String,String> fields=new LinkedHashMap<>();int position=firstEnd+1;
            if(firstEnd<0)throw new IllegalArgumentException("补丁信息头未结束");
            while(position<=text.length()&&position<2048){
                int end=text.indexOf('\n',position),lineEnd=end<0?text.length():end;
                if(lineEnd>=2048)throw new IllegalArgumentException("补丁信息头过长");
                String line=text.substring(position,lineEnd);
                if(line.endsWith("\r"))line=line.substring(0,line.length()-1);
                if(line.equals(END)){
                    if(!"1".equals(fields.get("format")))throw new IllegalArgumentException("不支持的补丁信息格式");
                    for(String key:fields.keySet())if(!key.equals("format")&&!key.equals("base-sha256")&&!key.equals("notified")&&!key.equals("confirmed"))
                        throw new IllegalArgumentException("未知补丁信息字段："+key);
                    return new LuaPatchInfo(end<0?"":text.substring(end+1),hash(fields.getOrDefault("base-sha256","")),
                            fields.getOrDefault("notified",""),fields.getOrDefault("confirmed",""));
                }
                int colon=line.indexOf(':');
                if(!line.startsWith("-- ")||colon<4)throw new IllegalArgumentException("补丁信息头格式无效");
                String key=line.substring(3,colon).trim(),value=line.substring(colon+1).trim();
                if(fields.put(key,value)!=null)throw new IllegalArgumentException("重复补丁信息字段："+key);
                if(end<0)break;position=end+1;
            }
            throw new IllegalArgumentException("补丁信息头过长或未结束");
        }
        if(text.startsWith(LEGACY)){
            String expected=hash(first.substring(LEGACY.length()).trim());
            return new LuaPatchInfo(firstEnd<0?"":text.substring(firstEnd+1),expected,"","");
        }
        return new LuaPatchInfo(text,"","","");
    }
    String serialize(){
        if(body.trim().isEmpty())return "";
        return START+"\n-- format: 1\n-- base-sha256: "+baseHash
                +(notified.isEmpty()?"":"\n-- notified: "+notified)
                +(confirmed.isEmpty()?"":"\n-- confirmed: "+confirmed)+"\n"+END+"\n"+body;
    }
}
