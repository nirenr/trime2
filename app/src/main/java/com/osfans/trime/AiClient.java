package com.osfans.trime;

import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import okhttp3.*;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Map;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class AiClient {

    private final String baseUrl;
    private final String apiKey;
    private final OkHttpClient httpClient;
    private final Gson gson = new Gson();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private String mModel;
    private String mSystemPrompt;
    private String mPrompt;
    private String mExtraParams;
    private final String cloudCacheId = java.util.UUID.randomUUID().toString();

    public String cloudInputCacheKey() {
        return "configured:" + cloudCacheId + ":" + mModel + ":" + (mExtraParams == null ? 0 : mExtraParams.hashCode());
    }

    /** Builds an independent short IME request without modifying the normal chat client's settings. */
    public Call cloudInputCall(OkHttpClient client, String system, String prompt) {
        JsonObject json = new JsonObject();
        if (mExtraParams != null && !mExtraParams.trim().isEmpty())
            mergeJsonObject(json, JsonParser.parseString(mExtraParams).getAsJsonObject());
        json.addProperty("model", mModel); json.addProperty("stream", false); json.addProperty("n", 1);
        if (!json.has("max_tokens") && !json.has("max_completion_tokens")) json.addProperty("max_tokens", 192);
        JsonArray messages=new JsonArray();
        JsonObject instruction=new JsonObject();instruction.addProperty("role","system");instruction.addProperty("content",system);messages.add(instruction);
        JsonObject input=new JsonObject();input.addProperty("role","user");input.addProperty("content",prompt);messages.add(input);
        json.add("messages",messages);
        HttpUrl address=HttpUrl.parse(baseUrl);
        if(address==null)throw new IllegalArgumentException("Invalid AI URL");
        HttpUrl.Builder url=address.newBuilder();
        if(!address.encodedPath().endsWith("/chat/completions"))url.addPathSegment("chat").addPathSegment("completions");
        if(address.host().endsWith("googleapis.com"))url.addQueryParameter("key",apiKey);
        Request request=new Request.Builder().url(url.build()).header("Authorization","Bearer "+apiKey)
                .post(RequestBody.create(json.toString(),MediaType.get("application/json; charset=utf-8"))).build();
        return client.newCall(request);
    }

    /** A cancellable image request for the handwriting keyboard, isolated from chat history. */
    public Call handwritingCall(OkHttpClient client, String system, byte[] jpeg) {
        return handwritingCall(client, system, "识别这次书写，只返回约定的候选 JSON。", jpeg);
    }

    public Call handwritingCall(OkHttpClient client, String system, String prompt, byte[] jpeg) {
        JsonObject json = new JsonObject();
        if (mExtraParams != null && !mExtraParams.trim().isEmpty())
            mergeJsonObject(json, JsonParser.parseString(mExtraParams).getAsJsonObject());
        json.addProperty("model", mModel);
        json.addProperty("stream", false);
        json.addProperty("n", 1);
        if (!json.has("max_tokens") && !json.has("max_completion_tokens"))
            json.addProperty("max_tokens", 384);
        JsonArray messages = new JsonArray();
        JsonObject instruction = new JsonObject();
        instruction.addProperty("role", "system");
        instruction.addProperty("content", system);
        messages.add(instruction);
        JsonArray content = new JsonArray();
        JsonObject text = new JsonObject();
        text.addProperty("type", "text");
        text.addProperty("text", prompt == null || prompt.isEmpty() ? "识别这次书写，只返回约定的候选 JSON。" : prompt);
        content.add(text);
        JsonObject image = new JsonObject();
        image.addProperty("type", "image_url");
        JsonObject imageUrl = new JsonObject();
        imageUrl.addProperty("url", "data:image/jpeg;base64," + Base64.encodeToString(jpeg, Base64.NO_WRAP));
        image.add("image_url", imageUrl);
        content.add(image);
        JsonObject user = new JsonObject();
        user.addProperty("role", "user");
        user.add("content", content);
        messages.add(user);
        json.add("messages", messages);
        HttpUrl address = HttpUrl.parse(baseUrl);
        if (address == null) throw new IllegalArgumentException("Invalid AI URL");
        HttpUrl.Builder url = address.newBuilder();
        if (!address.encodedPath().endsWith("/chat/completions"))
            url.addPathSegment("chat").addPathSegment("completions");
        if (address.host().endsWith("googleapis.com")) url.addQueryParameter("key", apiKey);
        return client.newCall(new Request.Builder().url(url.build())
                .header("Authorization", "Bearer " + apiKey)
                .post(RequestBody.create(json.toString(), MediaType.get("application/json; charset=utf-8"))).build());
    }

    public void setModel(String model) {
        mModel = model;
    }

    public void setSystemPrompt(String systemPrompt) {
        mSystemPrompt = systemPrompt;
    }

    public String getSystemPrompt() { return mSystemPrompt; }

    public String getPrompt() { return mPrompt; }

    public void setPrompt(String prompt) {
        mPrompt = prompt;
    }

    public void setExtraParams(String extraParams) {
        mExtraParams = extraParams;
    }

    /**
     * 统一回调接口
     */
    public interface AiCallback {
        void onSuccess(String result);

        void onFailure(Exception e);
    }

    public interface ChatCallback extends AiCallback {
        default void onChunk(String chunk) {}
    }

    /** Send a window-owned conversation without mutating this shared client's session state. */
    public void chatHistory(List<String> turns, AiCallback callback) {
        try {
            executeAsyncRequest(mModel, historyMessages(turns), mExtraParams, callback);
        } catch (Exception e) { postFailure(callback, e); }
    }

    private JsonArray historyMessages(List<String> turns) {
        if (turns.isEmpty() || (turns.size() & 1) == 0) throw new IllegalArgumentException("对话必须以用户消息结束");
        JsonArray messages = new JsonArray();
        if (mSystemPrompt != null && !mSystemPrompt.trim().isEmpty()) {
            JsonObject system = new JsonObject();
            system.addProperty("role", "system"); system.addProperty("content", mSystemPrompt); messages.add(system);
        }
        for (int i = 0; i < turns.size(); i++) {
            JsonObject message = new JsonObject();
            message.addProperty("role", (i & 1) == 0 ? "user" : "assistant");
            message.addProperty("content", (i == 0 && mPrompt != null ? mPrompt : "") + turns.get(i));
            messages.add(message);
        }
        return messages;
    }

    /**
     * 构造方法：仅需传入 Base URL 和 API Key
     */
    public AiClient(String baseUrl, String apiKey) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.apiKey = apiKey;
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(120, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .build();
        mPrompt = "";
    }

    // =========================================================================
    //  单次请求 / 开启新对话方法 (返回 AiSession 实例)
    // =========================================================================

    /**
     * 创建一个新的空白会话
     */

    public AiSession createSession() {
        return createSession(mModel);
    }

    public AiSession createSession(String model) {
        return createSession(model, mSystemPrompt);
    }

    /**
     * 创建带有系统提示词的会话
     */
    public AiSession createSession(String model, String systemPrompt) {
        return new AiSession(this, model, systemPrompt,mExtraParams);
    }

    /**
     * 纯文字聊天（创建新会话并立即异步发送请求，返回 AiSession）
     */
    public AiSession chat(String prompt, AiCallback callback) {
        return chat(mModel, prompt, callback);
    }

    public AiSession chat(String model, String prompt, AiCallback callback) {
        return chat(model, mSystemPrompt, prompt, mExtraParams, callback);
    }

    public AiSession chat(String model, String systemPrompt, String prompt, String extraJsonParams, AiCallback callback) {
        AiSession session = new AiSession(this, model, systemPrompt);
        session.chat(mPrompt+prompt, extraJsonParams, callback);
        return session;
    }

    /**
     * 图片识别 / 图片问答（创建新会话并发送，返回 AiSession）
     */
    public AiSession recognizeImage(byte[] imageBytes, AiCallback callback) {
        return recognizeImage(mModel, mSystemPrompt, mPrompt, imageBytes, "image/jpeg", mExtraParams, callback);
    }

    public AiSession recognizeImage(String prompt, byte[] imageBytes, AiCallback callback) {
        return recognizeImage(mModel, mSystemPrompt, prompt, imageBytes, "image/jpeg", mExtraParams, callback);
    }

    public AiSession recognizeImage(String model, String prompt, byte[] imageBytes, AiCallback callback) {
        return recognizeImage(model, mSystemPrompt, prompt, imageBytes, "image/jpeg", mExtraParams, callback);
    }

    public AiSession recognizeImage(String model, String prompt, byte[] imageBytes, String mimeType, AiCallback callback) {
        return recognizeImage(model, mSystemPrompt, prompt, imageBytes, mimeType, mExtraParams, callback);
    }

    public AiSession recognizeImage(String model, String systemPrompt, String prompt, byte[] imageBytes, String mimeType, String extraJsonParams, AiCallback callback) {
        AiSession session = new AiSession(this, model, systemPrompt);
        session.recognizeImage(prompt, imageBytes, mimeType, extraJsonParams, callback);
        return session;
    }

    /**
     * 语音识别（创建新会话并发送，返回 AiSession）
     */
    public AiSession recognizeAudio(byte[] audioBytes, AiCallback callback) {
        return recognizeAudio(mModel, mSystemPrompt, mPrompt, audioBytes, null, mExtraParams, callback);
    }

    public AiSession recognizeAudio(String model, String prompt, byte[] audioBytes, String audioFormat, AiCallback callback) {
        return recognizeAudio(model, mSystemPrompt, prompt, audioBytes, audioFormat, mExtraParams, callback);
    }

    public AiSession recognizeAudio(String model, String systemPrompt, String prompt, byte[] audioBytes, String audioFormat, String extraJsonParams, AiCallback callback) {
        AiSession session = new AiSession(this, model, systemPrompt);
        session.recognizeAudio(prompt, audioBytes, audioFormat, extraJsonParams, callback);
        return session;
    }

    // =========================================================================
    //  网络请求底层异步封装
    // =========================================================================

    protected void executeAsyncRequest(String model, JsonArray messages, String extraJsonParams, final AiCallback callback) {
        JsonObject json = new JsonObject();

        if (extraJsonParams != null && !extraJsonParams.trim().isEmpty()) {
            try {
                JsonObject extraObj = JsonParser.parseString(extraJsonParams).getAsJsonObject();
                mergeJsonObject(json, extraObj);
            } catch (Exception e) {
                postFailure(callback, new Exception("Invalid extraJsonParams JSON: " + e.getMessage(), e));
                return;
            }
        }

        json.addProperty("model", model);
        json.add("messages", messages);

        RequestBody body = RequestBody.create(
                json.toString(),
                MediaType.get("application/json; charset=utf-8")
        );

        String fullPath = baseUrl.contains("/chat/completions") ? baseUrl : baseUrl + "/chat/completions";
        // 1. 判空检查
        if (baseUrl == null || baseUrl.trim().isEmpty()) {
            postFailure(callback, new IllegalArgumentException("Base URL cannot be null or empty."));
            return;
        }

        String trimmedBaseUrl = baseUrl.trim();

// 2. 校验 Base URL 格式并获取具体英文错误原因
        String errorReason = getUrlErrorReason(trimmedBaseUrl);
        if (errorReason != null) {
            postFailure(callback, new IllegalArgumentException(errorReason));
            return;
        }

// 3. 解析 Base URL（此时已确保一定会解析成功，不会为 null）
        HttpUrl baseUrlObj = HttpUrl.parse(trimmedBaseUrl);

        HttpUrl.Builder urlBuilder = baseUrlObj.newBuilder();

// 如果 baseUrl 本身还没包含 completions 路径，则安全地追加
        if (!baseUrlObj.encodedPath().endsWith("/chat/completions")) {
            urlBuilder.addPathSegment("chat")
                    .addPathSegment("completions");
        }

        // HttpUrl finalUrl = urlBuilder.build();
        // HttpUrl.Builder urlBuilder = HttpUrl.parse(fullPath).newBuilder();
        if (fullPath.contains("googleapis.com")) {
            urlBuilder.addQueryParameter("key", apiKey);
        }

        Request request = new Request.Builder()
                .url(urlBuilder.build())
                .header("Authorization", "Bearer " + apiKey)
                .post(body)
                .build();

        httpClient.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postFailure(callback, e);
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                /*BufferedReader stream = new BufferedReader(new InputStreamReader(response.body().byteStream()));
                String line = stream.readLine();
                while (line!=null) {
                    Log.w("speech", "onResponse: "+line );
                    line = stream.readLine();
                }*/


                try (Response res = response) {

                    String respBody = res.body() != null ? res.body().string() : "";
                    if (!res.isSuccessful()) {
                        postFailure(callback, new Exception("API Request Failed [" + res.code() + "]: " + respBody));
                        return;
                    }

                    JsonObject respJson = gson.fromJson(respBody, JsonObject.class);
                    String content = respJson.getAsJsonArray("choices")
                            .get(0).getAsJsonObject()
                            .getAsJsonObject("message")
                            .get("content").getAsString();

                    postSuccess(callback, content);
                } catch (Exception e) {
                    postFailure(callback, new Exception("Failed to parse API response: " + e.getMessage(), e));
                }
            }
        });
    }
    /**
     * 校验 URL 格式并返回详细的英文错误原因。若 URL 合法，返回 null。
     */
    private String getUrlErrorReason(String urlString) {
        try {
            java.net.URI uri = new java.net.URI(urlString);

            // 检查协议 (Scheme)
            String scheme = uri.getScheme();
            if (scheme == null) {
                return "Invalid Base URL: Missing protocol scheme (must start with 'http://' or 'https://').";
            }
            if (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https")) {
                return "Invalid Base URL: Unsupported protocol scheme '" + scheme + "' (only 'http' and 'https' are allowed).";
            }

            // 检查主机名 (Host)
            if (uri.getHost() == null) {
                return "Invalid Base URL: Missing host name (e.g., 'https://api.openai.com').";
            }

        } catch (java.net.URISyntaxException e) {
            // 返回 Java URI 解析捕获到的具体英文错误原因及位置
            if (e.getIndex() != -1) {
                return String.format("Invalid Base URL syntax at index %d: %s", e.getIndex(), e.getReason());
            } else {
                return "Invalid Base URL syntax: " + e.getReason();
            }
        }

        // 双重校验：确保 OkHttp 能正常解析
        if (okhttp3.HttpUrl.parse(urlString) == null) {
            return "Invalid Base URL: Unable to parse into a valid HTTP/HTTPS URL.";
        }

        return null; // 代表网址合法
    }
    private void postSuccess(final AiCallback callback, final String result) {
        if (callback == null) return;
        mainHandler.post(() -> callback.onSuccess(result));
    }

    private void postFailure(final AiCallback callback, final Exception e) {
        if (callback == null) return;
        mainHandler.post(() -> callback.onFailure(e));
    }

    private void mergeJsonObject(JsonObject target, JsonObject source) {
        for (Map.Entry<String, JsonElement> entry : source.entrySet()) {
            String key = entry.getKey();
            JsonElement value = entry.getValue();

            if (value.isJsonObject() && target.has(key) && target.get(key).isJsonObject()) {
                mergeJsonObject(target.getAsJsonObject(key), value.getAsJsonObject());
            } else {
                target.add(key, value);
            }
        }
    }

    // =========================================================================
    //  会话对象内部类 (保持多轮上下文状态)
    // =========================================================================

    public static class AiSession {
        private final AiClient client;
        private final String model;
        private final JsonArray history = new JsonArray();
        private String lastResponseText = "";
        private String mExtraJsonParams;

        public AiSession(AiClient client, String model) {
            this(client, model, null);
        }

        public AiSession(AiClient client, String model, String systemPrompt) {
            this.client = client;
            this.model = model;
            setSystemPrompt(systemPrompt);
        }

        public AiSession(AiClient client, String model, String systemPrompt, String extraParams) {
            this.client = client;
            this.model = model;
            setSystemPrompt(systemPrompt);
            mExtraJsonParams = extraParams;
        }

        /**
         * 设置或更新系统提示词 (如果已存在系统提示词则覆盖，不存在则插到头部)
         */
        /**
         * 设置或更新系统提示词 (如果已存在系统提示词则覆盖，不存在则插到头部)
         */
        public void setSystemPrompt(String systemPrompt) {
            if (systemPrompt == null || systemPrompt.trim().isEmpty()) {
                return;
            }

            JsonObject systemMsg = new JsonObject();
            systemMsg.addProperty("role", "system");
            systemMsg.addProperty("content", systemPrompt);

            // 1. 如果 history 第一条已经是 system，直接覆盖更新
            if (history.size() > 0) {
                JsonObject firstMsg = history.get(0).getAsJsonObject();
                if (firstMsg.has("role") && "system".equals(firstMsg.get("role").getAsString())) {
                    history.set(0, systemMsg);
                    return;
                }
            } else {
                history.add(systemMsg);
                return;
            }

            // 2. 备份原有的历史元素
            JsonArray temp = history.deepCopy();

            // 3. 循环删除 index 0，直至 history 完全清空（兼容所有 Gson 版本）
            while (history.size() > 0) {
                history.remove(0);
            }

            // 4. 将 system 插入最前面，再把原有的历史记录追加回来
            history.add(systemMsg);
            history.addAll(temp);
        }

        /**
         * 连续对话：发送纯文本消息
         */
        public void chat(String prompt, AiCallback callback) {
            chat(prompt, mExtraJsonParams, callback);
        }

        public void chat(String prompt, String extraJsonParams, AiCallback callback) {
            mExtraJsonParams=extraJsonParams;
            JsonObject userMsg = new JsonObject();
            userMsg.addProperty("role", "user");
            userMsg.addProperty("content", prompt);
            history.add(userMsg);

            executeAndAppendResponse(extraJsonParams, callback);
        }

        /**
         * 连续对话：补充图片问答
         */
        public void recognizeImage(String prompt, byte[] imageBytes, String mimeType, AiCallback callback) {
            recognizeImage(prompt, imageBytes, mimeType, mExtraJsonParams, callback);
        }

        public void recognizeImage(String prompt, byte[] imageBytes, String mimeType, String extraJsonParams, AiCallback callback) {
            mExtraJsonParams=extraJsonParams;
            String base64Image = Base64.encodeToString(imageBytes, Base64.NO_WRAP);
            String dataUrl = "data:" + (mimeType != null ? mimeType : "image/jpeg") + ";base64," + base64Image;

            JsonArray contentArray = new JsonArray();
            JsonObject textObj = new JsonObject();
            textObj.addProperty("type", "text");
            textObj.addProperty("text", prompt != null && !prompt.isEmpty() ? prompt : "请识别并描述这张图片");
            contentArray.add(textObj);

            JsonObject imageObj = new JsonObject();
            imageObj.addProperty("type", "image_url");
            JsonObject imageUrlObj = new JsonObject();
            imageUrlObj.addProperty("url", dataUrl);
            imageObj.add("image_url", imageUrlObj);
            contentArray.add(imageObj);

            JsonObject userMsg = new JsonObject();
            userMsg.addProperty("role", "user");
            userMsg.add("content", contentArray);
            history.add(userMsg);

            executeAndAppendResponse(extraJsonParams, callback);
        }

        /**
         * 连续对话：补充语音识别
         */
        public void recognizeAudio(byte[] audioBytes, AiCallback callback) {
            recognizeAudio(null, audioBytes, null, mExtraJsonParams, callback);
        }

        public void recognizeAudio(String prompt, byte[] audioBytes, String audioFormat, AiCallback callback) {
            recognizeAudio(prompt, audioBytes, audioFormat, mExtraJsonParams, callback);
        }

        public void recognizeAudio(String prompt, byte[] audioBytes, String audioFormat, String extraJsonParams, AiCallback callback) {
            mExtraJsonParams=extraJsonParams;
            String base64Audio = Base64.encodeToString(audioBytes, Base64.NO_WRAP);
            String dataUrl = "data:audio/" + (audioFormat != null ? audioFormat : "wav") + ";base64," + base64Audio;

            JsonArray contentArray = new JsonArray();
            JsonObject textObj = new JsonObject();
            textObj.addProperty("type", "text");
            textObj.addProperty("text", prompt != null && !prompt.isEmpty() ? prompt : "请将音频中的语音内容完整转写为文本，不要添加解释");
            contentArray.add(textObj);

            JsonObject audioObj = new JsonObject();
            audioObj.addProperty("type", "input_audio");
            JsonObject inputAudio = new JsonObject();
            inputAudio.addProperty("data", dataUrl);
            inputAudio.addProperty("format", audioFormat != null ? audioFormat : "wav");
            audioObj.add("input_audio", inputAudio);
            contentArray.add(audioObj);

            JsonObject userMsg = new JsonObject();
            userMsg.addProperty("role", "user");
            userMsg.add("content", contentArray);
            history.add(userMsg);
            Log.w("speech", "recognizeAudio: "+userMsg.toString() );
            executeAndAppendResponse(extraJsonParams, callback);
        }

        private void executeAndAppendResponse(String extraJsonParams, final AiCallback callback) {
            try {
                client.executeAsyncRequest(model, history, extraJsonParams, new AiCallback() {
                    @Override
                    public void onSuccess(String result) {
                        lastResponseText = result;

                        // 收到结果后，同步更新历史上下文
                        JsonObject assistantMsg = new JsonObject();
                        assistantMsg.addProperty("role", "assistant");
                        assistantMsg.addProperty("content", result);
                        history.add(assistantMsg);

                        if (callback != null) {
                            callback.onSuccess(result);
                        }
                    }

                    @Override
                    public void onFailure(Exception e) {
                        if (callback != null) {
                            callback.onFailure(e);
                        }
                    }
                });
            }catch (Exception e){
                if (callback != null) {
                    callback.onFailure(e);
                }
            }
        }

        public String getLastResponseText() {
            return lastResponseText;
        }

        public JsonArray getHistory() {
            return history;
        }
    }
}
