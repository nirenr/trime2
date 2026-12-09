/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.dialog;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.TextView;

import com.osfans.trime.core.RimeOperationNotifications;

/** Direct notification destination; this activity only observes the specified existing task. */
public final class RimeOperationActivity extends Activity {
    public static final String EXTRA_OPERATION_ID = "rime.operation.id";
    private int generation;

    @Override protected void onCreate(Bundle state) {
        setTheme(android.R.style.Theme_Material_Dialog_NoActionBar);
        super.onCreate(state);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        showOperation(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent); setIntent(intent); showOperation(intent);
    }

    private void showOperation(Intent intent) {
        final int requested = ++generation;
        TextView loading = new TextView(this); loading.setPadding(32, 32, 32, 32);
        loading.setBackgroundColor(0xff18212e); loading.setTextColor(0xffe3e9f2);
        loading.setText("正在读取执行记录…"); setContentView(loading);
        RimeOperationNotifications.find(this, intent.getStringExtra(EXTRA_OPERATION_ID), operation -> {
            if (requested != generation || isFinishing() || isDestroyed()) return;
            if (operation == null) {
                loading.setText("此任务的执行记录已清理。");
                loading.setOnClickListener(view -> finish()); return;
            }
            RimeOperationProgressView content = new RimeOperationProgressView(this, operation, this::finish);
            setContentView(content, new ViewGroup.LayoutParams(-1, -1));
            Window window = getWindow();
            window.setLayout(Math.min(Math.round(680 * getResources().getDisplayMetrics().density),
                    Math.round(getResources().getDisplayMetrics().widthPixels * .94f)), content.preferredHeight());
        });
    }
}
