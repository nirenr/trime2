/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import java.util.Arrays;

public final class AiConversationRegression {
    private static int checks;
    private static void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    public static void main(String[] args) {
        AiConversation chat = new AiConversation("解释等比数列");
        AiConversation.Request first = chat.begin(null, null);
        check(first.messages.equals(Arrays.asList("解释等比数列")), "initial request only contains the user's prompt");
        check(!chat.hasResult(), "pending requests have no successful result");
        check(chat.complete(first, "**等比数列** $x^2$"), "successful first turn is accepted");
        check(!chat.complete(first, "duplicate"), "duplicate completion cannot enter history");
        AiConversation.Request shortRequest = chat.begin(AiConversation.Action.CONCISE, "**等比数列** $x^2$");
        check(shortRequest.messages.size() == 3 && shortRequest.messages.get(1).equals("**等比数列** $x^2$"), "follow-up includes the original answer with Markdown and math intact");
        check(shortRequest.messages.get(2).equals(AiConversation.Action.CONCISE.prompt), "concise action submits its instruction as a user message");
        check(chat.complete(shortRequest, "简洁结果"), "concise result completes a second pair");
        AiConversation.Request detailed = chat.begin(AiConversation.Action.DETAILED, "用户修改的当前结果");
        check(detailed.messages.size() == 5 && detailed.messages.get(3).equals("简洁结果"), "all previous user and assistant turns remain ordered");
        check(detailed.messages.get(4).contains("更详细一些") && detailed.messages.get(4).contains("用户修改的当前结果"), "current user edits accompany the requested rewrite");
        chat.fail(detailed);
        check(!chat.complete(detailed, "late success"), "failure cannot be followed by a late successful callback");
        AiConversation.Request retry = chat.begin(AiConversation.Action.REGENERATE, "简洁结果");
        check(retry.messages.size() == 5 && !retry.messages.toString().contains("用户修改的当前结果"), "failed requests and failure details do not contaminate conversation history");
        check(retry.messages.get(4).equals(AiConversation.Action.REGENERATE.prompt), "regeneration carries the prior answer and an explicit regeneration prompt");
        check(chat.complete(retry, "重新生成的结果"), "regeneration completes the next turn");
        AiConversation.Request older = chat.begin(AiConversation.Action.CONCISE, "重新生成的结果");
        AiConversation.Request newer = chat.begin(AiConversation.Action.DETAILED, "重新生成的结果");
        check(!chat.complete(older, "过期结果"), "superseded response does not enter history");
        check(chat.complete(newer, "最新结果"), "newest response is accepted");
        check(first.messages.size() == 1 && shortRequest.messages.size() == 3, "in-flight request snapshots cannot grow with later turns");
        boolean immutable = false;
        try { newer.messages.add("unexpected"); } catch (UnsupportedOperationException e) { immutable = true; }
        check(immutable, "request history is immutable");
        AiConversation separate = new AiConversation("另一条任务");
        AiConversation.Request separateFirst = separate.begin(null, null);
        check(separateFirst.messages.equals(Arrays.asList("另一条任务")), "separate invocations have isolated histories");
        check(!separate.complete(newer, "wrong conversation"), "requests from another conversation cannot complete here");
        AiConversation.Request initialFailure = separate.begin(null, null); separate.fail(initialFailure);
        check(separate.begin(AiConversation.Action.REGENERATE, "部分流式文本").messages.size() == 1, "initial failure retries the original prompt without partial or fabricated assistant turns");
        System.out.println("PASS " + checks + " AI conversation history, actions, edits, retry and isolation checks");
    }
}
