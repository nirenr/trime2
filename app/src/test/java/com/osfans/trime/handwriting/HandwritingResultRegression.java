/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.handwriting;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;

public final class HandwritingResultRegression {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++; if (!value) throw new AssertionError(message);
    }
    interface Work { void run() throws Exception; }
    private static void rejects(Work work, String message) throws Exception {
        try { work.run(); throw new AssertionError(message); }
        catch (IOException expected) { checks++; }
    }
    private static String response(String answer) {
        JsonObject message = new JsonObject(); message.addProperty("content", answer);
        JsonObject choice = new JsonObject(); choice.add("message", message);
        JsonArray choices = new JsonArray(); choices.add(choice);
        JsonObject root = new JsonObject(); root.add("choices", choices); return root.toString();
    }
    private static String blue(com.google.gson.JsonElement content) {
        JsonObject data = new JsonObject(); data.add("content", content);
        JsonObject root = new JsonObject(); root.addProperty("code", 0); root.add("data", data); return root.toString();
    }
    public static void main(String[] args) throws Exception {
        String answer = "{\"candidates\":[\"你好\",\" 你好 \",\"您好\"]}";
        check(HandwritingResult.parseCandidates(answer).equals(Arrays.asList("你好", "您好")), "deduplicate without reordering");
        check(HandwritingResult.parseResponse(response(answer)).equals(Arrays.asList("你好", "您好")), "OpenAI response");
        check(HandwritingResult.parseCandidates("```json\n" + answer + "\n```").size() == 2, "fenced JSON");
        check(HandwritingResult.parseCandidates("[\"3.14\",\"1. 第一\",\"A B\",\"！\"]")
                .equals(Arrays.asList("3.14", "1. 第一", "A B", "！")), "never strip numbers, spaces or punctuation");
        check(HandwritingResult.parseCandidates("{\"candidates\":[null,3,true,{},[],\"\",\"字\"]}")
                .equals(Collections.singletonList("字")), "non-text elements do not become candidates");
        check(HandwritingResult.parseCandidates("[\"一\",\"二\",\"三\",\"四\",\"五\",\"六\"]").size() == 5, "bounded candidate count");
        check(HandwritingResult.parseCandidates("{\"candidates\":[]}").isEmpty(), "empty recognition is valid");
        check(HandwritingResult.parseCandidates("[\"第一行\\n第二行\"]").get(0).equals("第一行\n第二行"), "a transcription is not split into separate candidates");
        check(HandwritingResult.parseCandidates("[\"a\\u0000b\",\"正常\"]").equals(Collections.singletonList("正常")), "invalid controls rejected");
        String rare = new String(Character.toChars(0x20000));
        check(HandwritingResult.parseCandidates("[\"" + rare.repeat(128) + "\"]").size() == 1, "count supplementary Han as code points");
        check(HandwritingResult.parseCandidates("[\"" + rare.repeat(129) + "\"]").isEmpty(), "oversized transcriptions rejected");
        rejects(() -> HandwritingResult.parseCandidates("这张图片写的是你好。"), "prose must not become a candidate");
        rejects(() -> HandwritingResult.parseCandidates("{\"candidates\":["), "truncated JSON rejected");
        rejects(() -> HandwritingResult.parseCandidates("{\"other\":[]}"), "missing candidate field rejected");
        rejects(() -> HandwritingResult.parseCandidates("x".repeat(65537)), "oversized source rejected");
        rejects(() -> HandwritingResult.parseResponse("{}"), "malformed API response rejected");
        rejects(() -> HandwritingResult.parseResponse("{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"[]\"}}]}"), "output truncation reported");
        check(HandwritingResult.parseResponse("{\"choices\":[{\"finish_reason\":null,\"message\":{\"content\":\"[]\"}}]}").isEmpty(), "null finish reason accepted");
        check(HandwritingResult.parseBlueResponse(blue(new com.google.gson.JsonPrimitive(answer))).size() == 2, "BlueLM plain text");
        JsonObject part = new JsonObject(); part.addProperty("text", answer);
        JsonArray parts = new JsonArray(); parts.add(part);
        check(HandwritingResult.parseBlueResponse(blue(parts)).size() == 2, "BlueLM text-part array");
        check(HandwritingResult.parseBlueResponse(blue(new com.google.gson.JsonPrimitive(parts.toString()))).size() == 2, "BlueLM serialized text-part array");
        rejects(() -> HandwritingResult.parseBlueResponse("{\"code\":500,\"data\":{}}"), "BlueLM business failure rejected");
        System.out.println("Handwriting recognition result regression: " + checks + " checks passed");
    }
}
