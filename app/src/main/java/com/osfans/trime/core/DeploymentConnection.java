/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import android.content.*;
import android.os.*;
import java.io.File;
import java.util.ArrayList;
import java.util.function.BiConsumer;

/** One binding, one job and one terminal result. Results from a replaced binding cannot be reused. */
final class DeploymentConnection implements ServiceConnection {
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Bundle request = new Bundle();
    private final RimeOperationNotifications task;
    private final BiConsumer<Boolean, String> done;
    private final Runnable timeout = () -> finish(false, "连接后台部署服务超时");
    private boolean bound, closed;

    DeploymentConnection(Context app, File group, String importedSchema, long id,
            RimeOperationNotifications task, BiConsumer<Boolean, String> done) {
        this.app = app.getApplicationContext();
        this.task = task;
        this.done = done;
        request.putString("group", group.getAbsolutePath());
        request.putString("importedSchema", importedSchema);
        request.putString("shared", DataManager.getSharedDataDir().getAbsolutePath());
        request.putString("token", task.getId());
        request.putLong("id", id);
    }

    void start() {
        main.post(() -> {
            if (closed) return;
            try {
                bound = app.bindService(new Intent(app, RimeDeploymentService.class), this, Context.BIND_AUTO_CREATE);
                if (bound) main.postDelayed(timeout, 30000);
                else finish(false, "无法连接后台部署服务");
            } catch (RuntimeException e) { finish(false, "连接部署服务失败：" + e); }
        });
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        if (closed) return;
        main.removeCallbacks(timeout);
        Message work = Message.obtain(null, RimeDeploymentService.START);
        work.setData(request);
        work.replyTo = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
        try { new Messenger(binder).send(work); }
        catch (RemoteException e) { finish(false, "部署进程已退出"); }
    }

    private boolean receive(Message msg) {
        if (closed) return true;
        Bundle data = msg.getData();
        switch (msg.what) {
            case RimeDeploymentService.LOG:
                ArrayList<String> lines = data.getStringArrayList("lines");
                for (int i = 0; lines != null && i + 3 < lines.size(); i += 4) {
                    task.onEngineLog(lines.get(i), "error".equals(lines.get(i+1)), lines.get(i+2), !"raw".equals(lines.get(i+3)));
                }
                break;
            case RimeDeploymentService.STAGE: task.stage(data.getString("value")); break;
            case RimeDeploymentService.READY: finish(true, data.getString("value")); break;
            case RimeDeploymentService.FAILED: finish(false, data.getString("value")); break;
            default: return false;
        }
        return true;
    }

    @Override public void onServiceDisconnected(ComponentName name) { finish(false, "后台部署进程已中断"); }
    @Override public void onBindingDied(ComponentName name) { finish(false, "后台部署连接已失效"); }
    @Override public void onNullBinding(ComponentName name) { finish(false, "后台部署服务不可用"); }

    private void release() {
        closed = true;
        main.removeCallbacks(timeout);
        if (bound) { bound = false; app.unbindService(this); }
    }

    private void finish(boolean ready, String message) {
        if (closed) return;
        release();
        done.accept(ready, message);
    }

    void cancel() { main.post(() -> { if (!closed) release(); }); }
}
