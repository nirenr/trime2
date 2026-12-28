/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.keyboard;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.osfans.trime.Key;
import com.osfans.trime.Event;
import com.osfans.trime.candidate.CandidateView;
import com.osfans.trime.TrimeService;
import com.osfans.trime.core.CandidateItem;
import com.osfans.trime.handwriting.AiHandwritingClient;
import com.osfans.trime.theme.KeyStyle;
import com.osfans.trime.theme.Style;
import com.osfans.trime.theme.ThemeManager;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import org.luaj.Globals;
import org.luaj.LuaTable;

/** An opt-in handwriting keyboard using the existing candidate bar. Strokes are memory-only. */
public final class AiHandwritingView extends KeyboardView {
    public static final String KEYBOARD_ID = "ai_handwriting";
    private static final long AUTO_RECOGNIZE_DELAY_MS = 3000;
    private static final String HINT = "抬手 3 秒自动识别 · 也可点识别";
    private final TrimeService service;
    private final InkCanvas ink;
    private final TextView status;
    private final KeyView mainKeyboard, undo, clear, recognize;
    private final Handler autoRecognizeHandler = new Handler(Looper.getMainLooper());
    private final Runnable autoRecognize;
    private final Runnable countdownTick;
    private final KeyStyle key;
    private final Key enterDefinition;
    private final Event backspaceEvent;
    private final CandidateView candidateView;
    private final AiHandwritingClient client = new AiHandwritingClient();
    private int generation;
    private long autoRecognizeAt;
    private Object resultBackend;
    private boolean voiceKeyActive;
    private boolean suppressVoiceClick;
    private boolean active;
    private boolean disposed;
    interface CodeLookup {
        String context();
        void lookup(List<String> words, Consumer<List<CandidateItem>> callback);
    }
    private final CodeLookup codeLookup;
    private List<String> candidateWords = Collections.emptyList();
    private String codeContext = "";
    private int codeGeneration;

    public AiHandwritingView(TrimeService service, Runnable close, CandidateView candidateView) {
        this(service, close, candidateView, new CodeLookup() {
            public String context() {
                com.osfans.trime.core.Rime engine = service.getRime();
                return engine == null ? "" : engine.handwritingCodeContext();
            }
            public void lookup(List<String> words, Consumer<List<CandidateItem>> callback) {
                com.osfans.trime.core.Rime engine = service.getRime();
                if (engine == null) callback.accept(null); else engine.lookupHandwritingCodes(words, callback);
            }
        });
    }

    AiHandwritingView(TrimeService service, Runnable close, CandidateView candidateView, CodeLookup codeLookup) {
        super(service, new Globals());
        this.service = service;
        this.candidateView = candidateView;
        this.codeLookup = codeLookup;
        Style style = new Style(MenuStyle.resolve(ThemeManager.getStyle().getTable()));
        key = new KeyStyle(style.getStyle("key").getTable());
        LuaTable enterConfig = new LuaTable();
        enterConfig.set("click", "Return");
        enterConfig.set("style", "enter");
        enterDefinition = new Key(enterConfig);
        setPadding(0, 0, 0, 0);
        if (!ThemeManager.getStyle().getBoolean("shared_background", false))
            setBackground(style.getBackground(0xffeeeeee));
        setContentDescription("AI手写键盘");

        LinearLayout content = new LinearLayout(service);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, dp(4));
        content.setClipChildren(false);
        content.setClipToPadding(false);
        addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        KeyStyle handwritingKey = ThemeManager.getStyle().getKeyStyle("key");
        ink = new InkCanvas(service, handwritingKey, this::drawingChanged, this::scheduleAutoRecognize);
        FrameLayout paperArea = new FrameLayout(service);
        LinearLayout.LayoutParams paper = new LinearLayout.LayoutParams(-1, 0, 1);
        paper.topMargin = dp(3);
        paper.bottomMargin = dp(3);
        paper.leftMargin = dp(6);
        paper.rightMargin = dp(6);
        content.addView(paperArea, paper);
        paperArea.addView(ink, new FrameLayout.LayoutParams(-1, -1));
        status = label(HINT, 11);
        status.setSingleLine(true);
        status.setEllipsize(TextUtils.TruncateAt.END);
        status.setTextColor(handwritingKey.getTextColor());
        status.setAlpha(.6f);
        status.setPadding(dp(8), 0, dp(8), 0);
        status.setClickable(false);
        status.setFocusable(false);
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        statusParams.bottomMargin = dp(6);
        paperArea.addView(status, statusParams);

        LinearLayout actions = new LinearLayout(service);
        actions.setPadding(dp(4), 0, dp(4), 0);
        mainKeyboard = new KeyView(service, key);
        mainKeyboard.setText("键盘");
        mainKeyboard.setContentDescription("返回主键盘");
        mainKeyboard.setOnClickListener(v -> { if (active && !disposed) close.run(); });
        undo = new KeyView(service, key);
        undo.setText("␣");
        undo.setOnLongClickListener(v -> {
            if (!active || disposed) return true;
            voiceKeyActive = true;
            suppressVoiceClick = true;
            service.startVoiceInput();
            return true;
        });
        undo.setOnClickListener(v -> {
            if (!active || disposed) return;
            if (suppressVoiceClick) { suppressVoiceClick = false; return; }
            if (ink.isEmpty()) service.commitText(" ");
            else ink.undo();
        });
        undo.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (voiceKeyActive && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                voiceKeyActive = false;
                if (action == MotionEvent.ACTION_CANCEL) suppressVoiceClick = false;
                service.onUp(android.view.KeyEvent.KEYCODE_SPACE);
                if (action == MotionEvent.ACTION_UP) post(() -> suppressVoiceClick = false);
            }
            return false;
        });
        LuaTable backspaceConfig = new LuaTable();
        backspaceConfig.set("click", "BackSpace");
        backspaceConfig.set("style", "functional");
        backspaceConfig.set("label", " ⌫");
        backspaceConfig.set("description", "退格");
        Key backspaceDefinition = new Key(backspaceConfig);
        backspaceEvent = backspaceDefinition.getEvent();
        clear = new KeyView(service, backspaceDefinition);
        clear.setActionClickListener(v -> {
            if (!active || disposed) return;
            if (ink.isEmpty()) service.onEvent(backspaceEvent);
            else { ink.clear(); message(HINT); }
        });
        recognize = new KeyView(service, enterDefinition);
        for (View action : new View[]{mainKeyboard, undo, clear, recognize}) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(40), 1);
            params.leftMargin = dp(2);
            params.rightMargin = dp(2);
            actions.addView(action, params);
        }
        content.addView(actions, new LinearLayout.LayoutParams(-1, dp(42)));
        autoRecognize = () -> {
            if (live() && recognize.isEnabled() && !ink.isEmpty()) recognize();
        };
        recognize.setActionClickListener(v -> onEnterClick());
        countdownTick = this::updateAutoRecognizeCountdown;
        updateActionLabels();
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private TextView label(String value, float size) {
        TextView text = new TextView(getContext());
        text.setText(value);
        text.setTextColor(key.getTextColor());
        text.setTextSize(size);
        text.setTypeface(key.getFont());
        text.setGravity(Gravity.CENTER_VERTICAL);
        text.setPadding(dp(4), 0, dp(4), 0);
        return text;
    }

    private void message(String value) {
        status.setText(value);
        status.setContentDescription(value);
    }

    private void drawingChanged() {
        autoRecognizeHandler.removeCallbacks(autoRecognize);
        autoRecognizeHandler.removeCallbacks(countdownTick);
        autoRecognizeAt = 0;
        generation++;
        resultBackend = null;
        client.cancel();
        recognizing = false;
        clearCandidateWords();
        updateActionLabels();
        message(HINT);
    }

    private boolean recognizing;

    private void updateActionLabels() {
        boolean empty = ink.isEmpty();
        undo.setText(empty ? "␣" : "撤销");
        recognize.setEnabled(!recognizing);
        refreshEnterLabel();
        undo.setContentDescription(empty ? "空格，长按语音输入" : "撤销最后一笔；长按语音输入");
        clear.setText(empty ? " ⌫" : "清空");
        clear.setContentDescription(empty ? "退格，删除上一个字符" : "清空手写内容");
    }

    /** Refreshes the themed Return preset after the host input action changes. */
    public void refreshEnterLabel() {
        if (ink.isEmpty() && !recognizing) recognize.invalidateKey();
        else recognize.setText(recognizing ? "识别中" : "识别");
        recognize.setContentDescription(ink.isEmpty() ? enterDefinition.getDescription()
                : recognizing ? "正在识别" : "识别手写内容");
        // KeyView.invalidateKey() installs its own listener; retain handwriting's dispatch rule.
        recognize.setActionClickListener(v -> onEnterClick());
    }

    private void onEnterClick() {
        if (!active || disposed || recognizing) return;
        if (ink.isEmpty()) service.onEvent(enterDefinition.getEvent());
        else recognize();
    }

    private void scheduleAutoRecognize() {
        if (!active || disposed || ink.isEmpty()) return;
        updateActionLabels();
        autoRecognizeHandler.removeCallbacks(autoRecognize);
        autoRecognizeHandler.removeCallbacks(countdownTick);
        autoRecognizeAt = SystemClock.uptimeMillis() + AUTO_RECOGNIZE_DELAY_MS;
        message("3秒后开始自动识别，继续书写可重置");
        autoRecognizeHandler.postDelayed(countdownTick, 1000);
    }

    private void updateAutoRecognizeCountdown() {
        if (!live() || !recognize.isEnabled() || ink.isEmpty()) return;
        long remaining = autoRecognizeAt - SystemClock.uptimeMillis();
        if (remaining <= 0) {
            autoRecognize.run();
            return;
        }
        int seconds = (int) ((remaining + 999) / 1000);
        message(seconds + "秒后开始自动识别，继续书写可重置");
        autoRecognizeHandler.postDelayed(countdownTick, Math.min(1000, remaining));
    }

    private boolean live() {
        return active && !disposed && TrimeService.getInstance() == service && isAttachedToWindow()
                && isShown() && getWindowVisibility() == VISIBLE;
    }

    private void recognize() {
        autoRecognizeHandler.removeCallbacks(autoRecognize);
        autoRecognizeHandler.removeCallbacks(countdownTick);
        autoRecognizeAt = 0;
        if (!live() || ink.isEmpty()) return;
        final int owner = ++generation;
        final long started = SystemClock.elapsedRealtime();
        resultBackend = ThemeManager.getHandwritingClient();
        final Callable<byte[]> image = ink.snapshot();
        recognizing = true;
        updateActionLabels();
        clearCandidateWords();
        message("正在识别…仅发送手写区域图片");
        client.recognize(image, new AiHandwritingClient.Result() {
            private boolean current() { return live() && owner == generation; }
            private void ready() { recognizing = false; updateActionLabels(); }
            @Override public void success(List<String> words) {
                if (!current()) return;
                ready();
                if (words.isEmpty()) { message("未识别到文字，请修改笔迹后重试"); return; }
                showCandidateWords(words);
                message(String.format(Locale.ROOT, "识别完成 · %.1f 秒 · 点选候选上屏",
                        (SystemClock.elapsedRealtime() - started) / 1000f));
            }
            @Override public void failure(String error) {
                if (!current()) return;
                ready();
                message(error);
                android.widget.Toast.makeText(service, error, android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }

    private void clearCandidateWords() {
        candidateWords = Collections.emptyList(); codeContext = ""; codeGeneration++;
        if (active) candidateView.setCustomCandidates(new ArrayList<>(), this::selectCandidate);
    }

    private void showCandidateWords(List<String> words) {
        updateActionLabels();
        final int owner = generation;
        ArrayList<CandidateItem> items = new ArrayList<>();
        int count = Math.min(5, words.size());
        candidateWords = Collections.unmodifiableList(new ArrayList<>(words.subList(0, count)));
        codeContext = ""; codeGeneration++;
        for (int index = 0; index < count; index++) {
            items.add(new CandidateItem(words.get(index)));
        }
        candidateView.setCustomCandidates(items, item -> {
            if (owner == generation) selectCandidate(item);
        });
        refreshCandidateCodes();
    }

    /** Called when runtime options/schema change; text remains usable while codes are loading. */
    public void refreshCandidateCodes() {
        if (!active || disposed || candidateWords.isEmpty()) return;
        String context = codeLookup.context();
        if (context.equals(codeContext)) return;
        boolean hadCodes = !codeContext.isEmpty(); codeContext = context;
        final int request = ++codeGeneration, owner = generation;
        final List<String> words = candidateWords;
        if (hadCodes) {
            ArrayList<CandidateItem> plain = new ArrayList<>();
            for (String word : words) plain.add(new CandidateItem(word));
            candidateView.setCustomCandidates(plain, item -> { if (owner == generation) selectCandidate(item); });
        }
        if (context.isEmpty()) return;
        codeLookup.lookup(words, annotated -> {
            if (!live() || owner != generation || request != codeGeneration
                    || !context.equals(codeLookup.context()) || annotated == null || annotated.size() != words.size()) return;
            for (int i = 0; i < words.size(); i++)
                if (annotated.get(i) == null || !words.get(i).equals(annotated.get(i).getText())) return;
            candidateView.setCustomCandidates(new ArrayList<>(annotated),
                    item -> { if (owner == generation) selectCandidate(item); });
        });
    }

    private void selectCandidate(CandidateItem item) {
        if (!live() || service.getCurrentInputConnection() == null) return;
        if (resultBackend != ThemeManager.getHandwritingClient()) {
            drawingChanged();
            message("AI 配置已变化，请重新识别");
            return;
        }
        service.commitTextAndClearComposition(item.getText());
        ink.clear();
        message("已上屏 · 可以继续书写");
    }

    public void resume() {
        if (disposed || active) return;
        active = true;
        ink.clear();
        updateActionLabels();
    }

    /** End this input session without rebuilding views or closing reusable network resources. */
    public void pause() {
        if (!active) return;
        active = false;
        candidateWords = Collections.emptyList(); codeContext = ""; codeGeneration++;
        autoRecognizeHandler.removeCallbacks(autoRecognize);
        autoRecognizeHandler.removeCallbacks(countdownTick);
        autoRecognizeAt = 0;
        generation++;
        resultBackend = null;
        client.cancel();
        ink.release();
        ink.invalidate();
        if (voiceKeyActive) service.onUp(android.view.KeyEvent.KEYCODE_SPACE);
        voiceKeyActive = false;
        suppressVoiceClick = false;
        recognizing = false;
        updateActionLabels();
        message(HINT);
        candidateView.clearCustomCandidates();
    }

    public void dispose() {
        if (disposed) return;
        pause();
        disposed = true;
        autoRecognizeHandler.removeCallbacks(autoRecognize);
        autoRecognizeHandler.removeCallbacks(countdownTick);
        autoRecognizeAt = 0;
        generation++;
        client.close();
        ink.release();
    }

    @Override protected void onDetachedFromWindow() {
        pause();
        super.onDetachedFromWindow();
    }

    /** Paths are copied on the UI thread, then cropped, rendered and encoded off the UI thread. */
    static final class InkCanvas extends View {
        private static final int MAX_POINTS = 32768, MAX_STROKES = 256;
        private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final List<Path> strokes = new ArrayList<>();
        private final List<RectF> bounds = new ArrayList<>();
        private final List<Integer> sizes = new ArrayList<>();
        private final Runnable changed;
        private final Runnable strokeEnded;
        private Path current;
        private RectF currentBounds;
        private int pointer = -1, points, currentPoints;

        InkCanvas(Context context, KeyStyle style, Runnable changed, Runnable strokeEnded) {
            super(context);
            this.changed = changed;
            this.strokeEnded = strokeEnded;
            float density = getResources().getDisplayMetrics().density;
            int textColor = style.getTextColor();
            pen.setColor(textColor);
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeWidth(3 * density);
            pen.setStrokeCap(Paint.Cap.ROUND);
            pen.setStrokeJoin(Paint.Join.ROUND);
            hint.setColor(textColor);
            hint.setAlpha(Math.round(Color.alpha(textColor) * .45f));
            hint.setTextSize(16 * density);
            hint.setTextAlign(Paint.Align.CENTER);
            GradientDrawable paper = new GradientDrawable();
            paper.setColor(style.getBackgroundColor());
            paper.setCornerRadius(8 * density);
            paper.setStroke(Math.max(1, Math.round(density)),
                    (textColor & 0x00ffffff) | (Math.round(Color.alpha(textColor) * .2f) << 24));
            setBackground(paper);
            setClipToOutline(true);
            setContentDescription("手写区域");
        }

        @Override protected void onDraw(Canvas canvas) {
            for (Path stroke : strokes) canvas.drawPath(stroke, pen);
            if (current != null) canvas.drawPath(current, pen);
            if (isEmpty()) canvas.drawText("在此书写", getWidth() / 2f,
                    getHeight() / 2f - (hint.ascent() + hint.descent()) / 2, hint);
        }

        private void point(float x, float y) {
            if (current == null || points + currentPoints >= MAX_POINTS) return;
            x = Math.max(0, Math.min(getWidth(), x));
            y = Math.max(0, Math.min(getHeight(), y));
            current.lineTo(x, y);
            currentBounds.left = Math.min(currentBounds.left, x);
            currentBounds.right = Math.max(currentBounds.right, x);
            currentBounds.top = Math.min(currentBounds.top, y);
            currentBounds.bottom = Math.max(currentBounds.bottom, y);
            currentPoints++;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (strokes.size() >= MAX_STROKES || points >= MAX_POINTS) {
                    android.widget.Toast.makeText(getContext(), "笔迹较多，请先识别或清空", android.widget.Toast.LENGTH_SHORT).show();
                    return true;
                }
                pointer = event.getPointerId(0);
                float x = Math.max(0, Math.min(getWidth(), event.getX()));
                float y = Math.max(0, Math.min(getHeight(), event.getY()));
                current = new Path();
                current.moveTo(x, y);
                current.lineTo(x + .01f, y);
                currentBounds = new RectF(x, y, x, y);
                currentPoints = 1;
                getParent().requestDisallowInterceptTouchEvent(true);
                changed.run();
                invalidate();
                return true;
            }
            if (action == MotionEvent.ACTION_CANCEL) {
                current = null; currentBounds = null; pointer = -1; currentPoints = 0;
                getParent().requestDisallowInterceptTouchEvent(false);
                changed.run(); invalidate(); return true;
            }
            int index = event.findPointerIndex(pointer);
            if (index < 0) return true;
            if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_POINTER_UP && event.getPointerId(event.getActionIndex()) == pointer) {
                for (int i = 0; i < event.getHistorySize(); i++)
                    point(event.getHistoricalX(index, i), event.getHistoricalY(index, i));
                point(event.getX(index), event.getY(index));
                if (action != MotionEvent.ACTION_MOVE) {
                    strokes.add(current); bounds.add(currentBounds); sizes.add(currentPoints);
                    points += currentPoints;
                    current = null; currentBounds = null; currentPoints = 0; pointer = -1;
                    getParent().requestDisallowInterceptTouchEvent(false);
                    performClick();
                    strokeEnded.run();
                }
                invalidate();
            }
            return true;
        }

        @Override public boolean performClick() { super.performClick(); return true; }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            if (oldw > 0 && oldh > 0 && (w != oldw || h != oldh)) clear();
        }

        void undo() {
            current = null; currentBounds = null; currentPoints = 0; pointer = -1;
            if (!strokes.isEmpty()) {
                int last = strokes.size() - 1;
                strokes.remove(last); bounds.remove(last); points -= sizes.remove(last);
            }
            changed.run(); invalidate();
        }
        void clear() { release(); changed.run(); invalidate(); }
        void release() {
            strokes.clear(); bounds.clear(); sizes.clear();
            current = null; currentBounds = null; points = 0; currentPoints = 0; pointer = -1;
        }
        boolean isEmpty() { return strokes.isEmpty() && current == null; }

        Callable<byte[]> snapshot() {
            List<Path> paths = new ArrayList<>();
            RectF area = null;
            for (int i = 0; i < strokes.size(); i++) {
                paths.add(new Path(strokes.get(i)));
                if (area == null) area = new RectF(bounds.get(i));
                else {
                    RectF next = bounds.get(i);
                    area.left = Math.min(area.left, next.left); area.top = Math.min(area.top, next.top);
                    area.right = Math.max(area.right, next.right); area.bottom = Math.max(area.bottom, next.bottom);
                }
            }
            final RectF captured = area;
            final Paint paint = new Paint(pen);
            // Recognition uses opaque black ink on white regardless of the on-screen key colors.
            paint.setColor(Color.BLACK);
            return () -> {
                if (captured == null || paths.isEmpty()) throw new IllegalStateException("Empty ink");
                float pad = Math.max(16, paint.getStrokeWidth() * 3);
                float width = Math.max(64, captured.width() + pad * 2);
                float height = Math.max(64, captured.height() + pad * 2);
                float scale = Math.min(1, 768f / Math.max(width, height));
                Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(width * scale)),
                        Math.max(1, Math.round(height * scale)), Bitmap.Config.ARGB_8888);
                try {
                    Canvas canvas = new Canvas(bitmap);
                    canvas.drawColor(Color.WHITE);
                    canvas.scale(scale, scale);
                    canvas.translate((width - captured.width()) / 2 - captured.left,
                            (height - captured.height()) / 2 - captured.top);
                    for (Path stroke : paths) canvas.drawPath(stroke, paint);
                    ByteArrayOutputStream output = new ByteArrayOutputStream();
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output))
                        throw new IllegalStateException("JPEG compression failed");
                    return output.toByteArray();
                } finally { bitmap.recycle(); }
            };
        }
    }
}
