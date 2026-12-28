/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.keyboard;

import android.animation.Animator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.TransitionDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.text.Spanned;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.Interpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;

import com.androlua.LuaBitmapDrawable;
import com.osfans.trime.Config;
import com.osfans.trime.Event;
import com.osfans.trime.Key;
import com.osfans.trime.TrimeService;
import com.osfans.trime.core.Rime;
import com.osfans.trime.enums.KeyEventType;
import com.osfans.trime.theme.KeyStyle;
import com.osfans.trime.theme.Style;
import com.osfans.trime.theme.ThemeManager;

import java.util.List;

public class KeyView extends FrameLayout implements View.OnClickListener {

    // --- 1. 静态常量 ---
    private static final Interpolator FAST_OUT_SLOW_IN = new FastOutSlowInInterpolator();

    // --- 2. 成员变量 ---
    private final TrimeService mTrime;
    private final KeyStyle mKeyStyle;
    private final KeyStyle mPressedStyle;
    private final Key mAsciiKey;
    private final Key mDefKey;
    private Key mKey;
    private OnClickListener mActionClickListener;
    private TextView mClick;
    private TextView mHint;
    private TextView mLongClick;
    private FrameLayout keyRoot;
    private String mClickText;
    private String mRawLabel;
    private int mLabelMaxWidth;
    private TransitionDrawable transition;
    private boolean mPressed;
    private boolean mRectInvalidated;
    private boolean mSelected;
    private TextView keyPreview;
    private KeyPreviewLayer previewLayer;
    private Animator.AnimatorListener mAnimatorListener;
    //private TextView mHintUp;
    //private TextView mHintDown;
    //private TextView mHintLeft;
    //private TextView mHintRight;
    private TextView[] mHints = new TextView[8];
    private final float mMinPx = ThemeManager.dp2px(12);
    // --- 新增遮罩相关变量 ---
    private View mMaskView;
    private KeyStyle mMaskStyle;
    private boolean mInKeyboard;

    // --- 3. 构造函数 ---
    public KeyView(@NonNull Context context) {
        super(context);
        mDefKey = null;
        mAsciiKey = null;
        mTrime = TrimeService.getInstance();
        mKeyStyle = ThemeManager.getStyle().getKeyStyle("key");
        mPressedStyle = mKeyStyle.getKeyStyle("pressed", mKeyStyle);
        initView();
    }

    public KeyView(@NonNull Context context, Key v) {
        super(context);
        mTrime = TrimeService.getInstance();
        mKey = v;
        mDefKey = v;
        mAsciiKey = mKey.getAsciiKey();
        mKeyStyle = ThemeManager.getStyle().getKeyStyle(v.getStyle(), ThemeManager.getStyle().getKeyStyle("key"));
        mPressedStyle = mKeyStyle.getKeyStyle("pressed", mKeyStyle);
        initView();
        initKey();
    }

    public KeyView(@NonNull Context context, KeyStyle v) {
        super(context);
        mDefKey = null;
        mAsciiKey = null;
        mTrime = TrimeService.getInstance();
        mKeyStyle = v;
        mPressedStyle = mKeyStyle.getKeyStyle("pressed", mKeyStyle);
        initView();
    }

    public KeyView(@NonNull Context context, Key v, KeyStyle s) {
        super(context);
        mTrime = TrimeService.getInstance();
        mKey = v;
        mDefKey = v;
        mAsciiKey = mKey.getAsciiKey();
        mKeyStyle = ThemeManager.getStyle().getKeyStyle(v.getStyle(), s);
        mPressedStyle = mKeyStyle.getKeyStyle("pressed", mKeyStyle);
        initView();
        initKey();
    }

    // --- 4. 生命周期与重写方法 (Overrides) ---

    @Override
    public void playSoundEffect(int soundConstant) {
        // View.performClick() also requests a system click, independently of style feedback.
        if (!Config.isSoundDisabled()) super.playSoundEffect(soundConstant);
    }

    @Override
    public void onClick(View v) {
        if (mLongClicked) {
            mLongClicked = false;
            return;
        }
        // Custom consumers (for example the handwriting panel) still need to
        // receive repeatable key callbacks, which invoke this method directly.
        if (mActionClickListener != null) {
            mActionClickListener.onClick(this);
            return;
        }
        if (mKey != null) {
            if (mKey.isShift()) {
                if (ModifierState.isShiftLock()) {
                    ModifierState.setShiftLock(false);
                    mTrime.setShifted(false);
                    //if(mKeyStyle.isVibrationEnabled()) {
                    //    performHapticFeedback(
                    //            HapticFeedbackConstants.KEYBOARD_TAP,
                    //            HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                    //    );
                    //}
                } else {
                    if (mKey.getClick().getShiftLock().equals("double")) {
                        if (ModifierState.isShifted()) {
                            ModifierState.setShiftLock(true);
                        } else {
                            mTrime.setShifted(true);
                        }
                    } else {
                        boolean shifted = !ModifierState.isShifted();
                        if (mKey.isShiftLock())
                            ModifierState.setShiftLock(shifted);
                        mTrime.setShifted(shifted);
                    }
                }
                setSelected(ModifierState.isShifted());
                updateTextColor(mClick, ModifierState.isShiftLock(), mKeyStyle);
            } else {
                mTrime.onEvent(mKey.getEvent());
                if (ModifierState.isShifted() && !ModifierState.isShiftLock())
                    mTrime.setShifted(false);
            }
            return;
        }
        if (TextUtils.isEmpty(mClickText)) return;
        mTrime.onEvent(new Event(mClickText));
    }

    //@Override
    //public void setBackgroundColor(int color) {
    //    //super.setBackgroundColor(color);
    //    keyRoot.setBackground(createButtonBackground(color, 24f));
    //}

    public void setBackgroundColor(int color, float radius) {
        //super.setBackgroundColor(color);
        keyRoot.setBackground(createButtonBackground(color, radius));
    }
    // --- 4. 生命周期管理 (重点优化部分) ---

    @Override
    public void setPressed(boolean pressed) {
        boolean changed = mPressed != pressed;
        mPressed = pressed;
        super.setPressed(pressed);
        showMask(pressed);
        if (keyRoot instanceof LiquidGlassFrameLayout)
            ((LiquidGlassFrameLayout) keyRoot).setGlassPressed(pressed);

        if (changed) {
            if (direction == SWIPE_NONE)
                showPreview(pressed, mClick.getText(), mRawLabel);
        }


        if (mKey != null && changed) {
            if (pressed) {
                updateClickListener();
                if (mKey.getLongClick() != null || mKey.getEvent().isRepeatable() || (mKey.isShift())) {
                    postDelayed(mLongClickRunnable, mKeyStyle.getLongClickTime());
                }
            } else {
                removeCallbacks(mLongClickRunnable);
                removeCallbacks(mRepeatableRunnable);
            }
        }
        if (mSelected && !pressed) {
            mPressed = true;
            return;
        }
        // 触发重构后的轻量级动画
        if (changed) {
            applyStateAnimation(pressed);
        }
    }

    private void showMask(boolean pressed) {
        if (!mInKeyboard)
            return;
        // ====== 2. 新增：遮罩特效动画处理 ======
        if (mMaskView == null)
            return;
        // 1. 计算/获取 Z 轴提升值
        // 如果 PressedStyle 没有设置 translationZ，按下时默认给予一个较大的 Z 轴偏移量（例如 20dp 对应的 px）
        float pressedZ = mPressedStyle.getTranslationZ();
        if (pressedZ == 0 && pressed) {
            pressedZ = ThemeManager.dp2px(32); // 提升 Z 轴，确保覆盖周围按键
        }
        mMaskView.animate().cancel(); // 取消正在进行的遮罩动画

        if (pressed) {
            // 2. 将此 KeyView 自身在父容器中的 Z 轴提升（防止自身及子 View/遮罩被后刷新的 View 遮挡）
            float z = mMaskStyle.getTranslationZ();
            // Keep the key and its popup preview above neighboring keys. The
            // mask's Z value is relative to the key contents; applying a
            // negative value to this outer view also lowers keyPreview, which
            // makes the preview render behind neighboring keys.
            setTranslationZ(pressedZ + Math.max(0f, z));
            mMaskView.setTranslationZ(z);
            mMaskView.setVisibility(VISIBLE);
            // 按下特效：透明度淡入，配合微小的缩放效果
            mMaskView.setAlpha(0f);
            mMaskView.setScaleX(1f);
            mMaskView.setScaleY(1f);
            mMaskView.setTranslationX(mMaskStyle.getTranslationX());
            mMaskView.setTranslationY(mMaskStyle.getTranslationY());

            mMaskView.animate()
                    .alpha(1.0f)
                    .scaleX(mMaskStyle.getScaleX())
                    .scaleY(mMaskStyle.getScaleY())
                    .setDuration(mMaskStyle.getAnimationDuration("press_animation_duration",
                            mKeyStyle.getAnimationDuration("press_animation_duration", 100)))
                    .setInterpolator(FAST_OUT_SLOW_IN)
                    .start();
            // GIF playback restarts for every press; static masks keep their existing behavior.
            Drawable bg = mMaskView.getBackground();
            if (bg instanceof Animatable) {
                ((Animatable) bg).start();
            }
        } else {
            // 抬起特效：淡出并隐藏
            mMaskView.animate()
                    .alpha(0f)
                    .setDuration(mMaskStyle.getAnimationDuration("release_animation_duration",
                            mKeyStyle.getAnimationDuration("release_animation_duration", 150)))
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            setTranslationZ(0);
                            mMaskView.setVisibility(GONE);
                            // 停止帧动画
                            Drawable bg = mMaskView.getBackground();
                            if (bg instanceof Animatable) {
                                ((Animatable) bg).stop();
                            }
                        }
                    })
                    .start();
        }
    }

    @Override
    public void setSelected(boolean selected) {
        mSelected = selected;
        mPressed = selected;
        super.setSelected(selected);
        // 外层 KeyView 的选中状态需要显式同步到玻璃绘制层。
        if (keyRoot instanceof LiquidGlassFrameLayout
                && mKeyStyle.get("glass_highlight_only").optboolean(false)) {
            keyRoot.setSelected(selected);
        }
        applyStateAnimation(selected);
        if (!selected && transition != null)
            transition.resetTransition();
    }

    private void applyStateAnimation(boolean isPressed) {
        int duration = mKeyStyle.getAnimationDuration(
                isPressed ? "press_animation_duration" : "release_animation_duration", 50);

        // 1. 缩放与位移动画 (ViewPropertyAnimator 自动管理)
        float scaleX = isPressed ? mPressedStyle.getScaleX() : 1.0f;
        float scaleY = isPressed ? mPressedStyle.getScaleY() : 1.0f;
        float translationZ = isPressed ? mPressedStyle.getTranslationZ() : 0;
        float translationY = isPressed ? mPressedStyle.getTranslationY() : 0;
        float translationX = isPressed ? mPressedStyle.getTranslationX() : 0;

        keyRoot.animate()
                .scaleX(scaleX)
                .scaleY(scaleY)
                .translationZ(translationZ)
                .translationY(translationY)
                .translationX(translationX)
                .setDuration(duration)
                .setInterpolator(FAST_OUT_SLOW_IN)
                .start();


        // 2. 背景过渡动画
        if (transition != null) {
            if (isPressed) {
                transition.startTransition(duration);
            } else {
                transition.reverseTransition(duration);
            }
        } else {
            Drawable bg = keyRoot.getBackground();
            if (bg instanceof GradientDrawable) {
                int dColor = isPressed ? mPressedStyle.getBackgroundColor(0xffaaaaaa)
                        : mKeyStyle.getBackgroundColor();
                ((GradientDrawable) bg).setColor(dColor);
            }
        }
        updateTextColor(mClick, isPressed, mKeyStyle);
        for (int i = 0; i < mHints.length; i++) {
            TextView hint = mHints[i];
            if (hint == null)
                continue;
            updateTextColor(hint, isPressed, mHintStyles[i]);
        }

        /*KeyStyle mHintKeyStyle = mKeyStyle.getHintKeyStyle();
        if (mHint != null)
            updateTextColor(mHint, isPressed, mHintKeyStyle);
        if (mLongClick != null)
            updateTextColor(mLongClick, isPressed, mKeyStyle.getLongClickKeyStyle());
        if (mHintUp != null)
            updateTextColor(mHintUp, isPressed, mHintKeyStyle.getKeyStyle("up"));
        if (mHintDown != null)
            updateTextColor(mHintDown, isPressed, mHintKeyStyle.getKeyStyle("down"));
        if (mHintLeft != null)
            updateTextColor(mHintLeft, isPressed, mHintKeyStyle.getKeyStyle("left"));
        if (mHintRight != null)
            updateTextColor(mHintRight, isPressed, mHintKeyStyle.getKeyStyle("right"));*/
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            int dShadowColor = mKeyStyle.getShadowColor();
            if (dShadowColor != 0) {
                if (isPressed) {
                    int pShadowColor = mPressedStyle.getShadowColor();
                    if (pShadowColor != 0) {
                        keyRoot.setOutlineAmbientShadowColor(pShadowColor);
                        keyRoot.setOutlineSpotShadowColor(pShadowColor);
                    }
                } else {
                    keyRoot.setOutlineAmbientShadowColor(dShadowColor);
                    keyRoot.setOutlineSpotShadowColor(dShadowColor);
                }
            }
        }
    }

    private void showPreview(boolean isPressed, CharSequence text) {
        showPreview(isPressed, text, text);
    }

    private void showPreview(boolean isPressed, CharSequence text, CharSequence rawLabel) {
        if (!mInKeyboard)
            return;
        if (mKey == null)
            return;
        if (!isPressed) {
            hidePreview();
            return;
        }
        ensurePreview();
        if (keyPreview == null) return;
        KeyStyle previewStyle = mKeyStyle.getKeyStyle("preview", mKeyStyle);
        if (text != null) {
            if (previewStyle.get("show_raw_label").optboolean(false)) {
                // Strip image spans and bypass icon lookup only for the preview.
                keyPreview.setText((rawLabel != null ? rawLabel : text).toString());
            } else {
                keyPreview.setText(text instanceof Spanned ? text : previewStyle.getSpan(text.toString()));
            }
        } else {
            hidePreview();
            return;
        }
        KeyPreviewLayer layer = KeyPreviewLayer.find(this);
        if (previewLayer != layer && previewLayer != null) previewLayer.remove(this);
        previewLayer = layer;
        if (layer != null) {
            layer.show(this, keyPreview, previewStyle.getWidth(ViewGroup.LayoutParams.MATCH_PARENT),
                    previewStyle.getHeight(ViewGroup.LayoutParams.MATCH_PARENT));
        } else if (keyPreview.getParent() == null) {
            // Standalone/custom keyboard previews can still use their local parent.
            addView(keyPreview, new LayoutParams(previewStyle.getWidth(ViewGroup.LayoutParams.MATCH_PARENT),
                    previewStyle.getHeight(ViewGroup.LayoutParams.MATCH_PARENT), Gravity.CENTER));
        }
        /*if (mAnimatorListener == null) {
            mAnimatorListener = new Animator.AnimatorListener() {
                @Override
                public void onAnimationStart(@NonNull Animator animation) {
                    if (isPressed)
                        keyPreview.setVisibility(VISIBLE);
                }

                @Override
                public void onAnimationEnd(@NonNull Animator animation) {
                    if (!isPressed)
                        keyPreview.setVisibility(GONE);
                }

                @Override
                public void onAnimationCancel(@NonNull Animator animation) {
                    keyPreview.setVisibility(GONE);
                }

                @Override
                public void onAnimationRepeat(@NonNull Animator animation) {

                }
            };
        }*/
        if (isPressed) {
            keyPreview.setAlpha(0);
            keyPreview.setScaleX(0.5f);
            keyPreview.setScaleY(0.5f);
            keyPreview.setTranslationY(0);
            keyPreview.setTranslationZ(1);
            keyPreview.setVisibility(VISIBLE);
        }
        keyPreview.animate()
                .scaleX(previewStyle.getScaleX())
                .scaleY(previewStyle.getScaleY())
                .translationZ(1)
                .translationY(-previewStyle.getHeight(getHeight()) * previewStyle.getScaleY() * 1.01f)
                .translationX(0)
                .setDuration(previewStyle.getAnimationDuration("animation_duration", 100))
                .alpha(1.f)
                .setInterpolator(FAST_OUT_SLOW_IN)
                //.setListener(mAnimatorListener)
                .start();
    }

    private void hidePreview() {
        if (keyPreview == null) return;
        keyPreview.animate().cancel(); keyPreview.setVisibility(INVISIBLE);
        if (previewLayer != null) previewLayer.hide(this, keyPreview);
    }

    private void updateTextColor(TextView view, boolean isPressed, KeyStyle style) {
        if (view == null)
            return;
        view.setTextColor(isPressed ? style.getPressedStyle().getTextColor() : style.getTextColor());
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        invalidateKey();
        // 确保 View 重新进入窗口时状态正确
        if (keyRoot != null) {
            keyRoot.setScaleX(1.0f);
            keyRoot.setScaleY(1.0f);
            keyRoot.setTranslationZ(0);
            keyRoot.setTranslationY(0);
            keyRoot.setTranslationX(0);
        }
        if (mSelected) {
            mPressed = false;
            setPressed(true);
        }
        hidePreview();
        if (mInKeyboard)
            return;
        ViewParent parent = getParent();
        while (parent instanceof View) {
            if (parent instanceof KeyboardView) {
                mInKeyboard = true;
                break;
            }
            parent = ((View) parent).getParent();
        }
    }


    @Override
    protected void onDetachedFromWindow() {
        // ====== 新增：取消遮罩动画 ======
        if (mMaskView != null) {
            mMaskView.animate().cancel();
            Drawable bg = mMaskView.getBackground();
            if (bg instanceof Animatable) {
                ((Animatable) bg).stop();
            }
            mMaskView.setVisibility(GONE);
            mMaskView.setAlpha(0f);
        }
        // 1. 停止并取消所有正在运行的属性动画，释放引用
        if (keyRoot != null) {
            keyRoot.animate().cancel();
        }
        hidePreview();
        if (previewLayer != null) { previewLayer.remove(this); previewLayer = null; }
        popupKeyboard = null;
        // 2. 彻底移除所有 Callback，防止销毁后执行 Runnable 导致的内存泄漏
        removeCallbacks(mLongClickRunnable);
        removeCallbacks(mRepeatableRunnable);
        removeCallbacks(mSwipRepeatableRunnable);

        // 3. 重置 Transition 状态，释放 Drawable 资源
        if (transition != null) {
            transition.resetTransition();
        }

        // 4. 清除监听器，断开与 Service 的强关联
        if (mKey != null)
            setOnClickListener(null);
        if (mPressed)
            setPressed(false);
        // setPressed(false) can start the release transition; do not leave it on a detached view.
        if (mMaskView != null) {
            mMaskView.animate().cancel();
            Drawable bg = mMaskView.getBackground();
            if (bg instanceof Animatable) ((Animatable) bg).stop();
            mMaskView.setVisibility(GONE);
            setTranslationZ(0);
        }
        // 视图销毁时释放内存
        if (maskBitmap != null) {
            maskBitmap.recycle();
            maskBitmap = null;
        }
        if (keyRoot instanceof LiquidGlassFrameLayout)
            ((LiquidGlassFrameLayout) keyRoot).resetGlass();
        super.onDetachedFromWindow();
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle arguments) {
        switch (action) {
            case AccessibilityNodeInfo.ACTION_CLICK:
                performClick();
                return true;
        }
        return super.performAccessibilityAction(action, arguments);
    }

    // 预先分配内存，整个生命周期只创建这一次
    private final Rect mHitRect = new Rect();

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        // 布局变动时，仅标记失效，不立即计算（因为父容器可能还在变）
        if (changed)
            mRectInvalidated = true;
    }

    public boolean contains(int x, int y) {
        // 只有在真正需要判定点击时，才计算绝对坐标
        if (mRectInvalidated) {
            updateHitRect();
            mRectInvalidated = false;
        }
        return mHitRect.contains(x, y);
    }

    private void updateHitRect() {
        int left = getLeft();
        int top = getTop();

        ViewParent parent = getParent();
        // 1. 检查 parent 是否为 View 类型
        // 2. 检查 parent 是否已经是 KeyboardView（目标根容器）
        // 3. 只有 parent 是 View 且不是我们想要的根容器时，才继续累加
        while (parent instanceof View && !(parent instanceof KeyboardView)) {
            View parentView = (View) parent;
            left += parentView.getLeft();
            top += parentView.getTop();
            // 继续向上寻找
            parent = parentView.getParent();
        }

        // 最后更新 Rect 缓存
        mHitRect.set(left, top, left + getWidth(), top + getHeight());
    }

    // --- 5. 公开 API 方法 (Setters & Getters) ---
    public void setText(String text) {
        mRawLabel = text;
        setVisibility(text != null ? VISIBLE : INVISIBLE);
        mClick.setText(mKeyStyle.getSpan(text));
        mClick.setSingleLine(false);
        mClick.setMaxLines(4);
        mClick.setEllipsize(TextUtils.TruncateAt.END);
        constrainLabel();
        setContentDescription(text);
    }

    public void setLabel(String text) {
        if (TextUtils.isEmpty(text)) return;
        mRawLabel = text;
        setVisibility(VISIBLE);
        mClick.setText(mKeyStyle.getSpan(text));
        mClick.setSingleLine(false);
        constrainLabel();
        setContentDescription(text);
    }

    public void setClickText(String text) {
        mClickText = text;
        mRawLabel = text;
        setVisibility(text != null ? VISIBLE : INVISIBLE);
        mClick.setText(mKeyStyle.getSpan(text));
        if (text != null)
            mClick.setSingleLine(!text.contains("/n"));
        constrainLabel();
        updateClickListener();
        setContentDescription(text);
    }

    /** Bounds compact toolbar labels without changing keyboard key layout. */
    public void setLabelMaxWidth(int pixels) {
        mLabelMaxWidth = Math.max(0, pixels);
        mClick.setMaxWidth(mLabelMaxWidth > 0 ? mLabelMaxWidth : Integer.MAX_VALUE);
        constrainLabel();
    }

    private void constrainLabel() {
        if (mLabelMaxWidth <= 0) return;
        mClick.setSingleLine(true);
        mClick.setEllipsize(TextUtils.TruncateAt.END);
    }

    /** Changes only the icon presentation; the key's action and gestures stay intact. */
    public void setButtonIcon(String image, String fallback, String label) {
        mRawLabel = label;
        setVisibility(VISIBLE);
        ButtonIcon.bind(mClick, image, fallback, label, mKeyStyle.getTextColor(),
                ThemeManager.dp2px(mKeyStyle.getTextSize()), (target, name, color, pixels) -> {
                    CharSequence themed = mKeyStyle.getSpan(name);
                    if (themed instanceof Spanned) target.setText(themed);
                });
        constrainLabel();
        setContentDescription(label);
    }

    /** Uses the normal key appearance while routing activation to a custom action. */
    public void setActionClickListener(OnClickListener listener) {
        mActionClickListener = listener;
        updateClickListener();
    }

    private void updateClickListener() {
        super.setOnClickListener(mActionClickListener != null ? mActionClickListener : this);
    }


    public void setLongClickText(String text) {
        if (mLongClick == null) {
            if (TextUtils.isEmpty(text)) return;
            // 初始化 LongClick TextView
            if (!Config.isForceRimeStateManagement() && !mKeyStyle.hasKey("long_click"))
                return;
            KeyStyle mLongClickStyle = mKeyStyle.getLongClickKeyStyle();
            mHintStyles[HINT_LONG] = mLongClickStyle;
            if (!Config.isForceRimeStateManagement() && !mLongClickStyle.isShow())
                return;
            mLongClick = new TightTextView(getContext());
            mLongClick.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            //mLongClick.setBackgroundColor(0xff0000ff);
            mHints[HINT_LONG] = mLongClick;

            mLongClick.setIncludeFontPadding(true);
            mLongClick.setSingleLine(true);
            mLongClick.setTextSize(TypedValue.COMPLEX_UNIT_DIP, mLongClickStyle.getTextSize(8));
            //if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            //    mLongClick.setLineHeight((int) mLongClickStyle.getTextSize(12));
            //}
            mLongClick.setTextColor(mLongClickStyle.getTextColor());
            mLongClick.setTypeface(mLongClickStyle.getFont());
            mLongClick.setTranslationX(mLongClickStyle.getSize("offset_x", 0));
            mLongClick.setTranslationY(mLongClickStyle.getSize("offset_y", 0));
            keyRoot.addView(mLongClick, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, mLongClickStyle.getGravity(Gravity.TOP | Gravity.CENTER)));
            mLongClick.setGravity(mLongClickStyle.getGravity(Gravity.TOP | Gravity.CENTER));
            //Paint paint = mLongClick.getPaint();
            //Rect bounds = new Rect();
            //paint.getTextBounds(text, 0, text.length(), bounds);
            //int actualHeight = bounds.height(); // 符号真实的像素高度
            //int actualWidth = bounds.width();
            //mLongClick.setFirstBaselineToTopHeight(actualHeight);
        }

        mLongClick.setText(mKeyStyle.getLongClickKeyStyle().getSpan(text));
        updateHintVisibility();
        //mLongClick.postInvalidate();
    }

    public void setHintText(String text) {
        if (mHint == null) {
            if (TextUtils.isEmpty(text)) return;
            // 初始化 Hint TextView
            if (!Config.isForceRimeStateManagement() && !mKeyStyle.hasKey("hint"))
                return;
            KeyStyle mHintStyle = mKeyStyle.getHintKeyStyle();
            mHintStyles[HINT] = mHintStyle;
            if (!Config.isForceRimeStateManagement() && !mHintStyle.isShow())
                return;
            mHint = new TightTextView(getContext());
            mHint.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            mHints[HINT] = mHint;
            mHint.setIncludeFontPadding(true);
            mHint.setSingleLine(true);
            mHint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, mHintStyle.getTextSize(8));
            mHint.setTextColor(mHintStyle.getTextColor());
            mHint.setTypeface(mHintStyle.getFont());
            mHint.setTranslationX(mHintStyle.getSize("offset_x", 0));
            mHint.setTranslationY(mHintStyle.getSize("offset_y", 0));
            keyRoot.addView(mHint, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, mHintStyle.getGravity(Gravity.BOTTOM | Gravity.CENTER)));
            mHint.setGravity(mHintStyle.getGravity(Gravity.BOTTOM | Gravity.CENTER));
        }

        mHint.setText(mKeyStyle.getHintKeyStyle().getSpan(text));
        updateHintVisibility();
        //mHint.postInvalidate();
    }

    @Keep
    public void setTextColor(int color) {
        mClick.setTextColor(color);
    }


    public void setTextPadding(int left, int top, int right, int bottom) {
        keyRoot.setPadding(left, top, right, bottom);
    }

    public void invalidateKey() {
        if (mKey != null) {
            if (mAsciiKey != null) {
                mKey = Rime.isAsciiMode() ? mAsciiKey : mDefKey;
                initKey();
            } else {
                initKey();
                //String click = mKey.getLabel();
                //if (!TextUtils.isEmpty(click)) {
                //    setClickText(click);
                //    setContentDescription(mKey.getDescription());
                //}
                //String longClick = mKey.getSymbolLabel();
                //if (!TextUtils.isEmpty(longClick)) setLongClickText(longClick);
            }

            if (mKey.isShift()) {
                setSelected(ModifierState.isShifted());
            }
        }
        updateHintVisibility();
    }

    private void updateHintVisibility() {
        for (int i = 0; i < mHints.length; i++) {
            TextView hint = mHints[i];
            if (hint == null) continue;
            boolean configured;
            if (i == HINT_LONG) configured = mKeyStyle.hasKey("long_click");
            else {
                KeyStyle hintStyle = mKeyStyle.getHintKeyStyle();
                String direction = i == SWIPE_UP ? "up" : i == SWIPE_DOWN ? "down"
                        : i == SWIPE_LEFT ? "left" : i == SWIPE_RIGHT ? "right" : null;
                configured = mKeyStyle.hasKey("hint") && (direction == null || hintStyle.hasKey(direction));
            }
            boolean show = Config.isStyleStateEnabled(configured && mHintStyles[i].isShow(), Config.is_hide_key_hint());
            updateHintVisibility(hint, show);
        }
    }

    private void updateHintVisibility(TextView hint, boolean show) {
        if (hint == null) return;
        // Updating text can happen again without the option changing (e.g. reopening a cached keyboard).
        int visibility = !show || TextUtils.isEmpty(hint.getText()) ? GONE : VISIBLE;
        if (hint.getVisibility() != visibility) hint.setVisibility(visibility);
    }

    public boolean isComposingKey() {
        return mKey != null && mKey.isComposingKey();
    }

    public boolean isShift() {
        return mKey != null && mKey.isShift();
    }

    // --- 6. 私有初始化与辅助方法 ---
    private void initView() {
        //setBackgroundColor(0);
        setClipChildren(false);
        setClipToPadding(false);
        setClickable(true);
        setFocusable(true);
        //if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        //    setScreenReaderFocusable(true); // API 28+
        //    setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        //}
        // 液体玻璃为可选样式，普通按键保持原布局及背景处理。
        if (mKeyStyle.get("liquid_glass").optboolean(false)) {
            LiquidGlassFrameLayout glass = new LiquidGlassFrameLayout(getContext());
            glass.configure(mKeyStyle);
            glass.setHighlightOnly(mKeyStyle.get("glass_highlight_only").optboolean(false));
            keyRoot = glass;
        } else {
            keyRoot = new FrameLayout(getContext());
        }
        keyRoot.setClipChildren(false);
        keyRoot.setClipToPadding(false);

        // 阴影颜色 (P+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            int dShadowColor = mKeyStyle.getShadowColor();
            if (dShadowColor != 0) {
                keyRoot.setOutlineAmbientShadowColor(dShadowColor);
                keyRoot.setOutlineSpotShadowColor(dShadowColor);
            }
        }
        // 背景
        //Drawable background = mKeyStyle.getBackground();
        //if (background instanceof GradientDrawable) {
        //    if (!mPressedStyle.hasKey("background"))
        //        keyRoot.setBackground(createButtonBackground(background));
        //    else
        //        keyRoot.setBackground(background);
        //    transition = null;
        //} else {
        Drawable[] layers = new Drawable[2];
        // 高亮专用按钮的普通背景必须透明（含低版本降级层）。
        boolean highlightOnly = keyRoot instanceof LiquidGlassFrameLayout
                && mKeyStyle.get("glass_highlight_only").optboolean(false);
        layers[0] = highlightOnly
                ? new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
                : mKeyStyle.getBackground();
        layers[1] = mPressedStyle.getBackground();
        if (layers[0] instanceof LuaBitmapDrawable) {
            if (layers[1] instanceof GradientDrawable) {
                /*int targetColor = mPressedStyle.getBackgroundColor(); // 你的目标颜色（例如 Trime 主题色）
                float r = Color.red(targetColor) / 255f;
                float g = Color.green(targetColor) / 255f;
                float b = Color.blue(targetColor) / 255f;
                float a = Color.alpha(targetColor) / 255f;

                // 灰度转换系数（标准生理亮度公式）
                float lr = 0.213f;
                float lg = 0.715f;
                float lb = 0.072f;

                ColorMatrix cm = new ColorMatrix(new float[] {
                        lr * r, lg * r, lb * r, 0, 0,  // 新的 R = (原R*lr + 原G*lg + 原B*lb) * 目标R
                        lr * g, lg * g, lb * g, 0, 0,  // 新s G = (原R*lr + 原G*lg + 原B*lb) * 目标G
                        lr * b, lg * b, lb * b, 0, 0,  // 新的 B = (原R*lr + 原G*lg + 原B*lb) * 目标B
                        0,      0,      0,      a, 0   // 保持原图透明度并乘以目标Alpha
                });

                ColorFilter filter = new ColorMatrixColorFilter(cm);*/
                PorterDuffColorFilter colorFilter = new PorterDuffColorFilter(mPressedStyle.getBackgroundColor(), PorterDuff.Mode.MULTIPLY);
                LuaBitmapDrawable bg = ((LuaBitmapDrawable) mKeyStyle.getBackground());
                bg.setColorFilter(colorFilter);
                layers[1] = bg;
            }
        }
        transition = new TransitionDrawable(layers);
        keyRoot.setBackground(transition);
        //}


        // 初始化 Click TextView
        mClick = new TextView(getContext());
        mClick.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        mClick.setIncludeFontPadding(false);
        mClick.setSingleLine(true);
        mClick.setTextSize(TypedValue.COMPLEX_UNIT_DIP, mKeyStyle.getTextSize());
        mClick.setTextColor(mKeyStyle.getTextColor());
        mClick.setTypeface(mKeyStyle.getFont());

        setVisibility(View.INVISIBLE);

        // 布局添加
        keyRoot.addView(mClick, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, mKeyStyle.getGravity(Gravity.CENTER)));

        mClick.setTranslationX(mKeyStyle.getSize("offset_x", 0));
        mClick.setTranslationY(mKeyStyle.getSize("offset_y", 0));


        //createAnimator(keyRoot);

        int elevation = mKeyStyle.getElevation();
        keyRoot.setElevation(elevation);

        Style margins = mKeyStyle.getStyle("margins");
        LayoutParams params = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        params.setMargins(margins.getSize("left", elevation / 3), margins.getSize("top", elevation / 3), margins.getSize("right", elevation / 3), margins.getSize("bottom", elevation / 3 * 2));
        Style padding = mKeyStyle.getStyle("padding");
        keyRoot.setPadding(padding.getSize("left", 0), padding.getSize("top", 0), padding.getSize("right", 0), padding.getSize("bottom", 0));
        addView(keyRoot, params);
        // Preview views are created on first use and hosted outside the clipped panel.
        initMask();
    }

    private void ensurePreview() {
        if (keyPreview == null && mKeyStyle.hasKey("preview")) {
            KeyStyle previewStyle = mKeyStyle.getKeyStyle("preview", mKeyStyle);
            // 可选玻璃材质：仍然使用原有 TextView 的位置、尺寸及动画。
            if (previewStyle.get("glass_preview").optboolean(false)) {
                keyPreview = new LiquidGlassFrameLayout.GlassPreview(getContext(), previewStyle);
                // 属性动画通常复用显示列表，折射必须随实际位移/缩放重新采样。
            } else {
                keyPreview = new TextView(getContext());
            }
            keyPreview.setIncludeFontPadding(true);
            keyPreview.animate().setUpdateListener(animation -> {
                if (keyPreview instanceof LiquidGlassFrameLayout.GlassPreview) keyPreview.invalidate();
                if (previewLayer != null) previewLayer.invalidate();
            });

            // 关键修复 2：如果背景是自定义绘制的，强制设置轮廓提供者以产生阴影
            keyPreview.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            keyPreview.setClipToOutline(false); // 允许阴影溢出边界绘制
            keyPreview.setBackground(previewStyle.getBackground());
            keyPreview.setVisibility(INVISIBLE);
            keyPreview.setGravity(Gravity.CENTER);
            keyPreview.setElevation(previewStyle.getElevation());
            keyPreview.setTextSize(TypedValue.COMPLEX_UNIT_DIP, previewStyle.getTextSize());
            keyPreview.setTextColor(previewStyle.getTextColor());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                int dShadowColor = previewStyle.getShadowColor();
                if (dShadowColor != 0) {
                    keyPreview.setOutlineAmbientShadowColor(dShadowColor);
                    keyPreview.setOutlineSpotShadowColor(dShadowColor);
                }
            }
        }
    }

    private void initMask() {
        // ====== 新增：初始化按下遮罩 View ======
        mMaskStyle = mPressedStyle.getKeyStyle("mask"); // 支持在配色/主题样式中单独配置 mask 属性
        if (mMaskStyle != null && mMaskStyle.isShow()) {
            mMaskView = new View(getContext());
            mMaskView.setClipToOutline(false); // 允许阴影溢出边界绘制

            // 1. 设置遮罩背景：可以是 ColorDrawable, GradientDrawable, LuaBitmapDrawable (GIF/视频), 或 AnimationDrawable
            Drawable maskBg = null;
            String maskImage = mMaskStyle.get("background").type() == org.luaj.LuaValue.TSTRING
                    ? mMaskStyle.getString("background") : "";
            if (maskImage.toLowerCase(java.util.Locale.ROOT).endsWith(".gif"))
                maskBg = GifMaskDrawable.load(Config.findStyleMedia(maskImage, "images"));
            if (maskBg == null) maskBg = mMaskStyle.getBackground(0);
            if (maskBg != null) {
                mMaskView.setBackground(maskBg);
            } else {
                // 默认兜底：半透明黑色遮罩
                mMaskView.setBackgroundColor(0x33000000);
            }

            // 默认隐藏
            mMaskView.setAlpha(0f);
            mMaskView.setVisibility(GONE);

            // 2. 添加到 keyRoot 中，铺满整个按键
            FrameLayout.LayoutParams maskParams = new FrameLayout.LayoutParams(
                    mMaskStyle.getWidth(ViewGroup.LayoutParams.MATCH_PARENT),
                    mMaskStyle.getHeight(ViewGroup.LayoutParams.MATCH_PARENT),
                    Gravity.CENTER
            );
            keyRoot.addView(mMaskView, maskParams);
        }

        keyRoot.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        keyRoot.setClipToOutline(false); // 允许阴影溢出边界绘制
    }

    private void initKey() {
        if (mKey == null) return;
        String click = mKey.getLabel();
        if (!TextUtils.isEmpty(click)) setClickText(click);

        String longClick = mKey.getLongClickLabel();
        setLongClickText(longClick);

        String hint = mKey.getHint();
        setHintText(hint);
        setContentDescription(mKey.getDescription());
        updateSwipeHint(SWIPE_UP, "up", Gravity.TOP);
        updateSwipeHint(SWIPE_DOWN, "down", Gravity.BOTTOM);
        updateSwipeHint(SWIPE_LEFT, "left", Gravity.LEFT);
        updateSwipeHint(SWIPE_RIGHT, "right", Gravity.RIGHT);
        updateHintVisibility();
    }

    private void updateSwipeHint(int direction, String name, int gravity) {
        KeyStyle hintStyle = mKeyStyle.getHintKeyStyle();
        KeyStyle style = hintStyle.getKeyStyle(name, hintStyle);
        mHintStyles[direction] = style;
        String label = mKey.getHint(direction);
        if (mHints[direction] != null) mHints[direction].setText(style.getSpan(label));
        else if (!TextUtils.isEmpty(label) && (Config.isForceRimeStateManagement() || hintStyle.hasKey(name))) {
            mHints[direction] = addHint(label, gravity, style);
        }
    }

    private TextView addHint(String label, int g, KeyStyle mHintStyle) {
        if (!Config.isForceRimeStateManagement() && !mHintStyle.isShow())
            return null;
        TextView hint = (g == Gravity.TOP || g == Gravity.BOTTOM) ? new TightTextView(getContext()) : new TextView(getContext());
        hint.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        hint.setIncludeFontPadding(true);
        hint.setText(mHintStyle.getSpan(label));
        hint.setSingleLine(true);
        updateHintVisibility(hint, Config.isStyleStateEnabled(mHintStyle.isShow(), Config.is_hide_key_hint()));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, mHintStyle.getTextSize(8));
        hint.setTextColor(mHintStyle.getTextColor());
        hint.setTypeface(mHintStyle.getFont());
        keyRoot.addView(hint, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, g | Gravity.CENTER));
        hint.setTypeface(mHintStyle.getFont());
        hint.setTranslationX(mHintStyle.getSize("offset_x", 0));
        hint.setTranslationY(mHintStyle.getSize("offset_y", 0));
        if (mLongClick != null && hint.getGravity() == mLongClick.getGravity())
            mLongClick.setVisibility(GONE);
        if (mHint != null && hint.getGravity() == mHint.getGravity())
            mHint.setVisibility(GONE);
        return hint;
    }

    private Drawable createButtonBackground(int color, float radius) {
        GradientDrawable content = new GradientDrawable();
        content.setShape(GradientDrawable.RECTANGLE);
        content.setColor(color);
        content.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(Color.parseColor("#40000000")), content, content);
    }


    private Drawable createButtonBackground(Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(Color.parseColor("#40000000")), content, content);
    }

    private boolean mLongClicked;
    private FloatKeyboard popupKeyboard;
    // --- 7. 内部类与 Runnables ---
    private final Runnable mLongClickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isPressed()) return;
            List<String> popup = mKey.getPopupKeys();
            if (popup != null) {
                popupKeyboard = new FloatKeyboard(getContext(), ThemeManager.getGlobals(), popup);
                showPopup();
                setPressed(false);
                return;
            }
            if (mKeyStyle.getLongClickKeyStyle().isVibrationEnabled()) {
                VibrationEffect ve = mKeyStyle.getLongClickKeyStyle().getVibrationEffect();
                if (ve != null) {
                    ThemeManager.vibrate(ve);
                } else {
                    boolean ret = performHapticFeedback(
                            HapticFeedbackConstants.LONG_PRESS,
                            HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                    );
                }
            }
            if (mKeyStyle.getLongClickKeyStyle().isSoundEnabled()) {
                int sound = mKeyStyle.getLongClickKeyStyle().getSoundEffect();
                if (sound > 0) {
                    ThemeManager.play(sound);
                } else {
                    playSoundEffect(SoundEffectConstants.CLICK);
                }
            }
            //performHapticFeedback(
            //        HapticFeedbackConstants.LONG_PRESS,
            //        HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
            //);
            mLongClicked = true;
            if (mKey.isShift()) {
                ModifierState.setShiftLock(true);
                mTrime.setShifted(true);
                return;
            }

            if (mKey.getLongClick() != null) {
                showPreview(true, mKey.getLongClick().getLabel());
                TrimeService.getInstance().onEvent(mKey.getLongClick());
                return;
            }
            postDelayed(mRepeatableRunnable, 200);
        }
    };

    private void showPopup() {
        int[] point = new int[2];
        getLocationOnScreen(point);
        int x = point[0];
        int width = getWidth();
        hidePreview();
        KeyPreviewLayer layer = KeyPreviewLayer.find(this);
        if (previewLayer != layer && previewLayer != null) previewLayer.remove(this);
        previewLayer = layer;
        if (layer == null) {
            addView(popupKeyboard, new FrameLayout.LayoutParams(popupKeyboard.getRawWidth(), popupKeyboard.getRawHeight(), Gravity.TOP | Gravity.LEFT));
        } else {
            layer.show(this, popupKeyboard, popupKeyboard.getRawWidth(), popupKeyboard.getRawHeight(), Gravity.TOP | Gravity.LEFT);
        }
        int dx = x + width / 2 - popupKeyboard.getRawWidth() / 2;
        TrimeService trime = TrimeService.getInstance();
        if (dx < 0)
            dx = 0;
        else if (dx + popupKeyboard.getRawWidth() > trime.getWidth())
            dx = trime.getWidth() - popupKeyboard.getRawWidth();
        popupKeyboard.setTranslationX(dx - x);
        popupKeyboard.setTranslationY(-popupKeyboard.getRawHeight());
        popupKeyboard.setOffsetX(x - dx);
    }

    private final Runnable mRepeatableRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isPressed()) return;
            if (mKeyStyle.getLongClickKeyStyle().isVibrationEnabled()) {
                VibrationEffect ve = mKeyStyle.getLongClickKeyStyle().getVibrationEffect();
                if (ve != null) {
                    ThemeManager.vibrate(ve);
                } else {
                    boolean ret = performHapticFeedback(
                            HapticFeedbackConstants.LONG_PRESS,
                            HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                    );
                }
            }
            if (mKeyStyle.getLongClickKeyStyle().isSoundEnabled()) {
                int sound = mKeyStyle.getLongClickKeyStyle().getSoundEffect();
                if (sound > 0) {
                    ThemeManager.play(sound);
                } else {
                    playSoundEffect(SoundEffectConstants.CLICK);
                }
            }
            //performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            onClick(KeyView.this);
            postDelayed(this, mKeyStyle.getRepeatClickTime());
        }
    };

    private final Runnable mSwipRepeatableRunnable = new Runnable() {
        @Override
        public void run() {
            removeCallbacks(this);
            if (mKeyStyle.getLongClickKeyStyle().isVibrationEnabled()) {
                VibrationEffect ve = mKeyStyle.getLongClickKeyStyle().getVibrationEffect();
                if (ve != null) {
                    ThemeManager.vibrate(ve);
                } else {
                    boolean ret = performHapticFeedback(
                            HapticFeedbackConstants.LONG_PRESS,
                            HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                    );
                }
            }
            if (mKeyStyle.getLongClickKeyStyle().isSoundEnabled()) {
                int sound = mKeyStyle.getLongClickKeyStyle().getSoundEffect();
                if (sound > 0) {
                    ThemeManager.play(sound);
                } else {
                    playSoundEffect(SoundEffectConstants.CLICK);
                }
            }
            //performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            if (direction != SWIPE_NONE) {
                Event ev = mKey.getEvent(direction);
                if (ev != null) mTrime.onEvent(ev);
            }
            postDelayed(this, mKeyStyle.getRepeatClickTime());
        }
    };

    public void setClickPadding(int left, int top, int right, int bottom) {
        mClick.setPadding(left, top, right, bottom);
    }


    private Bitmap maskBitmap;
    private int lastWidth, lastHeight;
    private boolean isShapeDetectionEnabled = false; // 默认关闭，提升性能

    /**
     * 设置是否开启异形形状触摸检测
     *
     * @param enabled true: 只有点在不透明区域才响应; false: 点击矩形区域均响应
     */
    public void setShapeDetectionEnabled(boolean enabled) {
        this.isShapeDetectionEnabled = enabled;
        // 如果关闭开关，建议释放内存
        if (!enabled && maskBitmap != null) {
            maskBitmap.recycle();
            maskBitmap = null;
        }
    }


    @Override
    public void setMinimumWidth(int minWidth) {
        super.setMinimumWidth(minWidth);
        keyRoot.setMinimumWidth(minWidth);
    }

    /** 仅更新玻璃触点，不拦截原有触摸事件。 */
    boolean hasLiquidGlass() {
        return keyRoot instanceof LiquidGlassFrameLayout;
    }

    void updateGlassHotspot(float x, float y) {
        if (keyRoot instanceof LiquidGlassFrameLayout) {
            ((LiquidGlassFrameLayout) keyRoot).setGlassHotspot(
                    x - keyRoot.getLeft(), y - keyRoot.getTop());
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                || event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            updateGlassHotspot(event.getX(), event.getY());
        }

        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            if (mKeyStyle.isVibrationEnabled()) {
                VibrationEffect ve = mKeyStyle.getVibrationEffect();
                if (ve != null) {
                    ThemeManager.vibrate(ve);
                } else {
                    boolean ret = performHapticFeedback(
                            HapticFeedbackConstants.KEYBOARD_TAP,
                            HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                    );
                }
            }
            if (mKeyStyle.isSoundEnabled()) {
                int sound = mKeyStyle.getSoundEffect();
                if (sound > 0) {
                    ThemeManager.play(sound);
                } else {
                    playSoundEffect(SoundEffectConstants.CLICK);
                }
            }
        }

        // A. 异形按键检测 (ACTION_DOWN)
        if (isShapeDetectionEnabled && event.getAction() == MotionEvent.ACTION_DOWN) {
            if (isPixelTransparent(event)) return false;
        }
        if (popupKeyboard != null) {
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                popupKeyboard.dispatchTouchEvent(event);
                return true;
            }

            if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                FloatKeyboard popup = popupKeyboard;
                try {
                    popup.dispatchTouchEvent(event);
                } finally {
                    // 回调可能已移除当前弹层或更换键盘，不能再清理新的弹层。
                    if (popupKeyboard == popup) {
                        popupKeyboard = null;
                        if (previewLayer != null) previewLayer.remove(this);
                    }
                    // 独立/自定义键盘可能把弹层直接放在按键内；即使按键已
                    // detach，也要移除捕获的旧弹层，避免重新显示时残留。
                    if (popup.getParent() == this) removeView(popup);
                }
                return true;
            }
        }
        if (mKey == null || !mKey.hasSwipeEvent())
            return super.onTouchEvent(event);

        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            // 请求父容器不要拦截后续的 MOVE 事件，哪怕我滑出了边界
            ViewParent parent = getParent();
            if (parent != null) {
                parent.requestDisallowInterceptTouchEvent(true);
            }
        }
        // B. 处理滑动逻辑
        if (event.getAction() == MotionEvent.ACTION_MOVE) {
            handleSwipeEvent(event);
        } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
            // C. 处理滑动后的上屏逻辑
            if (direction != SWIPE_NONE) {
                if (mKey.isSwipeRepeatable()) {
                    removeCallbacks(mSwipRepeatableRunnable);
                } else {
                    Event ev = mKey.getEvent(direction);
                    if (ev != null) mTrime.onEvent(ev);
                }
                // 重要：重置状态
                showPreview(false, null);
                direction = SWIPE_NONE;
                lastDirection = SWIPE_NONE;
                setPressed(false); // 手指是在外部抬起的，取消按键按下状态
                return true; // 拦截事件，防止 super 触发 onClick
            }
            // 重置状态
            lastDirection = SWIPE_NONE;
            showPreview(false, null);
            mTrime.onUp(0);
        }
        return super.onTouchEvent(event);
    }

    // 1. 定义方向常量
    public static final int SWIPE_NONE = 0;
    public static final int HINT = KeyEventType.CLICK.ordinal();
    public static final int HINT_LONG = KeyEventType.LONG_CLICK.ordinal();
    public static final int SWIPE_UP = KeyEventType.SWIPE_UP.ordinal();
    public static final int SWIPE_DOWN = KeyEventType.SWIPE_DOWN.ordinal();
    public static final int SWIPE_LEFT = KeyEventType.SWIPE_LEFT.ordinal();
    public static final int SWIPE_RIGHT = KeyEventType.SWIPE_RIGHT.ordinal();
    private int direction = 0;
    private int lastDirection = 0;
    private final KeyStyle[] mHintStyles = new KeyStyle[8];

    private void handleSwipeEvent(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();
        float w = getWidth();
        float h = getHeight();

        // 1. 使用偏移量绝对值判断方向，解决“斜向滑动”的判定冲突
        float dx = (x < 0) ? -x : (x > w ? x - w : 0);
        float dy = (y < 0) ? -y : (y > h ? y - h : 0);

        if (dx < mMinPx && dy < mMinPx) {
            direction = SWIPE_NONE;
        } else if (dx > dy) {
            direction = (x < 0) ? SWIPE_LEFT : SWIPE_RIGHT;
        } else {
            direction = (y < 0) ? SWIPE_UP : SWIPE_DOWN;
        }

        if (direction != lastDirection) {
            if (direction != SWIPE_NONE) {
                // 只要进入滑动状态，就移除长按和重复按键的回调，防止误触发
                removeCallbacks(mLongClickRunnable);
                removeCallbacks(mRepeatableRunnable);

                Event ev = mKey.getEvent(direction);
                if (ev != null) {
                    showPreview(true, mHintStyles[direction] != null ? mHintStyles[direction].getSpan(ev.getLabel()) : ev.getLabel());
                    if (mKey.isSwipeRepeatable())
                        postDelayed(mSwipRepeatableRunnable, mKeyStyle.getRepeatClickTime());
                } else {
                    showPreview(false, null);
                    removeCallbacks(mSwipRepeatableRunnable);
                }
            } else {
                // 回到按键中心，恢复普通预览
                showPreview(true, mKeyStyle.getPressedStyle().getSpan(mKey.getLabel()));
                removeCallbacks(mSwipRepeatableRunnable);
            }
            lastDirection = direction;
        }
    }

    private boolean isPixelTransparent(MotionEvent event) {
        int x = (int) event.getX() - keyRoot.getLeft();
        int y = (int) event.getY() - keyRoot.getTop();
        int w = keyRoot.getWidth();
        int h = keyRoot.getHeight();

        // 1. 边界防御：如果触摸点在矩形外，或者 View 还没加载完，视为透明
        if (x < 0 || x >= w || y < 0 || y >= h || w <= 0 || h <= 0) {
            return true;
        }

        // 2. 只有尺寸变化时才重新绘制 Mask，节省性能
        if (maskBitmap == null || w != lastWidth || h != lastHeight) {
            // 释放旧资源
            if (maskBitmap != null) maskBitmap.recycle();

            lastWidth = w;
            lastHeight = h;

            // ALPHA_8 格式最省内存，每个像素仅占 1 字节
            maskBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
            Canvas maskCanvas = new Canvas(maskBitmap);

            Drawable bg = keyRoot.getBackground();
            if (bg instanceof TransitionDrawable) {
                Drawable tempBg = ((TransitionDrawable) bg).getDrawable(0).mutate();
                tempBg.setBounds(0, 0, w, h);
                tempBg.draw(maskCanvas);
            } else if (bg != null) {
                // 复制一份背景，防止修改原背景的 Bounds
                Drawable tempBg = bg.mutate();
                tempBg.setBounds(0, 0, w, h);
                tempBg.draw(maskCanvas);
            }
        }

        // 3. 检测像素。对于 ALPHA_8，getPixel 返回的是位移后的 Alpha 值
        // 允许一点点微弱的阴影/羽化边缘（阈值设为 10）
        return (maskBitmap.getPixel(x, y) >> 24 & 0xff) < 0x40;
    }

    public void setTextSize(int i, float size) {
        mClick.setTextSize(i, size);
    }

    public CharSequence getText() {
        return mClick.getText();
    }

    @Override
    public void setPadding(int left, int top, int right, int bottom) {
        keyRoot.setPadding(left, top, right, bottom);
    }

    public void setSingleLine(boolean b) {
        mClick.setSingleLine(b);
    }
}
