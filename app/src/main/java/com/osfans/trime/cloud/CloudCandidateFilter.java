/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.cloud;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Deduplicate displayed candidates while preserving provider order and filling the visible limit. */
public final class CloudCandidateFilter {
    private CloudCandidateFilter() {}

    public static List<String> visible(List<String> candidates, Collection<String> excluded, int limit) {
        List<String> result = new ArrayList<>();
        if (limit <= 0) return result;
        Set<String> seen = new HashSet<>();
        for (String word : excluded) if (word != null) seen.add(word.trim());
        for (String word : candidates) {
            if (word == null) continue;
            word = word.trim();
            if (word.isEmpty() || !seen.add(word)) continue;
            result.add(word);
            if (result.size() == limit) break;
        }
        return result;
    }
}
