/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.dialog;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.widget.Toast;

import com.osfans.trime.TrimeService;
import com.osfans.trime.core.Rime;
import com.osfans.trime.core.RimeOperationNotifications;

/** Home menu and Function commands observe the same engine-owned task. */
public final class UserDataSyncDialog {
    private UserDataSyncDialog() {}

    public static void show(TrimeService service) {
        show(service, service.getRime(), service.getToken());
    }

    public static void show(Activity activity) {
        TrimeService service = TrimeService.getInstance();
        show(activity, service == null ? null : service.getRime(), null);
    }

    private static void show(Context context, Rime rime, IBinder token) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (context instanceof Activity && (((Activity) context).isFinishing()
                    || ((Activity) context).isDestroyed())) return;
            RimeOperationNotifications running = rime == null ? null : rime.currentOperation();
            if (running != null) { RimeOperationDialog.show(context, token, running); return; }
            if (rime == null || !rime.isReady()) {
                Toast.makeText(context, "输入法尚未就绪或正在维护，请稍后重试", Toast.LENGTH_LONG).show(); return;
            }
            if (Rime.isComposing()) {
                Toast.makeText(context, "请先上屏或清空当前输入，再同步用户词库", Toast.LENGTH_LONG).show(); return;
            }
            if (!rime.requestUserDataSync(null,
                    operation -> RimeOperationDialog.show(context, token, operation))) {
                Toast.makeText(context, "引擎忙，未开始同步，请稍后重试", Toast.LENGTH_LONG).show();
            }
        });
    }
}
