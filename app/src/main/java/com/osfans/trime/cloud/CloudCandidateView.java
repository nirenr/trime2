/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.cloud;

import android.content.Context;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import com.osfans.trime.theme.Style;
import com.osfans.trime.candidate.CandidateFeedback;
import com.osfans.trime.theme.ThemeManager;
import com.osfans.trime.ui.RoundedLayout;
import java.util.Collections;
import java.util.List;

/** Additional online results; the engine's candidate ordering and keyboard selection stay intact. */
public final class CloudCandidateView extends RoundedLayout.Text {
    private List<String> words = Collections.emptyList();
    private List<String> aiWords = Collections.emptyList();
    private String inputKey = "";
    private String aiInputKey = "";
    private final int limit;
    public interface Pick { void accept(boolean ai, String key, String word); }
    private final Pick pick;
    public CloudCandidateView(Context context, Style style, Window window,
            java.util.function.BiConsumer<String, String> pick) {
        this(context, style, window, (ai,key,word)->pick.accept(key,word));
    }
    public CloudCandidateView(Context context, Style style, Window window, Pick pick) {
        super(context); this.pick = pick;
        CandidateFeedback.bind(this);
        int configured = style.getInt("cloud_max_entries", 0);
        limit = configured == 0 ? 3 : configured < 0 ? 8 : Math.min(8, configured);
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, style.getTextSize(18));
        setTextColor(style.getTextColor(0xff222222)); setTypeface(style.getFont("font"));
        setBackground(style.getBackground(0xffeeeeee)); roundedClip().configure(style);
        setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        int padding = ThemeManager.dp2px(8); setPadding(padding, padding / 2, padding, padding / 2);
        setMaxLines(6); setEllipsize(android.text.TextUtils.TruncateAt.END);
        setMovementMethod(LinkMovementMethod.getInstance()); setLinksClickable(true);
        setContentDescription("云输入候选"); setVisibility(INVISIBLE);
        configureBackgroundBlur(window, style);
    }
    public void setCandidates(String key, List<String> candidates) {
        if (inputKey.equals(key) && words.equals(candidates)) return;
        inputKey = key; words = new java.util.ArrayList<>(candidates);
        rebuild();
    }
    public void setAiCandidates(String key, List<String> candidates) {
        if(aiInputKey.equals(key)&&aiWords.equals(candidates))return;
        aiInputKey=key;aiWords=new java.util.ArrayList<>(candidates);rebuild();
    }
    private void rebuild() {
        List<String> visible = CloudCandidateFilter.visible(words, Collections.emptyList(), limit);
        // Keep the original AI results so a later cloud response (or clearing it) can re-filter them.
        List<String> visibleAi = CloudCandidateFilter.visible(aiWords,
                inputKey.equals(aiInputKey) ? visible : Collections.emptyList(), limit);
        if(visible.isEmpty()&&visibleAi.isEmpty()){setText("");setVisibility(INVISIBLE);return;}
        SpannableStringBuilder text=new SpannableStringBuilder();
        append(text, visible, inputKey, false);
        if(!visible.isEmpty()&&!visibleAi.isEmpty())text.append('\n');
        append(text, visibleAi, aiInputKey, true);
        setText(text);setVisibility(VISIBLE);
    }
    private void append(SpannableStringBuilder text,List<String> entries,String key,boolean ai) {
        if(entries.isEmpty())return;
        text.append(ai?"AI · ":"☁ ");
        for (int i = 0; i < Math.min(limit, entries.size()); i++) {
            if (i > 0) text.append("  ·  ");
            String word = entries.get(i); int start = text.length(); text.append(word);
            final String owner = key;
            text.setSpan(new ClickableSpan() {
                @Override public void onClick(View view) { CandidateFeedback.play(view,CandidateFeedback.style()); pick.accept(ai, owner, word); }
                @Override public void updateDrawState(TextPaint paint) { paint.setColor(getCurrentTextColor()); paint.setUnderlineText(false); }
            }, start, text.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }
    public void showResults(boolean visible) { setVisibility(visible && (!words.isEmpty()||!aiWords.isEmpty()) ? VISIBLE : INVISIBLE); }
}
