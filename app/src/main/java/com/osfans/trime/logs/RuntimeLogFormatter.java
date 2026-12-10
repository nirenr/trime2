/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.logs;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;

import java.util.List;

/** Colors severity and keyword matches without changing copied or shared log text. */
public final class RuntimeLogFormatter {
    private static final int MAX_MATCHES = 2000;
    private RuntimeLogFormatter() {}

    public static CharSequence format(List<RuntimeLogDocument.Entry> entries, String keyword,
                                      boolean highlight, boolean dark, int ink) {
        SpannableStringBuilder output = new SpannableStringBuilder();
        for (RuntimeLogDocument.Entry entry : entries) {
            if (output.length() > 0) output.append('\n');
            int start = output.length(); output.append(entry.text);
            if (highlight) output.setSpan(new ForegroundColorSpan(color(entry.level, dark, ink)),
                    start, output.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        String query = keyword.trim();
        if (highlight && !query.isEmpty()) {
            String text = output.toString(); int matches = 0;
            for (int i = 0; i <= text.length() - query.length() && matches < MAX_MATCHES; i++) {
                if (!text.regionMatches(true, i, query, 0, query.length())) continue;
                int end = i + query.length();
                output.setSpan(new BackgroundColorSpan(dark ? 0xff70521a : 0xffffe29a),
                        i, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                output.setSpan(new ForegroundColorSpan(dark ? 0xfffff3cc : 0xff392b00),
                        i, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                i = end - 1; matches++;
            }
        }
        return highlight ? output : output.toString();
    }

    private static int color(RuntimeLogDocument.Level level, boolean dark, int ink) {
        switch (level) {
            case VERBOSE: return dark ? 0xffa5b2c6 : 0xff526176;
            case DEBUG: return dark ? 0xff7dd3fc : 0xff245bb1;
            case INFO: return dark ? 0xff9ae6af : 0xff176844;
            case WARN: return dark ? 0xfff5c97a : 0xff8a5200;
            case ERROR: return dark ? 0xffffa4a4 : 0xffb42318;
            case FATAL: return dark ? 0xfff9a8d4 : 0xffa31563;
            default: return ink;
        }
    }
}
