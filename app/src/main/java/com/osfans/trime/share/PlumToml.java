/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import java.io.IOException;
import java.util.*;

/** Bounded TOML data reader for recipe tables, arrays, inline tables and scalar values. */
final class PlumToml {
    private final String text;private int at,nodes;
    private PlumToml(String text)throws IOException{if(text.length()>512*1024)throw new IOException("东风破目录或配方过大");this.text=text.replaceFirst("^\\uFEFF","");}
    static Map<String,Object> read(String text)throws IOException{return new PlumToml(text).document();}
    private IOException error(String message){return new IOException(message+"（TOML 字符 "+at+"）");}
    private void ws(){while(at<text.length()){char c=text.charAt(at);if(Character.isWhitespace(c)){at++;continue;}if(c=='#'){while(at<text.length()&&text.charAt(at)!='\n')at++;continue;}break;}}
    private boolean take(char c){ws();if(at<text.length()&&text.charAt(at)==c){at++;return true;}return false;}
    private void expect(char c)throws IOException{if(!take(c))throw error("应为 "+c);}
    private Map<String,Object> document()throws IOException{
        Map<String,Object> root=new LinkedHashMap<>(),table=root;Set<String> tables=new HashSet<>();
        while(true){ws();if(at==text.length())return root;
            if(text.charAt(at)=='['){at++;boolean array=at<text.length()&&text.charAt(at)=='[';if(array)at++;
                List<String> path=keys();expect(']');if(array)expect(']');table=root;
                for(int i=0;i<path.size();i++){
                    String key=path.get(i);boolean last=i==path.size()-1;Object value=table.get(key);
                    if(last&&array){if(value==null){value=new ArrayList<>();table.put(key,value);}if(!(value instanceof List))throw error("表与数组冲突");Map<String,Object> entry=new LinkedHashMap<>();((List<Object>)value).add(entry);table=entry;}
                    else{if(value==null){value=new LinkedHashMap<String,Object>();table.put(key,value);}if(value instanceof List){List<?> list=(List<?>)value;if(list.isEmpty())throw error("空表数组");value=list.get(list.size()-1);}if(!(value instanceof Map))throw error("表路径冲突");table=(Map<String,Object>)value;}
                }
                if(!array&&!tables.add(String.join(".",path)+"@"+System.identityHashCode(table)))throw error("重复表");
            }else{List<String> path=keys();expect('=');put(table,path,value(0));}
            while(at<text.length()&&(text.charAt(at)==' '||text.charAt(at)=='\t'||text.charAt(at)=='\r'))at++;
            if(at<text.length()&&text.charAt(at)=='#')while(at<text.length()&&text.charAt(at)!='\n')at++;
            if(at<text.length()&&text.charAt(at)!='\n')throw error("行尾含不支持的内容");
        }
    }
    private List<String> keys()throws IOException{List<String> keys=new ArrayList<>();do{ws();if(at==text.length())throw error("缺少键");char c=text.charAt(at);String key;
        if(c=='\''||c=='"')key=string();else{int start=at;while(at<text.length()&&(Character.isLetterOrDigit(text.charAt(at))||text.charAt(at)=='_'||text.charAt(at)=='-'))at++;key=text.substring(start,at);}
        if(key.isEmpty())throw error("键无效");keys.add(key);if(keys.size()>32)throw error("表路径过深");
    }while(take('.'));return keys;}
    private void put(Map<String,Object> table,List<String> keys,Object value)throws IOException{
        for(int i=0;i<keys.size()-1;i++){String key=keys.get(i);Object child=table.get(key);if(child==null){child=new LinkedHashMap<String,Object>();table.put(key,child);}if(!(child instanceof Map))throw error("键路径冲突");table=(Map<String,Object>)child;}
        String key=keys.get(keys.size()-1);if(table.containsKey(key))throw error("重复键 "+key);table.put(key,value);
    }
    private Object value(int depth)throws IOException{
        if(depth>40||++nodes>12000)throw error("配方结构过大");ws();if(at==text.length())throw error("缺少值");char c=text.charAt(at);
        if(c=='"'||c=='\'')return string();
        if(c=='['){at++;List<Object> list=new ArrayList<>();if(take(']'))return list;do{list.add(value(depth+1));if(take(']'))return list;expect(',');}while(!take(']'));return list;}
        if(c=='{'){at++;Map<String,Object> map=new LinkedHashMap<>();if(take('}'))return map;do{List<String> key=keys();expect('=');put(map,key,value(depth+1));if(take('}'))return map;expect(',');}while(!take('}'));return map;}
        int start=at;while(at<text.length()&&!Character.isWhitespace(text.charAt(at))&&",]}#".indexOf(text.charAt(at))<0)at++;String token=text.substring(start,at);
        if(token.equals("true")||token.equals("false"))return Boolean.valueOf(token);
        if(token.matches("[-+]?[0-9]+(?:\\.[0-9]+)?"))return new java.math.BigDecimal(token);
        throw error("不支持的 TOML 值 "+token);
    }
    private String string()throws IOException{
        char quote=text.charAt(at++);boolean multiline=at+1<text.length()&&text.charAt(at)==quote&&text.charAt(at+1)==quote;
        if(multiline){at+=2;if(at<text.length()&&text.charAt(at)=='\r')at++;if(at<text.length()&&text.charAt(at)=='\n')at++;}
        StringBuilder out=new StringBuilder();while(at<text.length()){
            char c=text.charAt(at++);if(c==quote){if(!multiline)return out.toString();if(at+1<text.length()&&text.charAt(at)==quote&&text.charAt(at+1)==quote){at+=2;return out.toString();}}
            if(c=='\n'&&!multiline)throw error("字符串未闭合");
            if(c=='\\'&&quote=='"'){
                if(at==text.length())throw error("转义未完成");char esc=text.charAt(at++);
                switch(esc){case 'n':out.append('\n');break;case 'r':out.append('\r');break;case 't':out.append('\t');break;case 'b':out.append('\b');break;case 'f':out.append('\f');break;case '"':case '\\':out.append(esc);break;
                    case 'u':case 'U':int digits=esc=='u'?4:8;if(at+digits>text.length())throw error("Unicode 转义无效");try{int cp=Integer.parseInt(text.substring(at,at+digits),16);if(!Character.isValidCodePoint(cp)||(cp>=0xD800&&cp<=0xDFFF))throw error("Unicode 转义无效");out.appendCodePoint(cp);}catch(NumberFormatException e){throw error("Unicode 转义无效");}at+=digits;break;
                    case '\r':case '\n':if(!multiline)throw error("字符串换行无效");while(at<text.length()&&Character.isWhitespace(text.charAt(at)))at++;break;
                    default:throw error("不支持的转义");
                }
            }else out.append(c);
        }throw error("字符串未闭合");
    }
}
