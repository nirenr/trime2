/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.dialog;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.osfans.trime.core.RimeOperationLog;
import com.osfans.trime.core.RimeOperationNotifications;

import java.util.Locale;

/** Shared terminal view used by an attached dialog and the notification's dialog activity. */
public final class RimeOperationProgressView extends LinearLayout {
    private static final int INK = 0xffe3e9f2, MUTED = 0xffa5b2c6;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final RimeOperationNotifications operation;
    private final TextView title, status, console;
    private final ProgressBar progress;
    private final ScrollView scroll;
    private final Button close;
    private long renderedRevision = -1;
    private final Runnable update = this::render;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            render();
            if (isAttachedToWindow() && operation.isActive()) main.postDelayed(this, 1000);
        }
    };

    public RimeOperationProgressView(Context context, RimeOperationNotifications operation, Runnable dismiss) {
        super(context); this.operation = operation;
        setOrientation(VERTICAL); setPadding(dp(16), dp(14), dp(16), dp(10));
        setBackground(shape(0xff18212e, 12));
        title = text(18, INK); title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        addView(title, new LayoutParams(-1, -2));
        status = text(13, MUTED); status.setPadding(0, dp(8), 0, dp(10));
        addView(status, new LayoutParams(-1, -2));
        progress = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true); addView(progress, new LayoutParams(-1, dp(3)));

        scroll = new ScrollView(context); scroll.setFillViewport(true);
        scroll.setBackground(shape(0xff0c1119, 8));
        console = text(12, INK); console.setTypeface(Typeface.MONOSPACE);
        console.setTextIsSelectable(true); console.setPadding(dp(12), dp(10), dp(12), dp(12));
        console.setLineSpacing(dp(3), 1f); console.setContentDescription("任务执行记录");
        scroll.addView(console, new ScrollView.LayoutParams(-1, -2));
        LayoutParams logParams = new LayoutParams(-1, 0, 1); logParams.topMargin = dp(10);
        addView(scroll, logParams);

        LinearLayout actions = new LinearLayout(context); actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        Button copy = new Button(context); copy.setText("复制记录"); copy.setAllCaps(false);
        copy.setOnClickListener(view -> copy()); actions.addView(copy, new LayoutParams(-2, -2));
        close = new Button(context); close.setAllCaps(false); close.setOnClickListener(view -> dismiss.run());
        actions.addView(close, new LayoutParams(-2, -2)); addView(actions, new LayoutParams(-1, -2));
        render();
    }

    public int preferredHeight() {
        return Math.max(dp(260), Math.min(dp(540), Math.round(getResources().getDisplayMetrics().heightPixels * .72f)));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow(); operation.addObserver(update); render();
        updateNotificationVisibility();
        main.removeCallbacks(ticker); if (operation.isActive()) main.postDelayed(ticker, 1000);
    }

    @Override protected void onDetachedFromWindow() {
        operation.setProgressVisible(this, false);
        operation.removeObserver(update); main.removeCallbacks(ticker); super.onDetachedFromWindow();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateNotificationVisibility();
    }

    @Override protected void onVisibilityChanged(android.view.View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateNotificationVisibility();
    }

    private void updateNotificationVisibility() {
        // View callbacks can occur during the superclass constructor, before operation is assigned.
        if (operation != null) operation.setProgressVisible(this,
                isAttachedToWindow() && getWindowVisibility() == VISIBLE && isShown());
    }

    private void render() {
        RimeOperationLog.Snapshot snapshot = operation.snapshot();
        String action = snapshot.synchronization ? "用户词库同步" : "Rime 部署";
        title.setText(action + (snapshot.active ? " · 正在执行" : snapshot.success ? " · 已完成" : " · 未完成"));
        status.setText("方案组：" + snapshot.group + "  ·  已用 " + duration(snapshot.elapsed)
                + (snapshot.active ? "\n当前：" + snapshot.stage + "\n本步骤已用 " + duration(snapshot.stageElapsed)
                : "\n" + snapshot.summary));
        progress.setVisibility(snapshot.active ? VISIBLE : GONE);
        close.setText(snapshot.active ? "后台运行" : "关闭");
        if (snapshot.revision == renderedRevision) return;
        boolean atBottom = scroll.getChildCount() == 0 || scroll.getScrollY() + scroll.getHeight()
                >= console.getHeight() - dp(24);
        renderedRevision = snapshot.revision;
        console.setText(records(snapshot));
        if (atBottom) scroll.post(() -> scroll.fullScroll(FOCUS_DOWN));
    }

    private CharSequence records(RimeOperationLog.Snapshot snapshot) {
        SpannableStringBuilder output = new SpannableStringBuilder();
        if (snapshot.omitted > 0) append(output, "… 已省略较早的 " + snapshot.omitted + " 条记录\n", MUTED);
        for (RimeOperationLog.Entry entry : snapshot.entries) {
            String label; int color;
            switch (entry.kind) {
                case RUNNING: label = "> 进行"; color = 0xff7ed7f7; break;
                case COMPLETED: label = "✓ 完成"; color = 0xff9ae6af; break;
                case FAILED: label = "! 失败"; color = 0xffffa4a4; break;
                case WARNING: label = "! 警告"; color = 0xffffd166; break;
                case ERROR: label = "! 错误"; color = 0xffff8f8f; break;
                case EXECUTED: label = "· 已执行"; color = MUTED; break;
                case INFO: label = "· 信息"; color = MUTED; break;
                default: label = "· 记录"; color = MUTED;
            }
            append(output, "[" + duration(entry.elapsed) + "] [" + label + "] " + entry.text + "\n", color);
        }
        if (!snapshot.details.isEmpty()) {
            append(output, "\n" + snapshot.details + "\n", snapshot.success ? MUTED : 0xffffa4a4);
        }
        return output;
    }

    private void copy() {
        RimeOperationLog.Snapshot snapshot = operation.snapshot();
        String text = title.getText() + "\n方案组：" + snapshot.group + "\n" + records(snapshot);
        ClipboardManager clipboard = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("部署与同步记录", text));
            Toast.makeText(getContext(), "已复制执行记录", Toast.LENGTH_SHORT).show();
        }
    }

    private static void append(SpannableStringBuilder target, String text, int color) {
        int start = target.length(); target.append(text);
        target.setSpan(new ForegroundColorSpan(color), start, target.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static String duration(long milliseconds) {
        long seconds = Math.max(0, milliseconds / 1000);
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private TextView text(int size, int color) {
        TextView view = new TextView(getContext()); view.setTextSize(size); view.setTextColor(color); return view;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable(); drawable.setColor(color);
        drawable.setCornerRadius(dp(radius)); return drawable;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
