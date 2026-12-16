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
    public static synchronized String read(File base) throws IOException {
        File patch=file(base),parked=new File(patch.getParentFile(),patch.getName()+".write.bak");
        if(parked.isFile()){
            if(patch.exists()){
                if(!parked.delete())throw new IOException("无法清理补丁写入备份："+parked);
            }else if(!parked.renameTo(patch))throw new IOException("无法恢复补丁："+parked);
        }
        return patch.exists()?readText(patch):"";
    }
    private static String readText(File path) throws IOException {
        try(InputStream in=new FileInputStream(path);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
            return new String(out.toByteArray(),StandardCharsets.UTF_8);
        }
    }
    public static void apply(Globals globals,LuaTable env,String patch) {
        String body=body(patch);
        if(!body.trim().isEmpty())globals.load(body,"@editor.custom.lua",env).call(env);
    }
    private static final String MANAGED_HEADER="-- Trime editor: managed sidecar; final differences from base\n";
    public static String body(String patch){return LuaPatchInfo.parse(patch).body;}
    /** Compare executable contents and the original binding, ignoring reminder bookkeeping. */
    public static boolean sameContent(String a,String b){
        if(a.equals(b))return true;
        try{
            LuaPatchInfo left=LuaPatchInfo.parse(a),right=LuaPatchInfo.parse(b);
            return left.body.equals(right.body)&&left.baseHash.equals(right.baseHash);
        }catch(IllegalArgumentException invalid){return false;}
    }
    /** Only editor-generated sidecars may be regenerated without an explicit source edit. */
    public static boolean isManaged(String patch){
        try{patch=body(patch);}catch(IllegalArgumentException invalid){return false;}
        return patch.startsWith(MANAGED_HEADER)||patch.startsWith(MANAGED_HEADER.replace("\n","\r\n"));
    }
    private static String fingerprint(String base) {
        try {byte[] bytes=MessageDigest.getInstance("SHA-256").digest(base.getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder();for(byte b:bytes)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    /** Remember the original source so later updates can be detected without discarding patches. */
    public static String bindToBase(String base,String delta){return new LuaPatchInfo(body(delta),fingerprint(base),"","").serialize();}
    public static boolean isBaseUpdated(String base,String patch){
        LuaPatchInfo info=LuaPatchInfo.parse(patch);
        return !info.body.trim().isEmpty()&&!info.baseHash.isEmpty()&&!info.baseHash.equals(fingerprint(base));
    }
    /** Notice identity must not change the patch's original-base compatibility guard. */
    public static String updateToken(String base,String patch){
        return isBaseUpdated(base,patch)?fingerprint(base)+":"+fingerprint(body(patch)):"";
    }
    public static String updateToken(File base)throws IOException{return updateToken(readText(base),read(base));}
    public static synchronized boolean isUpdateConfirmed(File base,String source,String patch)throws IOException{
        String token=updateToken(source,patch);String current=read(base);
        return !token.isEmpty()&&sameContent(current,patch)&&token.equals(LuaPatchInfo.parse(current).confirmed);
    }
    /** Returns true only when a new notice was persisted. No application code is evaluated here. */
    public static synchronized boolean recordUpdate(File base,String token,boolean confirmed)throws IOException{
        if(LuaPatchInfo.token(token).isEmpty())return false;
        String source=readText(base),current=read(base);
        if(!token.equals(updateToken(source,current)))throw new IOException("源码或补丁已变化，请重新打开后确认");
        LuaPatchInfo info=LuaPatchInfo.parse(current);
        if(token.equals(info.confirmed)||!confirmed&&token.equals(info.notified))return false;
        String next=new LuaPatchInfo(info.body,info.baseHash,token,confirmed?token:info.confirmed).serialize();
        replacePatch(base,source,current,next,false);
        return true;
    }
    /** Canonical save carries forward only reminder state that still matches the current body. */
    public static String prepareSave(String base,String patch,String latest){
        LuaPatchInfo next=LuaPatchInfo.parse(patch),saved;
        try{saved=LuaPatchInfo.parse(latest);}catch(IllegalArgumentException invalid){saved=new LuaPatchInfo("","","","");}
        if(next.body.trim().isEmpty())return "";
        String bound=next.baseHash.isEmpty()?fingerprint(base):next.baseHash;
        LuaPatchInfo info=new LuaPatchInfo(next.body,bound,"","");
        String token=updateToken(base,info.serialize());
        return new LuaPatchInfo(next.body,bound,token.equals(saved.notified)?token:"",token.equals(saved.confirmed)?token:"").serialize();
    }
    public static synchronized String savePatch(File base,String expectedBase,String expectedPatch,String patch)throws IOException{
        String latest=read(base);
        if(!readText(base).equals(expectedBase)||!sameContent(latest,expectedPatch))throw new IOException("源码或补丁已变化，请重新打开后保存");
        String saved=prepareSave(expectedBase,patch,latest);
        if(!latest.equals(saved))replacePatch(base,expectedBase,latest,saved,true);
        return saved;
    }
    /** Restore the old patch if replacement fails; read() also recovers an interrupted rename. */
    private static void replacePatch(File base,String expectedBase,String expectedPatch,String next,boolean backup)throws IOException{
        File target=file(base),parent=target.getParentFile();
        File parked=new File(parent,target.getName()+".write.bak"),tmp=File.createTempFile("patch-write-", ".tmp",parent);
        boolean moved=false,done=false;
        try{
            try(FileOutputStream out=new FileOutputStream(tmp)){out.write(next.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
            if(!readText(base).equals(expectedBase)||!read(base).equals(expectedPatch))throw new IOException("文件已变化，未写入补丁");
            if(backup&&target.exists())try(FileOutputStream out=new FileOutputStream(new File(parent,target.getName()+".editor.bak"))){
                out.write(expectedPatch.getBytes(StandardCharsets.UTF_8));out.getFD().sync();
            }
            if(parked.exists()&&!parked.delete())throw new IOException("无法清理补丁写入备份");
            // Deleting must not leave a recovery file that read() could resurrect.
            if(next.isEmpty()){
                if(target.exists()&&!target.delete())throw new IOException("无法移除补丁");
                done=true;return;
            }
            if(target.exists()){if(!target.renameTo(parked))throw new IOException("无法替换补丁");moved=true;}
            if(!tmp.renameTo(target))throw new IOException("无法保存补丁");
            done=true;
        }finally{
            tmp.delete();
            if(moved&&!done&&!parked.renameTo(target))throw new IOException("无法恢复补丁，备份位于："+parked);
            if(done)parked.delete();
        }
    }
    public static String updateMessage(String kind){return kind+"已更新，原有补丁已保留。如显示异常，可在编辑器中备份并清除补丁。";}
    /** A reset is immediate, but always leaves a recoverable copy of the exact disk patch. */
    public static synchronized File backupAndClear(File base,String expectedBase,String expectedPatch)throws IOException{
        String current=read(base);
        if(!readText(base).equals(expectedBase)||!sameContent(current,expectedPatch))
            throw new IOException("源码或补丁已变化，请重新打开后操作");
        File sidecar=file(base);
        if(!sidecar.exists())return null;
        File backup=File.createTempFile(sidecar.getName()+"-", ".editor.bak",sidecar.getParentFile());
        try(FileOutputStream out=new FileOutputStream(backup)){
            out.write(current.getBytes(StandardCharsets.UTF_8));out.getFD().sync();
        }
        if(!readText(base).equals(expectedBase)||!read(base).equals(current))
            throw new IOException("文件已变化，未清除补丁");
        if(!sidecar.delete())throw new IOException("无法清除补丁，备份位于："+backup.getAbsolutePath());
        return backup;
    }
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
        applyFileWithUpdate(globals,env,base,onUpdated==null?null:token->onUpdated.run());
    }
    /** Reports the exact source/patch pair that was successfully applied, without re-reading files. */
    public static void applyFileWithUpdate(Globals globals,LuaTable env,File base,java.util.function.Consumer<String> onUpdated) throws IOException {
        if(!base.isFile()||isPatch(base.getName()))return;
        String patch=read(base);
        String token="";
        if(!LuaPatchInfo.parse(patch).baseHash.isEmpty()){
            String source=readText(base);
            if(base.getName().equals("main.lua")){
                if(onUpdated!=null)token=updateToken(source,patch);
            }else verifyBase(source,patch);
        }
        apply(globals,env,patch);
        // A broken patch must not be reported as a successfully retained update.
        if(!token.isEmpty()&&onUpdated!=null)onUpdated.accept(token);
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
    static boolean identifier(String name){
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
    private static String fieldName(LuaValue key) {
        return key.type() == LuaValue.TSTRING && identifier(key.tojstring())
                ? key.tojstring() : "[" + literal(key) + "]";
    }
    static final int MAX_LITERAL_DEPTH = 6;
    private static final List<String> ACTION_FIELD_ORDER = Arrays.asList(
            "label", "icon", "click", "send", "command", "commit", "text", "option", "select",
            "toggle", "states", "state_icons", "options", "default_label", "label_auto", "icon_auto", "icon_default");

    private static int fieldOrder(LuaValue key) {
        int index = ACTION_FIELD_ORDER.indexOf(key.tojstring());
        return index < 0 ? ACTION_FIELD_ORDER.size() : index;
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
            private Set<LuaTable> shared;

            // Scan once, on the first new plain table. Aliases may originate in
            // another configuration branch, a table key or a metatable.
            private void findShared(LuaTable table, Set<LuaTable> visited) {
                if (!visited.add(table)) {
                    shared.add(table);
                    return;
                }
                for (LuaValue key : table.keys()) {
                    if (key.istable()) findShared(key.checktable(), visited);
                    LuaValue value = table.rawget(key);
                    if (value.istable()) findShared(value.checktable(), visited);
                }
                LuaValue meta = table.getmetatable();
                if (meta != null && meta.istable()) findShared(meta.checktable(), visited);
            }

            // Inline only a tree of fresh, unshared data. A failed attempt emits nothing,
            // so the normal writer can still preserve aliases, functions and inheritance.
            private String tableLiteral(LuaTable table, String indent, int depth) {
                if (depth > MAX_LITERAL_DEPTH || table.getClass() != LuaTable.class
                        || origins.containsKey(table) || !nil(table.getmetatable()).isnil()) return null;
                if (shared == null) {
                    shared = Collections.newSetFromMap(new IdentityHashMap<>());
                    findShared(root, Collections.newSetFromMap(new IdentityHashMap<>()));
                }
                if (shared.contains(table)) return null;

                State state = new State(table);
                List<LuaValue> keys = new ArrayList<>(state.entries.keySet());
                if (keys.isEmpty()) return "{}";
                // Keep record indices visible (keyboard rows, menu buttons, ...).
                // Only a dense scalar sequence can omit every index.
                boolean sequence = true;
                for (int i = 0; i < keys.size(); i++) {
                    LuaValue key = keys.get(i);
                    if (key.type() != LuaValue.TNUMBER || key.todouble() != i + 1
                            || !scalar(state.entries.get(key))) {
                        sequence = false;
                        break;
                    }
                }
                if (!sequence) keys.sort((a, b) -> Integer.compare(fieldOrder(a), fieldOrder(b)));
                List<String> fields = new ArrayList<>();
                for (LuaValue key : keys) {
                    if (!scalar(key)) return null;
                    LuaValue value = state.entries.get(key);
                    String text;
                    if (value.istable()) {
                        text = tableLiteral(value.checktable(), indent + "    ", depth + 1);
                        if (text == null) return null;
                    } else if (scalar(value)) {
                        text = readableLiteral(key, value);
                    } else {
                        return null;
                    }
                    fields.add(sequence ? text : fieldName(key) + " = " + text);
                }
                StringBuilder compact = new StringBuilder("{ ");
                for (String field : fields) {
                    if (compact.length() > 2) compact.append(", ");
                    compact.append(field);
                }
                compact.append(" }");
                if (compact.length() <= 76 && compact.indexOf("\n") < 0) return compact.toString();
                StringBuilder expanded = new StringBuilder("{\n");
                for (String field : fields) expanded.append(indent).append("    ").append(field).append(",\n");
                return expanded.append(indent).append('}').toString();
            }

            private String fieldValue(String label, LuaValue key, LuaValue value) {
                if (scalar(value)) return readableLiteral(key, value);
                if (value.istable()) {
                    LuaTable table = value.checktable();
                    String text = tableLiteral(table, "    ", 1);
                    if (text != null) {
                        seen.put(table, true);
                        return text;
                    }
                }
                return ref(value, index(label, key));
            }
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
                        fields.append("    ").append(fieldName(key)).append(" = ")
                                .append(fieldValue(label, key, v)).append(",\n");
                    }
                }
                if(fields.length()>0||removed.length()>0){
                    String section = label.equals("root") ? "基本属性" : label.replaceFirst("^root\\.", "");
                    if (label.equals("root.menu.keys")) section = "菜单按钮（menu.keys）";
                    writes.append("\n-- ").append(section).append('\n').append(removed);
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
