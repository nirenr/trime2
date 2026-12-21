/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One result window's history. Only completed turns enter the conversation. */
public final class AiConversation {
    public enum Action {
        REGENERATE("重新生成", "请根据最初的需求和此前对话重新生成上一条结果，直接给出新的完整结果。"),
        CONCISE("更简洁一些", "请将上一条结果写得更简洁一些，保留关键信息，直接给出修改后的完整结果。"),
        DETAILED("更详细一些", "请将上一条结果写得更详细一些，补充必要的解释和细节，直接给出修改后的完整结果。");
        public final String label, prompt;
        Action(String label, String prompt) { this.label = label; this.prompt = prompt; }
    }

    public static final class Request {
        public final List<String> messages;
        private final int revision;
        private final AiConversation owner;
        private boolean finished;
        private Request(AiConversation owner, List<String> messages, int revision) {
            this.owner = owner; this.messages = Collections.unmodifiableList(messages); this.revision = revision;
        }
    }

    private final String initialPrompt;
    private final ArrayList<String> history = new ArrayList<>();
    private int revision;

    public AiConversation(String prompt) { initialPrompt = prompt; }

    public Request begin(Action action, String currentResult) {
        ArrayList<String> messages = new ArrayList<>(history);
        String prompt = initialPrompt;
        if (!messages.isEmpty()) {
            prompt = action.prompt;
            if (currentResult != null && !currentResult.equals(messages.get(messages.size() - 1)))
                prompt += "\n\n以下是用户当前编辑后的结果，请以此为基础修改：\n" + currentResult;
        }
        messages.add(prompt);
        return new Request(this, messages, ++revision);
    }

    public boolean complete(Request request, String result) {
        if (request.owner != this || request.finished || request.revision != revision) return false;
        request.finished = true;
        history.add(request.messages.get(request.messages.size() - 1));
        history.add(result);
        return true;
    }

    public void fail(Request request) {
        if (request.owner == this) request.finished = true;
    }

    public boolean hasResult() { return !history.isEmpty(); }
}
