/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.dialog;

import android.app.Activity;
import android.app.Dialog;
import android.app.Application;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Toast;

import com.osfans.trime.Config;
import com.osfans.trime.core.RimeOperationNotifications;

/** Opens one task history without owning, restarting or cancelling the engine operation. */
public final class RimeOperationDialog {
    private RimeOperationDialog() {}

    public static void show(Context context, IBinder token, RimeOperationNotifications operation) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (context instanceof Activity && (((Activity) context).isFinishing()
                    || ((Activity) context).isDestroyed())) return;
            Dialog dialog = new Dialog(context, Config.getDialogTheme());
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            RimeOperationProgressView content = new RimeOperationProgressView(context, operation, dialog::dismiss);
            // A plain dialog gives its weighted log area the full window height on the first frame.
            dialog.setContentView(content, new ViewGroup.LayoutParams(-1, -1));
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.setCanceledOnTouchOutside(false);
            if (context instanceof Activity) dismissWhenStopped((Activity) context, dialog);
            try {
                AppearanceDialogSupport.show(dialog, token);
                dialog.getWindow().setLayout(Math.min(Math.round(680 * context.getResources().getDisplayMetrics().density),
                        Math.round(context.getResources().getDisplayMetrics().widthPixels * .94f)), content.preferredHeight());
            } catch (RuntimeException e) {
                dialog.dismiss();
                Toast.makeText(context.getApplicationContext(), "任务已在后台运行，点击通知查看进度", Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void dismissWhenStopped(Activity activity, Dialog dialog) {
        Application application = activity.getApplication();
        Application.ActivityLifecycleCallbacks listener = new Application.ActivityLifecycleCallbacks() {
            public void onActivityCreated(Activity owner, Bundle state) {}
            public void onActivityStarted(Activity owner) {}
            public void onActivityResumed(Activity owner) {}
            public void onActivityPaused(Activity owner) {}
            public void onActivityStopped(Activity owner) { if (owner == activity) hide(); }
            public void onActivitySaveInstanceState(Activity owner, Bundle state) {}
            public void onActivityDestroyed(Activity owner) { if (owner == activity) hide(); }
            private void hide() {
                dialog.dismiss(); application.unregisterActivityLifecycleCallbacks(this);
            }
        };
        application.registerActivityLifecycleCallbacks(listener);
        dialog.setOnDismissListener(ignored -> application.unregisterActivityLifecycleCallbacks(listener));
    }
}
