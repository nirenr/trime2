/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.osfans.trime.core;

import android.annotation.SuppressLint;
import android.text.TextUtils;
import android.util.Log;


import com.androlua.LuaApplication;
import com.osfans.trime.BuildConfig;
import com.osfans.trime.Config;
import com.osfans.trime.R;
import com.osfans.trime.TrimeApplication;
//import com.osfans.trime.core.isStorageAvailable;
import com.osfans.trime.data.opencc.OpenCCDictManager;
import com.osfans.trime.util.Function;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;




public class Rime implements RimeApi, RimeLifecycleOwner {
    public static final int META_SHIFT_ON = RimeKeyEvent.getModifierByName("Shift");
    public static final int META_CTRL_ON = RimeKeyEvent.getModifierByName("Control");
    public static final int META_ALT_ON = RimeKeyEvent.getModifierByName("Alt");
    public static final int META_RELEASE_ON = RimeKeyEvent.getModifierByName("Release");
    private static volatile boolean isAsciiMode;
    private final RimeLifecycleImpl lifecycleImpl = new RimeLifecycleImpl();

    // WARNING: Kotlin Flows cannot be directly mapped to standard Java, this is a conceptual conversion.
    private static final SharedFlowImpl<RimeMessage> messageFlow_ = new SharedFlowImpl<>(15);
    //TODO 获取 LuaApplication.getInstance().getApplicationContext();
    private final TrimeApplication appContext = LuaApplication.getInstance();
    private static volatile boolean isComposing = false;
    private static volatile boolean hasMenu = false;
    private static volatile boolean cloudHistoryPrivate = true;
    private static volatile boolean editorLearningDisabled = true;
    private static volatile boolean paging = false;
    private static final RimeOperationController<RimeOperationNotifications> operations = new RimeOperationController<>();
    // Keep in sync with OperationResult in rime_jni.cc.
    private static final int NATIVE_PREPARING = 0, NATIVE_RUNNING = 1, NATIVE_SUCCESS = 2, NATIVE_FAILURE = 3;
    private static final ScheduledExecutorService operationChecks = Executors.newSingleThreadScheduledExecutor(work -> {
        Thread thread = new Thread(work, "rime-operation-check"); thread.setDaemon(true); return thread;
    });
    private static final Executor workspaceCleanup = Executors.newSingleThreadExecutor(work -> {
        Thread thread = new Thread(work, "rime-workspace-cleanup"); thread.setDaemon(true); return thread;
    });

    private static void cleanRetired(File group) {
        try { DeploymentWorkspace.cleanRetired(group); }
        catch (IOException | SecurityException e) { Log.w("RimeDeploy", "旧部署文件清理未完成，下次重试：" + group, e); }
    }

    public static boolean isComposing() {
        return isComposing;
    }

    public static synchronized void toggleOption(String toggle) {
        setRimeOption(toggle, !getRimeOption(toggle));
        Config.updateFeedbackOption(toggle, getRimeOption(toggle));
        if(toggle.equals("ascii_mode"))
           isAsciiMode =getRimeOption(toggle);
    }

    public static boolean isAsciiMode() {
        return isAsciiMode;
    }

    public static boolean isVoidKeycode(int keycode) {
        int XK_VoidSymbol = 0xffffff;
        return keycode <= 0 || keycode == XK_VoidSymbol;
    }

    public boolean onText(CharSequence text) {
        if (text == null || text.length() == 0) return false;
        return Boolean.TRUE.equals(withRimeContext(() -> {
            boolean it = simulateRimeKeySequence(text.toString().replace("{}", "{braceleft}{braceright}"));
            if (it) Rime.this.emitResponse();
            return it;
        }));
    }

    // 对应 Kotlin 的 private set
    private void setComposing(boolean composing) {
        isComposing = composing;
    }

    public static boolean hasMenu() {
        return hasMenu;
    }

    // 对应 Kotlin 的 private set
    private void setHasMenu(boolean hasMenu) {
        this.hasMenu = hasMenu;
    }

    public static boolean isPaging() {
        return paging;
    }

    // 对应 Kotlin 的 private set
    private void setPaging(boolean paging) {
        this.paging = paging;
    }

    @Override
    public SharedFlowImpl<?> getMessage() {
        return messageFlow_;
    }

    @Override
    public RimeLifecycle getLifecycle() {
        return lifecycleImpl;
    }

    @Override
    public Executor getLifecycleExecutor() {
        return RimeLifecycleOwner.super.getLifecycleExecutor();
    }

    @Override
    public RimeLifecycle.State getState() {
        return lifecycleImpl.getCurrentState();
    }

    @Override
    public boolean isReady() {
        return !closing && !reloading && !syncing && lifecycleImpl.getCurrentState() == RimeLifecycle.State.READY;
    }

    @Override
    public RimeSchema getSchemaCached() {
        return schemaCached;
    }

    @Override
    public RimeProto.Status getStatusCached() {
        return statusCached;
    }

    @Override
    public RimeProto.Context.Composition getCompositionCached() {
        return compositionCached;
    }

    @Override
    public RimeProto.Context.Menu getMenuCached() {
        return menuCached;
    }


    private volatile RimeSchema schemaCached;
    private volatile RimeProto.Status statusCached = new RimeProto.Status();
    private volatile RimeProto.Context.Composition compositionCached = new RimeProto.Context.Composition();
    private volatile RimeProto.Context.Menu menuCached = new RimeProto.Context.Menu();

    // Simulating delegated property: AppPrefs.defaultInstance().general.asciiSwitchTips
    private boolean getShowAsciiSwitchTips() {
        // Assume AppPrefs.defaultInstance().general.getAsciiSwitchTips() is implemented in Java
        //return AppPrefs.defaultInstance().general.getAsciiSwitchTips();
        return false;
    }

    private String lastAsciiTipsText = "";
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private AtomicReference<ScheduledFuture<?>> asciiSwitchTipsJob = new AtomicReference<>(null);

    private final RimeDispatcher dispatcher;
    private final Object lifecycleLock = new Object();
    private volatile boolean closing;
    private volatile boolean reloading;
    private volatile boolean syncing;
    private volatile File runningGroup;
    private volatile DeploymentConnection deploymentConnection;
    private volatile boolean activatingWorkspace;
    private volatile long workspaceGeneration;
    private boolean checkWorkspaceAfterStartup;
    private static volatile RimeDeploymentService.LogChannel workerLogs;
    public boolean isSyncingUserData(){return syncing;}
    // 仅由 rime-main 读写，记录是否需要执行 Native 销毁。
    private boolean nativeStarted;

    public Rime(Runnable runnable) {
        RimeOperationNotifications.clearStaleNotifications(appContext);
        this.dispatcher = new RimeDispatcher(new RimeDispatcher.RimeController() {
            @Override
            public void nativeStartup() {
                // 兼容仍直接调用静态 JNI 接口的 Java/Lua 代码：启动、恢复方案、
                // 首次 session/status 查询作为一个整体，与这些接口互斥。
                synchronized (Rime.class) {
                    if (closing) return;
                    Log.w("rime", "nativeStartup: ");
                    startRime(false, Rime.this, null);
                    nativeStarted = true;
                    if (closing) return;
                    runnable.run();
                    RimeProto.Status status = readCurrentStatus();
                    cacheInitialStatus(status);
                    synchronized (lifecycleLock) {
                        if (closing) return;
                        lifecycleImpl.emitState(RimeLifecycle.State.READY);
                    }
                    publishCurrentStatus(status);
                    deployChangedWorkspace();
                }
            }

            @Override
            public void nativeFinalize() {
                try {
                    synchronized (Rime.class) {
                        if (nativeStarted) {
                            Log.w("rime", "nativeFinalize: ");
                            exitRime();
                            nativeStarted = false;
                        }
                    }
                } finally {
                    operations.stop(Rime.this, "引擎已关闭，任务跟踪已中断");
                    synchronized (lifecycleLock) {
                        closing = true;
                        if (lifecycleImpl.getCurrentState() != RimeLifecycle.State.STOPPING)
                            lifecycleImpl.emitState(RimeLifecycle.State.STOPPING);
                        lifecycleImpl.emitState(RimeLifecycle.State.STOPPED);
                    }
                    unregisterRimeMessageHandler(mMessageHandler);
                    scheduler.shutdownNow();
                }
            }
        });
    }

    private <T> T withRimeContext(Callable<T> block) {
        if (!isReady()) return null;
        // JNI 回调若来自其他线程，不能持有 Rime 锁再等待 rime-main。
        if (Thread.holdsLock(Rime.class) && !dispatcher.isWorkerThread()) {
            Log.w("rime", "Skip synchronous dispatcher call from JNI callback");
            return null;
        }
        long generation = workspaceGeneration;
        return dispatcher.submit(() -> {
            synchronized (Rime.class) {
                if (!isReady()) return null;
                return block.call();
            }
        }, () -> activatingWorkspace || generation != workspaceGeneration);
    }

    // --- RimeApi Implementation (Public Methods) ---

    @Override
    public boolean isEmpty() {
        return Boolean.TRUE.equals(withRimeContext(new Callable<Boolean>() {
            @Override
            public Boolean call() throws Exception {
                return getCurrentRimeSchema().equals(".default");
            }
        })); // 無方案
    }

    @Override
    public void deploy() {
        requestDeploy();
    }

    /** 返回是否成功进入工作队列，供部署对话框处理引擎未就绪的情况。 */
    public boolean requestDeploy() {
        return requestDeploy(null);
    }

    public boolean requestDeploy(java.util.function.Consumer<RimeOperationNotifications> started) {
        synchronized (lifecycleLock) {
            if (!isReady() || operations.current() != null) return false;
            File group = DataManager.getUserDataDir();
            if (!group.equals(runningGroup) || !new File(group, "build/default.yaml").isFile())
                return reload(true, started);
            return startBackgroundDeploy(group, null, started);
        }
    }

    /** Deploy the import destination. Only a running group needs to swap an input session. */
    public boolean requestImportDeploy(File requestedGroup, String importedSchema) {
        final File group;
        try {
            File root = new File(Config.getDataDir(), "schemas").getCanonicalFile();
            group = requestedGroup.getCanonicalFile();
            if (!group.isDirectory() || !root.equals(group.getParentFile())) return false;
        } catch (IOException | SecurityException e) {
            return false;
        }
        if (importedSchema != null && !importedSchema.matches("[A-Za-z0-9_.-]+")) return false;
        synchronized (lifecycleLock) {
            if (!isReady() || operations.current() != null) return false;
            return startBackgroundDeploy(group, importedSchema, null);
        }
    }

    private boolean startBackgroundDeploy(File group, String importedSchema,
            java.util.function.Consumer<RimeOperationNotifications> started) {
        RimeOperationController.Operation<RimeOperationNotifications> op = beginDeployment(this, true, group.getName());
        if (started != null) started.accept(op.task);
        dispatchMessage(new RimeMessage.DeployMessage(RimeMessage.DeployMessage.State.Start));
        DeploymentConnection connection = new DeploymentConnection(appContext, group, importedSchema, op.id, op.task,
                (ready, value) -> {
                    if (!operations.matches(op.id)) return;
                    if (!ready) { finishBackground(op, false, value); return; }
                    if (group.equals(runningGroup)) {
                        op.task.stage("新工作区已编译，等待当前输入结束");
                        awaitActivation(group, op, value);
                    } else {
                        op.task.stage("正在发布到目标方案组");
                        workspaceCleanup.execute(() -> publishImportedGroup(group, op, value));
                    }
                });
        deploymentConnection = connection;
        workspaceCleanup.execute(() -> {
            try {
                // Recovery and publication belong to the input process, including for inactive groups.
                synchronized (lifecycleLock) {
                    if (!operations.matches(op.id)) return;
                    if (!group.equals(runningGroup)) new DeploymentWorkspace(group, op.task.getId()).recover();
                }
                cleanRetired(group);
                connection.start();
            } catch (IOException | RuntimeException error) {
                finishBackground(op, false, "准备部署工作区失败：" + error);
            }
        });
        return true;
    }

    private void publishImportedGroup(File group, RimeOperationController.Operation<RimeOperationNotifications> op,
            String stamp) {
        try {
            DeploymentWorkspace workspace = new DeploymentWorkspace(group, op.task.getId(), op.task::stage);
            if (!workspace.unchanged(stamp)) throw new IOException("部署期间方案文件已更改，请重新部署");
            synchronized (lifecycleLock) {
                if (!operations.matches(op.id)) return;
                if (!isReady() || group.equals(runningGroup))
                    throw new IOException("当前方案组或引擎已改变，请重新部署");
                workspace.publishInactive();
                finishBackground(op, true, "方案组已部署，可在首页切换使用");
            }
        } catch (IOException | RuntimeException error) {
            finishBackground(op, false, "方案组部署失败：" + error);
        } finally {
            try { new DeploymentWorkspace(group, op.task.getId()).discard(); }
            catch (IOException error) { Log.w("RimeDeploy", "Unable to discard unpublished workspace", error); }
            cleanRetired(group);
        }
    }

    private void deployChangedWorkspace() {
        if (checkWorkspaceAfterStartup) {
            checkWorkspaceAfterStartup = false;
            requestDeploy();
        }
    }

    private void finishBackground(RimeOperationController.Operation<RimeOperationNotifications> op, boolean success, String detail) {
        synchronized (lifecycleLock) {
            if (!operations.matches(op.id)) return;
            deploymentConnection = null;
            operations.finish(op.id, success, detail);
            dispatchMessage(new RimeMessage.DeployMessage(success ? RimeMessage.DeployMessage.State.Success : RimeMessage.DeployMessage.State.Failure));
        }
    }

    private void cancelBackground() {
        DeploymentConnection connection = deploymentConnection;
        if (connection == null) return;
        deploymentConnection = null;
        connection.cancel();
        RimeOperationController.Operation<RimeOperationNotifications> op = operations.current();
        if (op != null && op.owner == this) finishBackground(op, false, "输入引擎已切换或关闭，取消本次部署");
    }

    private boolean stillCurrent(File group, long id) {
        return operations.matches(id) && isReady() && group.equals(runningGroup) && group.equals(DataManager.getUserDataDir());
    }

    private static boolean busyInput() {
        RimeProto.Status status = getRimeStatus();
        return status.isComposing() || !TextUtils.isEmpty(getRimeRawInput()) || ".default".equals(status.getSchemaId()) && hasMenu;
    }

    private void awaitActivation(File group, RimeOperationController.Operation<RimeOperationNotifications> op, String stamp) {
        // File enumeration stays off the input queue, including while a long composition is pending.
        if (!dispatcher.tryDispatch(() -> {
            synchronized (Rime.class) {
                if (!stillCurrent(group, op.id)) { finishBackground(op, false, "当前方案组或引擎已改变"); return; }
                if (busyInput()) {
                    operationChecks.schedule(() -> awaitActivation(group, op, stamp), 300, TimeUnit.MILLISECONDS);
                    return;
                }
            }
            operationChecks.execute(() -> {
                try {
                    DeploymentWorkspace workspace = new DeploymentWorkspace(group, op.task.getId(), op.task::stage);
                    if (!workspace.unchanged(stamp)) throw new IOException("方案文件已更改，请重新部署");
                    if (!dispatcher.tryDispatch(() -> {
                        synchronized (Rime.class) {
                            if (!stillCurrent(group, op.id)) { finishBackground(op, false, "当前方案组或引擎已改变"); return; }
                            if (busyInput()) { awaitActivation(group, op, stamp); return; }
                            activatingWorkspace = true;
                            workspaceGeneration++;
                            try { activate(group, workspace, op); }
                            catch (RuntimeException | LinkageError e) { finishBackground(op, false, "切换工作区出错：" + e); }
                            finally { activatingWorkspace = false; workspaceGeneration++; }
                        }
                    })) finishBackground(op, false, "引擎工作队列已关闭");
                } catch (Exception e) { finishBackground(op, false, e.toString()); }
            });
        })) finishBackground(op, false, "引擎工作队列已关闭");
    }

    private static Set<String> optionNames(String schema) {
        Set<String> names = new LinkedHashSet<>(Arrays.asList("ascii_mode", "_hide_candidate", "_hide_key_hint", "_hide_comment",
                "_disable_vibration", "_disable_sound", "small_mode", "float_mode", "paging_mode"));
        for (RimeSchema.Switch item : new RimeSchema(schema).getSwitches()) {
            if (!item.getName().isEmpty()) names.add(item.getName());
            names.addAll(item.getOptions());
        }
        return names;
    }

    private void openSession(File group, String preferred, Map<String, Boolean> options) throws IOException {
        nativeStarted = true; // setup may succeed before installation or session validation fails
        if (!openCompiled(group)) throw new IOException("无法打开部署工作区");
        List<String> schemas;
        try (RimeConfig config = RimeConfig.openConfig("default")) {
            schemas = config.getList("schema_list", (rc, key) -> rc.getString(key + "/schema"));
        }
        if (schemas.isEmpty()) throw new IOException("工作区没有可用方案");
        String selected = schemas.contains(preferred) ? preferred : schemas.get(0);
        if ((!selected.equals(getCurrentRimeSchema()) && !selectRimeSchema(selected)) || !selected.equals(getRimeStatus().getSchemaId()))
            throw new IOException("无法恢复输入方案：" + selected);
        for (String name : optionNames(selected)) {
            Boolean value = options.get(name);
            if (value != null && getRimeOption(name) != value) setRimeOption(name, value);
        }
        schemaCached = null;
        hasMenu = paging = false;
        applyCloudHistoryOptions();
        cacheInitialStatus(getRimeStatus());
    }

    private void activate(File group, DeploymentWorkspace workspace, RimeOperationController.Operation<RimeOperationNotifications> op) {
        String schema = getCurrentRimeSchema();
        Map<String, Boolean> options = new LinkedHashMap<>();
        for (String name : optionNames(schema)) options.put(name, getRimeOption(name));
        RimeProto.Commit commit = getRimeCommit();
        if (commit != null && !TextUtils.isEmpty(commit.getText())) handleRimeMessage(4, new Object[]{commit});
        op.task.stage("正在切换到已验证的工作区");
        try {
            exitRimeForOperation();
            nativeStarted = false;
            workspace.install();
            openSession(group, schema, options);
            if (!stillCurrent(group, op.id)) throw new IOException("当前方案组或引擎已改变");
            workspace.retire(); // Commit only after the real session has opened successfully.
        } catch (Exception | LinkageError failure) {
            try {
                if (nativeStarted) exitRimeForOperation();
                nativeStarted = false;
                workspace.recover();
                openSession(group, schema, options);
                publishCurrentStatus(statusCached);
                emitResponse();
                finishBackground(op, false, "已恢复原工作区：" + failure);
            } catch (Exception | LinkageError rollback) {
                finishBackground(op, false, "切换失败：" + failure + "；恢复失败：" + rollback);
            }
            return;
        } finally {
            // Only retired-* is eligible. An unfinished pending/ still owns its rollback files.
            workspaceCleanup.execute(() -> cleanRetired(group));
        }
        recordWorkspaceUpdate();
        publishCurrentStatus(statusCached);
        emitResponse();
        finishBackground(op, true, "已切换到新工作区");
    }

    public RimeOperationNotifications currentOperation() {
        RimeOperationController.Operation<RimeOperationNotifications> operation = operations.current();
        RimeOperationNotifications current = operation == null ? null : operation.task;
        return current != null && current.isActive() ? current : null;
    }

    public void restart() {
        reload(false);
    }

    private boolean reload(boolean fullCheck) {
        return reload(fullCheck, null);
    }

    private boolean reload(boolean fullCheck, java.util.function.Consumer<RimeOperationNotifications> started) {
        synchronized (lifecycleLock) {
            if (!isReady() || (fullCheck && operations.current() != null)) return false;
            cancelBackground();
            reloading = true;
            // 部署和重启本来就是耗时操作，明确异步执行，不再靠 submit 超时返回。
            boolean accepted = dispatcher.tryDispatch(() -> {
                synchronized (Rime.class) {
                    if (closing) return;
                    RimeProto.Status status;
                    try {
                        if (closing) return;
                        // Join and finish the previous operation before assigning a new callback owner.
                        exitRime();
                        nativeStarted = false;
                        startRime(fullCheck, this, started);
                        nativeStarted = true;
                        status = readCurrentStatus();
                        cacheInitialStatus(status);
                    } catch (RuntimeException | LinkageError e) {
                        operations.stop(this, "部署无法完成：" + e);
                        throw e;
                    } finally {
                        reloading = false;
                    }
                    publishCurrentStatus(status);
                    deployChangedWorkspace();
                }
            });
            if (!accepted) reloading = false;
            return accepted;
        }
    }

    @Override
    public boolean syncUserData() {
        return requestUserDataSync(null);
    }

    /** UI callers enqueue synchronization without blocking the main thread or racing restart/deploy. */
    public boolean requestUserDataSync(java.util.function.Consumer<UserDataSync.Result> done){
        return requestUserDataSync(done, null);
    }

    public boolean requestUserDataSync(java.util.function.Consumer<UserDataSync.Result> done,
            java.util.function.Consumer<RimeOperationNotifications> started){
        synchronized(lifecycleLock){
            if(!isReady()||isComposing()||operations.current()!=null)return false;
            final String syncGroup=Config.getGroup();syncing=true;
            boolean accepted=dispatcher.tryDispatch(()->{
                if (closing) { syncing = false; return; }
                RimeOperationNotifications notifications=RimeOperationNotifications.synchronization(appContext,syncGroup);
                RimeOperationController.Operation<RimeOperationNotifications> operation = operations.begin(this, true, notifications);
                UserDataSync.Result result = new UserDataSync.Result(false, "", "同步任务意外中断");
                try{
                    notifications.started();
                    if(started!=null)started.accept(notifications);
                    result=UserDataSync.execute(new UserDataSync.Backend(){
                    Rime.Consumer<RimeMessage<?>> listener;
                    String schema;boolean ascii;
                    public void listen(java.util.function.Consumer<Boolean> terminal){listener=event->{if(event instanceof RimeMessage.DeployMessage){RimeMessage.DeployMessage.State state=((RimeMessage.DeployMessage)event).getData();if(state!=RimeMessage.DeployMessage.State.Start)terminal.accept(state==RimeMessage.DeployMessage.State.Success);}};registerRimeMessageHandler(listener);}
                    public void unlisten(){if(listener!=null)unregisterRimeMessageHandler(listener);}
                    public boolean start(){synchronized(Rime.class){if(closing||!operations.matches(operation.id))return false;notifications.stage("保存当前输入会话，准备同步");schema=getCurrentRimeSchema();ascii=getRimeOption("ascii_mode");return syncRimeUserDataForOperation(operation.id);}}
                    // No Rime.class lock while joining: native notifications arrive on another thread.
                    public void await(){joinRimeMaintenance();}
                    public Boolean result(){synchronized(Rime.class){int state=getRimeMaintenanceState(operation.id);return state==NATIVE_SUCCESS?Boolean.TRUE:state==NATIVE_FAILURE?Boolean.FALSE:null;}}
                    public String directory(){return getRimeSyncDirectory();}
                    public void restore(){synchronized(Rime.class){if(!closing){notifications.stage("恢复输入方案与输入会话");if(schema!=null&&!schema.startsWith("."))selectRimeSchema(schema);setRimeOption("ascii_mode",ascii);RimeProto.Status status=readCurrentStatus();cacheInitialStatus(status);publishCurrentStatus(status);emitResponse();}}}
                });}catch(RuntimeException | LinkageError e){Log.e("UserDataSync","Dictionary sync failed",e);result=new UserDataSync.Result(false,"","用户词库同步失败："+e);}finally{
                    syncing=false;
                    operations.finish(operation.id,result.success,result.message+(result.directory.isEmpty()?"":"\n本机同步目录："+result.directory));
                }
                if(!closing&&!syncGroup.equals(Config.getGroup()))restart();
                if(done!=null)done.accept(result);
            });
            if(!accepted)syncing=false;return accepted;
        }
    }

    @Override
    public boolean processKey(int value, long modifiers, boolean isVirtual) {
        return Boolean.TRUE.equals(withRimeContext(() -> Rime.this.processKeyInner(value, (int) modifiers, isVirtual)));
    }

    @Override
    public boolean processKey(int value) {
        return RimeApi.super.processKey(value);
    }

    @Override
    public boolean processKey(int value, long modifiers) {
        return RimeApi.super.processKey(value, modifiers);
    }

    @Override
    public boolean processKey(KeyValue value, KeyModifiers modifiers) {
        return RimeApi.super.processKey(value, modifiers);
    }

    @Override
    public boolean processKey(KeyValue value, KeyModifiers modifiers, boolean isVirtual) {
        return Boolean.TRUE.equals(withRimeContext(() -> processKeyInner(value.getValue(), modifiers.toInt(), isVirtual)));
    }

    @Override
    public boolean simulateKeySequence(String sequence) {
        boolean composing = isComposing();
        if(BuildConfig.DEBUG)Log.w("rime", "simulateKeySequence:old1 "+composing);
        return Boolean.TRUE.equals(withRimeContext(() -> {
            //Timber.d("simulateKeySequence: " + sequence);
            String old = compositionCached.getCommitTextPreview();
            if(BuildConfig.DEBUG)Log.w("rime", "simulateKeySequence:old2 "+old );
            boolean success = simulateRimeKeySequence(sequence);
            if (success) {
                RimeProto.Commit commit = getRimeCommit();
                String input = getRimeRawInput();
                if(BuildConfig.DEBUG)Log.w("rime", "simulateKeySequence:1 "+commit);
                if(BuildConfig.DEBUG)Log.w("rime", "simulateKeySequence:2 "+input );
                if (commit.getText() != null && !commit.getText().isEmpty()) {
                    emitResponse(commit);
                    if(BuildConfig.DEBUG)Log.w("rime", "simulateKeySequence:3 "+isComposing() );
                    if(composing&&!isComposing()&&commit.getText().equals(old))
                        emitResponse(new RimeProto.Commit(sequence));
                    return true;
                } else if(!input.isEmpty()){
                   if(BuildConfig.DEBUG)Log.w("rime", "simulateKeySequence:4 "+input);
                    emitResponse(commit);
                    return true;
                } else {
                    //if(!TextUtils.isEmpty(old)) {
                    //    emitResponse(new RimeProto.Commit(old));
                    //    clearRimeComposition();
                    //}
                    if(BuildConfig.DEBUG)Log.w("rime", "simulateKeySequence:5 "+sequence);
                    emitResponse(new RimeProto.Commit(sequence));
                    return false;
                }
            } else {
                return false;
            }
        }));//.also(result -> //Timber.d("simulateKeySequence " + (result ? "success" : "failed")));
    }

    @Override
    public boolean selectCandidate(int idx) {
        return Boolean.TRUE.equals(withRimeContext(() -> {
            boolean it = selectRimeCandidate(idx);
            if (it) Rime.this.emitResponse();
            return it;
        }));
    }

    @Override
    public boolean forgetCandidate(int idx) {
        return Boolean.TRUE.equals(withRimeContext(() -> {
            boolean it = forgetRimeCandidate(idx);
            if (it) Rime.this.emitResponse();
            return it;
        }));
    }

    @Override
    public boolean selectPagedCandidate(int idx) {
        return Boolean.TRUE.equals(withRimeContext(() -> {
            boolean it = selectRimeCandidateOnCurrentPage(idx);
            if (it) Rime.this.emitResponse();
            return it;
        }));
    }

    @Override
    public boolean deletedPagedCandidate(int idx) {
        return Boolean.TRUE.equals(withRimeContext(() -> {
            boolean it = deleteRimeCandidateOnCurrentPage(idx);
            if (it) Rime.this.emitResponse();
            return it;
        }));
    }

    @Override
    public boolean changeCandidatePage(boolean backward) {
        return Boolean.TRUE.equals(withRimeContext(() -> {
            boolean it = changeRimeCandidatePage(backward);
            if (it) Rime.this.emitResponse();
            return it;
        }));
    }

    @Override
    public void moveCursorPos(int position) {
         withRimeContext((Callable<String>) () -> {
             setRimeCaretPos(position);
             Rime.this.emitResponse();
             return null;
         });
    }

    @Override
    public SchemaItem[] availableSchemata() {
        return withRimeContext(Rime::getAvailableRimeSchemaList);
    }

    @Override
    public SchemaItem[] enabledSchemata() {
        return withRimeContext(Rime::getSelectedRimeSchemaList);
    }

    @Override
    public boolean setEnabledSchemata(String[] schemaIds) {
        return Boolean.TRUE.equals(withRimeContext(() -> selectRimeSchemas(schemaIds)));
    }

    @Override
    public SchemaItem[] selectedSchemata() {
        return withRimeContext(Rime::getRimeSchemaList);
    }

    @Override
    public String selectedSchemaId() {
        return withRimeContext(Rime::getCurrentRimeSchema);
    }

    @Override
    public boolean selectSchema(String schemaId) {
        return Boolean.TRUE.equals(withRimeContext(() -> selectRimeSchema(schemaId)));
    }

    @Override
    public RimeSchema currentSchema() {
        return withRimeContext(() -> new RimeSchema(getCurrentRimeSchema()));
    }

    public MenuSnapshot menuSnapshot() {
        return menuSnapshot(java.util.Collections.emptySet());
    }
    public MenuSnapshot menuSnapshot(java.util.Set<String> requested) {
        final java.util.Set<String> names=new java.util.LinkedHashSet<>(requested);
        return withRimeContext(() -> {
            String id=getCurrentRimeSchema();
            RimeSchema schema=schemaCached;
            if(schema==null||!id.equals(schema.getSchemaId()))schema=new RimeSchema(id);
            return new MenuSnapshot(id,getRimeSchemaList(),schema.getSwitches(),names,
                    name -> Config.CLOUD_INPUT_OPTION.equals(name) ? Config.isCloudInput()
                            : Config.AI_CLOUD_INPUT_OPTION.equals(name) ? Config.isAiCloudInput()
                            : Config.CLOUD_HISTORY_OPTION.equals(name) ? Config.isCloudHistory()
                            : Config.isKeyboardEffectToggle(name) ? Config.isKeyboardEffectEnabled(name)
                            : getRimeOption(name));
        });
    }

    public boolean toggleMenuSwitch(String schemaId,int index) {
        return Boolean.TRUE.equals(withRimeContext(() -> {
            if(!schemaId.equals(getCurrentRimeSchema()))return false;
            RimeSchema schema=schemaCached;
            if(schema==null||!schemaId.equals(schema.getSchemaId()))schema=new RimeSchema(schemaId);
            java.util.List<RimeSchema.Switch> switches=schema.getSwitches();
            if(index<0||index>=switches.size()||!MenuSwitches.visible(switches.get(index)))return false;
            MenuSwitches.toggle(switches.get(index),Rime::getRimeOption,Rime::setRimeOption);
            emitResponse();return true;
        }));
    }

    public com.osfans.trime.cloud.CloudInputSnapshot cloudInputSnapshot() {
        return cloudInputSnapshot(false);
    }

    /** Nonblocking identity for read-only handwriting annotations. */
    public String handwritingCodeContext() {
        File group = runningGroup;
        return !isReady() || group == null ? "" : group.getAbsolutePath() + "\n"
                + statusCached.getSchemaId() + "\n" + workspaceGeneration;
    }

    /** Query locally on the engine queue without feeding text to the active input session. */
    public void lookupHandwritingCodes(List<String> words, java.util.function.Consumer<List<CandidateItem>> callback) {
        final List<String> query = new java.util.ArrayList<>(words.subList(0, Math.min(5, words.size())));
        final String context = handwritingCodeContext(), schema = statusCached.getSchemaId();
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        java.util.function.Consumer<List<CandidateItem>> deliver = items -> main.post(() ->
                callback.accept(!context.isEmpty() && context.equals(handwritingCodeContext()) ? items : null));
        if (context.isEmpty() || !dispatcher.tryDispatch(() -> {
            List<CandidateItem> items = null;
            try {
                synchronized (Rime.class) {
                    if (context.equals(handwritingCodeContext()) && schema.equals(getCurrentRimeSchema())) {
                        String[] codes = getHandwritingCodes(schema, query.toArray(new String[0]));
                        if (codes != null && codes.length == query.size()) {
                            items = new java.util.ArrayList<>();
                            for (int i = 0; i < codes.length; i++) items.add(new CandidateItem(query.get(i), codes[i]));
                        }
                    }
                }
            } catch (RuntimeException | LinkageError failure) {
                Log.w("AiHandwriting", "Unable to read current schema codes", failure);
            }
            deliver.accept(items);
        })) deliver.accept(null);
    }

    private static synchronized native String[] getHandwritingCodes(String schema, String[] words);
    public com.osfans.trime.cloud.CloudInputSnapshot cloudInputSnapshot(boolean includeAiCandidates) {
        return withRimeContext(() -> {
            RimeProto.Context context = getRimeContext();
            return context == null ? null : new com.osfans.trime.cloud.CloudInputSnapshot(
                    Config.getGroup(), getCurrentRimeSchema(), statusCached.getSchemaName(), context,
                    getRimeOption("ascii_mode"), includeAiCandidates ? getRimeCandidates(0,24) : null);
        });
    }

    /** Select an AI-ranked local candidate only while its exact input and index still match. */
    public boolean selectAiCloudCandidate(String inputKey, int index, String text) {
        return Boolean.TRUE.equals(withRimeContext(() -> {
            RimeProto.Context context = getRimeContext();
            if (context == null || index < 0 || index >= 24) return false;
            com.osfans.trime.cloud.CloudInputSnapshot current = new com.osfans.trime.cloud.CloudInputSnapshot(
                    Config.getGroup(),getCurrentRimeSchema(),context,getRimeOption("ascii_mode"));
            if (!current.eligible || !current.key.equals(inputKey)) return false;
            CandidateItem[] items = getRimeCandidates(index,1);
            if (items == null || items.length != 1 || !text.equals(items[0].getText())) return false;
            boolean learnedByTranslator = isCloudHistoryCandidate(index);
            String selectedInput = getCloudHistoryCandidateInput(index);
            boolean selected=selectRimeCandidate(index);
            if (selected) {
                // A local suggestion may consume only a prefix; do not associate
                // its text with the unused suffix of the original composition.
                if (!learnedByTranslator && !selectedInput.isEmpty()) saveCloudHistoryWord(current.schema, selectedInput, text);
                else com.osfans.trime.cloud.CloudHistoryUpdates.changed();
                emitResponse();
            }
            return selected;
        }));
    }

    private static void applyCloudHistoryOptions() {
        if (getRimeOption(Config.CLOUD_HISTORY_OPTION) != Config.isCloudHistory())
            setRimeOption(Config.CLOUD_HISTORY_OPTION, Config.isCloudHistory());
        // Session scoped so schema changes cannot clear the editor's privacy
        // restriction; an uninitialized native session denies history by default.
        boolean allowed = !cloudHistoryPrivate && !editorLearningDisabled;
        if (getRimeOption("cloud_history_allowed") != allowed)
            setRimeOption("cloud_history_allowed", allowed);
        // The reads above establish a newly opened native session first.
        setEditorLearningDisabledOption(editorLearningDisabled);
    }
    /** Fail closed until an editor is classified; keep the user's private_mode untouched. */
    public void setEditorLearningDisabled(boolean value) {
        editorLearningDisabled = value;
        withRimeContext(() -> { applyCloudHistoryOptions(); return true; });
    }
    private static synchronized native void setEditorLearningDisabledOption(boolean value);
    public void refreshCloudHistoryOptions() {
        withRimeContext(() -> { applyCloudHistoryOptions(); emitResponse(); return true; });
    }
    public void setCloudHistoryPrivate(boolean value) {
        cloudHistoryPrivate = value;
        withRimeContext(() -> { applyCloudHistoryOptions(); return true; });
    }
    /** Exact input validation and learning share the same engine dispatch. */
    public void rememberCloudCandidate(String inputKey, String word) {
        if (!Config.isCloudHistory() || cloudHistoryPrivate || editorLearningDisabled) return;
        withRimeContext(() -> {
            if (!Config.isCloudHistory() || cloudHistoryPrivate || editorLearningDisabled) return false;
            RimeProto.Context context = getRimeContext();
            if (context == null) return false;
            com.osfans.trime.cloud.CloudInputSnapshot current = new com.osfans.trime.cloud.CloudInputSnapshot(
                    Config.getGroup(), getCurrentRimeSchema(), context, getRimeOption("ascii_mode"));
            if (!current.eligible || !current.key.equals(inputKey)) return false;
            return saveCloudHistoryWord(current.schema, current.raw, word);
        });
    }
    private boolean saveCloudHistoryWord(String schema, String raw, String word) {
        if (!Config.isCloudHistory() || cloudHistoryPrivate || editorLearningDisabled) return false;
        try {
            if (updateCloudHistoryEntries(schema, new String[]{raw, word, "0"})) {
                com.osfans.trime.cloud.CloudHistoryUpdates.changed();
                return true;
            }
        } catch (Exception e) { Log.e("CloudHistory", "保存云词失败，方案：" + schema, e); }
        Log.w("CloudHistory", "未能保存选中的云词，方案：" + schema);
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> android.widget.Toast.makeText(
                appContext, "云词保存失败，请检查存储权限、可用空间和运行日志", android.widget.Toast.LENGTH_LONG).show());
        return false;
    }
    private void requireCloudHistoryGroup(String groupPath) {
        if (runningGroup == null || !runningGroup.getAbsolutePath().equals(groupPath)
                || !Config.getUserDataDir().equals(groupPath))
            throw new IllegalStateException("方案组已切换，请刷新云词库");
    }
    public SchemaItem[] cloudHistorySchemas(String groupPath) {
        SchemaItem[] result = withRimeContext(() -> {
            requireCloudHistoryGroup(groupPath);
            Map<String, SchemaItem> schemas = new LinkedHashMap<>();
            String current = getCurrentRimeSchema();
            if (!current.startsWith(".")) schemas.put(current, new SchemaItem(current, statusCached.getSchemaName()));
            for (SchemaItem item : getRimeSchemaList()) schemas.putIfAbsent(item.getId(), item);
            for (String id : getCloudHistorySchemas()) schemas.putIfAbsent(id, new SchemaItem(id, id));
            return schemas.values().toArray(new SchemaItem[0]);
        });
        if (result == null) throw new IllegalStateException("输入引擎尚未就绪或正在同步，请稍后刷新");
        return result;
    }
    public List<com.osfans.trime.cloud.CloudHistoryDocument.Entry> cloudHistoryEntries(String groupPath, String schema) {
        List<com.osfans.trime.cloud.CloudHistoryDocument.Entry> result = withRimeContext(() -> {
            requireCloudHistoryGroup(groupPath);
            return com.osfans.trime.cloud.CloudHistoryDocument.fromNative(getCloudHistoryEntries(schema));
        });
        if (result == null) throw new IllegalStateException("无法读取云词库，请确认引擎就绪且未在同步");
        return result;
    }
    public boolean editCloudHistory(String groupPath, String schema,
            com.osfans.trime.cloud.CloudHistoryDocument.Entry before,
            com.osfans.trime.cloud.CloudHistoryDocument.Entry after) {
        java.util.ArrayList<String> changes = new java.util.ArrayList<>();
        if (before != null && (after == null || !before.code.equals(after.code) || !before.text.equals(after.text)))
            java.util.Collections.addAll(changes, before.code, before.text, "-1");
        if (after != null) java.util.Collections.addAll(changes, after.code, after.text, String.valueOf(after.count));
        return mutateCloudHistory(groupPath, schema, changes.toArray(new String[0]));
    }
    public boolean importCloudHistory(String groupPath, String schema, List<com.osfans.trime.cloud.CloudHistoryDocument.Entry> entries) {
        if (entries.size() > com.osfans.trime.cloud.CloudHistoryDocument.MAX_ENTRIES) return false;
        java.util.ArrayList<String> changes = new java.util.ArrayList<>();
        for (com.osfans.trime.cloud.CloudHistoryDocument.Entry entry : entries)
            java.util.Collections.addAll(changes, entry.code, entry.text, String.valueOf(entry.count));
        return mutateCloudHistory(groupPath, schema, changes.toArray(new String[0]));
    }
    private boolean mutateCloudHistory(String groupPath, String schema, String[] changes) {
        return Boolean.TRUE.equals(withRimeContext(() -> {
            requireCloudHistoryGroup(groupPath);
            boolean saved = updateCloudHistoryEntries(schema, changes);
            if (saved) {
                com.osfans.trime.cloud.CloudHistoryUpdates.changed();
                emitResponse();
            }
            return saved;
        }));
    }
    private static synchronized native String[] getCloudHistorySchemas();
    private static synchronized native String[] getCloudHistoryEntries(String schema);
    private static synchronized native boolean updateCloudHistoryEntries(String schema, String[] entries);
    private static synchronized native boolean isCloudHistoryCandidate(int index);
    private static synchronized native String getCloudHistoryCandidateInput(int index);

    private void requireUserDictionaryGroup(String groupPath) {
        if (runningGroup == null || !runningGroup.getAbsolutePath().equals(groupPath)
                || !Config.getUserDataDir().equals(groupPath))
            throw new IllegalStateException("方案组已切换，请刷新用户词库");
    }
    public SchemaItem[] userDictionaries(String groupPath) {
        SchemaItem[] result = withRimeContext(() -> {
            requireUserDictionaryGroup(groupPath);
            String[] rows = getUserDictionaryOptions();
            if (rows == null || rows.length % 2 != 0) throw new IllegalStateException("无法读取用户词库列表");
            SchemaItem[] options = new SchemaItem[rows.length / 2];
            for (int i = 0; i < rows.length; i += 2) options[i / 2] = new SchemaItem(rows[i], rows[i + 1]);
            return options;
        });
        if (result == null) throw new IllegalStateException("输入引擎尚未就绪或正在同步，请稍后刷新");
        return result;
    }
    public List<com.osfans.trime.data.userdict.UserDictionaryDocument.Entry> userDictionaryEntries(String groupPath, String dictionary) {
        List<com.osfans.trime.data.userdict.UserDictionaryDocument.Entry> result = withRimeContext(() -> {
            requireUserDictionaryGroup(groupPath);
            return com.osfans.trime.data.userdict.UserDictionaryDocument.fromNative(getUserDictionaryEntries(dictionary));
        });
        if (result == null) throw new IllegalStateException("无法读取用户词库，请确认引擎就绪且未在同步");
        return result;
    }
    public boolean editUserDictionary(String groupPath, String dictionary,
            com.osfans.trime.data.userdict.UserDictionaryDocument.Entry before,
            com.osfans.trime.data.userdict.UserDictionaryDocument.Entry after) {
        java.util.ArrayList<String> changes = new java.util.ArrayList<>();
        if (before != null && (after == null || !before.code.equals(after.code) || !before.text.equals(after.text)))
            java.util.Collections.addAll(changes, before.code, before.text, "-1");
        if (after != null) java.util.Collections.addAll(changes, after.code, after.text, String.valueOf(after.count));
        return mutateUserDictionary(groupPath, dictionary, changes.toArray(new String[0]));
    }
    public boolean importUserDictionary(String groupPath, String dictionary,
            List<com.osfans.trime.data.userdict.UserDictionaryDocument.Entry> entries) {
        if (entries.size() > com.osfans.trime.data.userdict.UserDictionaryDocument.MAX_ENTRIES) return false;
        java.util.ArrayList<String> changes = new java.util.ArrayList<>();
        for (com.osfans.trime.data.userdict.UserDictionaryDocument.Entry entry : entries)
            java.util.Collections.addAll(changes, entry.code, entry.text, String.valueOf(entry.count));
        return mutateUserDictionary(groupPath, dictionary, changes.toArray(new String[0]));
    }
    private boolean mutateUserDictionary(String groupPath, String dictionary, String[] changes) {
        return Boolean.TRUE.equals(withRimeContext(() -> {
            requireUserDictionaryGroup(groupPath);
            boolean saved = updateUserDictionaryEntries(dictionary, changes);
            if (saved) emitResponse();
            return saved;
        }));
    }
    private static synchronized native String[] getUserDictionaryOptions();
    private static synchronized native String[] getUserDictionaryEntries(String dictionary);
    private static synchronized native boolean updateUserDictionaryEntries(String dictionary, String[] entries);

    @Override
    public boolean commitComposition() {
        return Boolean.TRUE.equals(withRimeContext(() -> {
            boolean it = commitRimeComposition();
            if (it) Rime.this.emitResponse();
            return it;
        }));
    }

    @Override
    public void clearComposition() {
        withRimeContext((Callable<String>) () -> {
            clearRimeComposition();
            Rime.this.emitResponse();
            return null;
        });
    }

    @Override
    public void setRuntimeOption(String option, boolean value) {
        withRimeContext((Callable<String>) () -> {
            setRimeOption(option, value);
            Config.updateFeedbackOption(option, getRimeOption(option));
            return null;
        });
    }

    public void toggleRuntimeOption(String option) {
        withRimeContext((Callable<String>) () -> {
            toggleOption(option);
            return null;
        });
    }

    @Override
    public boolean getRuntimeOption(String option) {
        return Boolean.TRUE.equals(withRimeContext(() -> getRimeOption(option)));
    }

    @Override
    public CandidateItem[] getCandidates(int startIndex, int limit) {
        return withRimeContext(() -> getRimeCandidates(startIndex, limit));
    }

    // --- Private Helper Methods ---

    @SuppressLint("StringFormatIn//Timber")
    public static synchronized void startRime(boolean fullCheck) {
        startRime(fullCheck, null, null);
    }

    private static void startRime(boolean fullCheck, Rime owner,
            java.util.function.Consumer<RimeOperationNotifications> started) {
        RimeOperationController.Operation<RimeOperationNotifications> operation = beginDeployment(owner, fullCheck);
        try {
            if (started != null && operation.task != null) started.accept(operation.task);
            DataManager.sync();
            File group = DataManager.getUserDataDir();
            DeploymentWorkspace workspace = new DeploymentWorkspace(group, UUID.randomUUID().toString());
            workspace.recover();
            workspaceCleanup.execute(() -> cleanRetired(group));
            if (owner != null) owner.runningGroup = group;
            // Workspaces from before A/B deployment have no transaction marker.
            // Only a lifecycle owner can schedule a background build after READY.
            if (!fullCheck && (owner != null || new File(group, ".trime-deploy/format-1").isFile())
                    && new File(group, "build/default.yaml").isFile()) {
                Config.resetFeedbackState();
                if (!openCompiled(group)) throw new IOException("无法打开原工作区");
                if (owner != null) owner.checkWorkspaceAfterStartup = workspaceNeedsUpdate();
                operations.finish(operation.id, true, "已打开现有工作区");
                return;
            }
            launchRime(DataManager.getSharedDataDir().getAbsolutePath(),
                    group.getAbsolutePath(), BuildConfig.BUILD_VERSION_NAME,
                    fullCheck, operation);
        } catch (IOException e) {
            operations.finish(operation.id, false, "工作区恢复失败：" + e);
            throw new IllegalStateException(e);
        } catch (RuntimeException | LinkageError e) {
            operations.finish(operation.id, false, "部署无法完成：" + e);
            throw e;
        }
    }

    private static RimeOperationController.Operation<RimeOperationNotifications> beginDeployment(
            Rime owner, boolean fullCheck) {
        return beginDeployment(owner, fullCheck, Config.getGroup());
    }

    private static RimeOperationController.Operation<RimeOperationNotifications> beginDeployment(
            Rime owner, boolean fullCheck, String group) {
        RimeOperationNotifications task = fullCheck
                ? RimeOperationNotifications.deployment(LuaApplication.getInstance(), group) : null;
        RimeOperationController.Operation<RimeOperationNotifications> operation = operations.begin(owner, false, task);
        if (task != null) {
            task.started();
            task.stage("准备部署引擎");
        }
        return operation;
    }

    private static void launchRime(String sharedDir, String userDir, String version, boolean fullCheck,
            RimeOperationController.Operation<RimeOperationNotifications> operation) {
        try {
            Config.resetFeedbackState();
            boolean started = startupRimeForOperation(sharedDir, userDir, version, fullCheck, operation.id, false);
            if (!started) {
                // A normal startup may need no maintenance. An explicit full deployment must start.
                operations.finish(operation.id, !fullCheck && operation.task == null,
                        fullCheck ? "部署未启动，无法完成引擎初始化，请检查执行记录" : "引擎未启动维护任务");
            } else {
                scheduleOperationCheck(operation);
            }
        } catch (RuntimeException | LinkageError e) {
            operations.finish(operation.id, false, "引擎初始化失败：" + e);
            throw e;
        }
    }

    /** A single queued check per operation; long native work never causes an assumed success. */
    private static void scheduleOperationCheck(RimeOperationController.Operation<RimeOperationNotifications> operation) {
        if (!operations.matches(operation.id)) return;
        operationChecks.schedule(() -> {
            if (!operations.matches(operation.id)) return;
            Runnable check = () -> {
                try {
                    synchronized (Rime.class) {
                        if (!operations.matches(operation.id)) return;
                        int state = getRimeMaintenanceState(operation.id);
                        if (state == NATIVE_SUCCESS || state == NATIVE_FAILURE) operations.nativeFinished(operation.id, state == NATIVE_SUCCESS);
                        else if (state != NATIVE_PREPARING && state != NATIVE_RUNNING) {
                            operations.finish(operation.id, false,
                                    "部署状态异常：引擎维护已停止或被替换，未收到完整的结束回调");
                        }
                    }
                } catch (RuntimeException | LinkageError e) {
                    operations.finish(operation.id, false, "无法确认引擎任务状态：" + e);
                }
                scheduleOperationCheck(operation);
            };
            if (operation.owner instanceof Rime) {
                Rime owner = (Rime) operation.owner;
                if (!owner.dispatcher.tryDispatch(check)) {
                    operations.finish(operation.id, false, "引擎工作队列已关闭，任务跟踪已中断");
                }
            } else check.run();
        }, 5, TimeUnit.SECONDS);
    }

    private boolean processKeyInner(int value, int modifiers, boolean isVirtual) {
        //lastAsciiTipsText = getAsciiTipsText();
        boolean handled = processRimeKey(value, modifiers);
        emitResponse();
        if (!handled) {
            handleRimeMessage(
                    9, // RimeMessage.MessageType.Key,
                    new Object[]{value, modifiers, isVirtual}
            );
        }
        return handled;
    }

    private String getAsciiTipsText() {
        RimeProto.Status status = getRimeStatus();
        if (status.isAsciiMode()) {
            return "En";
        } else if (status.getSchemaName() != null &&
                !status.getSchemaName().startsWith(".")) {
            // Java equivalent of take(2)
            return status.getSchemaName();
            //return status.getSchemaName().length() >= 2 ? status.getSchemaName().substring(0, 2) : status.getSchemaName();
        } else {
            return "";
        }
    }

    public void emitResponse() {
        emitResponse(Rime.getRimeCommit());
    }

    private void emitResponse(RimeProto.Commit commit) {
        handleRimeMessage(4, new Object[]{commit});

        RimeProto.Context context = getRimeContext();
        handleRimeMessage(5, new Object[]{context.getComposition()});

        //if (context.getComposition().getLength() <= 0 && !lastAsciiTipsText.equals(getAsciiTipsText())) {
        //    showAsciiSwitchTips();
        //}

        if (getRimeOption("paging_mode")) {
            handleRimeMessage(6, new Object[]{context.getMenu()});
        } else {
            CandidateItem[] candidates = getRimeCandidates(0, 1);
            handleRimeMessage(
                    8,
                    new Object[]{candidates.length, candidates}
            );
        }
        handleRimeMessage(7, new Object[]{getRimeStatus()});
    }

    public static void handleRimeMessage(int type, Object[] params) {
        RimeDeploymentService.LogChannel channel = workerLogs;
        if (channel != null) {
            if (type == 10) channel.nativeLog(params);
            return;
        }
        // JNI forwards task stages and native errors; preserve severity for unrecognized errors.
        if (type == 10) {
            long id = callbackOperationId(params, 2);
            RimeOperationNotifications current = operations.task(id);
            boolean error = params != null && params.length > 1 && "error".equals(params[1]);
            // Automatic startup normally stays silent, but initialization errors need a result too.
            if (current == null && error) current = ensureOperationTask(id);
            if (current != null && params.length > 0) {
                String source = params.length > 3 ? String.valueOf(params[3]) : (error ? "E" : "I");
                boolean progress = params.length <= 4 || !"raw".equals(params[4]);
                current.onEngineLog(String.valueOf(params[0]), error, source, progress);
            }
            return;
        }
        // 1. 调用静态工厂方法创建消息
        RimeMessage<?> message = RimeMessage.nativeCreate(type, params);

        if (message instanceof RimeMessage.DeployMessage) {
            long id = callbackOperationId(params, 1);
            if (!operations.matches(id)) return;
            RimeMessage.DeployMessage.State state = ((RimeMessage.DeployMessage) message).getData();
            // Process the operation before UI listeners, including while the service is closing.
            if (state == RimeMessage.DeployMessage.State.Start) {
                RimeOperationNotifications task = ensureOperationTask(id);
                RimeOperationController.Operation<RimeOperationNotifications> operation = operations.current();
                if (task != null && operation != null && operation.id == id && !operation.synchronization) {
                    task.stage("生成 OpenCC 转换词典");
                    OpenCCDictManager.buildOpenCCDict();
                }
            } else {
                operations.nativeFinished(id, state == RimeMessage.DeployMessage.State.Success);
            }
        }

        dispatchMessage(message);
    }

    private static void dispatchMessage(RimeMessage<?> message) {
        // 2. 日志记录 (//Timber 在 Java 中推荐使用占位符或字符串拼接)
        //Timber.d("Handling %s", message);

        // 3. 遍历并执行所有处理器
        // 假设 rimeMessageHandlers 是一个 List<Consumer<RimeMessage<?>>>
        // 或者类似的函数式接口集合
        for (Consumer<RimeMessage<?>> handler : rimeMessageHandlers) {
            try { handler.accept(message); }
            catch (RuntimeException e) { Log.e("rime", "Rime message listener failed", e); }
        }

        // 4. 发送到 Flow (MutableSharedFlow 的 tryEmit 在 Java 中可以直接调用)
        messageFlow_.tryEmit(message);
    }

    private static long callbackOperationId(Object[] params, int index) {
        if (params == null || params.length <= index) return 0;
        try { return Long.parseLong(String.valueOf(params[index])); }
        catch (NumberFormatException ignored) { return 0; }
    }

    private static RimeOperationNotifications ensureOperationTask(long id) {
        return operations.attach(id, () -> {
            RimeOperationController.Operation<RimeOperationNotifications> operation = operations.current();
            RimeOperationNotifications task = operation.synchronization
                    ? RimeOperationNotifications.synchronization(LuaApplication.getInstance(), Config.getGroup())
                    : RimeOperationNotifications.deployment(LuaApplication.getInstance(), Config.getGroup());
            task.started();
            return task;
        });
    }

    public void handleRimeMessage(RimeMessage<?> message) {
        if (message instanceof RimeMessage.SchemaMessage) {
            applyCloudHistoryOptions();
            RimeProto.Status status = getRimeStatus();
            if (status != null) cacheInitialStatus(status);
        } else if (message instanceof RimeMessage.OptionMessage) {
            RimeMessage.OptionMessage msg = (RimeMessage.OptionMessage) message;
            RimeProto.Status status = getRimeStatus();
            if (status == null) return;
            isComposing=status.isComposing();
            this.statusCached = status;
            updateSchemaCached(status);

            if ("ascii_mode".equals(msg.getData().getOption())) {
                isAsciiMode =status.isAsciiMode();
                showAsciiSwitchTips();
            }

        } else if (message instanceof RimeMessage.DeployMessage) {
            // The static native entry point already handled the matching operation exactly once.

        } else if (message instanceof RimeMessage.CompositionMessage) {
            RimeProto.Context.Composition data = ((RimeMessage.CompositionMessage) message).getData();
            isComposing=statusCached.isComposing();
            this.compositionCached = data;
         } else if (message instanceof RimeMessage.CandidateMenuMessage) {
            RimeProto.Context.Menu menu = ((RimeMessage.CandidateMenuMessage) message).getData();
            paging = menu.getPageNumber() != 0;
            hasMenu = menu.getCandidates() != null && menu.getCandidates().length!=0;

        } else if (message instanceof RimeMessage.CandidateListMessage) {
            RimeMessage.CandidateListMessage.Data list = ((RimeMessage.CandidateListMessage) message).getData();
            hasMenu = list.getCandidates() != null && list.getCandidates().length!=0;

        } else if (message instanceof RimeMessage.StatusMessage) {
            RimeProto.Status status = ((RimeMessage.StatusMessage) message).getData();
            if (status != null) cacheInitialStatus(status);
        }
    }

    private void updateSchemaCached(RimeProto.Status status) {
        try {
            String schemaId = status.getSchemaId();
            String schemaName = status.getSchemaName();
            // Engine response update won't send SchemaMessage, but usually update RimeStatus
            if (schemaCached==null||!schemaId.equals(schemaCached.getSchemaId())) {
                schemaCached = new RimeSchema(schemaId);
                // notify downstream consumers that schema has changed
                RimeMessage.SchemaMessage message = new RimeMessage.SchemaMessage(
                        new SchemaItem(schemaId, schemaName)
                );
                messageFlow_.tryEmit(message);
            }
        }catch (Exception e){
            e.printStackTrace();
        }

    }

    private void showAsciiSwitchTips() {
        //Function.printStackTrace("showAsciiSwitchTips");
        if (!getShowAsciiSwitchTips()) return;
        String tipsText = getAsciiTipsText();
        if (tipsText.isEmpty()) return;

        RimeProto.Context.Composition tips = new RimeProto.Context.Composition(tipsText);
        handleRimeMessage(5, new Object[]{tips});

        // Cancel previous job if running
        ScheduledFuture<?> prevJob = asciiSwitchTipsJob.getAndSet(null);
        if (prevJob != null) {
            prevJob.cancel(true);
        }

        // Schedule the new job (1000L delay)
        Runnable job = () -> {
            RimeProto.Context ctx = getRimeContext();
            handleRimeMessage(5, new Object[]{ctx.getComposition()});
        };
        asciiSwitchTipsJob.set(scheduler.schedule(job, 1000L, TimeUnit.MILLISECONDS));
    }
    // Schema/Option 可能在 Native 创建 session 的过程中回调。缓存查询延后到
    // 当前 JNI 操作返回之后；不能在回调内再次触发 session 创建。
    private final Rime.Consumer<RimeMessage<?>> mMessageHandler = this::onRimeMessage;

    private void onRimeMessage(RimeMessage<?> message) {
        if (closing) return;
        // Native synchronization uses deploy notifications internally; its UI reports sync results.
        if(syncing&&message instanceof RimeMessage.DeployMessage)return;
        if (message instanceof RimeMessage.SchemaMessage || message instanceof RimeMessage.OptionMessage) {
            if (isReady()) dispatcher.tryDispatch(() -> {
                synchronized (Rime.class) {
                    if (isReady()) handleRimeMessage(message);
                }
            });
        } else {
            handleRimeMessage(message);
            // 若部署完成通知晚于 startupRime 返回，也在工作队列重新读取状态。
            if (message instanceof RimeMessage.DeployMessage
                    && ((RimeMessage.DeployMessage) message).getData() == RimeMessage.DeployMessage.State.Success
                    && isReady()) {
                dispatcher.tryDispatch(() -> {
                    synchronized (Rime.class) {
                        if (isReady()) publishCurrentStatus(readCurrentStatus());
                    }
                });
            }
        }
    }

    public void startup() {
        synchronized (lifecycleLock) {
            if (closing || lifecycleImpl.getCurrentState() != RimeLifecycle.State.STOPPED) return;
            if (appContext.isStorageAvailable()) {
                registerRimeMessageHandler(mMessageHandler);
                lifecycleImpl.emitState(RimeLifecycle.State.STARTING);
                dispatcher.start();
            }
        }
    }

    public void finalize() {
        synchronized (lifecycleLock) {
            if (lifecycleImpl.getCurrentState() == RimeLifecycle.State.STOPPED) return;
            if (!closing) {
                closing = true;
                cancelBackground();
                lifecycleImpl.emitState(RimeLifecycle.State.STOPPING);
            }
        }
        operations.stop(this, "输入法正在关闭，任务跟踪已中断");
        unregisterRimeMessageHandler(mMessageHandler);
        scheduler.shutdownNow();
        // 不能持有生命周期锁等待工作线程；STARTING 状态也必须完成清理。
        dispatcher.stop();
    }


    // --- Companion Object / Static JNI Methods ---

    static {
        System.loadLibrary("rime_jni");
    }

    // Read-only library metadata; available before the engine starts.
    public static native String getLibrimeVersion();
    public static native String getLuaVersion();
    public static native String getOpenCCVersion();

    // Callbacks may register/unregister on the UI thread while native Rime emits messages.
    private static final CopyOnWriteArrayList<Consumer<RimeMessage<?>>> rimeMessageHandlers = new CopyOnWriteArrayList<>();

    private static RimeProto.Status readCurrentStatus() {
        try {
            applyCloudHistoryOptions();
            return getRimeStatus();
        } catch (RuntimeException e) {
            Log.w("rime", "Unable to read initial schema status", e);
            return null;
        }
    }

    private void cacheInitialStatus(RimeProto.Status status) {
        if (status == null) return;
        statusCached = status;
        isComposing = status.isComposing();
        isAsciiMode = status.isAsciiMode();
        updateSchemaCached(status);
    }

    private void publishCurrentStatus(RimeProto.Status status) {
        if (!isReady() || status == null || TextUtils.isEmpty(status.getSchemaId())) return;
        // 使用 READY 前已取得的状态，不再从另一个线程触发首次 session 创建。
        handleRimeMessage(7, new Object[]{status});
        String name = TextUtils.isEmpty(status.getSchemaName()) ? status.getSchemaId() : status.getSchemaName();
        handleRimeMessage(1, new Object[]{status.getSchemaId() + "/" + name});
    }

    // Preserve the public Java/Lua API; native work also receives its immutable task id.
    // init
    public static synchronized void startupRime(
            String sharedDir,
            String userDir,
            String versionName,
            boolean fullCheck
    ) {
        launchRime(sharedDir, userDir, versionName, fullCheck, beginDeployment(null, fullCheck));
    }

    private static native boolean startupRimeForOperation(String sharedDir, String userDir,
            String versionName, boolean fullCheck, long operationId, boolean compiledOnly);
    private static native boolean workspaceNeedsUpdate();
    private static native void recordWorkspaceUpdate();

    private static boolean openCompiled(File group) {
        return startupRimeForOperation(DataManager.getSharedDataDir().getAbsolutePath(), group.getAbsolutePath(),
                BuildConfig.BUILD_VERSION_NAME, false, 0, true);
    }

    static void compileWorkspace(File user, String shared, long id, String importedSchema,
            RimeDeploymentService.LogChannel channel) throws IOException {
        workerLogs = channel;
        try {
            channel.event(RimeDeploymentService.STAGE, "后台编译方案与词库");
            if (!startupRimeForOperation(shared, user.getAbsolutePath(), BuildConfig.BUILD_VERSION_NAME, true, id, false))
                throw new IOException("引擎未能启动后台部署");
            joinRimeMaintenance();
            if (getRimeMaintenanceState(id) != NATIVE_SUCCESS) throw new IOException("引擎编译失败，请查看执行记录");
            if (importedSchema != null && !new File(user, "build/" + importedSchema + ".schema.yaml").isFile()) {
                // WorkspaceUpdate only visits enabled schemas and their dependencies.
                channel.event(RimeDeploymentService.STAGE, "编译导入的方案：" + importedSchema);
                if (!deployRimeSchemaFile(new File(user, importedSchema + ".schema.yaml").getAbsolutePath()))
                    throw new IOException("导入方案编译失败：" + importedSchema);
            }
            channel.event(RimeDeploymentService.STAGE, "验证新工作区的输入方案");
            SchemaItem[] schemas = getRimeSchemaList();
            if (schemas.length == 0 || !new File(user, "build/default.yaml").isFile()) throw new IOException("没有生成可用的方案列表");
            for (SchemaItem schema : schemas) {
                String name = schema.getId();
                try (RimeConfig config = RimeConfig.openSchema(name)) {
                    if (!name.equals(config.getString("schema/schema_id")) || !selectRimeSchema(name)
                            || !name.equals(getRimeStatus().getSchemaId())) throw new IOException("方案验证失败：" + name);
                }
            }
        } finally {
            try { exitRimeForOperation(); } finally { workerLogs = null; }
        }
    }

    public static synchronized void exitRime() {
        RimeOperationController.Operation<RimeOperationNotifications> operation = operations.current();
        try { exitRimeForOperation(); }
        finally {
            if (operation != null) operations.finish(operation.id, false, "引擎已关闭，任务跟踪已中断");
        }
    }

    private static native void exitRimeForOperation();

    public static synchronized native boolean deployRimeSchemaFile(String schemaFile);

    public static synchronized native boolean deployRimeConfigFile(
            String fileName,
            String versionKey
    );

    public static synchronized boolean syncRimeUserData() {
        if (operations.current() != null) return false;
        RimeOperationNotifications task = RimeOperationNotifications.synchronization(
                LuaApplication.getInstance(), Config.getGroup());
        RimeOperationController.Operation<RimeOperationNotifications> operation = operations.begin(null, true, task);
        task.started();
        try {
            boolean started = syncRimeUserDataForOperation(operation.id);
            if (started) scheduleOperationCheck(operation);
            else operations.finish(operation.id, false, "同步未启动，引擎正在维护，请稍后重试");
            return started;
        } catch (RuntimeException | LinkageError e) {
            operations.finish(operation.id, false, "用户词库同步未能启动：" + e);
            throw e;
        }
    }

    private static native boolean syncRimeUserDataForOperation(long operationId);
    private static native int getRimeMaintenanceState(long operationId);
    private static native void joinRimeMaintenance();
    private static native String getRimeSyncDirectory();

    // input
    public static synchronized native boolean processRimeKey(
            int keycode,
            int mask
    );

    public static synchronized native boolean commitRimeComposition();

    public static synchronized native void clearRimeComposition();

    // output
    public static synchronized native RimeProto.Commit getRimeCommit();

    public static synchronized native RimeProto.Context getRimeContext();

    public static synchronized native RimeProto.Status getRimeStatus();

    // runtime options
    public static synchronized native void setRimeOption(
            String option,
            boolean value
    );

    public static synchronized native boolean getRimeOption(String option);

    public static synchronized native SchemaItem[] getRimeSchemaList();

    public static synchronized native String getCurrentRimeSchema();

    public static synchronized native boolean selectRimeSchema(String schemaId);

    // testing
    public static synchronized native boolean simulateRimeKeySequence(String keySequence);

    public static synchronized native String getRimeRawInput();

    public static synchronized native int getRimeCaretPos();

    public static synchronized native void setRimeCaretPos(int caretPos);

    public static synchronized native boolean selectRimeCandidateOnCurrentPage(int index);

    public static synchronized native boolean deleteRimeCandidateOnCurrentPage(int index);

    public static synchronized native boolean selectRimeCandidate(int index);

    public static synchronized native boolean forgetRimeCandidate(int index);

    public static synchronized native boolean changeRimeCandidatePage(boolean backward);

    public static synchronized native boolean highlightRimeCandidate(int index);

    public static synchronized native int getHighlightRimeCandidate();

    public static synchronized native SchemaItem[] getAvailableRimeSchemaList();

    public static synchronized native SchemaItem[] getSelectedRimeSchemaList();

    public static synchronized native boolean selectRimeSchemas(String[] schemaIds);

    public static synchronized native CandidateItem[] getRimeCandidates(
            int startIndex,
            int limit
    );

    public String getComposingText() {
        RimeProto.Context.Composition cc = getCompositionCached();
        if(cc!=null)
           return cc.getCommitTextPreview();
        return "";
    }


    @FunctionalInterface
    public interface Consumer<T> {

        /**
         * Performs this operation on the given argument.
         *
         * @param t the input argument
         */
        void accept(T t);

        /**
         * Returns a composed {@code Consumer} that performs, in sequence, this
         * operation followed by the {@code after} operation. If performing either
         * operation throws an exception, it is relayed to the caller of the
         * composed operation.  If performing this operation throws an exception,
         * the {@code after} operation will not be performed.
         *
         * @param after the operation to perform after this operation
         * @return a composed {@code Consumer} that performs in sequence this
         * operation followed by the {@code after} operation
         * @throws NullPointerException if {@code after} is null
         */
        default Consumer<T> andThen(Consumer<? super T> after) {
            Objects.requireNonNull(after);
            return (T t) -> {
                accept(t);
                after.accept(t);
            };
        }
    }

    public static void registerRimeMessageHandler(Consumer<RimeMessage<?>> handler) {
        rimeMessageHandlers.addIfAbsent(handler);
    }

    public static void unregisterRimeMessageHandler(Consumer<RimeMessage<?>> handler) {
         rimeMessageHandlers.remove(handler);
    }

    public static void unregisterAllRimeMessageHandlers() {
        rimeMessageHandlers.clear();
    }
}
