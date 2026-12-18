/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.cloud;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** Main-thread state machine. Network results belong to an exact input, never just its spelling. */
public final class CloudInputController {
    public interface Cancel { void cancel(); }
    public interface Scheduler { Cancel later(Runnable work, long delay); long now(); }
    public interface Lookup { Cancel request(String spelling, Consumer<List<String>> result); }
    private static final long DEBOUNCE = 400, CACHE_TTL = 5 * 60_000;
    private final Scheduler scheduler;
    private final Lookup lookup;
    private final Consumer<List<String>> display;
    private final UnaryOperator<String> normalize;
    private final long debounce;
    private final LinkedHashMap<String, Cached> cache = new LinkedHashMap<String, Cached>(32, .75f, true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Cached> e) { return size() > 128; }
    };
    private String key = "", spelling = "";
    private long generation;
    private Cancel pending, request;
    private List<String> result = Collections.emptyList();
    private static final class Cached {
        final List<String> words; final long time;
        Cached(List<String> words, long time) { this.words = words; this.time = time; }
    }
    public CloudInputController(Scheduler scheduler, Lookup lookup, Consumer<List<String>> display) {
        this(scheduler, lookup, display, CloudInputController::normalize, DEBOUNCE);
    }
    public CloudInputController(Scheduler scheduler, Lookup lookup, Consumer<List<String>> display,
            UnaryOperator<String> normalize, long debounce) {
        this.scheduler = scheduler; this.lookup = lookup; this.display = display;
        this.normalize = normalize; this.debounce = debounce;
    }
    public static String normalize(String preedit) {
        if (preedit == null || preedit.length() > 256) return "";
        String text = java.text.Normalizer.normalize(preedit.toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\u0308' && out.length() > 0 && out.charAt(out.length() - 1) == 'u') out.setCharAt(out.length() - 1, 'v');
            else if (ch == '\u0304' || ch == '\u0301' || ch == '\u030c' || ch == '\u0300') continue;
            else if (ch >= 'a' && ch <= 'z') out.append(ch);
            else if (ch == '‸') continue;
            else if (ch == ' ' || ch == '\'' || ch == '’' || ch == '·') {
                if (out.length() > 0 && out.charAt(out.length() - 1) != '\'') out.append('\'');
            }
            else return ""; // Commands, auxiliary codes and already-selected Han text are not pinyin queries.
        }
        if (out.length() > 0 && out.charAt(out.length() - 1) == '\'') out.setLength(out.length() - 1);
        return out.length() >= 2 && out.length() <= 128 ? out.toString() : "";
    }
    public void update(String inputKey, String preedit, boolean eligible) {
        String normalized = eligible ? normalize.apply(preedit) : "";
        if (normalized.isEmpty() || inputKey == null || inputKey.isEmpty()) { reset(); return; }
        if (key.equals(inputKey) && spelling.equals(normalized)) { display.accept(result); return; }
        reset(); key = inputKey; spelling = normalized;
        Cached hit = cache.get(spelling);
        if (hit != null && scheduler.now() - hit.time < CACHE_TTL) { result = hit.words; display.accept(result); return; }
        final long token = generation;
        final String query = spelling;
        pending = scheduler.later(() -> {
            pending = null;
            if (token != generation) return;
            request = lookup.request(query, words -> {
                if (token != generation) return;
                request = null;
                LinkedHashSet<String> unique = new LinkedHashSet<>();
                if (words != null) for (String word : words) {
                    if (word != null && !word.trim().isEmpty()) unique.add(word.trim());
                    if (unique.size() == 8) break;
                }
                result = Collections.unmodifiableList(new ArrayList<>(unique));
                // Do not cache network failures, or a temporary outage would suppress subsequent retries.
                if (!result.isEmpty()) cache.put(query, new Cached(result, scheduler.now()));
                display.accept(result);
            });
        }, debounce);
    }
    public void reset() {
        generation++; key = spelling = "";
        if (pending != null) { pending.cancel(); pending = null; }
        if (request != null) { request.cancel(); request = null; }
        result = Collections.emptyList(); display.accept(result);
    }
    public void dispose() { reset(); cache.clear(); }
}
