package com.osfans.trime.editor;

import org.luaj.Globals;
import org.luaj.LuaTable;
import org.luaj.LuaValue;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Sidecar patches are executed after the original chunk, in its actual environment. */
public final class LuaPatchManager {
    private LuaPatchManager() {}
    public static boolean isPatch(String name) { return name.endsWith(".custom.lua"); }
    public static File file(File base) {
        String name=base.getName();
        if(!name.endsWith(".lua")||isPatch(name)) throw new IllegalArgumentException("Not a base Lua file: "+base);
        return new File(base.getParentFile(),name.substring(0,name.length()-4)+".custom.lua");
    }
    public static String read(File base) throws IOException {
        File patch=file(base); return patch.exists()?readText(patch):"";
    }
    private static String readText(File path) throws IOException {
        try(InputStream in=new FileInputStream(path);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
            return new String(out.toByteArray(),StandardCharsets.UTF_8);
        }
    }
    public static void apply(Globals globals,LuaTable env,String patch) {
        if(!patch.trim().isEmpty())globals.load(patch,"@editor.custom.lua",env).call(env);
    }
    private static final String BASE_HEADER="-- Trime editor base-sha256: ";
    private static final String MANAGED_HEADER="-- Trime editor: managed sidecar; final differences from base\n";
    /** Only editor-generated sidecars may be regenerated without an explicit source edit. */
    public static boolean isManaged(String patch){
        if(patch.startsWith(BASE_HEADER)){int end=patch.indexOf('\n');patch=end<0?"":patch.substring(end+1);}
        return patch.startsWith(MANAGED_HEADER)||patch.startsWith(MANAGED_HEADER.replace("\n","\r\n"));
    }
    private static String fingerprint(String base) {
        try {byte[] bytes=MessageDigest.getInstance("SHA-256").digest(base.getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder();for(byte b:bytes)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    /** Remember the original source so updates can be reported before replaying appearance patches. */
    public static String bindToBase(String base,String delta){return delta.trim().isEmpty()?"":BASE_HEADER+fingerprint(base)+"\n"+delta;}
    public static boolean isBaseUpdated(String base,String patch){
        if(patch.startsWith(BASE_HEADER)){
            int end=patch.indexOf('\n');String expected=patch.substring(BASE_HEADER.length(),end<0?patch.length():end).trim();
            return !expected.equals(fingerprint(base));
        }
        return false;
    }
    public static String updateMessage(String kind){return kind+"已更新，如果显示异常请清理补丁。";}
    /** Source merging and keyboard array edits still require the exact original file. */
    public static void verifyBase(String base,String patch){
        if(isBaseUpdated(base,patch))throw new IllegalArgumentException("原始 Lua 文件已变化，请核对补丁或清除后重新编辑");
    }
    public static void applyChecked(Globals globals,LuaTable env,String base,String patch){verifyBase(base,patch);apply(globals,env,patch);}
    public static void applyFile(Globals globals,LuaTable env,File base) throws IOException {
        applyFile(globals,env,base,null);
    }
    /** Theme/style main.lua updates are advisory; keep trying the saved customization. */
    public static void applyFile(Globals globals,LuaTable env,File base,Runnable onUpdated) throws IOException {
        if(!base.isFile()||isPatch(base.getName()))return;
        String patch=read(base);
        if(patch.startsWith(BASE_HEADER)){
            String source=readText(base);
            if(base.getName().equals("main.lua")){
                if(isBaseUpdated(source,patch)&&onUpdated!=null)onUpdated.run();
            }else verifyBase(source,patch);
        }
        apply(globals,env,patch);
    }
    private static LuaValue nil(LuaValue v){return v==null?LuaValue.NIL:v;}
    private static boolean same(LuaValue a,LuaValue b){return nil(a).raweq(nil(b));}
    private static String literal(LuaValue v){
        if(v.isnil())return "nil";
        if(v.isboolean())return v.toboolean()?"true":"false";
        if(v.type()==LuaValue.TSTRING){
            String str=v.tojstring();StringBuilder s=new StringBuilder("\"");
            // Keep byte strings and the LuaJ fork's supplementary Unicode encoding exact.
            if(!v.raweq(LuaValue.valueOf(str))&&v instanceof org.luaj.LuaString){
                org.luaj.LuaString bytes=(org.luaj.LuaString)v;
                for(int i=0;i<bytes.m_length;i++)s.append(String.format(Locale.ROOT,"\\%03d",bytes.m_bytes[bytes.m_offset+i]&255));
            }else for(int i=0;i<str.length();i++){
                char c=str.charAt(i);if(c=='\\'||c=='\"')s.append('\\').append(c);
                else if(c=='\n')s.append("\\n");else if(c=='\r')s.append("\\r");else if(c=='\t')s.append("\\t");
                else if(c<32||c==127)s.append(String.format(Locale.ROOT,"\\%03d",(int)c));else s.append(c);
            }
            return s.append('"').toString();
        }
        if(v.isnumber()){double d=v.todouble();if(Double.isNaN(d))return "(0/0)";if(Double.isInfinite(d))return d>0?"(1/0)":"(-1/0)";return v.tojstring();}
        throw new IllegalArgumentException("补丁无法序列化新建的 "+v.typename()+"；请使用补丁源码模式");
    }
    private static boolean scalar(LuaValue v){return v.isnil()||v.isboolean()||v.type()==LuaValue.TSTRING||v.isnumber();}
    private static boolean identifier(String name){
        return name.matches("[A-Za-z_][A-Za-z0-9_]*")&&!Arrays.asList("and","break","case","catch","continue","default","defer","do","else","elseif","end","false","finally","for","function","goto","if","import","in","lambda","local","module","nil","not","or","repeat","return","switch","then","true","try","until","when","while").contains(name);
    }
    private static String index(String parent,LuaValue key){
        return key.type()==LuaValue.TSTRING&&identifier(key.tojstring())?parent+"."+key.tojstring():parent+"["+literal(key)+"]";
    }
    private static String readableLiteral(LuaValue key,LuaValue value){
        String name=key.type()==LuaValue.TSTRING?key.tojstring():"";
        if(value.type()==LuaValue.TNUMBER&&(name.equals("background")||name.equals("color")||name.endsWith("_color"))){
            double n=value.todouble();if(n>=0&&n<=0xffffffffL&&n==Math.rint(n))return String.format(Locale.ROOT,"0x%08X",(long)n);
        }
        return literal(value);
    }
    /** Capture original identities BEFORE executing edits. Array edits become final raw slots,
     * not replayed insert/remove operations. Existing objects (including functions) are referenced. */
    public static final class Snapshot {
        private final LuaTable root;
        private final IdentityHashMap<LuaValue,Origin> origins=new IdentityHashMap<>();
        private final IdentityHashMap<LuaTable,State> states=new IdentityHashMap<>();
        private final ArrayList<LuaTable> tables=new ArrayList<>();
        private static final class Origin {final LuaTable parent;final LuaValue key;final boolean meta;Origin(LuaTable p,LuaValue k,boolean m){parent=p;key=k;meta=m;}}
        private static final class State {
            final LinkedHashMap<LuaValue,LuaValue> entries=new LinkedHashMap<>();final LuaValue meta;
            State(LuaTable t){
                meta=nil(t.getmetatable());List<LuaValue> keys=new ArrayList<>(Arrays.asList(t.keys()));
                keys.sort((a,b)->{if(a.type()==LuaValue.TNUMBER&&b.type()==LuaValue.TNUMBER)return Double.compare(a.todouble(),b.todouble());if(a.type()!=b.type())return Integer.compare(a.type(),b.type());return a.tojstring().compareTo(b.tojstring());});
                for(LuaValue k:keys)entries.put(k,t.rawget(k));
            }
        }
        public Snapshot(LuaTable root){this.root=root;visit(root,new Origin(null,null,false));}
        private void visit(LuaValue value,Origin o){
            if(scalar(value)||origins.containsKey(value))return;
            origins.put(value,o);if(!value.istable())return;
            LuaTable t=value.checktable();State state=new State(t);states.put(t,state);tables.add(t);
            for(Map.Entry<LuaValue,LuaValue> e:state.entries.entrySet())if(scalar(e.getKey()))visit(e.getValue(),new Origin(t,e.getKey(),false));
            if(!state.meta.isnil())visit(state.meta,new Origin(t,null,true));
        }
        public String delta(){return new Writer().build();}
        private final class Writer {
            final IdentityHashMap<LuaValue,String> refs=new IdentityHashMap<>();
            final IdentityHashMap<LuaTable,Boolean> seen=new IdentityHashMap<>();
            final Set<String> names=new HashSet<>();
            final StringBuilder declarations=new StringBuilder(),writes=new StringBuilder(),metas=new StringBuilder();
            String originPath(LuaValue value){
                if(value==root)return "root";Origin o=origins.get(value);
                if(o==null)return "new_table";
                String parent=originPath(o.parent);return o.meta?"getmetatable("+parent+")":index(parent,o.key);
            }
            String ref(LuaValue v,String hint){
                if(scalar(v))return literal(v);
                if(v==root)return "root";
                String existing=refs.get(v);if(existing!=null)return existing;
                Origin o=origins.get(v);String expr;
                if(o!=null){String parent=ref(o.parent,originPath(o.parent));expr=o.meta?"getmetatable("+parent+")":"rawget("+parent+", "+literal(o.key)+")";}
                else if(v.istable())expr="{}";
                else throw new IllegalArgumentException("补丁无法安全保存新建的 "+v.typename());
                String path=o==null?hint:originPath(v);
                String base=path.replaceFirst("^root\\.?","").replaceAll("[^A-Za-z0-9_]","_");
                if(base.isEmpty())base="value";if(!identifier(base))base="value_"+base;if(base.length()>72)base=base.substring(0,72);
                String name=base;int suffix=2;while(!names.add(name))name=base+"_"+suffix++;
                String reference="objects."+name;refs.put(v,reference);
                declarations.append(reference).append(" = ").append(expr).append(" -- ").append(o==null?"新建：":"保留原对象：").append(path).append('\n');return reference;
            }
            void walk(LuaTable t,String path,String label,boolean direct){
                if(seen.put(t,true)!=null)return;
                State before=states.get(t),after=new State(t);
                StringBuilder fields=new StringBuilder(),removed=new StringBuilder();
                if(before!=null)for(Map.Entry<LuaValue,LuaValue> e:before.entries.entrySet())if(t.rawget(e.getKey()).isnil())removed.append("rawset(").append(path==null?ref(t,label):path).append(", ").append(literal(e.getKey())).append(", nil) -- 删除 ").append(index(label,e.getKey())).append('\n');
                for(Map.Entry<LuaValue,LuaValue> e:after.entries.entrySet()){
                    LuaValue key=e.getKey(),v=e.getValue();
                    if(before==null||!same(before.entries.get(key),v)){
                        String field=key.type()==LuaValue.TSTRING&&identifier(key.tojstring())?key.tojstring():"["+literal(key)+"]";
                        fields.append("    ").append(field).append(" = ").append(scalar(v)?readableLiteral(key,v):ref(v,index(label,key))).append(",\n");
                    }
                }
                if(fields.length()>0||removed.length()>0){
                    writes.append("\n-- ").append(label.equals("root")?"基本属性":label.replaceFirst("^root\\.","")).append('\n').append(removed);
                    if(fields.length()>0)writes.append("apply(").append(path==null?ref(t,label):path).append(", {\n").append(fields).append("})\n");
                }
                for(Map.Entry<LuaValue,LuaValue> e:after.entries.entrySet())if(e.getValue().istable()){
                    LuaValue value=e.getValue();String childLabel=index(label,e.getKey());
                    // Each parent slot has already been restored before walking its children.
                    // Custom Java-backed tables may override normal Lua indexing; capture them.
                    boolean childDirect=direct&&(t.getClass()==LuaTable.class||t.getClass()==Globals.class);
                    walk(value.checktable(),childDirect?index(path,e.getKey()):null,childLabel,childDirect);
                }
                if(!same(before==null?LuaValue.NIL:before.meta,after.meta))metas.append("setmetatable(").append(path==null?ref(t,label):path).append(", ").append(ref(after.meta,"getmetatable("+label+")")).append(") -- ").append(label).append('\n');
                if(after.meta.istable())walk(after.meta.checktable(),null,"getmetatable("+label+")",false);
            }
            String build(){
                walk(root,"root","root",true);if(writes.length()==0&&metas.length()==0)return "";
                return MANAGED_HEADER+"-- 仅保存相对原文件的修改；root 表示当前主题 / 样式配置。\nlocal root = ...\nlocal rawget, rawset, getmetatable, setmetatable, pairs = rawget, rawset, getmetatable, setmetatable, pairs\n\n-- 按节点写入修改，保留共享引用与继承关系。\nlocal function apply(target, changes)\n    for key, value in pairs(changes) do\n        rawset(target, key, value)\n    end\nend\n"
                    +(declarations.length()==0?"":"\n-- 先保留共享引用，再应用属性修改。\nlocal objects = {}\n"+declarations)
                    +writes+(metas.length()==0?"":"\n-- 最后恢复继承关系（元表）\n"+metas);
            }
        }
    }
}
