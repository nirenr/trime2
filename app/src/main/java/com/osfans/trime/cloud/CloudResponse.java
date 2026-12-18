/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.cloud;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Parse structured provider data; partial matches must not erase an unconsumed suffix on commit. */
public final class CloudResponse {
    private CloudResponse() {}
    public static List<String> google(String body, String query) throws JSONException {
        JSONArray root = new JSONArray(body);
        LinkedHashSet<String> words = new LinkedHashSet<>();
        if (!"SUCCESS".equals(root.optString(0))) return new ArrayList<>();
        JSONArray batches = root.optJSONArray(1);
        if (batches == null) return new ArrayList<>();
        for (int b = 0; b < batches.length(); b++) {
            JSONArray batch = batches.optJSONArray(b);
            if (batch == null || !query.equals(batch.optString(0))) continue;
            JSONArray candidates = batch.optJSONArray(1);
            if (candidates == null) continue;
            JSONObject meta = batch.optJSONObject(3);
            JSONArray matched = meta == null ? null : meta.optJSONArray("matched_length");
            for (int i = 0; i < candidates.length() && words.size() < 8; i++) {
                if (matched != null && matched.optInt(i, -1) != query.length()) continue;
                // The legacy format has no consumed-length metadata: retain its
                // first phrase only, instead of treating trailing partial words as complete input.
                if (matched == null && i > 0) continue;
                String word = candidates.optString(i, "").trim();
                if (!word.isEmpty() && word.length() <= 256 && !word.matches(".*[\\p{Cntrl}].*")) words.add(word);
            }
        }
        return new ArrayList<>(words);
    }
}
