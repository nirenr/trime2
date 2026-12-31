package com.osfans.trime.cloudtest;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.osfans.trime.*;
import com.osfans.trime.cloud.*;
import com.osfans.trime.core.*;
import com.osfans.trime.data.userdict.UserDictManager;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.lang.reflect.*;
import java.util.*;

public final class CloudHistoryInstrumentation extends Instrumentation {
    int checks; File root, user, shared; boolean started; Activity activity; String persistence;
    void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    interface Step{void run()throws Exception;}
    void ui(Step step)throws Exception{Throwable[] failure={null};runOnMainSync(()->{try{step.run();}catch(Throwable e){failure[0]=e;}});if(failure[0]!=null)throw new AssertionError(failure[0]);}
    Object call(String name,Class<?>[] types,Object...args)throws Exception{Method method=Rime.class.getDeclaredMethod(name,types);method.setAccessible(true);try{return method.invoke(null,args);}catch(InvocationTargetException e){throw new RuntimeException(e.getCause());}}
    void write(File file,String text)throws Exception{file.getParentFile().mkdirs();try(OutputStream out=new FileOutputStream(file)){out.write(text.getBytes(StandardCharsets.UTF_8));}}
    String schema(String id){return "schema:\n  schema_id: "+id+"\n  name: "+id+"\nengine:\n  processors: [ascii_composer, speller, selector, express_editor]\n  segmentors: [abc_segmentor, fallback_segmentor]\n  translators: [echo_translator]\n  filters: [uniquifier]\nspeller:\n  alphabet: abcdefghijklmnopqrstuvwxyz0123456789\n  delimiter: \"'\"\nmenu:\n  page_size: 5\n";}
    void startup()throws Exception{
        check((Boolean)call("startupRimeForOperation",new Class[]{String.class,String.class,String.class,boolean.class,long.class,boolean.class},shared.getAbsolutePath(),user.getAbsolutePath(),"test",false,0L,true),"compiled workspace starts");started=true;
        check(Rime.selectRimeSchema("alpha"),"select alpha");Rime.setRimeOption("cloud_history",true);Rime.setRimeOption("cloud_history_allowed",true);
    }
    boolean update(String schema,String...rows)throws Exception{return (Boolean)call("updateCloudHistoryEntries",new Class[]{String.class,String[].class},schema,rows);}
    List<CloudHistoryDocument.Entry> entries(String schema)throws Exception{return CloudHistoryDocument.fromNative((String[])call("getCloudHistoryEntries",new Class[]{String.class},schema));}
    int count(String schema,String code,String text)throws Exception{for(CloudHistoryDocument.Entry e:entries(schema))if(e.code.equals(code)&&e.text.equals(text))return e.count;return -1;}
    void input(String text){Rime.clearRimeComposition();for(char c:text.toCharArray())Rime.processRimeKey(c,0);}
    int candidate(String text){CandidateItem[] values=Rime.getRimeCandidates(0,40);for(int i=0;i<values.length;i++)if(values[i].getText().equals(text))return i;return -1;}
    void nativeChecks()throws Exception{
        root=new File(getTargetContext().getFilesDir(),"cloud-history-probe");remove(root);user=new File(root,"user");shared=new File(root,"shared");shared.mkdirs();
        write(new File(user,"build/default.yaml"),"schema_list:\n  - schema: alpha\n  - schema: beta\nmenu:\n  page_size: 5\n");
        write(new File(user,"build/alpha.schema.yaml"),schema("alpha"));write(new File(user,"build/beta.schema.yaml"),schema("beta"));
        startup();
        check(update("alpha","nihao","云端你好😀","0","12345","形码云词","0","ab cd","空格原码","2","nihaoma","较长编码","1"),"write raw and Unicode entries without table or prism");
        check(new File(user,"cloud_alpha.userdb").isDirectory(),"readable cloud_schema filename used immediately");
        check(count("alpha","nihao","云端你好😀")==1,"first selection count");
        check(update("alpha","nihao","云端你好😀","0"),"repeat selection");check(count("alpha","nihao","云端你好😀")==2,"selection learns once");
        check(update("alpha","nihao","云端你好😀","2"),"import existing row");check(count("alpha","nihao","云端你好😀")==2,"reimport idempotent");
        input("nihao");check(candidate("云端你好😀")>=0,"native translation contains cloud word");check(candidate("较长编码")<0,"exact match only");
        Rime.setRimeOption("cloud_history",false);check(candidate("云端你好😀")<0,"switch off immediately removes current candidates");
        Rime.setRimeOption("cloud_history",true);check(candidate("云端你好😀")>=0,"switch on immediately re-queries");
        Rime.setRimeOption("cloud_history_allowed",false);check(candidate("云端你好😀")<0,"private editor blocks history");
        Rime.selectRimeSchema("beta");Rime.selectRimeSchema("alpha");input("nihao");check(candidate("云端你好😀")<0,"privacy restriction survives schema switches");
        Rime.setRimeOption("cloud_history_allowed",true);check(candidate("云端你好😀")>=0,"ordinary editor restores history");
        int index=candidate("云端你好😀");Rime.selectRimeCandidate(index);Rime.commitRimeComposition();check(count("alpha","nihao","云端你好😀")==3,"selecting offline cloud word learns");
        input("12345");check(candidate("形码云词")>=0,"numeric shape code translates");
        check(Rime.selectRimeSchema("beta"),"select beta");Rime.setRimeOption("cloud_history_allowed",true);input("nihao");check(candidate("云端你好😀")<0,"schemas isolated");
        check(update("beta","nihao","另一方案","1"),"write beta");check(candidate("另一方案")>=0,"editing current dictionary refreshes composition");
        check(count("alpha","nihao","云端你好😀")==3,"alpha count unchanged");
        check(update("alpha","nihao","云端你好😀","-1","nihao","改后云词😀","3"),"edit transaction");check(count("alpha","nihao","云端你好😀")==-1&&count("alpha","nihao","改后云词😀")==3,"edit hides old and keeps new");
        check(!update("alpha","valid","不应写入","1","bad\tcode","invalid","1"),"invalid import rejected");check(count("alpha","valid","不应写入")==-1,"invalid import cannot partially write");
        check(update("中文方案","zz","非ASCII方案","1"),"non-ASCII schema id stored safely");
        check(new File(user,"cloud_中文方案.userdb").isDirectory(),"Chinese schema ID remains readable");
        List<String> ids=Arrays.asList((String[])call("getCloudHistorySchemas",new Class[]{}));check(ids.containsAll(Arrays.asList("alpha","beta","中文方案")),"dictionary discovery reverses safe filenames");
        ByteArrayOutputStream exported=new ByteArrayOutputStream();new CloudHistoryDocument("alpha",entries("alpha")).write(exported);
        CloudHistoryDocument restored=CloudHistoryDocument.read(new ByteArrayInputStream(exported.toByteArray()));check(restored.entries.size()==4,"readable export round trip");
        Rime.clearRimeComposition();
        check((Boolean)call("syncRimeUserDataForOperation",new Class[]{long.class},771L),"native userdb sync starts");
        call("joinRimeMaintenance",new Class[]{});check((Integer)call("getRimeMaintenanceState",new Class[]{long.class},771L)==2,"native userdb sync succeeds");
        String sync=(String)call("getRimeSyncDirectory",new Class[]{});File[] snapshots=new File(sync).listFiles((dir,name)->name.startsWith("cloud_")&&name.endsWith(".userdb.txt"));
        check(snapshots!=null&&snapshots.length==3,"all cloud dictionaries included in Rime synchronization");
        File tsv=new File(root,"native-export.txt");String name="cloud_alpha";
        check(UserDictManager.exportUserDict(name,tsv.getAbsolutePath())==4,"native userdb manager exports cloud entries");
        Rime.exitRime();started=false;startup();input("nihao");check(candidate("改后云词😀")>=0,"restarted engine retains words");
        check(count("alpha","12345","形码云词")==1,"numeric code persists");
        input("nihao");index=candidate("改后云词😀");check(index>=0,"candidate available for forget");check(Rime.forgetRimeCandidate(index),"native candidate forget accepted");check(count("alpha","nihao","改后云词😀")==-1,"candidate forget marks cloud word deleted");
        serviceRecording();
        Rime.exitRime();started=false;
    }
    static final class RecordingEngine extends Rime {
        RecordingEngine(){super(()->{});}
        @Override public boolean isReady(){return true;}
    }
    static final class RecordingService extends TrimeService {
        final android.view.inputmethod.EditorInfo editor=new android.view.inputmethod.EditorInfo();
        String committed="";
        RecordingService(Context context){attachBaseContext(context);editor.inputType=android.text.InputType.TYPE_CLASS_TEXT;}
        @Override public android.view.inputmethod.EditorInfo getCurrentInputEditorInfo(){return editor;}
        @Override public void commitTextAndClearComposition(CharSequence text){committed=text.toString();Rime.clearRimeComposition();}
    }
    void serviceRecording()throws Exception {
        final RecordingEngine engine=new RecordingEngine();
        RimeDispatcher dispatcher=new RimeDispatcher(new RimeDispatcher.RimeController(){public void nativeStartup(){}public void nativeFinalize(){}});
        set(engine,Rime.class,"dispatcher",dispatcher);dispatcher.start();
        final RecordingService[] services={null};ui(()->services[0]=new RecordingService(getTargetContext()));
        RecordingService service=services[0];
        set(service,TrimeService.class,"mRime",engine);set(service,TrimeService.class,"mInputSessionActive",true);set(service,TrimeService.class,"canCompose",true);set(null,TrimeService.class,"sInstance",service);
        Config.setCloudHistory(true);Config.setCloudInput(true);Config.setAiCloudInput(true);
        engine.setEditorLearningDisabled(false);engine.setCloudHistoryPrivate(false);
        try {
            input("pinyin");CloudInputSnapshot snapshot=engine.cloudInputSnapshot();
            service.pickCloudCandidate(snapshot.key,"普通云端选词");
            check(count("alpha","pinyin","普通云端选词")==1&&service.committed.equals("普通云端选词"),"actual normal cloud selection immediately records to native DB");
            input("ailocal");snapshot=engine.cloudInputSnapshot(true);
            set(service,TrimeService.class,"mAiCloudBackend",AiCloudInput.backendKey());
            set(service,TrimeService.class,"mAiCloudWords",Arrays.asList("ailocal"));
            service.pickAiCloudCandidate(snapshot.key,"ailocal");
            check(count("alpha","ailocal","ailocal")==1,"AI-ranked local candidate is also recorded");
            input("aiextra");snapshot=engine.cloudInputSnapshot(true);
            set(service,TrimeService.class,"mAiCloudWords",Arrays.asList("AI补充词"));
            service.pickAiCloudCandidate(snapshot.key,"AI补充词");
            check(count("alpha","aiextra","AI补充词")==1,"AI extra phrase records immediately");
            input("aiextra");snapshot=engine.cloudInputSnapshot(true);
            set(service,TrimeService.class,"mAiCloudWords",Arrays.asList("AI补充词"));
            service.pickAiCloudCandidate(snapshot.key,"AI补充词");
            check(count("alpha","aiextra","AI补充词")==2,"AI ranking an offline cloud word learns exactly once");
            Config.setCloudHistory(false);input("disabled");snapshot=engine.cloudInputSnapshot();
            service.pickCloudCandidate(snapshot.key,"不记录");check(count("alpha","disabled","不记录")==-1,"history switch off stops recording");
            Config.setCloudHistory(true);input("stale");snapshot=engine.cloudInputSnapshot();
            service.pickCloudCandidate("old-key","过期结果");check(count("alpha","stale","过期结果")==-1,"stale click never records");
            Rime.clearRimeComposition();
            write(new File(user,"cloud_partial_test.dict.yaml"),"---\nname: cloud_partial_test\nversion: '1'\nsort: by_weight\ncolumns: [text, code, weight]\nuse_preset_vocabulary: false\n...\n前\tab\t100\n后\tcd\t100\n");
            File partial=new File(user,"partial.schema.yaml");
            write(partial,schema("partial").replace("translators: [echo_translator]","translators: [script_translator, echo_translator]")+
                    "translator:\n  dictionary: cloud_partial_test\n  enable_user_dict: false\n  enable_sentence: true\n  enable_completion: false\n");
            check(Rime.deployRimeSchemaFile(partial.getAbsolutePath()),"compile small prefix-candidate test scheme");
            check(Rime.selectRimeSchema("partial"),"select prefix-candidate scheme");engine.setCloudHistoryPrivate(false);
            input("abx");snapshot=engine.cloudInputSnapshot(true);
            StringBuilder debug=new StringBuilder();for(CandidateItem item:Rime.getRimeCandidates(0,24))debug.append('[').append(item.getText()).append(']');
            check(candidate("前")>=0,"scheme supplies partial local candidate: raw="+snapshot.raw+" candidates="+debug);
            set(service,TrimeService.class,"mAiCloudWords",Arrays.asList("前"));
            service.pickAiCloudCandidate(snapshot.key,"前");
            check(count("partial","ab","前")==1&&count("partial","abx","前")==-1,"AI partial local choice records only its consumed code");
        } finally {dispatcher.stop();set(null,TrimeService.class,"sInstance",null);}
    }
    void persistenceCheck()throws Exception {
        root=new File(getTargetContext().getFilesDir(),"cloud-history-persistence");user=new File(root,"user");shared=new File(root,"shared");shared.mkdirs();
        if("write".equals(persistence)) {
            remove(root);shared.mkdirs();
            write(new File(user,"build/default.yaml"),"schema_list:\n  - schema: alpha\n");write(new File(user,"build/alpha.schema.yaml"),schema("alpha"));startup();
            check(update("alpha","persist","强制结束后云词😀","0"),"write before abrupt stop");
            // The test runner force-stops this process before starting the read
            // phase; deliberately skip native finalization and all cleanup.
            started=false;root=null;
        } else {
            startup();check(count("alpha","persist","强制结束后云词😀")==1,"word survives force-stop without graceful Rime shutdown");
            input("persist");check(candidate("强制结束后云词😀")>=0,"logged word translates after process restart");
        }
    }
    static final class UiEngine extends Rime{
        boolean updated;int reads;
        UiEngine(){super(()->{});}
        @Override public boolean isReady(){return true;}
        @Override public SchemaItem[] cloudHistorySchemas(String path){return new SchemaItem[]{new SchemaItem("demo","演示方案")};}
        @Override public List<CloudHistoryDocument.Entry> cloudHistoryEntries(String path,String schema){reads++;List<CloudHistoryDocument.Entry> rows=new ArrayList<>(Arrays.asList(new CloudHistoryDocument.Entry("nihao","你好",3),new CloudHistoryDocument.Entry("12345","云端词条",1)));if(updated)rows.add(new CloudHistoryDocument.Entry("new","刚保存的云词",1));return rows;}
        @Override public void refreshCloudHistoryOptions(){}
    }
    static final class UiService extends TrimeService{
        UiService(Context context){attachBaseContext(context);}
        @Override public void setCloudHistoryEnabled(boolean value){Config.setCloudHistory(value);}
        @Override public void setCloudInputEnabled(boolean value){Config.setCloudInput(value);}
        @Override public void setAiCloudInputEnabled(boolean value){Config.setAiCloudInput(value);}
    }
    void set(Object object,Class<?> type,String name,Object value)throws Exception{Field f=type.getDeclaredField(name);f.setAccessible(true);f.set(object,value);}
    List<View> views(View root){List<View> result=new ArrayList<>();result.add(root);if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++)result.addAll(views(((ViewGroup)root).getChildAt(i)));return result;}
    void presentation()throws Exception{
        UiEngine engine=new UiEngine();
        ui(()->{UiService service=new UiService(getTargetContext());set(service,TrimeService.class,"mRime",engine);set(null,TrimeService.class,"sInstance",service);Config.setCloudInput(false);Config.setAiCloudInput(false);Config.setCloudHistory(false);});
        activity=startActivitySync(new Intent().setClassName(getTargetContext(),"com.osfans.trime.cloud.CloudInputActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Thread.sleep(700);waitForIdleSync();
        android.graphics.Bitmap screenshot=getUiAutomation().takeScreenshot();
        if(screenshot!=null){try(OutputStream out=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),"cloud-history-settings.png"))){screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}screenshot.recycle();}
        ui(()->{
            List<View> all=views(activity.getWindow().getDecorView());int toggles=0;boolean rows=false;
            for(View view:all){if(view instanceof Switch){Switch control=(Switch)view;toggles++;control.setChecked(true);}if(view instanceof TextView&&((TextView)view).getText().toString().contains("云端词条"))rows=true;}
            check(toggles==3&&Config.isCloudInput()&&Config.isAiCloudInput()&&Config.isCloudHistory(),"all three settings independently toggle");check(rows,"dictionary entries rendered");
        });
        ui(()->{engine.updated=true;CloudHistoryUpdates.changed();});
        Thread.sleep(400);waitForIdleSync();
        ui(()->{
            java.lang.reflect.Field field=activity.getClass().getDeclaredField("entries");field.setAccessible(true);
            check(((List<?>)field.get(activity)).size()==3,"open settings page reloads immediately after a cloud-history save signal");
            for(View view:views(activity.getWindow().getDecorView()))if(view instanceof Button&&((Button)view).getText().toString().equals("新增")){view.performClick();break;}
        });
    }
    void remove(File file){if(file==null||!file.exists())return;File[] children=file.listFiles();if(children!=null)for(File child:children)remove(child);file.delete();}
    @Override public void onCreate(Bundle args){super.onCreate(args);persistence=args.getString("persistence","");start();}
    @Override public void onStart(){Bundle result=new Bundle();try{if(!persistence.isEmpty()){persistenceCheck();result.putString("stream","PASS persistence "+persistence+" "+checks+" checks\n");}else{CloudHistoryRegression.main(new String[0]);nativeChecks();presentation();result.putString("stream","PASS "+checks+" native LevelDB, translator, privacy, isolation, sync, persistence and settings checks\n");}finish(Activity.RESULT_OK,result);}catch(Throwable e){result.putString("stream","FAILED after "+checks+": "+android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,result);}finally{if(started)Rime.exitRime();remove(root);}}
}
