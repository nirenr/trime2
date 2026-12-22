/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import com.osfans.trime.AiClient;
import com.osfans.trime.Config;
import com.osfans.trime.TrimeService;
import com.osfans.trime.VivoGpt;
import com.osfans.trime.theme.ThemeManager;

import java.util.List;

/** A result window and its own conversation, shared by all preview-based AI commands. */
public final class AiResultDialog {
    interface Host {
        AlertDialog show(AlertDialog dialog);
        void commit(String text);
    }
    interface Requester { void request(List<String> history, AiClient.ChatCallback callback); }

    private final Context context;
    private final Host host;
    private final Requester requester;
    private final String command, prompt;
    private final AiConversation conversation;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AlertDialog dialog;
    private ProgressDialog progress;
    private AiResponseView response;
    private TextView status;
    private PopupMenu more;
    private boolean busy, closed;
    private int previewImeFlags, previewSoftInputMode;

    public static void start(TrimeService service, String command, String prompt) {
        DisplayManager manager = (DisplayManager) service.getSystemService(Context.DISPLAY_SERVICE);
        Display display = manager.getDisplay(Display.DEFAULT_DISPLAY);
        Context context = display == null ? service : service.createDisplayContext(display);
        AiClient client = ThemeManager.getAiClient();
        Requester requester = (history, callback) -> {
            if (client != null) client.chatHistory(history, callback);
            else VivoGpt.chatHistory(history, command.equals("gpt"), callback);
        };
        new AiResultDialog(context, new Host() {
            @Override public AlertDialog show(AlertDialog dialog) { return service.showWidthDialog(dialog); }
            @Override public void commit(String text) {
                if (!command.equals("gpt2") && !prompt.startsWith("根据以下内容续写") && service.getCurrentInputConnection() != null)
                    service.getCurrentInputConnection().deleteSurroundingText(prompt.length(), 0);
                service.commitTextAndClearComposition(text);
            }
        }, requester, command, prompt).start();
    }

    AiResultDialog(Context context, Host host, Requester requester, String command, String prompt) {
        this.context = context; this.host = host; this.requester = requester;
        this.command = command; this.prompt = prompt; conversation = new AiConversation(prompt);
    }

    void start() {
        if (command.equals("gpt")) showResult();
        else {
            progress = new ProgressDialog(context);
            progress.setMessage("正在生成，请稍后…");
            progress.setCancelable(false);
            progress.setButton(DialogInterface.BUTTON_NEUTRAL, "后台运行", (d, which) -> d.dismiss());
            host.show(progress);
        }
        request(null);
    }

    private void showResult() {
        if (dialog != null) return;
        response = new AiResponseView(context);
        response.setShowSoftInputOnFocus(false);
        int night = context.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        response.setTextColor(night == android.content.res.Configuration.UI_MODE_NIGHT_YES ? 0xffffffff : 0xff000000);
        LinearLayout content = new LinearLayout(context); content.setOrientation(LinearLayout.VERTICAL);
        status = new TextView(context);
        int padding = (int) (16 * context.getResources().getDisplayMetrics().density);
        status.setPadding(padding, padding / 2, padding, padding / 2);
        content.addView(status); content.addView(response);
        dialog = new AlertDialog.Builder(context, Config.getDialogTheme()).setTitle(prompt).setView(content)
                .setPositiveButton(android.R.string.ok, null).setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton("更多", null).create();
        dialog.setOnDismissListener(d -> { closed = true; if (more != null) more.dismiss(); });
        host.show(dialog);
        Window window = dialog.getWindow();
        previewImeFlags = window.getAttributes().flags & WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
        previewSoftInputMode = window.getAttributes().softInputMode;
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (busy || !conversation.hasResult()) return;
            host.commit(response.getCommitText()); dialog.dismiss();
        });
        dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(v -> showMore());
        updateControls();
    }

    private void showMore() {
        if (busy) return;
        more = new PopupMenu(context, dialog.getButton(DialogInterface.BUTTON_NEUTRAL));
        more.getMenu().add(0, 0, 0, response.isSourceMode() ? "查看预览" : "编辑源码").setEnabled(conversation.hasResult());
        AiConversation.Action[] actions = AiConversation.Action.values();
        for (int i = 0; i < actions.length; i++) more.getMenu().add(0, i + 1, i + 1, actions[i].label);
        more.setOnMenuItemClickListener(item -> {
            if (busy || closed) return true;
            if (item.getItemId() == 0) toggleSource();
            else request(actions[item.getItemId() - 1]);
            return true;
        });
        more.show();
    }

    private void toggleSource() {
        response.setSourceMode(!response.isSourceMode());
        Window window = dialog.getWindow();
        if (response.isSourceMode()) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        } else {
            window.setFlags(previewImeFlags, WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            window.setSoftInputMode(previewSoftInputMode);
        }
    }

    private void request(AiConversation.Action action) {
        if (busy || closed) return;
        AiConversation.Request request = conversation.begin(action, response == null ? null : response.getRequestText());
        busy = true; updateControls();
        if (response != null && !conversation.hasResult()) response.setResponse("");
        if (status != null) { status.setVisibility(android.view.View.VISIBLE); status.setText("正在生成，请稍后…"); }
        StringBuilder streamed = new StringBuilder();
        AiClient.ChatCallback callback = new AiClient.ChatCallback() {
            private boolean finished;
            @Override public void onChunk(String chunk) {
                handler.post(() -> {
                    if (closed || finished) return;
                    if (response != null && !conversation.hasResult()) response.appendResponse(chunk);
                    streamed.append(chunk);
                });
            }
            @Override public void onSuccess(String result) {
                handler.post(() -> {
                    if (closed || finished) return;
                    if (result == null || result.trim().isEmpty()) { fail(new IllegalStateException("AI 返回内容为空")); return; }
                    finished = true;
                    if (!conversation.complete(request, result)) return;
                    boolean autoCommit = progress != null && progress.isShowing() && command.equals("gpt2");
                    if (progress != null) { progress.dismiss(); progress = null; }
                    busy = false;
                    if (autoCommit) { closed = true; host.commit(AiResponseView.plainText(result)); return; }
                    showResult(); response.setResponse(result);
                    status.setVisibility(android.view.View.GONE); updateControls();
                });
            }
            private void fail(Exception error) {
                if (closed || finished) return;
                finished = true; conversation.fail(request); busy = false;
                if (progress != null) { progress.dismiss(); progress = null; }
                showResult();
                if (!conversation.hasResult() && streamed.length() > 0) response.setResponse(streamed.toString());
                status.setVisibility(android.view.View.VISIBLE);
                status.setText("生成失败：" + (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
                updateControls();
            }
            @Override public void onFailure(Exception error) { handler.post(() -> fail(error)); }
        };
        try { requester.request(request.messages, callback); }
        catch (Exception error) { callback.onFailure(error); }
    }

    private void updateControls() {
        if (dialog == null) return;
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(!busy && conversation.hasResult());
        dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setEnabled(!busy);
        response.setBusy(busy);
    }
}
