/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.PopupMenu;
import com.google.gson.JsonArray;
import com.osfans.trime.AiClient;
import com.osfans.trime.VivoGpt;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.StringReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import okhttp3.Request;
import okio.Buffer;
import org.json.JSONArray;
import org.json.JSONObject;

/** Local fake AI calls and actual Android dialogs. No request is sent to an external AI service. */
public final class AiResultInstrumentation extends Instrumentation {
    private int checks;
    private final ArrayList<TestHost> hosts = new ArrayList<>();
    private void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    private static Object field(Object owner, String name) {
        try { Field field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(owner); }
        catch (Exception e) { throw new AssertionError(e); }
    }
    private void ui(Runnable action) {
        Throwable[] failure = {null};
        runOnMainSync(() -> { try { action.run(); } catch (Throwable e) { failure[0] = e; } });
        waitForIdleSync();
        if (failure[0] != null) throw new AssertionError(failure[0]);
    }
    private final class TestHost implements AiResultDialog.Host {
        final ArrayList<AlertDialog> dialogs = new ArrayList<>();
        final ArrayList<String> commits = new ArrayList<>();
        @Override public AlertDialog show(AlertDialog dialog) {
            dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            dialog.show(); dialogs.add(dialog); return dialog;
        }
        @Override public void commit(String text) { commits.add(text); }
        void close() { for (AlertDialog dialog : dialogs) if (dialog.isShowing()) dialog.dismiss(); }
    }
    private static final class Fake implements AiResultDialog.Requester {
        final ArrayList<List<String>> requests = new ArrayList<>();
        final ArrayList<AiClient.ChatCallback> callbacks = new ArrayList<>();
        @Override public void request(List<String> history, AiClient.ChatCallback callback) {
            requests.add(new ArrayList<>(history)); callbacks.add(callback);
        }
        AiClient.ChatCallback last() { return callbacks.get(callbacks.size() - 1); }
        List<String> history() { return requests.get(requests.size() - 1); }
    }
    private static final class CaptureClient extends AiClient {
        JsonArray messages;
        String model, extra;
        CaptureClient() { super("https://example.invalid/v1", "local-test-key"); }
        @Override protected void executeAsyncRequest(String model, JsonArray messages, String extra, AiCallback callback) {
            this.model = model; this.messages = messages; this.extra = extra;
        }
    }
    private AiResultDialog create(Context context, String command, Fake fake) {
        TestHost host = new TestHost(); hosts.add(host);
        return new AiResultDialog(context, host, fake, command, "解释等比数列");
    }
    private PopupMenu menu(AiResultDialog result) {
        AlertDialog dialog = (AlertDialog) field(result, "dialog");
        dialog.getButton(DialogInterface.BUTTON_NEUTRAL).performClick();
        return (PopupMenu) field(result, "more");
    }
    private void choose(AiResultDialog result, int action) {
        PopupMenu menu = menu(result);
        check(menu.getMenu().performIdentifierAction(action, 0), "menu action is handled"); menu.dismiss();
    }
    private static EditText editor(View view) {
        if (view instanceof EditText) return (EditText) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            EditText found = editor(((ViewGroup) view).getChildAt(i)); if (found != null) return found;
        }
        return null;
    }
    private void protocols() throws Exception {
        ui(() -> {
            CaptureClient client = new CaptureClient();
            client.setModel("test-model"); client.setSystemPrompt("系统提示"); client.setPrompt("主题前缀："); client.setExtraParams("{\"temperature\":0.7}");
            client.chatHistory(Arrays.asList("原始问题", "上次回答", "更简洁一些"), new AiClient.AiCallback() {
                @Override public void onSuccess(String s) { throw new AssertionError("fake client must not send requests"); }
                @Override public void onFailure(Exception e) { throw new AssertionError(e); }
            });
            check(client.messages.size() == 4 && client.messages.get(0).getAsJsonObject().get("role").getAsString().equals("system"), "configured AI keeps the theme's system prompt");
            check(client.messages.get(1).getAsJsonObject().get("content").getAsString().equals("主题前缀：原始问题"), "configured prefix is applied to the initial user message only");
            check(client.messages.get(2).getAsJsonObject().get("role").getAsString().equals("assistant")
                    && client.messages.get(2).getAsJsonObject().get("content").getAsString().equals("上次回答"), "configured AI sends assistant history with correct roles");
            check(client.messages.get(3).getAsJsonObject().get("content").getAsString().equals("更简洁一些"), "follow-up prompt has no duplicated theme prefix");
            check(client.model.equals("test-model") && client.extra.contains("temperature"), "configured model and request parameters remain in effect");
        });
        Method build = VivoGpt.class.getDeclaredMethod("chatHistoryRequest", List.class, boolean.class); build.setAccessible(true);
        for (boolean streaming : new boolean[]{false, true}) {
            Request request = (Request) build.invoke(null, Arrays.asList("原始问题", "上次回答", "更详细一些"), streaming);
            Buffer buffer = new Buffer(); request.body().writeTo(buffer);
            JSONObject body = new JSONObject(buffer.readUtf8()); JSONArray messages = body.getJSONArray("messages");
            check(messages.length() == 4 && messages.getJSONObject(2).getString("role").equals("assistant")
                    && messages.getJSONObject(2).getString("content").equals("上次回答"), "BlueLM request includes original prompt, assistant result and follow-up");
            check(body.getString("prompt").equals("更详细一些") && messages.getJSONObject(3).getString("content").equals("更详细一些"), "BlueLM latest prompt matches the final user turn");
            check(request.url().encodedPath().endsWith(streaming ? "/stream" : "/completions"), "BlueLM streaming choice preserves the command's display mode");
        }
        Method stream = VivoGpt.class.getDeclaredMethod("readChatStream", BufferedReader.class, AiClient.ChatCallback.class, StringBuilder.class); stream.setAccessible(true);
        StringBuilder chunks = new StringBuilder(), output = new StringBuilder();
        AiClient.ChatCallback callback = new AiClient.ChatCallback() {
            @Override public void onChunk(String s) { chunks.append(s); }
            @Override public void onSuccess(String s) {}
            @Override public void onFailure(Exception e) { throw new AssertionError(e); }
        };
        stream.invoke(null, new BufferedReader(new StringReader("event:message\ndata:{\"message\":\"前半\"}\n\ndata:{\"message\":\"后半\"}\n\nevent:finish\ndata:{\"message\":\"忽略\"}\n")), callback, output);
        check(output.toString().equals("前半后半") && output.toString().equals(chunks.toString()), "BlueLM complete stream and visible chunks agree");
        boolean failed = false;
        try { stream.invoke(null, new BufferedReader(new StringReader("data:{\"code\":500,\"msg\":\"失败\"}\n")), callback, new StringBuilder()); }
        catch (java.lang.reflect.InvocationTargetException e) { failed = e.getCause() instanceof java.io.IOException; }
        check(failed, "BlueLM application errors are failures, not assistant answers");
        Method parse = VivoGpt.class.getDeclaredMethod("chatResponse", String.class); parse.setAccessible(true);
        check(parse.invoke(null, "{\"code\":0,\"data\":{\"content\":\"回答\"}}").equals("回答"), "BlueLM complete result extraction");
    }
    private void dialogs() throws Exception {
        Context context = new ContextThemeWrapper(getTargetContext(), android.R.style.Theme_Material_Light);
        Fake fake = new Fake(); AiResultDialog result = create(context, "gpt", fake);
        TestHost host = hosts.get(hosts.size() - 1);
        ui(result::start);
        AlertDialog dialog = (AlertDialog) field(result, "dialog");
        AiResponseView response = (AiResponseView) field(result, "response");
        ui(() -> {
            check(dialog.isShowing() && fake.history().equals(Arrays.asList("解释等比数列")), "initial result window sends the original question");
            check(dialog.getButton(DialogInterface.BUTTON_NEUTRAL).getText().toString().equals("更多"), "bottom-left button is More");
            check(!dialog.getButton(DialogInterface.BUTTON_NEUTRAL).isEnabled() && !dialog.getButton(DialogInterface.BUTTON_POSITIVE).isEnabled(), "follow-ups and commit are disabled while generating");
        });
        fake.last().onChunk("**第一次** $x^2$"); waitForIdleSync();
        fake.last().onSuccess("**第一次** $x^2$"); waitForIdleSync();
        ui(() -> {
            check(response.getCommitText().equals("第一次 x²") && response.getRequestText().equals("**第一次** $x^2$"), "rendered result and original request context are kept separately");
            PopupMenu menu = menu(result);
            String[] expected = {"编辑源码", "重新生成", "更简洁一些", "更详细一些"};
            check(menu.getMenu().size() == expected.length, "More has exactly four actions");
            for (int i = 0; i < expected.length; i++) check(menu.getMenu().getItem(i).getTitle().toString().equals(expected[i]), "More action order: " + expected[i]);
            menu.dismiss(); choose(result, 2);
            check(dialog.isShowing() && fake.history().size() == 3 && fake.history().get(1).equals("**第一次** $x^2$"), "concise action keeps the same window and submits the previous result");
        });
        fake.last().onSuccess("简洁结果"); waitForIdleSync();
        ui(() -> {
            EditText original = editor(dialog.getWindow().getDecorView());
            choose(result, 0);
            check(host.dialogs.size() == 1 && dialog.isShowing(), "source mode reuses the result dialog without opening a second window");
            EditText input = editor(dialog.getWindow().getDecorView());
            check(input == original && response.isSourceMode(), "source mode reuses the original preview EditText");
            check((dialog.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM) == 0
                    && input.getShowSoftInputOnFocus(), "source mode permits IME editing in the shared window");
            check(input.getText().toString().equals("简洁结果"), "source editor starts with the current result");
            PopupMenu options = menu(result);
            check(options.getMenu().getItem(0).getTitle().toString().equals("查看预览"), "More switches its first action to preview in source mode");
            options.dismiss();
            input.setText("**用户源码修改** $x^3$");
            check(response.getCommitText().equals("**用户源码修改** $x^3$"), "source mode uses the exact edited source for commit");
            choose(result, 0);
            check((dialog.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM) != 0,
                    "preview restores the original result window IME flags");
        });
        ui(() -> {
            check(response.getCommitText().equals("用户源码修改 x³") && fake.requests.size() == 2,
                    "applying source edits updates preview without sending an AI request: " + response.getCommitText());
            choose(result, 3);
            check(fake.history().size() == 5 && fake.history().get(1).equals("**第一次** $x^2$")
                    && fake.history().get(3).equals("简洁结果") && fake.history().get(4).contains("用户源码修改"), "detailed action submits the full conversation and current source edits");
        });
        fake.last().onFailure(new java.io.IOException("本地测试失败")); waitForIdleSync();
        ui(() -> {
            check(response.getCommitText().equals("用户源码修改 x³") && dialog.getButton(DialogInterface.BUTTON_POSITIVE).isEnabled(), "follow-up failure retains the editable result and enables commit");
            choose(result, 1);
            check(fake.history().size() == 5 && !fake.history().toString().contains("本地测试失败") && fake.history().get(4).contains("重新生成"), "retry preserves successful history and excludes failed requests");
        });
        fake.last().onSuccess("重新生成结果"); waitForIdleSync();
        ui(() -> { dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick(); check(host.commits.equals(Arrays.asList("重新生成结果")) && !dialog.isShowing(), "confirm commits only the current result once"); });
        Fake canceledFake = new Fake(); AiResultDialog canceled = create(context, "gpt", canceledFake);
        ui(() -> { canceled.start(); ((AlertDialog) field(canceled, "dialog")).getButton(DialogInterface.BUTTON_NEGATIVE).performClick(); });
        canceledFake.last().onSuccess("过期结果"); waitForIdleSync();
        check(hosts.get(hosts.size() - 1).commits.isEmpty(), "closing a result window ignores late responses");
        for (String command : new String[]{"gpt1", "gpt2"}) {
            Fake backgroundFake = new Fake(); AiResultDialog background = create(context, command, backgroundFake);
            ui(() -> { background.start(); ((AlertDialog) field(background, "progress")).getButton(DialogInterface.BUTTON_NEUTRAL).performClick(); });
            backgroundFake.last().onSuccess("**后台** $x^2$"); waitForIdleSync();
            ui(() -> {
                AlertDialog shown = (AlertDialog) field(background, "dialog");
                check(shown != null && shown.isShowing() && shown.getButton(DialogInterface.BUTTON_NEUTRAL).getText().toString().equals("更多"), "background completion has the same More menu for " + command);
                choose(background, 2); check(backgroundFake.history().size() == 3, "background result carries first-turn history for " + command); shown.dismiss();
            });
        }
        Fake autoFake = new Fake(); AiResultDialog automatic = create(context, "gpt2", autoFake);
        TestHost autoHost = hosts.get(hosts.size() - 1);
        ui(automatic::start); autoFake.last().onSuccess("**自动** $x^2$"); waitForIdleSync();
        check(autoHost.commits.equals(Arrays.asList("自动 x²")), "gpt2 still commits automatically when progress remains visible");
        Fake streamFail = new Fake(); AiResultDialog retry = create(context, "gpt", streamFail);
        ui(retry::start); streamFail.last().onChunk("部分结果"); streamFail.last().onFailure(new java.io.IOException("重试")); waitForIdleSync();
        ui(() -> choose(retry, 1)); streamFail.last().onChunk("新结果"); streamFail.last().onSuccess("新结果"); waitForIdleSync();
        ui(() -> check(((AiResponseView) field(retry, "response")).getCommitText().equals("新结果"), "initial stream failure retry does not append to stale partial content"));
        ui(() -> {
            try {
                AlertDialog shown = (AlertDialog) field(retry, "dialog"); View decor = shown.getWindow().getDecorView();
                Bitmap bitmap = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
                decor.draw(new Canvas(bitmap));
                try (FileOutputStream output = new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null), "ai-result-preview.png"))) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, output); }
                bitmap.recycle();
            } catch (Exception e) { throw new AssertionError(e); }
        });
    }

    private void sourceModes() throws Exception {
        Context context = new ContextThemeWrapper(getTargetContext(), android.R.style.Theme_Material_Light);
        Fake fake = new Fake(); AiResultDialog result = create(context, "gpt", fake);
        TestHost host = hosts.get(hosts.size() - 1);
        ui(result::start);
        fake.last().onSuccess("**结果** $x^2$"); waitForIdleSync();
        AlertDialog dialog = (AlertDialog) field(result, "dialog");
        AiResponseView response = (AiResponseView) field(result, "response");
        ui(() -> {
            EditText input = editor(dialog.getWindow().getDecorView());
            String preview = response.getCommitText();
            choose(result, 0);
            check(input.getText().toString().equals("**结果** $x^2$"), "unmodified preview opens the original Markdown and TeX");
            choose(result, 0);
            check(response.getCommitText().equals(preview), "unmodified source round trip preserves formatted preview");
            input.getText().append("，预览修改 *保留原样*");
            String edited = response.getCommitText();
            choose(result, 0);
            check(response.getCommitText().equals(edited), "preview edits are carried into source mode");
            choose(result, 0);
            check(response.getCommitText().equals(edited), "unchanged source round trip does not reinterpret edited preview punctuation");
            choose(result, 0);
            input.setText("**源码修改** $z^3$\n\n| A | B |\n| --- | --- |\n| 一 | 二 |");
            choose(result, 2);
            check(response.isSourceMode() && !input.isEnabled(), "AI follow-up keeps source mode and locks the shared editor");
            check(fake.history().get(2).contains("**源码修改** $z^3$"), "follow-up includes current raw source edits");
        });
        fake.last().onFailure(new java.io.IOException("源码重试测试")); waitForIdleSync();
        ui(() -> {
            check(response.isSourceMode() && response.getCommitText().contains("$z^3$"), "failed follow-up retains source mode and literal formulas");
            choose(result, 1);
        });
        fake.last().onSuccess("**新源码** $y^4$"); waitForIdleSync();
        ui(() -> {
            check(response.isSourceMode() && response.getCommitText().equals("**新源码** $y^4$"), "new AI result remains literal when source mode is active");
            EditText input = editor(dialog.getWindow().getDecorView());
            input.getText().append("\n\\frac{1}{2}");
            String raw = input.getText().toString();
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            check(host.commits.equals(Arrays.asList(raw)), "confirm from source mode commits raw Markdown and TeX exactly once");
            check(host.dialogs.size() == 1 && !dialog.isShowing(), "all mode switches keep a single result window");
        });

        Fake formattedFake = new Fake(); AiResultDialog formatted = create(context, "gpt", formattedFake);
        TestHost formattedHost = hosts.get(hosts.size() - 1);
        ui(formatted::start); formattedFake.last().onSuccess("旧结果"); waitForIdleSync();
        ui(() -> {
            AlertDialog shown = (AlertDialog) field(formatted, "dialog");
            AiResponseView view = (AiResponseView) field(formatted, "response");
            choose(formatted, 0);
            editor(shown.getWindow().getDecorView()).setText("**预览上屏** $x^2$\n\n| A | B |\n| --- | --- |\n| 一 | 二 |");
            choose(formatted, 0);
            String preview = view.getCommitText();
            check(preview.contains("预览上屏 x²") && preview.contains("┌") && !preview.contains("**"), "switching edited source to preview formats Markdown, formulas and tables");
            choose(formatted, 0);
            check(view.getCommitText().contains("$x^2$") && view.getCommitText().contains("| A | B |"), "preview formatting never replaces unchanged raw source");
            choose(formatted, 0);
            editor(shown.getWindow().getDecorView()).getText().append("，预览编辑");
            String editedPreview = view.getCommitText();
            shown.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            check(formattedHost.commits.equals(Arrays.asList(editedPreview)), "confirm in preview commits the exact current formatted and edited text");
        });
    }
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try { protocols(); dialogs(); sourceModes(); result.putString("stream", "PASS " + checks + " AI history protocol, More menu, source editor, retries and command behavior checks\n"); }
        catch (Throwable e) { result.putString("stream", "FAILED after " + checks + ": " + android.util.Log.getStackTraceString(e)); }
        finally { ui(() -> { for (TestHost host : hosts) host.close(); }); }
        finish(result.getString("stream").startsWith("PASS") ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }
}
