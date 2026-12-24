/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.data.userdict;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import com.osfans.trime.*;
import com.osfans.trime.core.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Runs against a separately installed APK and private fixture directories. */
public final class UserDictionaryInstrumentation extends Instrumentation {
    int checks; File root, user, shared; boolean started; Activity activity;
    void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    interface Step { void run() throws Exception; }
    void ui(Step step) { Throwable[] failure = {null}; runOnMainSync(() -> {try {step.run();} catch (Throwable e) {failure[0] = e;}}); if (failure[0] != null) throw new AssertionError(failure[0]); }
    Object call(String name, Class<?>[] types, Object... args) throws Exception {
        Method m = Rime.class.getDeclaredMethod(name, types); m.setAccessible(true);
        try {return m.invoke(null, args);} catch (InvocationTargetException e) {throw new RuntimeException(e.getCause());}
    }
    void set(Object target, Class<?> type, String name, Object value) throws Exception { Field f = type.getDeclaredField(name); f.setAccessible(true); f.set(target, value); }
    Object get(Object target, String name) throws Exception { Field f = target.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(target); }
    void write(File f, String text) throws Exception { f.getParentFile().mkdirs(); try (OutputStream out = new FileOutputStream(f)) {out.write(text.getBytes(StandardCharsets.UTF_8));} }
    String schema(String id, String translators, String config) {
        return "schema:\n  schema_id: " + id + "\n  name: " + id + "\nengine:\n  processors: [ascii_composer, speller, selector, express_editor]\n  segmentors: [abc_segmentor, fallback_segmentor]\n  translators: [" + translators + "]\nspeller:\n  alphabet: abcdefghijklmnopqrstuvwxyz\nmenu:\n  page_size: 5\n" + config;
    }
    void startup() throws Exception {
        check((Boolean) call("startupRimeForOperation", new Class[]{String.class,String.class,String.class,boolean.class,long.class,boolean.class}, shared.getAbsolutePath(),user.getAbsolutePath(),"test",false,0L,true), "fixture engine starts"); started = true;
    }
    Map<String,String> options() throws Exception {
        String[] rows = (String[]) call("getUserDictionaryOptions", new Class[]{}); Map<String,String> result = new LinkedHashMap<>();
        for (int i = 0; i < rows.length; i += 2) result.put(rows[i], rows[i+1]); return result;
    }
    boolean update(String name, String... rows) throws Exception { return (Boolean) call("updateUserDictionaryEntries", new Class[]{String.class,String[].class}, name, rows); }
    List<UserDictionaryDocument.Entry> entries(String name) throws Exception { return UserDictionaryDocument.fromNative((String[]) call("getUserDictionaryEntries",new Class[]{String.class},name)); }
    int count(String name, String code, String text) throws Exception { for (UserDictionaryDocument.Entry e : entries(name)) if (e.code.equals(code) && e.text.equals(text)) return e.count; return -1; }
    void snapshot(String name, String code, String text, int count) throws Exception {
        write(new File(user,"sync/remote/"+name+".userdb.txt"),"# Rime user dictionary\n#@/db_name\t"+name+"\n#@/db_type\tuserdb\n#@/user_id\tremote\n#@/tick\t8\n"+code+" \t"+text+"\tc="+count+" d=1 t=7\n");
    }
    void sync(long id, boolean success) throws Exception {
        check((Boolean)call("syncRimeUserDataForOperation", new Class[]{long.class},id),"sync starts");
        call("joinRimeMaintenance",new Class[]{});
        check((Integer)call("getRimeMaintenanceState",new Class[]{long.class},id)==(success?2:3),"sync terminal result: "+success);
    }
    void nativeChecks() throws Exception {
        root = new File(getTargetContext().getFilesDir(),"user-dictionary-test"); remove(root); user = new File(root,"user"); shared = new File(root,"shared"); shared.mkdirs();
        write(new File(user,"build/default.yaml"),"schema_list:\n  - schema: alpha\n");
        write(new File(user,"build/alpha.schema.yaml"),schema("alpha","table_translator, echo_translator","translator:\n  dictionary: base.extra\n"));
        write(new File(user,"build/beta.schema.yaml"),schema("beta","table_translator@en, table_translator@off, table_translator@stable","en:\n  dictionary: english\n  user_dict: en_user\noff:\n  dictionary: excluded\n  enable_user_dict: false\nstable:\n  dictionary: fixed\n  db_class: tabledb\n"));
        write(new File(user,"build/delta.schema.yaml"),schema("delta","script_translator","translator:\n  dictionary: base\n"));
        write(new File(user,"unused.schema.yaml"),schema("unused","table_translator","translator:\n  dictionary: unused\n"));
        write(new File(user,"source.schema.yaml"),schema("source","table_translator","translator:\n  __include: template:/translator\n"));
        write(new File(user,"template.yaml"),"translator:\n  dictionary: source\n");
        write(new File(user,"source.custom.yaml"),"patch:\n  translator/user_dict: patched\n");
        startup();
        Map<String,String> available = options();
        check(available.keySet().containsAll(Arrays.asList("base","en_user","unused","patched")),"discover shared, secondary and patched source dictionaries: "+available);
        check(available.get("base").contains("alpha") && available.get("base").contains("delta"),"shared dictionary lists both schemes");
        check(!available.containsKey("excluded") && !available.containsKey("fixed") && !available.containsKey("source"),"disabled, stable and prepatch names excluded");
        check(!new File(user,"build/source.schema.yaml").exists(),"dictionary discovery does not deploy source");
        check(!new File(user,"en_user.userdb").exists(),"secondary dictionary missing locally");
        check(Rime.selectRimeSchema("alpha"),"open translator sharing managed userdb");
        check(update("base","ni hao","用户你好😀","6","abc","零次词条","0"),"edit live shared userdb without lock conflict");
        check(count("base","ni hao","用户你好😀")==6 && count("base","abc","零次词条")==0,"multi-syllable and zero-count records retained");
        check(update("base","ni hao","用户你好😀","4") && count("base","ni hao","用户你好😀")==6,"lower frequency import keeps existing history");
        check(update("base","ni hao","用户你好😀","8") && update("base","ni hao","用户你好😀","8") && count("base","ni hao","用户你好😀")==8,"reimport is idempotent");
        check(!update("base","valid","不能部分保存","1","bad\tcode","非法","1") && count("base","valid","不能部分保存")==-1,"batch validates before writing");
        check(!update("../outside","abc","路径非法","1") && !update("absent","abc","未安装词库","1"),"unknown dictionary names rejected");
        check(update("base","ni hao","用户你好😀","-1","ni hao","改后词条😀","8"),"rename stored entry atomically");
        check(count("base","ni hao","用户你好😀")==-1 && count("base","ni hao","改后词条😀")==8,"old entry hidden, new entry saved");
        String constructed=UserDictionaryDocument.CONSTRUCTED_PREFIX+"zdcz";
        check(update("base",constructed,"自动造词","4") && count("base",constructed,"自动造词")==4,"constructed phrase prefix is managed");
        check(update("base",constructed,"自动造词","-1",constructed,"编辑造词","4") && count("base",constructed,"编辑造词")==4,"constructed entry retains internal prefix after editing");
        Rime.clearRimeComposition(); sync(8201,true); // No sync directory before this first run.
        File exported = new File(root,"native-export.txt");
        check(UserDictManager.exportUserDict("base",exported.getAbsolutePath())==3,"native levers exports managed database");
        UserDictionaryDocument document;
        try (InputStream in = new FileInputStream(exported)) {document = UserDictionaryDocument.read(in);}
        check(document.dictionary.equals("base") && document.entries.size()==3,"read native metadata and zero-count export");
        check(document.entries.stream().anyMatch(e->e.isConstructed()&&e.displayCode().equals("zdcz")),"native export preserves constructed prefix and readable code");
        snapshot("en_user","hello","远端英文词",7); snapshot("patched","source","远端源方案词",5);
        snapshot("unused","unused","未启用方案词",4); snapshot("ghost","ghost","未安装方案词",3);
        snapshot("cloud_beta","beta","远端云词",2); snapshot("cloud_ghost","ghost","未安装云词",3);
        check(!new File(user,"en_user.userdb").exists(),"pre-sync missing userdb regression fixture");
        sync(8202,true);
        check(count("en_user","hello","远端英文词")==7,"installed secondary scheme imports without local database");
        check(count("patched","source","远端源方案词")==5,"source include and patch name imported");
        check(count("unused","unused","未启用方案词")==4,"installed but unselected scheme imports");
        check(!new File(user,"ghost.userdb").exists() && !new File(user,"cloud_ghost.userdb").exists(),"uninstalled schemes are not imported");
        check(new File(user,"cloud_beta.userdb").isDirectory() && !options().containsKey("cloud_beta"),"cloud history sync remains supported and separate from user list");
        check(count("base","ni hao","改后词条😀")==8,"existing dictionary survives synchronization");
        sync(8203,true); check(count("en_user","hello","远端英文词")==7,"second sync does not increase frequency");
        Rime.exitRime(); started=false; startup();
        check(count("base","ni hao","改后词条😀")==8 && count("en_user","hello","远端英文词")==7,"managed and synchronized entries persist after restart");
        snapshot("unused","unused","有效数据",4);
        write(new File(user,"sync/remote/unused.userdb.txt"),"invalid snapshot\n");
        sync(8204,false); check(count("base","ni hao","改后词条😀")==8,"sync failure preserves unrelated valid dictionary");
        Rime.exitRime(); started=false;
    }
    void documentChecks() throws Exception {
        List<UserDictionaryDocument.Entry> rows = Arrays.asList(new UserDictionaryDocument.Entry("ni hao","你好😀",7),new UserDictionaryDocument.Entry("hash","#开头词",0),new UserDictionaryDocument.Entry(UserDictionaryDocument.CONSTRUCTED_PREFIX+"auto","造词",1));
        ByteArrayOutputStream out = new ByteArrayOutputStream(); new UserDictionaryDocument("base",rows).write(out);
        UserDictionaryDocument back = UserDictionaryDocument.read(new ByteArrayInputStream(out.toByteArray()));
        check(back.dictionary.equals("base") && back.entries.size()==3 && back.entries.get(1).text.equals("#开头词") && back.entries.get(1).count==0 && back.entries.get(2).isConstructed(),"TSV export roundtrip with Unicode, internal prefix and comments");
        back = UserDictionaryDocument.read(new ByteArrayInputStream("\ufeff# comment\r\n你好\tni hao\t1\r\n你好\tni hao\t9\r\n".getBytes(StandardCharsets.UTF_8)));
        check(back.entries.size()==1 && back.entries.get(0).count==9,"BOM CRLF and duplicate maximum merge");
        for (String invalid : new String[]{"bad line", "text\tcode\t-1", "text\tcode\t2147483648", "text\tbad\u0001code\t1"}) {
            boolean rejected=false; try {UserDictionaryDocument.read(new ByteArrayInputStream(invalid.getBytes(StandardCharsets.UTF_8)));} catch(IOException e) {rejected=e.getMessage().contains("第 1 行");}
            check(rejected,"bad import reports its line");
        }
    }
    static final class UiEngine extends Rime {
        List<UserDictionaryDocument.Entry> rows = new ArrayList<>(Arrays.asList(new UserDictionaryDocument.Entry("ni hao","用户你好",3),new UserDictionaryDocument.Entry("abc","English",0)));
        UiEngine(){super(()->{});}
        @Override public boolean isReady(){return true;}
        @Override public SchemaItem[] userDictionaries(String group){return new SchemaItem[]{new SchemaItem("base","共享方案")};}
        @Override public List<UserDictionaryDocument.Entry> userDictionaryEntries(String group,String dict){return new ArrayList<>(rows);}
        @Override public boolean editUserDictionary(String group,String dict,UserDictionaryDocument.Entry before,UserDictionaryDocument.Entry after){if(before!=null)rows.remove(before);if(after!=null)rows.add(after);return true;}
        @Override public boolean importUserDictionary(String group,String dict,List<UserDictionaryDocument.Entry> imported){rows.addAll(imported);return true;}
    }
    static final class UiService extends TrimeService {UiService(Context context){attachBaseContext(context);}}
    void presentation() throws Exception {
        UiEngine engine=new UiEngine();
        ui(()->{UiService service=new UiService(getTargetContext());set(service,TrimeService.class,"mRime",engine);set(null,TrimeService.class,"sInstance",service);});
        activity=startActivitySync(new Intent().setClassName(getTargetContext(),UserDictionaryActivity.class.getName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Thread.sleep(600);waitForIdleSync();
        AccessibilityNodeInfo compatibility=getUiAutomation().getRootInActiveWindow();
        if(compatibility!=null && "android".contentEquals(compatibility.getPackageName()) &&
                !compatibility.findAccessibilityNodeInfosByText("16 KB").isEmpty()) {
            for(AccessibilityNodeInfo button:compatibility.findAccessibilityNodeInfosByText("确定"))
                if(button.isClickable()){button.performAction(AccessibilityNodeInfo.ACTION_CLICK);break;}
            Thread.sleep(250);waitForIdleSync();
        }
        ui(()->{
            check(((List<?>)get(activity,"entries")).size()==2,"manager displays dictionary entries");
            ((EditText)get(activity,"search")).setText("NI HAO");
            check(((List<?>)get(activity,"shown")).size()==1,"search by syllable code ignores case");
            ((EditText)get(activity,"search")).setText("English");check(((List<?>)get(activity,"shown")).size()==1,"search by text");
            ((EditText)get(activity,"search")).setText("");
            ListView list=(ListView)get(activity,"list"); check(list.performItemClick(list.getChildAt(1),list.getHeaderViewsCount(),0),"card retains list item click");
        });
        AccessibilityNodeInfo node=null;
        for(int i=0;i<30;i++) {
            Thread.sleep(100); node=getUiAutomation().getRootInActiveWindow();
            if(node!=null&&!node.findAccessibilityNodeInfosByText("编辑词条").isEmpty())break;
        }
        if(node==null||node.findAccessibilityNodeInfosByText("编辑词条").isEmpty()) {
            android.graphics.Bitmap image=getUiAutomation().takeScreenshot();
            if(image!=null)try(OutputStream out=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),"user-dictionary-ui.png"))){image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}
        }
        check(node!=null&&!node.findAccessibilityNodeInfosByText("编辑词条").isEmpty(),"row opens edit dialog; active window="+node);
        for(AccessibilityNodeInfo cancel:node.findAccessibilityNodeInfosByText("取消"))if(cancel.isClickable()){cancel.performAction(AccessibilityNodeInfo.ACTION_CLICK);break;}
        ui(()->{
            Method save=activity.getClass().getDeclaredMethod("save",String.class,String.class,UserDictionaryDocument.Entry.class,UserDictionaryDocument.Entry.class);save.setAccessible(true);
            save.invoke(activity,Config.getUserDataDir(),"base",null,new UserDictionaryDocument.Entry("new","新用户词",1));
        });
        Thread.sleep(400);waitForIdleSync();check(engine.rows.size()==3,"save updates backend and reloads list");
        File export=new File(root,"ui-export.txt"); deliverDocument(32,export,"base");
        Thread.sleep(400);waitForIdleSync();
        try(InputStream in=new FileInputStream(export)){check(UserDictionaryDocument.read(in).entries.size()==3,"document export uses current dictionary");}
        File imported=new File(root,"ui-import.txt");write(imported,"# dictionary: base\n导入词\timport\t2\n");deliverDocument(31,imported,"base");
        Thread.sleep(400);waitForIdleSync();check(engine.rows.size()==4,"document import updates selected dictionary");
        write(imported,"# dictionary: other\n拒绝词\treject\t2\n");deliverDocument(31,imported,"base");
        Thread.sleep(300);waitForIdleSync();check(engine.rows.size()==4,"mismatched dictionary import leaves entries unchanged");
        ui(()->activity.finish());activity=null;
    }
    void deliverDocument(int request,File file,String dictionary) {
        ui(()->{set(activity,activity.getClass(),"pendingGroup",Config.getUserDataDir());set(activity,activity.getClass(),"pendingDictionary",dictionary);
            Method m=activity.getClass().getDeclaredMethod("onActivityResult",int.class,int.class,Intent.class);m.setAccessible(true);m.invoke(activity,request,Activity.RESULT_OK,new Intent().setData(android.net.Uri.fromFile(file)));});
    }
    void remove(File file){if(file==null||!file.exists())return;File[] children=file.listFiles();if(children!=null)for(File child:children)remove(child);file.delete();}
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();int code=Activity.RESULT_OK;try{documentChecks();nativeChecks();presentation();result.putString("stream","PASS "+checks+" user dictionary CRUD, TSV, shared database, scheme-aware sync and UI checks\n");}catch(Throwable e){code=Activity.RESULT_CANCELED;result.putString("stream","FAILED after "+checks+": "+android.util.Log.getStackTraceString(e));}finally{if(started)Rime.exitRime();if(activity!=null)ui(()->activity.finish());remove(root);}finish(code,result);}
}
