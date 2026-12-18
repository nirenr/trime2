/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import com.osfans.trime.cloud.CloudInputController;
import com.osfans.trime.cloud.CloudResponse;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Cancellable cloud spelling lookup. No input contents or response words are written to logs. */
public final class Cloud implements AutoCloseable {
    private static final String ENDPOINT = "https://www.google.cn/inputtools/request?itc=zh-t-i0-pinyin&num=8&cp=0&cs=1&ie=utf-8&oe=utf-8&app=demopage&text=";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 2, 15, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(4), work -> { Thread t = new Thread(work, "cloud-input"); t.setDaemon(true); return t; });
    private final Set<Query> active = Collections.newSetFromMap(new ConcurrentHashMap<>());
    public Cloud() { workers.allowCoreThreadTimeOut(true); }
    private final class Query implements CloudInputController.Cancel {
        volatile boolean cancelled;
        volatile HttpURLConnection connection;
        Future<?> future;
        @Override public void cancel() {
            cancelled = true;
            if (future != null) future.cancel(true);
            // disconnect can wait for a socket read on some devices; leave cleanup to the worker.
            active.remove(this); workers.purge();
        }
    }
    public CloudInputController.Cancel request(String query, Consumer<List<String>> callback) {
        Query task = new Query(); active.add(task); workers.purge();
        try {
            task.future = workers.submit(() -> {
                List<String> words = Collections.emptyList();
                try {
                    if (task.cancelled) return;
                    HttpURLConnection conn = (HttpURLConnection) new URL(ENDPOINT + URLEncoder.encode(query, "UTF-8")).openConnection();
                    task.connection = conn;
                    conn.setConnectTimeout(4000); conn.setReadTimeout(4000);
                    conn.setRequestProperty("Accept", "application/json");
                    if (!task.cancelled && conn.getResponseCode() == 200) {
                        try (InputStream input = conn.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                            byte[] buffer = new byte[2048]; int read;
                            long deadline = android.os.SystemClock.elapsedRealtime() + 6000;
                            while (!task.cancelled && (read = input.read(buffer)) != -1) {
                                if (android.os.SystemClock.elapsedRealtime() > deadline) throw new java.net.SocketTimeoutException();
                                if (out.size() + read > 64 * 1024) throw new java.io.IOException("Response too large");
                                out.write(buffer, 0, read);
                            }
                            if (!task.cancelled) words = CloudResponse.google(new String(out.toByteArray(), StandardCharsets.UTF_8), query);
                        }
                    }
                } catch (Exception e) {
                    if (!task.cancelled) Log.w("CloudInput", "Cloud lookup unavailable (" + e.getClass().getSimpleName() + ")");
                } finally {
                    if (task.connection != null) task.connection.disconnect();
                    active.remove(task);
                }
                List<String> result = words;
                if (!task.cancelled) main.post(() -> { if (!task.cancelled) callback.accept(result); });
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            active.remove(task); main.post(() -> { if (!task.cancelled) callback.accept(Collections.emptyList()); });
        }
        return task;
    }
    @Override public void close() {
        for (Query task : active) task.cancel();
        workers.shutdownNow();
    }
    private static final class Legacy { static final Cloud client = new Cloud(); static CloudInputController.Cancel request; }
    /** Preserve the Java/Lua extension API while routing it through the maintained spelling provider. */
    public static synchronized void get(String spelling, CloudCallback callback) {
        if (Legacy.request != null) Legacy.request.cancel();
        String query = CloudInputController.normalize(spelling);
        if (query.isEmpty()) { Legacy.client.main.post(() -> callback.onDone(new ArrayList<>())); return; }
        Legacy.request = Legacy.client.request(query, list -> callback.onDone(new ArrayList<>(list)));
    }
    /** Legacy search suggestions are separate from spelling lookup. */
    public static void sug(String text, CloudCallback callback) {
        try {
            HttpUtil.get("https://suggestion.baidu.com/su?p=3&cb=window.bdsug.sug&wd=" + URLEncoder.encode(text, "UTF-8"), response -> {
                ArrayList<String> words = new ArrayList<>();
                if (response.code == 200) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"([^\",:]*)\"").matcher(response.text);
                    while (m.find()) if (!words.contains(m.group(1))) words.add(m.group(1));
                }
                callback.onDone(words);
            });
        } catch (java.io.UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }
    public interface CloudCallback { void onDone(ArrayList<String> list); void onDone(String text); }
}
