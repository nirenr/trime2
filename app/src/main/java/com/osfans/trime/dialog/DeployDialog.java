/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.dialog;

import android.content.Context;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.widget.Toast;

import com.osfans.trime.TrimeService;
import com.osfans.trime.core.Rime;
import com.osfans.trime.core.RimeOperationNotifications;

/** Deployment entry point; the engine owns progress and its retained execution history. */
public final class DeployDialog {
    private final Context context;

    public DeployDialog(Context context) { this.context = context; }
    public void show() { show(null); }

    public void show(IBinder token) {
        new Handler(Looper.getMainLooper()).post(() -> {
            TrimeService service = TrimeService.getInstance();
            Rime rime = service == null ? null : service.getRime();
            RimeOperationNotifications running = rime == null ? null : rime.currentOperation();
            if (running != null) { RimeOperationDialog.show(context, token, running); return; }
            if (rime == null || !rime.isReady()) {
                Toast.makeText(context, "输入法尚未就绪或正在维护，请稍后重试", Toast.LENGTH_LONG).show(); return;
            }
            if (!rime.requestDeploy(operation -> RimeOperationDialog.show(context, token, operation))) {
                Toast.makeText(context, "引擎忙，未开始部署，请稍后重试", Toast.LENGTH_LONG).show();
            }
        });
    }
}
