/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.handwriting;

import android.os.Handler;
import android.os.Looper;
import com.osfans.trime.AiClient;
import com.osfans.trime.VivoGpt;
import com.osfans.trime.theme.ThemeManager;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Response;

/** One view-owned, cancellable request at a time, without conversation history or disk caches. */
public final class AiHandwritingClient implements AutoCloseable {
    public interface Result {
        void success(List<String> words);
        void failure(String message);
    }
    private static final class Job {
        final AiClient backend;
        volatile boolean cancelled;
        volatile Call call;
        volatile Future<?> preparation;
        final boolean builtin;
        Job(AiClient backend, boolean builtin) { this.backend = backend; this.builtin = builtin; }
        void cancel() {
            cancelled = true;
            if (preparation != null) preparation.cancel(true);
            if (call != null) call.cancel();
        }
    }
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService renderer = Executors.newSingleThreadExecutor();
    private final OkHttpClient http = new OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false).build();
    private volatile Job active;
    private volatile boolean closed;

    public void recognize(Callable<byte[]> image, Result callback) {
        cancel();
        if (closed) return;
        AiClient configured = ThemeManager.getHandwritingClient();
        boolean builtin = configured == null;
        Job job = new Job(configured, builtin);
        active = job;
        job.preparation = renderer.submit(() -> {
            try {
                byte[] jpeg = image.call();
                if (job.cancelled || closed) return;
                String system = job.builtin ? HandwritingResult.SYSTEM
                        : (job.backend.getSystemPrompt() == null || job.backend.getSystemPrompt().isEmpty()
                        ? HandwritingResult.SYSTEM : job.backend.getSystemPrompt());
                String prompt = job.builtin ? HandwritingResult.PROMPT
                        : (job.backend.getPrompt() == null || job.backend.getPrompt().isEmpty()
                        ? HandwritingResult.PROMPT : job.backend.getPrompt());
                job.call = job.builtin ? VivoGpt.handwritingCall(http, system, prompt, jpeg)
                        : job.backend.handwritingCall(http, system, prompt, jpeg);
                if (job.cancelled || closed) { job.call.cancel(); return; }
                job.call.enqueue(new Callback() {
                    @Override public void onFailure(Call call, IOException e) {
                        deliver(job, callback, null, networkError(e));
                    }
                    @Override public void onResponse(Call call, Response response) {
                        try (Response res = response) {
                            if (!res.isSuccessful()) {
                                deliver(job, callback, null, httpError(res.code()));
                                return;
                            }
                            if (res.body() == null) throw new IOException("AI 返回内容为空");
                            if (res.body().contentLength() > HandwritingResult.MAX_RESPONSE_BYTES)
                                throw new IOException("AI 返回内容过长");
                            try (InputStream input = res.body().byteStream();
                                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                                byte[] buffer = new byte[2048];
                                int size;
                                while ((size = input.read(buffer)) != -1) {
                                    if (job.cancelled || closed) return;
                                    if (output.size() + size > HandwritingResult.MAX_RESPONSE_BYTES)
                                        throw new IOException("AI 返回内容过长");
                                    output.write(buffer, 0, size);
                                }
                                String responseBody = new String(output.toByteArray(), StandardCharsets.UTF_8);
                                List<String> words = job.builtin
                                        ? HandwritingResult.parseBlueResponse(responseBody)
                                        : HandwritingResult.parseResponse(responseBody);
                                deliver(job, callback, words, null);
                            }
                        } catch (IOException e) {
                            deliver(job, callback, null, e.getMessage());
                        } catch (RuntimeException e) {
                            deliver(job, callback, null, "无法解析 AI 返回结果，请检查视觉模型配置");
                        }
                    }
                });
            } catch (Exception e) {
                deliver(job, callback, null, "无法准备识别请求，请检查 AI 配置并重试");
            }
        });
    }

    private void deliver(Job job, Result callback, List<String> words, String error) {
        main.post(() -> {
            if (closed || job.cancelled || active != job) return;
            active = null;
            AiClient current = ThemeManager.getHandwritingClient();
            if ((job.builtin && current != null) || (!job.builtin && job.backend != current))
                callback.failure("AI 配置已变化，请重新识别");
            else if (error != null) callback.failure(error);
            else callback.success(words);
        });
    }

    private static String networkError(IOException e) {
        if (e instanceof SocketTimeoutException || e instanceof java.io.InterruptedIOException)
            return "识别超时，请重试";
        if (e instanceof UnknownHostException) return "无法连接 AI 服务，请检查网络";
        return "识别连接失败，请检查网络和 AI 服务";
    }

    private static String httpError(int code) {
        if (code == 401 || code == 403) return "AI 服务拒绝访问（HTTP " + code + "），请检查密钥和模型权限";
        if (code == 400 || code == 415 || code == 422)
            return "图片请求未被接受（HTTP " + code + "），请确认模型支持图片及接口配置正确";
        if (code == 429) return "AI 请求过于频繁或额度不足，请稍后重试";
        return "AI 服务请求失败（HTTP " + code + "），请稍后重试";
    }

    public void cancel() {
        Job job = active;
        active = null;
        if (job != null) job.cancel();
    }

    @Override public void close() {
        closed = true;
        cancel();
        renderer.shutdownNow();
        main.removeCallbacksAndMessages(null);
        http.dispatcher().cancelAll();
        http.connectionPool().evictAll();
    }
}
