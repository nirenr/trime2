/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.core;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import android.util.Log;
import com.osfans.trime.data.opencc.OpenCCDictManager;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Runs librime maintenance with its own registry, sessions, config and writable user directory. */
public final class RimeDeploymentService extends Service {
    static final int START = 1, LOG = 2, STAGE = 3, READY = 4, FAILED = 5;
    private static final ExecutorService compiler = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Messenger endpoint = new Messenger(new Handler(Looper.getMainLooper(), msg -> {
        if (msg.what != START || msg.replyTo == null) return false;
        Bundle data = msg.getData();
        Messenger client = msg.replyTo;
        compiler.execute(() -> compile(data, client));
        return true;
    }));

    @Override public IBinder onBind(Intent intent) { return endpoint.getBinder(); }

    private void compile(Bundle request, Messenger client) {
        DeploymentWorkspace workspace = null;
        String result;
        int terminal = FAILED;
        LogChannel channel = new LogChannel(client, main);
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            workspace = new DeploymentWorkspace(new File(request.getString("group")), request.getString("token"));
            channel.event(STAGE, "准备方案文件与独立词库工作区");
            String stamp = workspace.prepare();
            channel.event(STAGE, "生成 OpenCC 转换词典");
            List<String> converted = OpenCCDictManager.buildForDeployment(workspace.user);
            Rime.compileWorkspace(workspace.user, request.getString("shared"), request.getLong("id"),
                    request.getString("importedSchema"), channel);
            workspace.seal(converted);
            if (!workspace.unchanged(stamp)) throw new IOException("部署期间方案文件已更改，请重新部署");
            result = stamp;
            terminal = READY;
        } catch (Exception | LinkageError e) {
            result = "后台部署失败：" + e.getMessage();
            if (workspace != null) try { workspace.discard(); }
            catch (IOException cleanup) { Log.w("RimeDeploy", "Unable to discard private workspace", cleanup); }
        }
        channel.event(terminal, result);
    }

    /** Coalesce native log lines into bounded Binder messages, preserving order before the terminal event. */
    static final class LogChannel {
        private final Handler main;
        private final Messenger client;
        private ArrayList<String> lines = new ArrayList<>();
        private int size;
        private final Runnable flush = this::flush;

        LogChannel(Messenger client, Handler main) { this.client = client; this.main = main; }

        synchronized void nativeLog(Object[] args) {
            String message = String.valueOf(args[0]);
            if (message.length() > 8000) message = message.substring(0, 8000) + "…";
            lines.add(message);
            lines.add(String.valueOf(args[1]));
            lines.add(String.valueOf(args[3]));
            lines.add(String.valueOf(args[4]));
            size += message.length() + 100;
            if (size > 16000) flush();
            else if (lines.size() == 4) main.postDelayed(flush, 100);
        }

        private synchronized void flush() {
            if (lines.isEmpty()) return;
            main.removeCallbacks(flush);
            Bundle data = new Bundle();
            data.putStringArrayList("lines", lines);
            lines = new ArrayList<>();
            size = 0;
            post(LOG, data);
        }

        synchronized void event(int what, String value) {
            flush();
            Bundle data = new Bundle();
            data.putString("value", value);
            post(what, data);
        }

        private void post(int what, Bundle data) {
            main.post(() -> {
                Message message = Message.obtain(null, what);
                message.setData(data);
                try { client.send(message); }
                catch (RemoteException ignored) { /* The next request reclaims the abandoned job. */ }
            });
        }
    }
}
