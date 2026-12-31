/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import android.content.Context;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import com.osfans.trime.Config;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/** Real dictionary learning checks in an isolated app/cache workspace only. */
public final class InputPrivacyInstrumentation {
    private static int checks;
    private static void check(boolean ok, String message) { checks++; if (!ok) throw new AssertionError(message); }
    private static Method method(String name, Class<?>... types) throws Exception {
        Method m=Rime.class.getDeclaredMethod(name,types);m.setAccessible(true);return m;
    }
    private static void set(Object target, String field, Object value) throws Exception {
        Field f=Rime.class.getDeclaredField(field);f.setAccessible(true);f.set(target,value);
    }
    private static void put(File root, String name, String text) throws Exception {
        Files.write(new File(root,name).toPath(),text.getBytes(StandardCharsets.UTF_8));
    }
    private static String[] rows(String dictionary) throws Exception {
        return (String[])method("getUserDictionaryEntries",String.class).invoke(null,dictionary);
    }
    private static boolean contains(String dictionary, String word) throws Exception {
        String[] entries=rows(dictionary);for(int i=0;i<entries.length;i+=3)if(entries[i+1].equals(word))return true;return false;
    }
    private static void choose(String code, String word) {
        Rime.clearRimeComposition();Rime.simulateRimeKeySequence(code);
        CandidateItem[] items=Rime.getRimeCandidates(0,40);int found=-1;
        for(int i=0;i<items.length;i++)if(items[i].getText().equals(word)){found=i;break;}
        check(found>=0,"candidate available: "+word+" for "+code);
        check(Rime.selectRimeCandidate(found),"candidate commits: "+word);
        if(!Rime.getRimeRawInput().isEmpty())Rime.commitRimeComposition();
        Rime.getRimeCommit();
    }
    private static String schema(String id, String translator, String dictionary, String user) {
        return "schema: {schema_id: "+id+", name: "+id+", version: '1'}\n"
                +"engine:\n  processors: [speller, selector, express_editor]\n  segmentors: [abc_segmentor, fallback_segmentor]\n  translators: ["+translator+"]\n"
                +"speller:\n  alphabet: abcdefghijklmnopqrstuvwxyz\n  delimiter: \" '\"\n"
                +"translator:\n  dictionary: "+dictionary+"\n  user_dict: "+user+"\n  enable_user_dict: true\n  enable_sentence: true\n  enable_completion: false\n";
    }
    private static void types() {
        int text=InputType.TYPE_CLASS_TEXT, number=InputType.TYPE_CLASS_NUMBER;
        check(!InputPrivacy.disablesLearning(text,0),"ordinary text learns");
        check(!InputPrivacy.disablesLearning(text,EditorInfo.IME_ACTION_SEARCH),"ordinary browser search learns");
        check(InputPrivacy.disablesLearning(text,EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING),"browser incognito flag disables learning");
        check(InputPrivacy.disablesLearning(text,EditorInfo.IME_ACTION_SEND|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING),"privacy flag survives action bits");
        for(int variation:new int[]{InputType.TYPE_TEXT_VARIATION_PASSWORD,InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD})
            check(InputPrivacy.disablesLearning(text|variation,0),"password variation disables learning");
        check(InputPrivacy.disablesLearning(number|InputType.TYPE_NUMBER_VARIATION_PASSWORD,0),"numeric password disables learning");
        check(!InputPrivacy.disablesLearning(number,0),"ordinary number field is not a password");
        check(!InputPrivacy.disablesLearning(InputType.TYPE_CLASS_PHONE,0),"ordinary phone field");
        check(!InputPrivacy.disablesLearning(text|InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,0),"ordinary web input learns");
        check(InputPrivacy.disablesLearning(text|InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING),"private web input does not learn");
    }
    private static final class Engine extends Rime {
        boolean ready=true;Engine(){super(()->{});}
        @Override public boolean isReady(){return ready;}
    }
    public static int run(Context context) throws Exception {
        checks=0;types();
        check(context.getPackageName().equals("com.nirenr.round"),"isolated test package");
        File root=Files.createTempDirectory(context.getCacheDir().toPath(),"input-privacy-").toFile();
        File shared=new File(root,"shared"),user=new File(root,"user");shared.mkdir();user.mkdir();
        RimeDispatcher queue=new RimeDispatcher(new RimeDispatcher.RimeController(){public void nativeStartup(){}public void nativeFinalize(){}});
        Engine engine=null;boolean started=false;
        try {
            put(shared,"default.yaml","config_version: '1'\nswitcher:\n  hotkeys: [F4]\nschema_list:\n  - schema: privacy_script\n  - schema: privacy_other\n  - schema: privacy_table\n  - schema: privacy_secondary\n  - schema: privacy_disabled\n");
            put(shared,"privacy_words.dict.yaml","---\nname: privacy_words\nversion: '1'\nsort: by_weight\nuse_preset_vocabulary: false\n...\n一\tyi\t100\n二\ter\t100\n三\tsan\t100\n四\tsi\t100\n五\twu\t100\n六\tliu\t100\n");
            put(shared,"privacy_codes.dict.yaml","---\nname: privacy_codes\nversion: '1'\nsort: by_weight\nuse_preset_vocabulary: false\nencoder:\n  rules:\n    - length_equal: 2\n      formula: AaBa\n...\n甲\ta\t100\n乙\tb\t100\n丙\tc\t100\n");
            put(shared,"privacy_script.schema.yaml",schema("privacy_script","script_translator","privacy_words","privacy_user"));
            put(shared,"privacy_other.schema.yaml",schema("privacy_other","script_translator","privacy_words","privacy_user"));
            put(shared,"privacy_table.schema.yaml",schema("privacy_table","table_translator","privacy_codes","privacy_table_user")+"  enable_encoder: true\n  encode_commit_history: true\n  max_phrase_length: 2\n");
            put(shared,"privacy_secondary.schema.yaml",schema("privacy_secondary","script_translator@secondary","privacy_words","privacy_secondary_user").replace("translator:\n","secondary:\n"));
            put(shared,"privacy_disabled.schema.yaml",schema("privacy_disabled","script_translator","privacy_words","privacy_disabled_user").replace("enable_user_dict: true","enable_user_dict: false"));
            method("startupRimeForOperation",String.class,String.class,String.class,boolean.class,long.class,boolean.class)
                    .invoke(null,shared.getAbsolutePath(),user.getAbsolutePath(),"privacy-test",true,0L,false);started=true;
            method("joinRimeMaintenance").invoke(null);
            engine=new Engine();set(engine,"dispatcher",queue);queue.start();
            check(Rime.selectRimeSchema("privacy_script"),"select normal script scheme");
            engine.setEditorLearningDisabled(false);choose("yi","一");
            String[] before=rows("privacy_user");check(contains("privacy_user","一"),"ordinary selection learns");
            engine.setEditorLearningDisabled(true);choose("yi","一");choose("yier","一二");
            check(Arrays.equals(before,rows("privacy_user")),"private selection does not change existing frequency or learn new phrases");
            check(Rime.selectRimeSchema("privacy_other")&&Rime.getRimeOption("trime_no_learning"),"restriction survives scheme change");
            choose("san","三");check(!contains("privacy_user","三"),"scheme change cannot resume private learning");
            engine.setEditorLearningDisabled(false);choose("san","三");check(contains("privacy_user","三"),"normal editor restores learning");
            Rime.simulateRimeKeySequence("{F4}");check(".default".equals(Rime.getCurrentRimeSchema()),"open native switcher context");
            engine.setEditorLearningDisabled(true);Rime.simulateRimeKeySequence("{Escape}");
            check(Rime.getRimeOption("trime_no_learning"),"privacy updated under native switcher reaches the main engine");
            choose("liu","六");check(!contains("privacy_user","六"),"native switcher cannot bypass learning restriction");
            engine.setEditorLearningDisabled(false);
            Rime.setRimeOption("private_mode",true);engine.setEditorLearningDisabled(true);engine.setEditorLearningDisabled(false);
            check(Rime.getRimeOption("private_mode"),"editor restriction preserves user private_mode");
            choose("si","四");check(!contains("privacy_user","四"),"normal editor does not override manual no-learning setting");Rime.setRimeOption("private_mode",false);
            Rime.simulateRimeKeySequence("liu");engine.setEditorLearningDisabled(true);
            check(Rime.getRimeRawInput().isEmpty(),"entering private mode discards pending ordinary composition");
            Rime.simulateRimeKeySequence("wu");engine.setEditorLearningDisabled(false);
            check(Rime.getRimeRawInput().isEmpty(),"leaving private mode cannot carry private composition into normal learning");
            check(Rime.selectRimeSchema("privacy_secondary"),"select named secondary translator");engine.setEditorLearningDisabled(true);choose("er","二");
            check(!contains("privacy_secondary_user","二"),"named translator also obeys privacy");engine.setEditorLearningDisabled(false);choose("er","二");
            check(contains("privacy_secondary_user","二"),"named translator resumes learning normally");
            check(Rime.selectRimeSchema("privacy_table"),"select table scheme");engine.setEditorLearningDisabled(false);choose("a","甲");
            String[] tableBefore=rows("privacy_table_user");check(contains("privacy_table_user","甲"),"ordinary table selection learns");
            engine.setEditorLearningDisabled(true);choose("b","乙");
            check(Arrays.equals(tableBefore,rows("privacy_table_user")),"private table selection leaves dictionary unchanged");
            engine.setEditorLearningDisabled(false);choose("c","丙");check(!contains("privacy_table_user","乙丙"),"private history cannot become a cross-commit phrase");
            choose("a","甲");choose("c","丙");check(contains("privacy_table_user","甲丙"),"ordinary cross-commit phrase encoder still works");
            Config.setCloudHistory(true);engine.setCloudHistoryPrivate(false);engine.setEditorLearningDisabled(true);
            check(!Rime.getRimeOption("cloud_history_allowed"),"editor privacy blocks cloud history even when its preference is enabled");
            engine.setCloudHistoryPrivate(false);check(!Rime.getRimeOption("cloud_history_allowed"),"cloud history refresh cannot bypass editor privacy");
            engine.setEditorLearningDisabled(false);check(Rime.getRimeOption("cloud_history_allowed"),"normal editor restores allowed cloud history");
            check(Rime.selectRimeSchema("privacy_disabled"),"select scheme with learning disabled");engine.setEditorLearningDisabled(true);engine.setEditorLearningDisabled(false);choose("yi","一");
            check(!new File(user,"privacy_disabled_user.userdb").exists(),"normal editor does not enable a disabled user dictionary");
            engine.setEditorLearningDisabled(true);method("exitRimeForOperation").invoke(null);started=false;
            method("startupRimeForOperation",String.class,String.class,String.class,boolean.class,long.class,boolean.class)
                    .invoke(null,shared.getAbsolutePath(),user.getAbsolutePath(),"privacy-test",false,0L,true);started=true;
            method("readCurrentStatus").invoke(null);check(Rime.getRimeOption("trime_no_learning"),"reopening the workspace reapplies editor privacy");
        } finally {
            queue.stop();if(started)method("exitRimeForOperation").invoke(null);
            set(null,"editorLearningDisabled",true);set(null,"cloudHistoryPrivate",true);
            try(java.util.stream.Stream<java.nio.file.Path> paths=Files.walk(root.toPath())){
                for(java.nio.file.Path path:paths.sorted(java.util.Comparator.reverseOrder()).toArray(java.nio.file.Path[]::new))Files.delete(path);
            }
        }
        return checks;
    }
}
