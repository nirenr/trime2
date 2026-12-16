package com.osfans.trime.editor;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.luaj.Globals;
import org.luaj.LoadState;
import org.luaj.compiler.LuaC;
import org.luaj.lib.BaseLib;

/** Behavioral regressions for embedded patch metadata, notices, saving and merging. */
public final class LuaPatchNoticeRegression {
    private static final String OLD="value = 1\n", NEW="value = 3\n";
    private static int checks;
    private interface Action { void run() throws Exception; }
    private static void check(boolean condition,String description){
        checks++;if(!condition)throw new AssertionError(description);
    }
    private static void rejects(Class<? extends Exception> type,Action action,String description)throws Exception{
        try{action.run();}catch(Exception e){check(type.isInstance(e),description+" ("+e+")");return;}
        check(false,description);
    }
    private static void write(File file,String text)throws IOException{Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private static Globals evaluate(String source){
        Globals g=new Globals();g.load(new BaseLib());LoadState.install(g);LuaC.install(g);g.load(source,"test").call();return g;
    }
    private static File base(Path directory,String source,String patch)throws IOException{
        Files.createDirectories(directory);File base=directory.resolve("main.lua").toFile();
        write(base,source);write(LuaPatchManager.file(base),patch);return base;
    }
    private static String legacy(String patch){
        LuaPatchInfo info=LuaPatchInfo.parse(patch);return LuaPatchInfo.LEGACY+info.baseHash+"\n"+info.body;
    }
    private static void envelopes()throws Exception{
        String body="-- 保留手写注释\r\nvalue = 2\r\n",patch=LuaPatchManager.bindToBase(OLD,body);
        check(patch.startsWith(LuaPatchInfo.START+"\n"),"new metadata has a distinct comment header");
        check(LuaPatchManager.body(patch).equals(body),"body line endings and comments are unchanged");
        check(LuaPatchManager.body(legacy(patch)).equals(body),"legacy source hash is recognized");
        check(LuaPatchManager.sameContent(patch,legacy(patch)),"legacy and current headers have equal identity");
        check(LuaPatchManager.body(body).equals(body),"unbound handwritten patch is preserved");
        check(!LuaPatchManager.isBaseUpdated(NEW,body),"unbound patches have no invented compatibility guard");
        String crlf="\ufeff"+patch.substring(0,patch.indexOf(body)).replace("\n","\r\n")+body;
        check(LuaPatchManager.sameContent(patch,crlf),"BOM and CRLF headers are supported");
        check(LuaPatchManager.body("\ufeff"+legacy(patch)).equals(body),"legacy BOM is supported");
        String inside="-- ordinary comment\n"+LuaPatchInfo.START+"\nvalue = 4\n";
        check(LuaPatchManager.body(inside).equals(inside),"body markers are not metadata");
        Globals g=evaluate("");LuaPatchManager.apply(g,g,patch);
        check(g.get("value").toint()==2,"metadata does not alter patch execution");
        check(g.get("format").isnil()&&g.get("notified").isnil(),"metadata never creates Lua fields");
        check(LuaPatchManager.bindToBase(OLD," \n\t").isEmpty(),"empty patch leaves no info-only file");
        rejects(IllegalArgumentException.class,()->LuaPatchManager.body(LuaPatchInfo.START),"unterminated header is rejected");
        rejects(IllegalArgumentException.class,()->LuaPatchManager.body(patch.replace("format: 1","format: 2")),"unknown format is rejected");
        rejects(IllegalArgumentException.class,()->LuaPatchManager.body(patch.replace("format: 1","format: 1\n-- format: 1")),"duplicate fields are rejected");
        rejects(IllegalArgumentException.class,()->LuaPatchManager.body(patch.replace("format: 1","format: 1\n-- other: 1")),"unknown fields are rejected");
        rejects(IllegalArgumentException.class,()->LuaPatchManager.body(patch.replace("-- format: 1","value = 9")),"code cannot enter metadata envelope");
        rejects(IllegalArgumentException.class,()->LuaPatchManager.body(patch.replace(LuaPatchInfo.parse(patch).baseHash,"invalid")),"invalid source checksum is rejected");
        rejects(IllegalArgumentException.class,()->LuaPatchManager.body(patch.replace("format: 1","format: "+"1".repeat(2048))),"oversize header is rejected");
        String invalid=patch.replace(LuaPatchInfo.END,"-- notified: invalid\n"+LuaPatchInfo.END);
        check(LuaPatchInfo.parse(invalid).notified.isEmpty(),"malformed reminder cannot suppress notices");
        check(LuaPatchManager.sameContent(invalid,patch),"reminder text does not change body identity");
    }
    private static void notices(Path directory)throws Exception{
        String patch=legacy(LuaPatchManager.bindToBase(OLD,"value = 2\r\n"));
        File base=base(directory,NEW,patch),side=LuaPatchManager.file(base);
        String token=LuaPatchManager.updateToken(NEW,patch);
        check(!token.isEmpty()&&token.equals(LuaPatchManager.updateToken(base)),"source and body identify notice");
        check(LuaPatchManager.updateToken(OLD,patch).isEmpty(),"unchanged source never notifies");
        check(LuaPatchManager.updateToken(NEW,"").isEmpty(),"missing patch never notifies");
        check(!LuaPatchManager.recordUpdate(base,"",false),"empty notice is ignored");
        check(LuaPatchManager.recordUpdate(base,token,false),"first load persists notice");
        String notified=read(side);LuaPatchInfo info=LuaPatchInfo.parse(notified);
        check(notified.startsWith(LuaPatchInfo.START),"recording upgrades legacy metadata");
        check(info.body.equals(LuaPatchManager.body(patch)),"notification preserves exact body");
        check(info.baseHash.equals(LuaPatchInfo.parse(patch).baseHash),"notification preserves original source binding");
        check(token.equals(info.notified)&&info.confirmed.isEmpty(),"toast is distinct from explicit confirmation");
        check(token.equals(LuaPatchManager.updateToken(base)),"metadata updates never change checksum token");
        check(!LuaPatchManager.recordUpdate(base,token,false),"persisted notice does not repeat");
        check(!LuaPatchManager.isUpdateConfirmed(base,NEW,patch),"reminder does not certify compatibility");
        check(LuaPatchManager.recordUpdate(base,token,true),"explicit confirmation is saved");
        check(LuaPatchManager.isUpdateConfirmed(base,NEW,patch),"confirmation accepts older editor metadata");
        check(!LuaPatchManager.recordUpdate(base,token,false)&&!LuaPatchManager.recordUpdate(base,token,true),"confirmed update never repeats");
        rejects(IllegalArgumentException.class,()->LuaPatchManager.verifyBase(NEW,read(side)),"confirmation preserves strict compatibility guard");
        check(!directory.resolve("ver").toFile().exists(),"no separate version file");
        check(!directory.resolve("main.custom.lua.editor.bak").toFile().exists(),"reminders do not generate backup history");
        File copied=base(directory.resolve("copied"),NEW,read(side));
        check(LuaPatchManager.isUpdateConfirmed(copied,NEW,patch),"metadata follows copied patch");
        File independent=base(directory.resolve("independent"),NEW,patch);
        check(LuaPatchManager.recordUpdate(independent,token,false),"separate folders have independent state");
        String previous=read(side),next=NEW+"-- revision 1\n";write(base,next);
        rejects(IOException.class,()->LuaPatchManager.recordUpdate(base,token,true),"stale confirmation refuses changed source");
        check(read(side).equals(previous),"rejected confirmation preserves patch");
        check(!LuaPatchManager.isUpdateConfirmed(base,next,previous),"changed source invalidates confirmation");
        check(LuaPatchManager.recordUpdate(base,LuaPatchManager.updateToken(base),false),"source revision notifies again");
        String changed=read(side)+"-- changed body\n";write(side,changed);
        check(!LuaPatchManager.isUpdateConfirmed(base,next,changed),"changed body invalidates confirmation");
        check(LuaPatchManager.recordUpdate(base,LuaPatchManager.updateToken(base),false),"changed body notifies again");
        for(int i=0;i<32;i++){
            write(base,NEW+"-- revision "+i+"\n");LuaPatchManager.recordUpdate(base,LuaPatchManager.updateToken(base),true);
        }
        info=LuaPatchInfo.parse(read(side));
        check(read(side).length()-info.body.length()<512,"many versions leave bounded metadata");
        check(info.baseHash.equals(LuaPatchInfo.parse(patch).baseHash),"repeated confirmations never rebind source");
        check(!directory.resolve("main.custom.lua.write.bak").toFile().exists(),"completed writes leave no recovery backup");
    }
    private static void saves(Path directory)throws Exception{
        String patch=LuaPatchManager.bindToBase(OLD,"value = 2\n");
        File base=base(directory,NEW,patch),side=LuaPatchManager.file(base);
        LuaPatchManager.recordUpdate(base,LuaPatchManager.updateToken(base),true);
        String latest=read(side),saved=LuaPatchManager.savePatch(base,NEW,patch,patch);
        check(saved.equals(latest),"unchanged draft preserves newer metadata");
        String draft=patch+"-- new draft\n";saved=LuaPatchManager.savePatch(base,NEW,patch,draft);
        check(LuaPatchManager.body(saved).equals(LuaPatchManager.body(draft)),"save retains edited body");
        check(LuaPatchInfo.parse(saved).notified.isEmpty()&&LuaPatchInfo.parse(saved).confirmed.isEmpty(),"changed body cannot inherit acknowledgement");
        check(read(directory.resolve("main.custom.lua.editor.bak").toFile()).equals(latest),"save backs up latest disk metadata");
        check(LuaPatchInfo.parse(saved).baseHash.equals(LuaPatchInfo.parse(patch).baseHash),"ordinary save preserves source binding");
        final String current=saved;
        rejects(IOException.class,()->LuaPatchManager.savePatch(base,NEW,patch,patch),"real body changes still conflict");
        rejects(IOException.class,()->LuaPatchManager.savePatch(base,OLD,current,current),"real source changes still conflict");
        check(read(side).equals(current),"failed saves preserve active patch");
        String rebound=LuaPatchManager.bindToBase(NEW,LuaPatchManager.body(current));write(side,rebound);
        rejects(IOException.class,()->LuaPatchManager.savePatch(base,NEW,current,current),"changed original binding is a real conflict");
        check(!LuaPatchManager.sameContent(current,rebound),"equal body cannot bypass binding guard");
        String hand="-- handwritten\nvalue = 8\n";write(side,hand);saved=LuaPatchManager.savePatch(base,NEW,hand,hand);
        check(!LuaPatchManager.isBaseUpdated(NEW,saved)&&!LuaPatchInfo.parse(saved).baseHash.isEmpty(),"saving unbound patch binds current source");
        check(LuaPatchManager.body(saved).equals(hand),"handwritten body preserved during upgrade");
        check(LuaPatchManager.savePatch(base,NEW,saved,"").isEmpty()&&!side.exists(),"empty save removes metadata and body");
        check(LuaPatchManager.read(base).isEmpty(),"deleted patch cannot be recovered from stale backup");
        String malformed=LuaPatchInfo.START;write(side,malformed);
        check(LuaPatchManager.sameContent(malformed,malformed),"exact malformed snapshots remain recoverable");
        check(!LuaPatchManager.sameContent(malformed,hand),"repairing malformed metadata is a real edit");
        check(!LuaPatchManager.isManaged(malformed),"malformed header is not offered formatting");
        saved=LuaPatchManager.savePatch(base,NEW,malformed,hand);
        check(LuaPatchManager.body(saved).equals(hand),"source editor can repair malformed header");
    }
    private static void loadingAndMerging(Path directory)throws Exception{
        String patch=LuaPatchManager.bindToBase(OLD,"value = 2\n");
        File base=base(directory,NEW,patch),side=LuaPatchManager.file(base);int[] updated={0};Globals g=evaluate(NEW);
        LuaPatchManager.applyFileWithUpdate(g,g,base,token->{
            check(g.get("value").toint()==2,"callback runs after successful application");
            check(token.equals(LuaPatchManager.updateToken(NEW,patch)),"callback identifies exact applied contents");updated[0]++;
        });
        check(updated[0]==1,"updated appearance patch still applies");
        write(side,LuaPatchManager.bindToBase(OLD,"missing.field = 2\n"));
        rejects(RuntimeException.class,()->LuaPatchManager.applyFile(g,g,base,()->updated[0]++),"broken patch is rejected");
        check(updated[0]==1,"broken patch never reports successful update");
        File keyboard=directory.resolve("qwerty26.lua").toFile();write(keyboard,NEW);write(LuaPatchManager.file(keyboard),patch);
        rejects(IllegalArgumentException.class,()->LuaPatchManager.applyFile(g,g,keyboard),"keyboard base matching remains strict");
        String source="key = { color = 1, width = 20 }\n";Globals edited=evaluate(source);
        LuaPatchManager.Snapshot snapshot=new LuaPatchManager.Snapshot(edited);edited.get("key").set("color",9);
        String managed=LuaPatchManager.bindToBase(source,snapshot.delta());
        check(LuaPatchManager.isManaged(managed)&&LuaPatchManager.isManaged(legacy(managed)),"both envelopes retain managed recognition");
        Globals applied=evaluate(source);LuaPatchManager.apply(applied,applied,managed);
        check(applied.get("key").get("color").toint()==9,"managed patch executes with metadata");
        LuaSourceMerger.Result result=LuaSourceMerger.merge(source,managed,LuaPatchNoticeRegression::evaluate);
        LuaSourceMerger.verifyEquivalent(source,managed,result.source,LuaPatchNoticeRegression::evaluate);
        check(evaluate(result.source).get("key").get("color").toint()==9,"metadata works with source consolidation");
        check(!result.source.contains(LuaPatchInfo.START),"metadata is not merged into source");
        check(evaluate(LuaSourceMerger.merge(OLD,legacy(patch),LuaPatchNoticeRegression::evaluate).source).get("value").toint()==2,"legacy patches still merge");
        rejects(IllegalArgumentException.class,()->LuaSourceMerger.merge(NEW,patch,LuaPatchNoticeRegression::evaluate),"acknowledgement cannot bypass merge guard");
        File mergeBase=base(directory.resolve("merge"),OLD,patch);
        String meta=new LuaPatchInfo(LuaPatchManager.body(patch),LuaPatchInfo.parse(patch).baseHash,LuaPatchManager.updateToken(NEW,patch),"").serialize();
        write(LuaPatchManager.file(mergeBase),meta);
        File backup;
        try{backup=LuaSourceMerger.commit(mergeBase,OLD,patch,patch,"value = 2\n");}
        catch(IOException platformError){
            // File.renameTo replaces existing files on Android/Linux but not on Windows.
            if(!System.getProperty("os.name").startsWith("Windows")||!platformError.getMessage().equals("无法替换原始源码"))throw platformError;
            check(read(mergeBase).equals(OLD)&&read(LuaPatchManager.file(mergeBase)).equals(meta),"failed Windows source replacement restores both originals");
            File[] backups=mergeBase.getParentFile().listFiles(f->f.isDirectory()&&f.getName().endsWith(".editor.bak"));
            check(backups!=null&&backups.length==1&&read(new File(backups[0],"original-patch.bak")).equals(meta),"merge backs up latest metadata despite older preview snapshot");
            return;
        }
        check(read(new File(backup,"original-patch.bak")).equals(meta),"merge tolerates bookkeeping changes and backs up actual contents");
        check(read(mergeBase).equals("value = 2\n")&&!LuaPatchManager.file(mergeBase).exists(),"merge replaces source and deactivates patch");
    }
    private static void propertyTables(Path directory) throws Exception {
        String base = "key = { width = 10 }\nrows = { { keys = {} } }\n"
                + "toolbar = { keys = {} }\ncomposition = { window = {} }\n";
        String changes = "key.corner_radii = { 1, 2, 3, 4, 5, 6, 7, 8 }\n"
                + "key.pressed = { text_color = 0xFF987654, padding = { bottom = 6 } }\n"
                + "rows[1].keys[1] = { click = 'q', long_click = '!', popup = { 'a', 'b' } }\n"
                + "keyboards = { ['wubi-86'] = { ['default'] = 'qwerty26', small = 'compact' } }\n"
                + "preset_keys = { Undo = { label = '撤销', send = 'Control+z' } }\n"
                + "toolbar.keys[1] = { click = 'Undo' }\n"
                + "composition.window[1] = { composition = '%s', ['end'] = '\\n' }\n"
                + "key.extra = { [true] = false, [-1] = '前', [2] = '后', ['2'] = '字符串' }\n";
        Globals edited = evaluate(base);
        LuaPatchManager.Snapshot snapshot = new LuaPatchManager.Snapshot(edited);
        edited.load(changes, "visual edits").call();
        String patch = LuaPatchManager.bindToBase(base, snapshot.delta());
        check(!patch.contains("objects."), "plain properties, including new roots, compile as literals");
        check(patch.contains("corner_radii = { 1, 2, 3, 4, 5, 6, 7, 8 }"), "radius array fits on one line");
        check(patch.contains("popup = { \"a\", \"b\" }") && patch.contains("text_color = 0xFF987654"),
                "nested arrays and colors retain readable notation");
        check(patch.contains("[2] = \"后\"") && patch.contains("[\"2\"] = \"字符串\""), "sparse indices and string keys stay distinct");
        File file = base(directory, base, "");
        LuaPatchManager.savePatch(file, base, "", patch);
        patch = LuaPatchManager.read(file);
        Globals replay = evaluate(base);
        LuaPatchManager.Snapshot beforeReplay = new LuaPatchManager.Snapshot(replay);
        LuaPatchManager.applyChecked(replay, replay, base, patch);
        check(beforeReplay.delta().equals(snapshot.delta()), "replaying and reformatting the saved patch is stable");
        LuaSourceMerger.verifyEquivalent(base, patch, base + changes, LuaPatchNoticeRegression::evaluate);
        LuaSourceMerger.Result merged = LuaSourceMerger.merge(base, patch, LuaPatchNoticeRegression::evaluate);
        LuaSourceMerger.verifyEquivalent(base, patch, merged.source, LuaPatchNoticeRegression::evaluate);
        check(evaluate(merged.source).get("keyboards").get("wubi-86").get("default").tojstring().equals("qwerty26"),
                "merge preserves named top-level tables and reserved field names");

        // With updated vendor defaults, editing one field of an existing table must
        // neither replace its sibling fields nor detach other components sharing it.
        String sharedBase = "key = { padding = { left = 1, right = 2 } }\ntoolbar = { padding = key.padding }\n";
        edited = evaluate(sharedBase);
        snapshot = new LuaPatchManager.Snapshot(edited);
        edited.load("key.padding.left = 3\nkey.gaps = {2, 4}\ntoolbar.gaps = key.gaps", "shared styles").call();
        String sharedPatch = snapshot.delta();
        Globals updated = evaluate(sharedBase.replace("right = 2", "right = 20"));
        LuaPatchManager.apply(updated, updated, sharedPatch);
        check(updated.get("key").get("padding") == updated.get("toolbar").get("padding")
                        && updated.get("key").get("padding").get("right").toint() == 20
                        && updated.get("key").get("padding").get("left").toint() == 3,
                "existing tables apply only the edited slots");
        check(updated.get("key").get("gaps") == updated.get("toolbar").get("gaps"),
                "two properties using a newly shared array still refer to the same table");
    }

    private static void recoveryAndClearing(Path directory)throws Exception{
        String patch=LuaPatchManager.bindToBase(OLD,"value = 2\n");File base=base(directory,NEW,patch),side=LuaPatchManager.file(base);
        File parked=directory.resolve("main.custom.lua.write.bak").toFile();
        check(side.renameTo(parked),"simulate interrupted replacement");
        check(LuaPatchManager.read(base).equals(patch)&&side.isFile()&&!parked.exists(),"read recovers interrupted write");
        write(parked,patch+"-- stale backup\n");check(LuaPatchManager.read(base).equals(patch)&&!parked.exists(),"completed replacement wins over stale backup");
        Files.createDirectory(parked.toPath());Files.write(parked.toPath().resolve("blocker"),new byte[]{1});
        rejects(IOException.class,()->LuaPatchManager.recordUpdate(base,LuaPatchManager.updateToken(base),false),"failed metadata replacement reports failure");
        check(read(side).equals(patch),"failed write preserves original patch");
        Files.delete(parked.toPath().resolve("blocker"));Files.delete(parked.toPath());
        LuaPatchManager.recordUpdate(base,LuaPatchManager.updateToken(base),true);String latest=read(side);
        File backup=LuaPatchManager.backupAndClear(base,NEW,patch);
        check(backup!=null&&read(backup).equals(latest),"clear backs up latest metadata from older snapshot");
        check(!side.exists()&&LuaPatchManager.read(base).isEmpty(),"clear removes active patch and acknowledgement");
        check(read(base).equals(NEW),"clear preserves source");
        check(LuaPatchManager.backupAndClear(base,NEW,"")==null,"absent patch clear is harmless");
        write(side,patch+"-- external edit\n");
        rejects(IOException.class,()->LuaPatchManager.backupAndClear(base,NEW,patch),"clear refuses real external edits");
        rejects(IOException.class,()->LuaPatchManager.backupAndClear(base,OLD,read(side)),"clear refuses source changes");
        check(side.isFile(),"rejected clear retains active patch");
        write(side,LuaPatchInfo.START);backup=LuaPatchManager.backupAndClear(base,NEW,LuaPatchInfo.START);
        check(read(backup).equals(LuaPatchInfo.START)&&!side.exists(),"malformed metadata can be backed up and cleared");
        write(side,"");backup=LuaPatchManager.backupAndClear(base,NEW,"");
        check(backup!=null&&read(backup).isEmpty()&&!side.exists(),"empty patch also backed up and removed");
    }
    public static void main(String[] args)throws Exception{
        Path directory=Files.createTempDirectory(new File(args[0]).toPath(),"patch-info-");
        envelopes();notices(directory.resolve("notices"));saves(directory.resolve("saves"));
        loadingAndMerging(directory.resolve("loading"));recoveryAndClearing(directory.resolve("recovery"));
        propertyTables(directory.resolve("property-tables"));
        System.out.println("Lua patch metadata regression: "+checks+" checks passed.");
    }
}
