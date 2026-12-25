package com.osfans.trime;

import android.content.DialogInterface;
import android.text.TextUtils;
import android.util.Base64;
import android.util.Log;

import com.androlua.AsyncTaskX;
import com.osfans.trime.theme.ThemeManager;
import com.osfans.trime.util.HttpUtil;

import org.jetbrains.annotations.NotNull;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Headers;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class VivoGpt {


    private static final Charset UTF8 = StandardCharsets.UTF_8;
    private static String TAG = "VivoGpt";
    private static final String appId = BuildConfig.API_ID;
    private static final String appKey = BuildConfig.API_KEY;

    /** Result-dialog requests preserve explicit history for both streamed and complete responses. */
    public static void chatHistory(List<String> turns, boolean streaming, AiClient.ChatCallback callback) {
        try {
            Request request = chatHistoryRequest(turns, streaming);
            new OkHttpClient.Builder().connectTimeout(5, TimeUnit.MINUTES).readTimeout(5, TimeUnit.MINUTES)
                    .build().newCall(request).enqueue(new Callback() {
                @Override public void onFailure(@NotNull Call call, @NotNull IOException e) { callback.onFailure(e); }
                @Override public void onResponse(@NotNull Call call, @NotNull Response response) {
                    try (Response res = response) {
                        if (!res.isSuccessful()) throw new IOException("AI 请求失败：HTTP " + res.code());
                        if (res.body() == null) throw new IOException("AI 返回内容为空");
                        String result;
                        if (streaming) {
                            StringBuilder content = new StringBuilder();
                            try (BufferedReader reader = new BufferedReader(new InputStreamReader(res.body().byteStream(), UTF8))) {
                                readChatStream(reader, callback, content);
                            }
                            result = content.toString();
                        } else result = chatResponse(res.body().string());
                        if (result.trim().isEmpty()) throw new IOException("AI 返回内容为空");
                        callback.onSuccess(result);
                    } catch (Exception e) { callback.onFailure(e); }
                }
            });
        } catch (Exception e) { callback.onFailure(e); }
    }

    private static Request chatHistoryRequest(List<String> turns, boolean streaming) throws Exception {
        if (turns.isEmpty() || (turns.size() & 1) == 0) throw new IllegalArgumentException("对话必须以用户消息结束");
        String path = streaming ? "/vivogpt/completions/stream" : "/vivogpt/completions";
        String query = "requestId=" + UUID.randomUUID();
        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content", "你的名字是蓝心小v，专为输入法服务，输出结果时减少无用的自我介绍和不相关内容"));
        for (int i = 0; i < turns.size(); i++)
            messages.put(new JSONObject().put("role", (i & 1) == 0 ? "user" : "assistant").put("content", turns.get(i)));
        JSONObject data = new JSONObject().put("messages", messages).put("prompt", turns.get(turns.size() - 1))
                .put("model", "BlueLM-Vision-Aid").put("sessionId", UUID.randomUUID().toString())
                .put("extra", new JSONObject().put("enable_thinking", false));
        HashMap<String, String> headers = generateAuthHeaders(appId, appKey, "POST", path, query);
        headers.put("Content-Type", "application/json");
        return new Request.Builder().url("https://api-ai.vivo.com.cn" + path + "?" + query).headers(Headers.of(headers))
                .post(RequestBody.create(okhttp3.MediaType.parse("application/json"), data.toString())).build();
    }

    private static String chatResponse(String body) throws Exception {
        JSONObject root = new JSONObject(body);
        if (root.optInt("code", 0) != 0) throw new IOException("AI 请求失败：" + root.optString("msg", root.optString("message", "未知错误")));
        String content = root.getJSONObject("data").getString("content");
        if (content.trim().startsWith("[")) {
            try {
                JSONArray parts = new JSONArray(content); StringBuilder text = new StringBuilder();
                for (int i = 0; i < parts.length(); i++) text.append(parts.getJSONObject(i).optString("text", ""));
                if (text.length() > 0) return text.toString();
            } catch (JSONException ignored) { /* A normal reply may start with a bracket. */ }
        }
        return content;
    }

    private static void readChatStream(BufferedReader reader, AiClient.ChatCallback callback, StringBuilder content) throws Exception {
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.startsWith("event:")) {
                String event = line.substring(6).trim();
                if (event.equals("error")) throw new IOException("AI 流式请求失败");
                if (event.equals("finish") || event.equals("done") || event.equals("end")) break;
                continue;
            }
            if (!line.startsWith("data:")) continue;
            String data = line.substring(5).trim();
            if (data.equals("[DONE]")) break;
            if (data.isEmpty()) continue;
            JSONObject chunk = new JSONObject(data);
            if (chunk.optInt("code", 0) != 0 || chunk.has("error")) throw new IOException("AI 流式请求失败：" + chunk.optString("msg", "服务返回错误"));
            if (!chunk.has("message")) continue;
            String text = chunk.getString("message");
            content.append(text); callback.onChunk(text);
        }
    }

    /** Quiet, cancellable request for the IME; do not use the chat path's long timeout or debug output. */
    public static Call cloudInputCall(OkHttpClient client, String system, String prompt) throws Exception {
        if (TextUtils.isEmpty(appId) || TextUtils.isEmpty(appKey)) throw new IllegalStateException("BlueLM not configured in this build");
        String path="/vivogpt/completions";
        String query="requestId="+UUID.randomUUID();
        JSONObject data=new JSONObject();data.put("prompt",prompt);data.put("model","BlueLM-Vision-Aid");
        data.put("sessionId",UUID.randomUUID().toString());
        JSONArray messages=new JSONArray();
        messages.put(new JSONObject().put("role","system").put("content",system));
        messages.put(new JSONObject().put("role","user").put("content",prompt));data.put("messages",messages);
        data.put("extra",new JSONObject().put("enable_thinking",false));
        HashMap<String,String> headers=generateAuthHeaders(appId,appKey,"POST",path,query);
        headers.put("Content-Type","application/json");
        return client.newCall(new Request.Builder().url("https://api-ai.vivo.com.cn"+path+"?"+query)
                .headers(Headers.of(headers))
                .post(RequestBody.create(okhttp3.MediaType.parse("application/json"),data.toString())).build());
    }

    /** Multimodal BlueLM request used by the opt-in AI handwriting test keyboard. */
    public static Call handwritingCall(OkHttpClient client, String system, byte[] jpeg) throws Exception {
        return handwritingCall(client, system, "识别这次书写，只返回约定的候选 JSON。", jpeg);
    }

    public static Call handwritingCall(OkHttpClient client, String system, String prompt, byte[] jpeg) throws Exception {
        if (TextUtils.isEmpty(appId) || TextUtils.isEmpty(appKey))
            throw new IllegalStateException("BlueLM not configured in this build");
        String path="/vivogpt/completions";
        String query="requestId="+UUID.randomUUID();
        String image="data:image/JPEG;base64,"+Base64.encodeToString(jpeg,Base64.NO_WRAP);
        JSONArray messages=new JSONArray();
        messages.put(new JSONObject().put("role","system").put("content",system));
        messages.put(new JSONObject().put("role","user").put("content",image).put("contentType","image"));
        messages.put(new JSONObject().put("role","user").put("content",TextUtils.isEmpty(prompt) ? "识别这次书写，只返回约定的候选 JSON。" : prompt).put("contentType","text"));
        JSONObject data=new JSONObject().put("model","BlueLM-Vision-Aid")
                .put("sessionId",UUID.randomUUID().toString()).put("messages",messages)
                .put("extra",new JSONObject().put("enable_thinking",false));
        HashMap<String,String> headers=generateAuthHeaders(appId,appKey,"POST",path,query);
        headers.put("Content-Type","application/json");
        return client.newCall(new Request.Builder().url("https://api-ai.vivo.com.cn"+path+"?"+query)
                .headers(Headers.of(headers))
                .post(RequestBody.create(okhttp3.MediaType.parse("application/json"),data.toString())).build());
    }

    private static String generateRandomString(int len) {
        String chars = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
        Random rnd = new Random();
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++)
            sb.append(chars.charAt(rnd.nextInt(chars.length())));
        return sb.toString();
    }


    private static String generateCanonicalQueryString(String queryParams) throws UnsupportedEncodingException {
        if (queryParams == null || queryParams.length() <= 0) {
            return "";
        }

        HashMap<String, String> params = new HashMap<>();
        String[] param = queryParams.split("&");
        for (String item : param) {
            String[] pair = item.split("=");
            if (pair.length == 2) {
                params.put(pair[0], pair[1]);
            } else {
                params.put(pair[0], "");
            }
        }
        SortedSet<String> keys = new TreeSet<>(params.keySet());
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (String key : keys) {
            if (!first) {
                sb.append("&");
            }
            String item = URLEncoder.encode(key) + "=" + URLEncoder.encode(params.get(key));
            sb.append(item);
            first = false;
        }

        return sb.toString();
    }

    private static String generateSignature(String appKey, String signingString) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec secret = new SecretKeySpec(appKey.getBytes(UTF8), mac.getAlgorithm());
            mac.init(secret);
            return android.util.Base64.encodeToString(mac.doFinal(signingString.getBytes()), Base64.DEFAULT);
        } catch (Exception err) {
            Log.w(TAG, "create sign exception", err);
            return "";
        }
    }


    public static HashMap<String, String> generateAuthHeaders(String appId, String appKey, String method, String uri, String queryParams)
            throws UnsupportedEncodingException {
        String nonce = generateRandomString(8);
        String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
        String canonical_query_string = generateCanonicalQueryString(queryParams);
        String signed_headers_string = String.format("x-ai-gateway-app-id:%s\n" +
                "x-ai-gateway-timestamp:%s\nx-ai-gateway-nonce:%s", appId, timestamp, nonce);
//        System.out.println(signed_headers_string);
        String[] fields = {
                method,
                uri,
                canonical_query_string,
                appId,
                timestamp,
                signed_headers_string
        };
        final StringBuilder buf = new StringBuilder(fields.length * 16);
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) {
                buf.append("\n");
            }
            if (fields[i] != null) {
                buf.append(fields[i]);
            }
        }
//        System.out.println(buf.toString());
        HashMap<String, String> headers = new HashMap<>();
        headers.put("X-AI-GATEWAY-APP-ID", appId.toString());
        headers.put("X-AI-GATEWAY-TIMESTAMP", timestamp.toString());
        headers.put("X-AI-GATEWAY-NONCE", nonce.toString());
        headers.put("X-AI-GATEWAY-SIGNED-HEADERS", "x-ai-gateway-app-id;x-ai-gateway-timestamp;x-ai-gateway-nonce");
        headers.put("X-AI-GATEWAY-SIGNATURE", generateSignature(appKey, buf.toString()));
        return headers;
    }

    public static void gpt(String s, HttpUtil.HttpCallback callback) {
        try {
            vivogpt(s, callback);
        } catch (Exception e) {
            e.printStackTrace();
            callback.onDone(new HttpUtil.HttpResult(e.toString()));
        }

        /*new AsyncTaskX<String,String,String>(){

            @Override
            protected String doInBackground(String... strings) {
                try {
                    return vivogpt(s);
                } catch (Exception e) {
                    return e.toString();
                }
            }

            @Override
            protected void onPostExecute(String s) {
                super.onPostExecute(s);
                Log.w(TAG, "onPostExecute: "+s );
                try {
                    s=new JSONObject(s).getJSONObject("data").getString("content");
                } catch (JSONException e) {
                }
                callback.onDone(new HttpUtil.HttpResult(s));
            }
        }.execute();*/
    }

    public static String vivogpt(String s, HttpUtil.HttpCallback callback) throws Exception {

        String URI = "/vivogpt/completions/stream";
        String DOMAIN = "api-ai.vivo.com.cn";
        String METHOD = "POST";
        UUID requestId = UUID.randomUUID();
        System.out.println("requestId: " + requestId);
        Log.w("vivogpt", "vivogpt: " + requestId);

        Map<String, Object> map = new HashMap<>();
        map.put("requestId", requestId.toString());
        String queryStr = mapToQueryString(map);

        //构建请求体
        Map<String, Object> data = new HashMap<>();
        data.put("prompt", s);
        ArrayList<Map<String, String>> msg = new ArrayList<>();
        HashMap<String, String> m1 = new HashMap<>();
        m1.put("role", "system");
        m1.put("content", "你的名字是蓝心小v，专为输入法服务，输出结果时减少无用的自我介绍和不相关内容");
        msg.add(m1);
        HashMap<String, String> m = new HashMap<>();
        m.put("role", "user");
        m.put("content", s);
        msg.add(m);
        data.put("messages", msg);
        data.put("model", "BlueLM-Vision-Aid");
        HashMap<Object, Object> extra = new HashMap<>();
        extra.put("enable_thinking", false);
        data.put("extra", extra);
        //data.put("model_version", "2024-05-10");
        UUID sessionId = UUID.randomUUID();
        data.put("sessionId", sessionId.toString());
        System.out.println(sessionId);


        HashMap<String, String> headers = generateAuthHeaders(appId, appKey, METHOD, URI, queryStr);
        headers.put("Content-Type", "application/json");
        System.out.println(headers);
        String url = String.format("https://%s%s?%s", DOMAIN, URI, queryStr);


        OkHttpClient client = new OkHttpClient().newBuilder()
                .connectTimeout(5, TimeUnit.MINUTES)
                .readTimeout(5, TimeUnit.MINUTES)
                .build();
        Request request = new Request.Builder()
                .url(url)
                .post(RequestBody.create(okhttp3.MediaType.parse("application/json"), new JSONObject(data).toString())) // 设置请求体和Content-Type
                .headers(Headers.of(headers))
                .build();
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(@NotNull Call call, @NotNull IOException e) {
                callback.onDone(new HttpUtil.HttpResult(e.toString()));
                callback.onDone(null);
            }

            @Override
            public void onResponse(@NotNull Call call, @NotNull Response response) throws IOException {
                BufferedReader stream = new BufferedReader(new InputStreamReader(response.body().byteStream()));
                boolean think=true;
                String line = stream.readLine();
                Log.w(TAG, "onResponse: "+line );
                while (line != null) {
                    try {
                        if (!TextUtils.isEmpty(line)) {
                            if (line.startsWith("event")) {
                                callback.onDone(null);
                                break;
                            }
                            line = line.substring(5);
                            Log.w(TAG, "onResponse:line " + line);
                            String r = new JSONObject(line).getString("message");
                            callback.onDone(new HttpUtil.HttpResult(r));
                        }
                    } catch (JSONException e) {
                        callback.onDone(null);
                        break;
                    }
                    line = stream.readLine();
                }

            }
        });
        /*Response response = client.newCall(request).execute(); // 同步发送请求并执行响应
        if (response.isSuccessful()) {
            return response.body().string(); // 处理响应体数据...
        } else {
            throw new IOException("Unexpected code " + response); // 处理错误情况...
        }*/
        return null;
    }

    public static void gpt1(String s, HttpUtil.HttpCallback callback) {
        AiClient aiClient = ThemeManager.getAiClient();
        if (aiClient != null) {
            aiClient.chat(s, new AiClient.AiCallback() {
                @Override
                public void onSuccess(String result) {
                    callback.onDone(new HttpUtil.HttpResult(result));
                }

                @Override
                public void onFailure(Exception e) {
                    callback.onDone(new HttpUtil.HttpResult(e.getMessage()));
                }
            });
            return;
        }


        new AsyncTaskX<String, String, String>() {

            @Override
            protected String doInBackground(String... strings) {
                try {
                    return vivogpt1(s);
                } catch (Exception e) {
                    return e.toString();
                }
            }

            @Override
            protected void onPostExecute(String s) {
                super.onPostExecute(s);
                try {
                    s = new JSONObject(s).getJSONObject("data").getString("content");
                } catch (JSONException e) {
                }
                try {
                    s = new JSONArray(s).getJSONObject(0).getString("text");
                } catch (JSONException e) {
                }
                callback.onDone(new HttpUtil.HttpResult(s));
            }
        }.execute();
    }

    public static String vivogpt1(String s) throws Exception {
        String URI = "/vivogpt/completions";
        String DOMAIN = "api-ai.vivo.com.cn";
        String METHOD = "POST";
        UUID requestId = UUID.randomUUID();
        System.out.println("requestId: " + requestId);
        Log.w("vivogpt", "vivogpt: " + requestId);

        Map<String, Object> map = new HashMap<>();
        map.put("requestId", requestId.toString());
        String queryStr = mapToQueryString(map);

        //构建请求体
        Map<String, Object> data = new HashMap<>();
        data.put("prompt", s);
        ArrayList<Map<String, String>> msg = new ArrayList<>();
        HashMap<String, String> m1 = new HashMap<>();
        m1.put("role", "system");
        m1.put("content", "你的名字是蓝心小v，专为输入法服务，输出结果时减少无用的自我介绍和不相关内容");
        msg.add(m1);
        HashMap<String, String> m = new HashMap<>();
        m.put("role", "user");
        m.put("content", s);
        msg.add(m);
        data.put("messages", msg);

        data.put("model", "BlueLM-Vision-Aid");
        HashMap<Object, Object> extra = new HashMap<>();
        extra.put("enable_thinking", false);
        data.put("extra", extra);
        //data.put("model_version", "2024-05-10");
        UUID sessionId = UUID.randomUUID();
        data.put("sessionId", sessionId.toString());
        System.out.println(sessionId);


        HashMap<String, String> headers = generateAuthHeaders(appId, appKey, METHOD, URI, queryStr);
        headers.put("Content-Type", "application/json");
        System.out.println(headers);
        String url = String.format("https://%s%s?%s", DOMAIN, URI, queryStr);


        OkHttpClient client = new OkHttpClient().newBuilder()
                .connectTimeout(5, TimeUnit.MINUTES)
                .readTimeout(5, TimeUnit.MINUTES)
                .build();
        Request request = new Request.Builder()
                .url(url)
                .post(RequestBody.create(okhttp3.MediaType.parse("application/json"), new JSONObject(data).toString())) // 设置请求体和Content-Type
                .headers(Headers.of(headers))
                .build();
        Response response = client.newCall(request).execute(); // 同步发送请求并执行响应
        if (response.isSuccessful()) {
            return response.body().string(); // 处理响应体数据...
        } else {
            throw new IOException("Unexpected code " + response); // 处理错误情况...
        }
    }

    public static void gpt1(ArrayList<String> s, HttpUtil.HttpCallback callback) {
        new AsyncTaskX<String, String, String>() {

            @Override
            protected String doInBackground(String... strings) {
                try {
                    return vivogpt1(s);
                } catch (Exception e) {
                    return e.toString();
                }
            }

            @Override
            protected void onPostExecute(String s) {
                super.onPostExecute(s);
                try {
                    s = new JSONObject(s).getJSONObject("data").getString("content");
                } catch (JSONException e) {
                }
                try {
                    s = new JSONArray(s).getJSONObject(0).getString("text");
                } catch (JSONException e) {
                }
                callback.onDone(new HttpUtil.HttpResult(s));
            }
        }.execute();
    }

    public static String vivogpt1(ArrayList<String> s) throws Exception {

        String URI = "/vivogpt/completions";
        String DOMAIN = "api-ai.vivo.com.cn";
        String METHOD = "POST";
        UUID requestId = UUID.randomUUID();
        System.out.println("requestId: " + requestId);
        Log.w("vivogpt", "vivogpt: " + requestId);

        Map<String, Object> map = new HashMap<>();
        map.put("requestId", requestId.toString());
        String queryStr = mapToQueryString(map);

        //构建请求体
        Map<String, Object> data = new HashMap<>();
        ArrayList<Map<String, String>> msg = new ArrayList<>();
        for (int i = 0; i < s.size(); i++) {
            HashMap<String, String> m = new HashMap<>();
            m.put("role", i % 2 == 0 ? "user" : "assistant");
            m.put("content", s.get(i));
            msg.add(m);
        }
        data.put("messages", msg);
        data.put("model", "BlueLM-Vision-Aid");
        HashMap<Object, Object> extra = new HashMap<>();
        extra.put("enable_thinking", false);
        data.put("extra", extra);
        //data.put("model_version", "2024-05-10");
        UUID sessionId = UUID.randomUUID();
        data.put("sessionId", sessionId.toString());
        System.out.println(sessionId);


        HashMap<String, String> headers = generateAuthHeaders(appId, appKey, METHOD, URI, queryStr);
        headers.put("Content-Type", "application/json");
        System.out.println(headers);
        String url = String.format("https://%s%s?%s", DOMAIN, URI, queryStr);


        OkHttpClient client = new OkHttpClient().newBuilder()
                .connectTimeout(5, TimeUnit.MINUTES)
                .readTimeout(5, TimeUnit.MINUTES)
                .build();
        Request request = new Request.Builder()
                .url(url)
                .post(RequestBody.create(okhttp3.MediaType.parse("application/json"), new JSONObject(data).toString())) // 设置请求体和Content-Type
                .headers(Headers.of(headers))
                .build();
        Response response = client.newCall(request).execute(); // 同步发送请求并执行响应
        if (response.isSuccessful()) {
            return response.body().string(); // 处理响应体数据...
        } else {
            throw new IOException("Unexpected code " + response); // 处理错误情况...
        }
    }

    public static String mapToQueryString(Map<String, Object> map) {
        if (map.isEmpty()) {
            return "";
        }
        StringBuilder queryStringBuilder = new StringBuilder();
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            if (queryStringBuilder.length() > 0) {
                queryStringBuilder.append("&");
            }
            queryStringBuilder.append(entry.getKey());
            queryStringBuilder.append("=");
            queryStringBuilder.append(entry.getValue());
        }
        return queryStringBuilder.toString();
    }
}
