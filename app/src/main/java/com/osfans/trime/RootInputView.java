/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.RectF;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import com.osfans.trime.keyboard.LiquidGlassFrameLayout;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowInsets;
import android.view.inputmethod.CursorAnchorInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.osfans.trime.candidate.CandidateView;
import com.osfans.trime.candidate.CandidatesManager;
import com.osfans.trime.candidate.ExpandedCandidateView;
import com.osfans.trime.core.CandidateItem;
import com.osfans.trime.core.Rime;
import com.osfans.trime.enums.WindowsPositionType;
import com.osfans.trime.keyboard.ClipboardKeyboardView;
import com.osfans.trime.keyboard.FloatKeyboard;
import com.osfans.trime.keyboard.KeyView;
import com.osfans.trime.keyboard.KeyPreviewLayer;
import com.osfans.trime.keyboard.KeyboardEffectsView;
import com.osfans.trime.keyboard.MenuKeyboardView;
import com.osfans.trime.keyboard.AiHandwritingView;
import com.osfans.trime.keyboard.SymbolsKeyboardView;
import com.osfans.trime.theme.Style;
import com.osfans.trime.theme.ThemeManager;
import com.osfans.trime.util.Function;
import com.osfans.trime.ui.ImeNavigationBackground;
import com.osfans.trime.ui.ImeBackgroundBlur;
import com.osfans.trime.ui.RoundedLayout;

import java.util.ArrayList;

public class RootInputView extends FrameLayout implements KeyPreviewLayer.Host {

    // 2. 成员变量 - UI 根布局与框架
    private RoundedLayout.Linear mRoot;
    private KeyPreviewLayer mPreviewLayer;
    private KeyboardEffectsView mKeyboardEffects;
    private LinearLayout mInputViewRoot;
    private FrameLayout mLeftLayout;
    private FrameLayout mRightLayout;
    private KeyView mLeftButton;
    private KeyView mRightButton;

    // 成员变量 - 核心组件视图
    private CandidateView mCandidateView;
    private InputView mInputView;
    private ExpandedCandidateView mExpandedCandidateView;
    private SymbolsKeyboardView mSymbolsKeyboardView;
    private Composition mPreedit;
    private RoundedLayout.Text mCloud;
    private com.osfans.trime.cloud.CloudCandidateView mOnlineCandidates;
    private final android.view.ViewTreeObserver.OnPreDrawListener mPositionOnline = () -> { positionOnlineCandidates(); return true; };
    private RoundedLayout.Frame mCenterLayout;
    private final RectF mResizeCenter = new RectF(), mResizeRoot = new RectF();
    private final Matrix mResizeMatrix = new Matrix();
    private View mCustomView;
    private MenuKeyboardView mMenuView;
    private AiHandwritingView mAiHandwritingView;
    private boolean mShowExtractedCandidatesView;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final TrimeService mService;
    private volatile boolean mDisposed;
    private ClipboardKeyboardView mClipboardKeyboardView;
    private int mStartIdx = 0;
    private int mCompositionMinLength;
    private RectF mPopupRectF = new RectF();
    private WindowsPositionType winPos = WindowsPositionType.FIXED;
    private int winX;
    private int winY;
    private int mMaxWidth;

    // 实体键盘模式复用原候选栏和悬浮窗；隐藏整个虚拟键盘容器。
    private boolean mCandidatesOnly;
    private boolean mSoftNavigationActive;
    private int mOriginalNavigationBarColor;
    private ImeNavigationBackground mNavigationBackground;
    private ImeBackgroundBlur mBackgroundBlur;
    private FrameLayout mHardwareBar;
    private int mSoftCandidateVisibility;
    private int mBottomInset;
    private boolean mCursorAnchorValid;
    private boolean mRepositionAfterLayout;
    private Runnable mRepositionPreedit;
    private final int[] mScreenLocation = new int[2];

    public RootInputView(@NonNull Context context) {
        super(context);
        mService = context instanceof TrimeService ? (TrimeService) context : TrimeService.getInstance();
        initView(context);
        //setFitsSystemWindows(false);
    }

    private boolean isActive() {
        return !mDisposed && mService != null && TrimeService.getInstance() == mService;
    }

    /** 服务销毁不等同于 View 暂时离开窗口；这里只在服务真正销毁时调用。 */
    public void dispose() {
        if (mAiHandwritingView != null) { mAiHandwritingView.dispose(); mAiHandwritingView = null; }
        if (mKeyboardEffects != null) { mKeyboardEffects.dispose(); mKeyboardEffects = null; }
        if (mBackgroundBlur != null) { mBackgroundBlur.dispose(); mBackgroundBlur = null; }
        if (mPreedit != null) mPreedit.disposeBackgroundBlur();
        if (mCloud != null) mCloud.disposeBackgroundBlur();
        if (mOnlineCandidates != null) mOnlineCandidates.disposeBackgroundBlur();
        if (mPreviewLayer != null) {
            mPreviewLayer.clear();
            if (mPreviewLayer.getParent() instanceof ViewGroup)
                ((ViewGroup) mPreviewLayer.getParent()).removeView(mPreviewLayer);
            mPreviewLayer = null;
        }
        if(mMenuView!=null)mMenuView.dispose();
        updateNavigationBar(false);
        mDisposed = true;
        mHandler.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // Window metrics can still describe the previous rotation while this view is rebuilt.
        // The host's measure is authoritative, including split-screen and side system insets.
        if(MeasureSpec.getMode(widthMeasureSpec)!=MeasureSpec.UNSPECIFIED&&mCenterLayout!=null){
            int available=Math.max(0,MeasureSpec.getSize(widthMeasureSpec)-getPaddingLeft()-getPaddingRight());
            if(available>0){
                mMaxWidth=available;
                int width=mService.getWidth(available);
                ViewGroup.LayoutParams lp=mCenterLayout.getLayoutParams();
                if(lp.width!=width){lp.width=width;mCenterLayout.setLayoutParams(lp);}
                if(Config.isFloatMode())mRoot.setTranslationX(Math.max(0,Math.min(mRoot.getTranslationX(),available-width)));
                else mCenterLayout.setTranslationX(0);
            }
        }
        try {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        } catch (Exception e) {
            e.printStackTrace();
            //setMeasuredDimension(TrimeService.getInstance().getWidth(),TrimeService.getInstance().getHeight());
        }
    }

    @SuppressLint({"ClickableViewAccessibility", "AppCompatCustomView"})
    private void initView(@NonNull Context context) {
        if (!isActive()) return;
        if (mAiHandwritingView != null) { mAiHandwritingView.dispose(); mAiHandwritingView = null; }
        if (mKeyboardEffects != null) { mKeyboardEffects.dispose(); mKeyboardEffects = null; }
        if (mBackgroundBlur != null) { mBackgroundBlur.dispose(); mBackgroundBlur = null; }
        if (mPreedit != null) mPreedit.disposeBackgroundBlur();
        if (mCloud != null) mCloud.disposeBackgroundBlur();
        if (mOnlineCandidates != null) mOnlineCandidates.disposeBackgroundBlur();
        if (mPreviewLayer != null) {
            mPreviewLayer.clear();
            if (mPreviewLayer.getParent() instanceof ViewGroup)
                ((ViewGroup) mPreviewLayer.getParent()).removeView(mPreviewLayer);
        }
        setSelected(false);
        if(mMenuView!=null)mMenuView.dispose();
        mMenuView=null;
        boolean candidatesOnly = mCandidatesOnly;
        mCandidatesOnly = false;
        mHardwareBar = null;
        mMaxWidth = mService.getMaxWidth();
        boolean floatMode = Config.isFloatMode();
        setClipChildren(false);
        setClipToPadding(false);
        // Style.hasKey checks only this table's raw fields. Composition can be
        // inherited from the theme main.lua, so inspect the resolved value.
        mHasComposition = ThemeManager.getStyle().get("composition").istable();
        mCompositionMinLength = ThemeManager.getStyle().getStyle("composition").getInt("min_length");

        mShowExtractedCandidatesView = false;
        mExpandedCandidateView = null;
        mClipboardKeyboardView = null;
        mCustomView = null;
        mSymbolsKeyboardView = null;
        TrimeService trime = mService;

        mRoot = new RoundedLayout.Linear(context);
        mRoot.roundedClip().configure(ThemeManager.getStyle());

        mRoot.setClipChildren(false);
        mRoot.setClipToPadding(false);
        mRoot.setOrientation(LinearLayout.HORIZONTAL);
        if (Config.isSmallMode()) {
            mLeftLayout = new FrameLayout(context);
            mLeftLayout.setVisibility(View.GONE);
            mRightLayout = new FrameLayout(context);
            mRightLayout.setVisibility(View.GONE);

            mLeftButton = new KeyView(context, ThemeManager.getStyle().getStyle("toolbar").getKeyStyle());
            mLeftButton.setText("◀");
            mLeftButton.setContentDescription("显示在左侧");
            mLeftLayout.addView(mLeftButton, new FrameLayout.LayoutParams(ThemeManager.getCandidateHeight(), ThemeManager.getCandidateHeight(), Gravity.CENTER | Gravity.RIGHT));
            mLeftButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    mLeftLayout.setVisibility(GONE);
                    mRightLayout.setVisibility(VISIBLE);
                    Config.setSmallModeGravity(Gravity.LEFT);
                }
            });
            mLeftButton.setOnLongClickListener(new OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    setSelected(true);
                    return true;
                }
            });
            mLeftButton.setOnTouchListener(new OnTouchListener() {
                private float mWidth;
                private int mLastW;
                private float mLastX;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            mLastX = event.getRawX();
                            mLastW = mCenterLayout.getWidth();
                            mWidth = mLastW;
                            break;
                        case MotionEvent.ACTION_MOVE:
                            if (isSelected()) {
                                float x = event.getRawX();
                                mWidth = clampKeyboardWidth(mLastW - (x - mLastX), mMaxWidth);
                                mCenterLayout.setScaleX(mWidth / mLastW);
                                mCenterLayout.setTranslationX(-(mWidth - mLastW) / 2);
                                mLeftButton.setTranslationX(-(mWidth - mLastW));
                                updateResizeClipping(0);
                            }
                            break;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            if (isSelected()) {
                                Config.setSmallModeWidth((int) mWidth);
                                setSelected(false);
                                setTheme(Config.getTheme());
                            }
                            break;
                    }
                    return false;
                }
            });

            mRightButton = new KeyView(context, ThemeManager.getStyle().getStyle("toolbar").getKeyStyle());
            mRightButton.setText("▶");
            mRightButton.setContentDescription("显示在右侧");
            mRightLayout.addView(mRightButton, new FrameLayout.LayoutParams(ThemeManager.getCandidateHeight(), ThemeManager.getCandidateHeight(), Gravity.CENTER | Gravity.LEFT));
            mRightButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    mRightLayout.setVisibility(GONE);
                    mLeftLayout.setVisibility(VISIBLE);
                    Config.setSmallModeGravity(Gravity.RIGHT);
                }
            });

            mRightButton.setOnLongClickListener(new OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    setSelected(true);
                    return true;
                }
            });
            mRightButton.setOnTouchListener(new OnTouchListener() {
                private float mWidth;
                private int mLastW;
                private float mLastX;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            mLastX = event.getRawX();
                            mLastW = mCenterLayout.getWidth();
                            mWidth = mLastW;
                            break;
                        case MotionEvent.ACTION_MOVE:
                            if (isSelected()) {
                                float x = event.getRawX();
                                mWidth = clampKeyboardWidth(mLastW + (x - mLastX), mMaxWidth);
                                mCenterLayout.setScaleX(mWidth / mLastW);
                                mCenterLayout.setTranslationX((mWidth - mLastW) / 2);
                                mRightButton.setTranslationX((mWidth - mLastW));
                                updateResizeClipping(0);
                            }
                            break;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            if (isSelected()) {
                                Config.setSmallModeWidth((int) mWidth);
                                setSelected(false);
                                setTheme(Config.getTheme());
                            }
                            break;
                    }
                    return false;
                }
            });
        }


        mCenterLayout = new RoundedLayout.Frame(context);
        if (Config.isSmallMode()) mCenterLayout.roundedClip().configure(ThemeManager.getStyle());
        mCenterLayout.setClipChildren(false);
        mCenterLayout.setClipToPadding(false);
        if (Config.isSmallMode())
            mRoot.addView(mLeftLayout, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ThemeManager.getContentHeight(), 1));
        mRoot.addView(mCenterLayout, new LinearLayout.LayoutParams(trime.getWidth(), ThemeManager.getContentHeight()));
        if (Config.isSmallMode())
            mRoot.addView(mRightLayout, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ThemeManager.getContentHeight(), 1));

        mInputViewRoot = new LinearLayout(context);
        mInputViewRoot.setClipChildren(false);
        mInputViewRoot.setClipToPadding(false);
        mInputViewRoot.setOrientation(LinearLayout.VERTICAL);
        mCenterLayout.addView(mInputViewRoot, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mCandidateView = new CandidateView(context);
        Boolean normalAsciiMode = mInputView == null ? null : mInputView.getNormalAsciiMode();
        mInputView = new InputView(context, mService.getInitialKeyboard(), normalAsciiMode);
        mInputViewRoot.addView(mCandidateView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ThemeManager.getCandidateHeight()));
        mInputViewRoot.addView(mInputView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ThemeManager.getKeyboardHeight()));
        Style color = ThemeManager.getStyle();
        // Root background also fills one-handed side space and the bottom inset.
        mRoot.setBackground(color.getBackground(0xffdddddd));
        if (color.getBoolean("shared_background", false)) {
            // 整个内容区只有一个 Drawable，GIF 也只播放一份。
            mCenterLayout.setBackground(color.get("shared_background_image").optjstring("").isEmpty()
                    ? color.getBackground(0xffdddddd)
                    : color.getDrawable("shared_background_image", 0xffdddddd));
            LiquidGlassFrameLayout.configureSharedBackdrop(mCenterLayout, color.getStyle("keyboard"));
        }

        class PositionedComposition extends Composition {
            PositionedComposition(Context context) {
                super(context);
            }
            private int candSpacing = 0;
            private int[] mParentLocation = new int[2];

            @Override
            protected void onSizeChanged(int w, int h, int oldw, int oldh) {
                super.onSizeChanged(w, h, oldw, oldh);
                reposition();
            }

            void reposition() {
                if (mPreedit != this || isSelected() || getVisibility() != VISIBLE) return;
                if (mCandidatesOnly) {
                    positionHardwarePreedit();
                } else if (winPos != WindowsPositionType.FIXED) {
                    run();
                } else if (floatMode) {
                    float targetY = mRoot.getY() - mPreedit.getHeight();
                    mPreedit.setTranslationY(targetY);
                    mPreedit.setTranslationX(mRoot.getX() + mCenterLayout.getX());
                } else {
                    float targetY = mRoot.getTop() - mPreedit.getHeight();
                    mPreedit.setTranslationY(targetY);
                    mPreedit.setTranslationX(mCenterLayout.getX());
                }
            }

            public void run() {
                int x = 0, y = 0;
                mCandidateView.getLocationOnScreen(mParentLocation);
                if (isWinFixed()/* || !cursorUpdated*/) {
                    //setCandidatesViewShown(true);
                    switch (winPos) {
                        case TOP_RIGHT:
                            x = mRoot.getWidth() - mPreedit.getWidth();
                            y = candSpacing;
                            break;
                        case TOP_LEFT:
                            x = mParentLocation[0];
                            y = candSpacing;
                            break;
                        case BOTTOM_RIGHT:
                            if (floatMode)
                                x = mCenterLayout.getWidth() - mPreedit.getWidth() + (int) mRoot.getX() + (int) mCenterLayout.getX();
                            else
                                x = mCenterLayout.getWidth() - mPreedit.getWidth() + (int) mCenterLayout.getX();
                            y = mParentLocation[1] - mPreedit.getHeight() - candSpacing;
                            break;
                        case DRAG:
                            x = winX;
                            y = winY;
                            break;
                        case FIXED:
                        case BOTTOM_LEFT:
                        default:
                            if (floatMode)
                                x = (int) mRoot.getX();
                            else
                                x = (int) mCenterLayout.getX();
                            y = mParentLocation[1] - mPreedit.getHeight() - candSpacing;
                            break;
                    }
                } else {
                    x = (int) mPopupRectF.left;
                    if (winPos == WindowsPositionType.RIGHT
                            || winPos == WindowsPositionType.RIGHT_UP) {
                        x = (int) mPopupRectF.right;
                    }
                    y = (int) mPopupRectF.bottom + candSpacing;
                    if (winPos == WindowsPositionType.LEFT_UP
                            || winPos == WindowsPositionType.RIGHT_UP) {
                        y =
                                (int) mPopupRectF.top
                                        - mPreedit.getHeight()
                                        - candSpacing;
                    }
                }
                if (x > mMaxWidth - mPreedit.getWidth()) {
                    x = mMaxWidth - mPreedit.getWidth();
                }
                if (x < 0) x = 0;
                if (y < 0) y = 0;
                if (y > mParentLocation[1] - mPreedit.getHeight() - candSpacing) { //candSpacing爲負時，可覆蓋部分鍵盤
                    y = mParentLocation[1] - mPreedit.getHeight() - candSpacing;
                }
                mPreedit.setTranslationY(y);
                mPreedit.setTranslationX(x);
            }
        }
        PositionedComposition composition = new PositionedComposition(context);
        mPreedit = composition;
        mRepositionPreedit = composition::reposition;
        winPos = mPreedit.getWindowsPosition();
        Style preeditColor = ThemeManager.getStyle().getStyle("composition", ThemeManager.getStyle().getStyle("preedit"));
        mPreedit.setTextColor(preeditColor.getTextColor(0xffaaaaaa));
        mPreedit.setBackground(preeditColor.getBackground(0xff888888));
        mPreedit.roundedClip().configure(preeditColor);
        mPreedit.setTextSize(TypedValue.COMPLEX_UNIT_DIP, preeditColor.getTextSize(18));
        int pd = ThemeManager.dp2px(4);
        mPreedit.setPadding(pd, pd, pd, pd);
        mPreedit.setVisibility(View.INVISIBLE);
        //mPreedit.setText(" ");

        mCloud = new RoundedLayout.Text(context);
        mCloud.setTextColor(preeditColor.getTextColor(0xffaaaaaa));
        mCloud.setBackground(preeditColor.getBackground(0xff888888));
        mCloud.roundedClip().configure(preeditColor);
        mCloud.setTextSize(TypedValue.COMPLEX_UNIT_DIP, preeditColor.getTextSize(18));
        mCloud.setPadding(pd, pd, pd, pd);
        mCloud.setVisibility(View.INVISIBLE);
        mCloud.setText(" ");
        mPreviewLayer = new KeyPreviewLayer(context);
        addView(mRoot, new FrameLayout.LayoutParams(floatMode ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT, ThemeManager.getHeight(), Gravity.BOTTOM));
        // This layer fills the IME window. Its regular mode clips to the
        // keyboard; fullscreen mode uses the whole input-method viewport.
        mKeyboardEffects = new KeyboardEffectsView(context);
        mKeyboardEffects.setViewport(mCenterLayout);
        mKeyboardEffects.setAvailable(!candidatesOnly);
        addView(mKeyboardEffects, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        Window serviceWindow = mService.getWindow() == null ? null : mService.getWindow().getWindow();
        mBackgroundBlur = new ImeBackgroundBlur(serviceWindow, mRoot, color);
        mPreedit.configureBackgroundBlur(serviceWindow, preeditColor);
        mCloud.configureBackgroundBlur(serviceWindow, preeditColor);
        mOnlineCandidates = new com.osfans.trime.cloud.CloudCandidateView(context, preeditColor,
                serviceWindow, mService::pickOnlineCandidate);
        View decor = serviceWindow == null ? null : serviceWindow.getDecorView();
        if (decor instanceof ViewGroup) {
            ViewGroup host = (ViewGroup) decor;
            if (mPreviewLayer.getParent() instanceof ViewGroup)
                ((ViewGroup) mPreviewLayer.getParent()).removeView(mPreviewLayer);
            host.addView(mPreviewLayer, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else addView(mPreviewLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addView(mPreedit, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT));
        addView(mCloud, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.RIGHT));
        addView(mOnlineCandidates, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT));
        showToolbarView(true);

        mRoot.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @NonNull
            @Override
            public WindowInsets onApplyWindowInsets(@NonNull View v, @NonNull WindowInsets insets) {
                // 将系统栏占用的空间转化为 ListView 的 Padding
                /*v.setPadding(
                        insets.getSystemWindowInsetLeft(),
                        insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(),
                        insets.getSystemWindowInsetBottom()
                );*/
                if (!floatMode && mRoot != null) {
                    ViewGroup.LayoutParams lp = mRoot.getLayoutParams();
                    lp.height = ThemeManager.getHeight() + insets.getSystemWindowInsetBottom();
                    mRoot.setLayoutParams(lp);
                }
                if (mSoftNavigationActive && !mCandidatesOnly) updateNavigationBar(true);
                return insets.consumeSystemWindowInsets();
            }
        });
        mRoot.requestApplyInsets();
        if (mSoftNavigationActive && !candidatesOnly) updateNavigationBar(true);
        if (Config.isSmallMode()) {
            if (Config.getSmallModeGravity() == Gravity.LEFT) {
                mLeftLayout.setVisibility(GONE);
                mRightLayout.setVisibility(VISIBLE);
            } else {
                mLeftLayout.setVisibility(VISIBLE);
                mRightLayout.setVisibility(GONE);
            }
        } else {
            if (mLeftLayout != null)
                mLeftLayout.setVisibility(GONE);
            if (mRightLayout != null)
                mRightLayout.setVisibility(GONE);
        }
        if (floatMode) {
            KeyView hide = mCandidateView.getToolbar().getHide();
            hide.setOnLongClickListener(new OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    setSelected(true);
                    if (!floatMode) {
                        mPreedit.setVisibility(View.VISIBLE);
                        mPreedit.setText("默认高度");
                        mPreedit.setY(getHeight() - ThemeManager.getRawContentHeight() - mPreedit.getHeight());
                    }
                    return true;
                }
            });
            hide.setOnTouchListener(new OnTouchListener() {
                private float mWidth;
                private int mLastW;
                private int mLastH;
                private float mX;
                private float mY;
                private float mLastX;
                private float mLastY;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            mLastX = event.getRawX();
                            mLastY = event.getRawY();
                            mLastH = mInputView.getHeight();
                            mLastW = mCenterLayout.getWidth();
                            mWidth = mLastW;
                            mX = mRoot.getTranslationX();
                            mY = mRoot.getTranslationY();
                            break;
                        case MotionEvent.ACTION_MOVE:
                            if (isSelected()) {
                                if (Config.isSmallMode()) {
                                    float y = event.getRawY();
                                    float mHeight = (mLastH + (mLastY - y));
                                    mInputView.setScaleY(mHeight / mLastH);
                                    mInputView.setTranslationY((mLastH - mHeight) / 2);
                                    mCandidateView.setTranslationY((mLastH - mHeight));
                                    float x = event.getRawX();
                                    mWidth = clampKeyboardWidth(mLastW + (x - mLastX), mMaxWidth);
                                    mCenterLayout.setScaleX(mWidth / mLastW);
                                    mCenterLayout.setTranslationX((mWidth - mLastW) / 2);
                                    mRightButton.setTranslationX((mWidth - mLastW));
                                    updateResizeClipping(mLastH - mHeight);
                                } else {
                                    mRoot.setTranslationX(mX + event.getRawX() - mLastX);
                                    mRoot.setTranslationY(mY + event.getRawY() - mLastY);
                                }
                            }
                            break;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            if (isSelected()) {
                                if (Config.isSmallMode()) {
                                    Config.setKeyboardHeightScale(mInputView.getScaleY());
                                    Config.setSmallModeWidth((int) mWidth);
                                } else {
                                    Config.setFloatModeX((int) mRoot.getTranslationX());
                                    Config.setFloatModeY((int) mRoot.getTranslationY());
                                }
                                setSelected(false);
                                setTheme(Config.getTheme());
                            }
                            break;
                    }
                    return false;
                }
            });
            mRoot.setTranslationX(Config.getFloatModeX());
            mRoot.setTranslationY(Config.getFloatModeY());
            // Width and height may still be zero before first layout. Reapply
            // the saved position against the newly measured rotation bounds.
            mRoot.post(this::clampFloatPosition);
        } else {
            KeyView hide = mCandidateView.getToolbar().getHide();
            hide.setOnLongClickListener(new OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    setSelected(true);
                    if (!floatMode) {
                        mPreedit.setVisibility(View.VISIBLE);
                        mPreedit.setText("默认高度");
                        mPreedit.setTranslationX(0);
                        mPreedit.setTranslationY(0);
                        mPreedit.setY(getHeight() - ThemeManager.getRawContentHeight() - mPreedit.getHeight());
                    }
                    return true;
                }
            });
            hide.setOnTouchListener(new OnTouchListener() {
                private float mLastX;
                private float mWidth;
                private int mLastW;
                private int mLastH;
                private float mLastY;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            mLastX = event.getRawX();
                            mLastY = event.getRawY();
                            mLastH = mInputView.getHeight();
                            mLastW = mCenterLayout.getWidth();
                            break;
                        case MotionEvent.ACTION_MOVE:
                            if (isSelected()) {
                                float y = event.getRawY();
                                float mHeight = (mLastH + (mLastY - y));
                                mInputView.setScaleY(mHeight / mLastH);
                                mInputView.setTranslationY((mLastH - mHeight) / 2);
                                mCandidateView.setTranslationY((mLastH - mHeight));
                                if (Config.isSmallMode()) {
                                    float x = event.getRawX();
                                    mWidth = clampKeyboardWidth(mLastW + (x - mLastX), mMaxWidth);
                                    mCenterLayout.setScaleX(mWidth / mLastW);
                                    mCenterLayout.setTranslationX((mWidth - mLastW) / 2);
                                    mRightButton.setTranslationX((mWidth - mLastW));
                                }
                                updateResizeClipping(mLastH - mHeight);
                            }
                            break;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            if (isSelected()) {
                                if (Config.isSmallMode()) {
                                    Config.setSmallModeWidth((int) mWidth);
                                }
                                Config.setKeyboardHeightScale(mInputView.getScaleY());
                                setSelected(false);
                                setTheme(Config.getTheme());
                            }
                            break;
                    }
                    return false;
                }
            });
        }
        if (ThemeManager.isCandidateHidden())
            mCandidateView.setVisibility(GONE);
        else
            mCandidateView.setVisibility(VISIBLE);
        refreshRuntimeOptions();
        if (candidatesOnly) setCandidatesOnly(true);
        mRepositionAfterLayout = true;
        requestLayout();
    }

    private static float clampKeyboardWidth(float width, int available) {
        if (available <= 0) return Math.max(1, width);
        float minimum = Math.max(1, available * 0.2f);
        return Math.max(minimum, Math.min(available, width));
    }

    private void updateResizeClipping(float contentTop) {
        float clipTop = Math.min(0, contentTop);
        // Height previews keep the keyboard's bottom anchored while moving its top.
        mResizeCenter.set(0, clipTop, mCenterLayout.getWidth(), mCenterLayout.getHeight());
        mCenterLayout.roundedClip().setPreviewBounds(mResizeCenter);
        mResizeMatrix.set(mCenterLayout.getMatrix());
        mResizeMatrix.postTranslate(mCenterLayout.getLeft(), mCenterLayout.getTop());
        mResizeMatrix.mapRect(mResizeCenter);
        mResizeRoot.set(0, 0, mRoot.getWidth(), mRoot.getHeight());
        mResizeRoot.union(mResizeCenter);
        mRoot.roundedClip().setPreviewBounds(mResizeRoot);
    }

    @Override public KeyPreviewLayer keyPreviewLayer() { return mPreviewLayer; }

    private void clampFloatPosition() {
        if (mRoot == null || mCenterLayout == null) return;
        int availableWidth = mMaxWidth > 0 ? mMaxWidth : mService.getMaxWidth();
        int keyboardWidth = Math.min(mCenterLayout.getWidth(), availableWidth);
        float x = Math.max(0, Math.min(mRoot.getTranslationX(), Math.max(0, availableWidth - keyboardWidth)));
        if (Float.compare(mRoot.getTranslationX(), x) != 0) mRoot.setTranslationX(x);

        int availableHeight = getHeight();
        int keyboardHeight = mRoot.getHeight();
        if (availableHeight <= 0 || keyboardHeight <= 0) return;
        float minY = Math.min(0, keyboardHeight - availableHeight);
        float y = Math.max(minY, Math.min(0, mRoot.getTranslationY()));
        if (Float.compare(mRoot.getTranslationY(), y) != 0) mRoot.setTranslationY(y);
    }

    /** 仅虚拟键盘可见时使用主题导航栏色；进入候选模式时还原此前的颜色。 */
    void updateNavigationBar(boolean softKeyboard) {
        if (mBackgroundBlur != null) mBackgroundBlur.setActive(softKeyboard && !mCandidatesOnly);
        Window win = mService == null || mService.getWindow() == null
                ? null : mService.getWindow().getWindow();
        if (win == null) return;
        if (softKeyboard && !mCandidatesOnly) {
            if (!mSoftNavigationActive) mOriginalNavigationBarColor = win.getNavigationBarColor();
            mSoftNavigationActive = true;
            int color = ThemeManager.getStyle().getBackgroundColor(0);
            if (win.getNavigationBarColor() != color) win.setNavigationBarColor(color);
            if(mNavigationBackground==null)mNavigationBackground=new ImeNavigationBackground(win);
            mNavigationBackground.show(color);
        } else if (mSoftNavigationActive) {
            mSoftNavigationActive = false;
            if(mNavigationBackground!=null)mNavigationBackground.hide();
            if (win.getNavigationBarColor() != mOriginalNavigationBarColor)
                win.setNavigationBarColor(mOriginalNavigationBarColor);
        }
    }

    /** 仅移动现有候选控件，不复制 Adapter，也不修改主题的虚拟键盘尺寸。 */
    public void setCandidatesOnly(boolean candidatesOnly) {
        if (!isActive() || mCandidatesOnly == candidatesOnly) return;
        if (mPreviewLayer != null) mPreviewLayer.clear();
        hideMenu();
        // 先关闭展开面板，确保候选数据和父容器一致。
        if (mShowExtractedCandidatesView) showExtractedCandidatesView(false);
        if (mCandidatesOnly) showClipboardView(false);
        if (candidatesOnly) {
            updateNavigationBar(false);
            showSymbolsView(false);
            showClipboardView(false);
            showCustomView(null);
            mSoftCandidateVisibility = mCandidateView.getVisibility();
            mHardwareBar = new FrameLayout(getContext());
            mHardwareBar.setClipChildren(false);
            mHardwareBar.setClipToPadding(false);
            if (ThemeManager.getStyle().getBoolean("shared_background", false)) {
                // 实体键盘模式：候选栏移出软键盘时，转移同一底图，避免重复 GIF 解码。
                Drawable shared = mCenterLayout.getBackground();
                mCenterLayout.setBackground(null);
                mHardwareBar.setBackground(shared);
                LiquidGlassFrameLayout.configureSharedBackdrop(mHardwareBar, ThemeManager.getStyle().getStyle("keyboard"));
            }
            mHardwareBar.setPadding(0, 0, 0, mBottomInset);
            // 候选栏自身已有背景，外层安全区保持透明，不给导航栏染色。
            addView(mHardwareBar, 1, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
            mInputViewRoot.removeView(mCandidateView);
            mHardwareBar.addView(mCandidateView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ThemeManager.getCandidateHeight()));
            // 即使虚拟键盘样式隐藏候选栏，实体模式仍需要一个可选词的入口。
            mCandidateView.setVisibility(VISIBLE);
            mRoot.setVisibility(GONE);
        } else {
            mHardwareBar.removeView(mCandidateView);
            if (ThemeManager.getStyle().getBoolean("shared_background", false)) {
                Drawable shared = mHardwareBar.getBackground();
                mHardwareBar.setBackground(null);
                mCenterLayout.setBackground(shared);
                LiquidGlassFrameLayout.configureSharedBackdrop(mCenterLayout, ThemeManager.getStyle().getStyle("keyboard"));
            }
            mInputViewRoot.addView(mCandidateView, 0, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ThemeManager.getCandidateHeight()));
            removeView(mHardwareBar);
            mHardwareBar = null;
            mCandidateView.setVisibility(mSoftCandidateVisibility);
            mRoot.setVisibility(VISIBLE);
        }
        mCandidatesOnly = candidatesOnly;
        if (mKeyboardEffects != null) mKeyboardEffects.setAvailable(!candidatesOnly);
        showToolbarView(!Rime.isComposing() && !Rime.hasMenu());
        mRepositionAfterLayout = true;
        requestLayout();
        requestApplyInsets();
        if (candidatesOnly && mService.getRime() != null && mService.getRime().isReady()) {
            setComposingText(mLastComposingText);
            updateCandidate();
        }
    }

    public boolean isCandidatesOnly() {
        return mCandidatesOnly;
    }

    public void refreshKeyboardEffects() {
        if (mKeyboardEffects == null) return;
        mKeyboardEffects.refreshStyle();
        mKeyboardEffects.setAvailable(!mCandidatesOnly);
        mKeyboardEffects.bringToFront();
        if (mPreviewLayer != null) mPreviewLayer.bringToFront();
        if (mPreedit != null) mPreedit.bringToFront();
        if (mCloud != null) mCloud.bringToFront();
        if (mOnlineCandidates != null) mOnlineCandidates.bringToFront();
    }

    /** Observe input without consuming it; ripple effects cannot change hit testing. */
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (mKeyboardEffects != null) mKeyboardEffects.observeTouch(event);
        return super.dispatchTouchEvent(event);
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        mBottomInset = insets.getSystemWindowInsetBottom();
        if (mHardwareBar != null && mHardwareBar.getPaddingBottom() != mBottomInset)
            mHardwareBar.setPadding(0, 0, 0, mBottomInset);
        return super.onApplyWindowInsets(insets);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (changed && Config.isFloatMode()) clampFloatPosition();
        if (mCandidatesOnly || mRepositionAfterLayout) {
            if (mRepositionPreedit != null) mRepositionPreedit.run();
            if (mCandidatesOnly) positionHardwareCloud();
            else if (mCloud != null && mCloud.getVisibility() == VISIBLE) mCloudRunnable.run();
            mRepositionAfterLayout = false;
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnPreDrawListener(mPositionOnline);
    }
    @Override protected void onDetachedFromWindow() {
        if (getViewTreeObserver().isAlive()) getViewTreeObserver().removeOnPreDrawListener(mPositionOnline);
        super.onDetachedFromWindow();
    }
    private final RectF mOnlineBounds = new RectF();
    private final Matrix mOnlineMatrix = new Matrix();
    private final Matrix mOnlineAnchorMatrix = new Matrix();
    private void positionOnlineCandidates() {
        if (!isActive() || mOnlineCandidates == null || mOnlineCandidates.getVisibility() != VISIBLE) return;
        if (isMenuVisible() || isAiHandwritingVisible()) { mOnlineCandidates.showResults(false); return; }
        View anchor = mCandidatesOnly ? mHardwareBar : mCenterLayout;
        if (anchor == null) return;
        com.osfans.trime.ui.ViewCoordinates.toGlobal(this, mOnlineMatrix);
        if (!mOnlineMatrix.invert(mOnlineMatrix)) return;
        com.osfans.trime.ui.ViewCoordinates.toGlobal(anchor, mOnlineAnchorMatrix);
        mOnlineAnchorMatrix.postConcat(mOnlineMatrix);
        mOnlineBounds.set(0, 0, anchor.getWidth(), anchor.getHeight()); mOnlineAnchorMatrix.mapRect(mOnlineBounds);
        int maxWidth = Math.max(1, Math.round(mOnlineBounds.width()));
        if (mOnlineCandidates.getMaxWidth() != maxWidth) mOnlineCandidates.setMaxWidth(maxWidth);
        float top = mOnlineBounds.top;
        if (mPreedit.getVisibility() == VISIBLE) top = Math.min(top, mPreedit.getY());
        if (mCloud.getVisibility() == VISIBLE) top = Math.min(top, mCloud.getY());
        mOnlineCandidates.setX(Math.max(0, Math.min(getWidth() - mOnlineCandidates.getWidth(), mOnlineBounds.left)));
        mOnlineCandidates.setY(Math.max(0, top - mOnlineCandidates.getHeight() - ThemeManager.dp2px(2)));
    }
    public View getOnlineCandidates() { return mOnlineCandidates; }
    public void setCloudCandidates(String key, java.util.List<String> words) {
        if (!isActive() || mOnlineCandidates == null) return;
        mOnlineCandidates.setCandidates(key, words);
        mOnlineCandidates.showResults(!isMenuVisible()&&!isAiHandwritingVisible());
    }
    public void setAiCloudCandidates(String key, java.util.List<String> words) {
        if (!isActive() || mOnlineCandidates == null) return;
        mOnlineCandidates.setAiCandidates(key, words);
        mOnlineCandidates.showResults(!isMenuVisible()&&!isAiHandwritingVisible());
    }

    private void positionHardwarePreedit() {
        if (mHardwareBar == null || mPreedit == null || getWidth() == 0) return;
        int maxX = Math.max(0, getWidth() - mPreedit.getWidth());
        int maxY = Math.max(0, mHardwareBar.getTop() - mPreedit.getHeight());
        float x = 0, y = maxY;
        // 光标坐标由应用以屏幕坐标提供，转换为当前 IME 根布局坐标。
        if (!isWinFixed() && mCursorAnchorValid) {
            getLocationOnScreen(mScreenLocation);
            x = (winPos == WindowsPositionType.RIGHT || winPos == WindowsPositionType.RIGHT_UP
                    ? mPopupRectF.right : mPopupRectF.left) - mScreenLocation[0];
            float above = mPopupRectF.top - mScreenLocation[1] - mPreedit.getHeight();
            float below = mPopupRectF.bottom - mScreenLocation[1];
            y = winPos == WindowsPositionType.LEFT_UP || winPos == WindowsPositionType.RIGHT_UP
                    || below > maxY ? above : below;
        } else {
            switch (winPos) {
                case TOP_RIGHT: x = maxX; y = 0; break;
                case TOP_LEFT: y = 0; break;
                case BOTTOM_RIGHT: x = maxX; break;
                case DRAG: x = winX; y = winY; break;
                default: break; // 光标位置不可用时，回退到候选栏上方。
            }
        }
        mPreedit.setTranslationX(Math.max(0, Math.min(maxX, x)));
        mPreedit.setTranslationY(Math.max(0, Math.min(maxY, y)));
    }

    private void positionHardwareCloud() {
        if (mHardwareBar == null || mCloud == null || mCloud.getVisibility() != VISIBLE) return;
        mCloud.setTranslationX(0);
        mCloud.setTranslationY(Math.max(0, mHardwareBar.getTop() - mCloud.getHeight()));
    }

    public void resetCursorAnchor() {
        mCursorAnchorValid = false;
        mPopupRectF.setEmpty();
    }

    /** 切换编辑目标或隐藏窗口时，清理旧的候选显示任务。 */
    public void clearHardwarePreedit() {
        if (!isActive() || !mCandidatesOnly) return;
        mHandler.removeCallbacks(mComposingRunnable);
        mHandler.removeCallbacks(mUpdateCandidateRunnable);
        mHandler.removeCallbacks(mFilterCandidateRunnable);
        mHandler.removeCallbacks(mCloudRunnable);
        mLastComposingText = "";
        mLastCloudText = "";
        if (mOnlineCandidates != null) mOnlineCandidates.setCandidates("", java.util.Collections.emptyList());
        if (mOnlineCandidates != null) mOnlineCandidates.setAiCandidates("", java.util.Collections.emptyList());
        mStartIdx = 0;
        mPreedit.setVisibility(INVISIBLE);
        mCloud.setVisibility(INVISIBLE);
        showClipboardView(false);
        if (mShowExtractedCandidatesView) {
            mExpandedCandidateView.setData(new ArrayList<>());
            showExtractedCandidatesView(false);
        }
        mCandidateView.setData(new ArrayList<>());
        resetCursorAnchor();
    }

    public View getRoot() {
        return mCandidatesOnly ? mHardwareBar : mRoot;
    }

    public View getPreedit() {
        return mPreedit;
    }

    public TextView getCloud() {
        return mCloud;
    }

    public void invalidateComposingKeys() {
        if (!isActive()) return;
        if (mInputView != null)
            mInputView.invalidateComposingKeys();
    }

    public void setTheme(String theme) {
        if (!isActive()) return;
        boolean menu=isMenuVisible();
        removeAllViews();
        initView(getContext());
        if(menu)showMenu(false);
    }

    public void setStyle(String theme) {
        if (!isActive()) return;
        boolean menu=isMenuVisible();
        removeAllViews();
        initView(getContext());
        if(menu)showMenu(false);
    }

    public boolean isMenuVisible(){return mMenuView!=null&&mMenuView.getParent()!=null&&mMenuView.getVisibility()==VISIBLE;}

    public void showMenu(boolean schemes){
        if(!isActive())return;
        if(isMenuVisible()){if(schemes)mMenuView.showSchemes();else mMenuView.back();return;}
        showExtractedCandidatesView(false);showSymbolsView(false);showClipboardView(false);showCustomView(null);
        mMenuView=new MenuKeyboardView(getContext(),mService,this::hideMenu);
        if(mCandidatesOnly){
            mHardwareBar.addView(mMenuView,new FrameLayout.LayoutParams(-1,ThemeManager.getContentHeight()));
            mCandidateView.setVisibility(GONE);
        }else showCustomView(mMenuView);
        mPreedit.setVisibility(INVISIBLE);mCloud.setVisibility(INVISIBLE);
        if (mOnlineCandidates != null) mOnlineCandidates.showResults(false);
        if(schemes)mMenuView.showSchemes();
    }

    public boolean menuBack(){if(isAiHandwritingVisible()){hideAiHandwritingView();return true;}if(!isMenuVisible())return false;mMenuView.back();return true;}

    public void hideMenu(){
        if(mMenuView==null)return;
        MenuKeyboardView view=mMenuView;mMenuView=null;view.dispose();
        if(view.getParent() instanceof ViewGroup)((ViewGroup)view.getParent()).removeView(view);
        if(mCustomView==view){mCustomView=null;mInputViewRoot.setVisibility(VISIBLE);}
        if(mCandidatesOnly&&mCandidateView!=null)mCandidateView.setVisibility(VISIBLE);
        if(mPreedit!=null){mHandler.post(mComposingRunnable);mHandler.post(mCloudRunnable);}
        if (mOnlineCandidates != null) mOnlineCandidates.showResults(!isAiHandwritingVisible());
    }

    public void refreshMenu(){if(isMenuVisible())mMenuView.requestRefresh();}

    public void showKeyboardEffectsMenu(){
        if(!isActive())return;
        if(!isMenuVisible())showMenu(false);
        if(isMenuVisible())mMenuView.showEffects();
    }

    /** Opens the opt-in AI handwriting test keyboard inside the IME window. */
    public void showAiHandwritingView(){
        if(!isActive())return;
        if(isAiHandwritingVisible())return;
        if(mCandidatesOnly){android.widget.Toast.makeText(getContext(),"请先展开软键盘再使用手写识别",android.widget.Toast.LENGTH_SHORT).show();return;}
        showExtractedCandidatesView(false);showSymbolsView(false);showClipboardView(false);showCustomView(null);
        if(mAiHandwritingView==null)
            mAiHandwritingView=new AiHandwritingView(mService,this::returnToMainKeyboard,mCandidateView);
        showCustomView(mAiHandwritingView);
        mAiHandwritingView.resume();
        mPreedit.setVisibility(INVISIBLE);mCloud.setVisibility(INVISIBLE);
        if(mOnlineCandidates!=null)mOnlineCandidates.showResults(false);
    }

    public boolean isAiHandwritingVisible(){return mAiHandwritingView!=null&&mCustomView==mAiHandwritingView;}

    public void hideAiHandwritingView(){
        if(!isAiHandwritingVisible())return;
        AiHandwritingView view=mAiHandwritingView;view.pause();
        if(view.getParent() instanceof ViewGroup)((ViewGroup)view.getParent()).removeView(view);
        mCustomView=null;
        mInputView.setVisibility(VISIBLE);
        mInputViewRoot.setVisibility(VISIBLE);
        if(mPreedit!=null){mHandler.post(mComposingRunnable);mHandler.post(mCloudRunnable);}
        if(mOnlineCandidates!=null)mOnlineCandidates.showResults(!isMenuVisible());
        updateCandidate();
    }

    /** Return from the handwriting keyboard to this schema's normal keyboard without hiding the IME. */
    private void returnToMainKeyboard(){
        hideAiHandwritingView();
        if(!isActive())return;
        if(mCustomView!=null){
            if(mCustomView.getParent()==mCenterLayout)mCenterLayout.removeView(mCustomView);
            mCustomView=null;
        }
        if(mInputView!=null)mInputView.setVisibility(VISIBLE);
        if(mInputViewRoot!=null)mInputViewRoot.setVisibility(VISIBLE);
        if(mCandidateView!=null)showToolbarView(!Rime.isComposing()&&!Rime.hasMenu());
        requestLayout();
        invalidate();
    }

    public void showCustomView(View keyboardView) {
        if (mPreviewLayer != null) mPreviewLayer.clear();
        if (mCandidatesOnly && keyboardView != null) return;
        if(keyboardView!=mAiHandwritingView)hideAiHandwritingView();
        if(keyboardView!=mMenuView)hideMenu();
        if (mCustomView != null) {
            mCenterLayout.removeView(mCustomView);
        }
        mCustomView = keyboardView;
        if (keyboardView == null) {
            mInputViewRoot.setVisibility(View.VISIBLE);
            return;
        }
        ViewParent parent = keyboardView.getParent();
        if (parent instanceof ViewGroup) ((ViewGroup) parent).removeView(keyboardView);
        if (keyboardView == mAiHandwritingView) {
            // Keep the existing candidate/toolbar row in place; only replace the keyboard body.
            mInputView.setVisibility(GONE);
            mInputViewRoot.addView(keyboardView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            mInputViewRoot.setVisibility(VISIBLE);
            return;
        }
        mCenterLayout.addView(mCustomView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mInputViewRoot.setVisibility(View.GONE);
    }

    public void showExtractedCandidatesView(boolean b) {
        showCustomView(null);
        // 已收起时不要再次用旧的展开候选数据覆盖当前横向候选栏。
        if (!b && !mShowExtractedCandidatesView) return;
        if (mExpandedCandidateView == null) {
            if (!b)
                return;
            mExpandedCandidateView = new ExpandedCandidateView(getContext());
            mExpandedCandidateView.setVisibility(View.GONE);
            mCenterLayout.addView(mExpandedCandidateView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        mExpandedCandidateView.setVisibility(b ? View.VISIBLE : View.GONE);
        mInputViewRoot.setVisibility(!b ? View.VISIBLE : View.GONE);
        mShowExtractedCandidatesView = b;
        if (b) {
            mExpandedCandidateView.setData(mCandidateView.getData());
            mExpandedCandidateView.setIdx(mCandidateView.getIdx());
        } else {
            if (mExpandedCandidateView != null) {
                mCandidateView.setData(mExpandedCandidateView.getData());
                mCandidateView.setIdx(mExpandedCandidateView.getIdx());
            }
        }
        if (mCandidatesOnly) {
            // 用户仍可点击“更多候选”，但展开面板不会唤出虚拟键盘。
            if (b && mExpandedCandidateView.getParent() != mHardwareBar) {
                mCenterLayout.removeView(mExpandedCandidateView);
                mHardwareBar.addView(mExpandedCandidateView, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ThemeManager.getContentHeight()));
            } else if (!b && mExpandedCandidateView.getParent() == mHardwareBar) {
                mHardwareBar.removeView(mExpandedCandidateView);
                mCenterLayout.addView(mExpandedCandidateView, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            mCandidateView.setVisibility(b ? GONE : VISIBLE);
        }
    }

    public void showSymbolsView(boolean b) {
        if (mCandidatesOnly && b) return;
        showCustomView(null);
        if (mSymbolsKeyboardView == null) {
            if (!b)
                return;
            mSymbolsKeyboardView = new SymbolsKeyboardView(getContext());
            mSymbolsKeyboardView.setVisibility(View.GONE);
            mCenterLayout.addView(mSymbolsKeyboardView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        mInputViewRoot.setVisibility(!b ? View.VISIBLE : View.GONE);
        mSymbolsKeyboardView.setVisibility(b ? View.VISIBLE : View.GONE);
    }

    private final Runnable mUpdateCandidateRunnable = () -> {
        if (!isActive()) return;
        if (mShowExtractedCandidatesView) mExpandedCandidateView.show();
        else mCandidateView.show(mStartIdx);
    };

    public void updateCandidate() {
        if (!isActive()) return;
        // 必须有延迟（如 10-20ms），才能在 Handler 队列中起到去重效果
        mHandler.removeCallbacks(mUpdateCandidateRunnable);
        mHandler.postDelayed(mUpdateCandidateRunnable, 10);
    }

    private final Runnable mFilterCandidateRunnable = () -> {
        if (!isActive()) return;
        if (mShowExtractedCandidatesView) mExpandedCandidateView.update();
        else mCandidateView.update();
    };

    public void filterCandidate() {
        if (!isActive()) return;
        // 必须有延迟（如 10-20ms），才能在 Handler 队列中起到去重效果
        mHandler.removeCallbacks(mFilterCandidateRunnable);
        mHandler.postDelayed(mFilterCandidateRunnable, 10);
    }

    // 1. 定义一个成员变量保存上一次的内容，用于比对去重
    private String mLastComposingText = "";

    private boolean mHasComposition;
    // 2. 复用 Runnable，避免频繁 GC 产生内存抖动
    private final Runnable mComposingRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isActive()) return;
            String s = mLastComposingText;

            if(isMenuVisible()||isAiHandwritingVisible()){mPreedit.setVisibility(INVISIBLE);return;}

            if (TextUtils.isEmpty(s)) {
                mPreedit.setVisibility(View.INVISIBLE);
            } else {
                mPreedit.setVisibility(View.VISIBLE);

                // 核心优化：使用 setTranslationY 代替 LayoutParams
                // 这只会触发重绘（Repaint），不会触发重布局（Relayout），性能提升巨大
                 /*if(floatMode) {
                    float targetY = mRoot.getY() - mPreedit.getHeight();
                    mPreedit.setTranslationY(targetY);
                    mPreedit.setTranslationX(mRoot.getX());
                } else {
                     float targetY = mRoot.getTop() - mPreedit.getHeight();
                     mPreedit.setTranslationY(targetY);
                     mPreedit.setTranslationX(mCenterLayout.getX());
                 }*/
            }
            mStartIdx = 0;
            if (mHasComposition)
                mStartIdx = mPreedit.setWindow(mCompositionMinLength);
            else
                mPreedit.setText(s);
        }
    };

    public void setComposingText(String s) {
        if (!isActive()) return;
        // 3. 在非 UI 线程预判：如果内容没变，直接拦截，不向主线程发消息
        if (s == null) s = "";
        //if (s.equals(mLastComposingText)) return;

        mLastComposingText = s;

        // 4. 防抖处理：移除旧任务，确保主线程只处理最后一次更新
        mHandler.removeCallbacks(mComposingRunnable);
        mHandler.post(mComposingRunnable);
    }

    // 1. 成员变量复用，减少 GC 压力
    private String mLastCloudText = "";

    private final Runnable mCloudRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isActive()) return;
            // 这里的 s 直接取最新的 mLastCloudText
            String s = mLastCloudText;
            if(isMenuVisible()||isAiHandwritingVisible()){mCloud.setVisibility(INVISIBLE);return;}
            mCloud.setText(s);

            if (TextUtils.isEmpty(s)) {
                mCloud.setVisibility(View.INVISIBLE);
            } else {
                mCloud.setVisibility(View.VISIBLE);

                // 2. 性能核心：使用 TranslationY 避开 RequestLayout
                // 这样只会触发重绘（Invalidate），不会导致主线程计算整棵布局树
                if (mCandidatesOnly) {
                    positionHardwareCloud();
                } else if (Config.isFloatMode()) {
                    float targetY = mRoot.getTop() - mRoot.getY() - mCloud.getHeight();
                    mCloud.setTranslationY(targetY);
                    mCloud.setTranslationX(-(mService.getMaxWidth() - mRoot.getX() - mRoot.getWidth()));
                } else {
                    float targetY = mRoot.getTop() - mCloud.getHeight();
                    mCloud.setTranslationY(targetY);
                    mCloud.setTranslationX(-(mService.getMaxWidth() - mCenterLayout.getX() - mCenterLayout.getWidth()));
                }
            }
        }
    };

    public void setCloudText(String s) {
        if (!isActive()) return;
        // 3. 内容一致性拦截
        if (s == null) s = "";
        if (s.equals(mLastCloudText)) return;

        mLastCloudText = s;

        // 4. 防抖：撤回尚未执行的任务，确保消息队列始终只有一个最新任务
        mHandler.removeCallbacks(mCloudRunnable);
        mHandler.post(mCloudRunnable);
    }

    public void setKeyboard(String id) {
        if (!isActive() || id == null) return;
        mHandler.post(() -> {
            if (!isActive()) return;
            if("menu".equals(id)){showMenu(false);return;}
            if(AiHandwritingView.KEYBOARD_ID.equals(id)){showAiHandwritingView();return;}
            hideAiHandwritingView();
            hideMenu();
            if (mCustomView != null) {
                mCenterLayout.removeView(mCustomView);
                mCustomView = null;
            }
            switch (id) {
                //case "symbols_ext":
                //    showSymbolsView(true);
                //    return;
                case "candidate":
                    showExtractedCandidatesView(true);
                    return;
                case "clipboard":
                    showClipboardView(true);
                    return;
                case "phrase":
                    showClipboardView(true);
                    mClipboardKeyboardView.showPhrase();
                    return;
                default:
                    showSymbolsView(false);
                    mInputView.setKeyboard(id);
                    return;
            }
        });
    }

    public boolean isShifted() {
        return mInputView.isShifted();
    }

    public void setShifted(boolean shifted) {
        mInputView.setShifted(shifted);
    }

    public void invalidateAllKeys() {
        if (!isActive()) return;
        refreshMenu();
        refreshRuntimeOptions();
        if (isAiHandwritingVisible()) mAiHandwritingView.refreshCandidateCodes();
        if (mInputView != null) mInputView.invalidateAllKeys();
        if (mCandidateView != null) {
            boolean _hide_candidate = ThemeManager.isCandidateHidden();
            int visibility = _hide_candidate ? GONE : VISIBLE;
            int previous = mCandidatesOnly ? mSoftCandidateVisibility : mCandidateView.getVisibility();
            // 实体键盘模式下只记录软键盘的可见性，不能隐藏独立工具栏或候选栏。
            if (visibility != previous) {
                ViewGroup.LayoutParams lp = mRoot.getLayoutParams();
                lp.height += _hide_candidate ? -ThemeManager.getCandidateHeight() : ThemeManager.getCandidateHeight();
                if (mCandidatesOnly) mSoftCandidateVisibility = visibility;
                else mCandidateView.setVisibility(visibility);
                mRoot.setLayoutParams(lp);
            }
            mCandidateView.invalidateAllKeys();
            mRoot.requestApplyInsets();
        }
        if (mExpandedCandidateView != null) mExpandedCandidateView.invalidateAllKeys();
        if (mPreedit != null) {
            mHandler.removeCallbacks(mComposingRunnable);
            mHandler.post(mComposingRunnable);
        }
    }

    private void refreshRuntimeOptions() {
        Config.set_hide_comment(Rime.getRimeOption("_hide_comment"));
        Config.set_hide_key_hint(Rime.getRimeOption("_hide_key_hint"));
        Config.setFeedbackDisabled(Rime.getRimeOption("_disable_vibration"),
                Rime.getRimeOption("_disable_sound"));
    }

    public static int getNavigationBarHeight(View view) {
        // 获取当前 View 挂载窗口的 Insets
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(view);
        if (insets != null) {
            // 直接读取底部导航栏高度 (px)
            return insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
        }
        return 0;
    }

    public void showClipboardView(boolean b) {
        if (mCandidatesOnly) {
            showHardwareClipboard(b);
            return;
        }
        showCustomView(null);
        if (mClipboardKeyboardView == null) {
            if (!b)
                return;
            mClipboardKeyboardView = new ClipboardKeyboardView(getContext());
            mClipboardKeyboardView.setVisibility(View.GONE);
            mCenterLayout.addView(mClipboardKeyboardView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        mClipboardKeyboardView.setVisibility(b ? View.VISIBLE : View.GONE);
        mInputViewRoot.setVisibility(!b ? View.VISIBLE : View.GONE);
        if (!b)
            return;
        mClipboardKeyboardView.show();

    }

    /** 实体模式直接复用剪贴板面板，不必弹出完整虚拟键盘。 */
    private void showHardwareClipboard(boolean show) {
        if (show) {
            if (mShowExtractedCandidatesView) showExtractedCandidatesView(false);
            if (mClipboardKeyboardView == null) mClipboardKeyboardView = new ClipboardKeyboardView(getContext());
            if (mClipboardKeyboardView.getParent() != mHardwareBar) {
                ViewParent parent = mClipboardKeyboardView.getParent();
                if (parent instanceof ViewGroup) ((ViewGroup) parent).removeView(mClipboardKeyboardView);
                mHardwareBar.addView(mClipboardKeyboardView, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ThemeManager.getContentHeight()));
            }
            mClipboardKeyboardView.setVisibility(VISIBLE);
            mCandidateView.setVisibility(GONE);
            mClipboardKeyboardView.show();
        } else if (mClipboardKeyboardView != null && mClipboardKeyboardView.getParent() == mHardwareBar) {
            mHardwareBar.removeView(mClipboardKeyboardView);
            mClipboardKeyboardView.setVisibility(GONE);
            mCenterLayout.addView(mClipboardKeyboardView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            mCandidateView.setVisibility(VISIBLE);
        }
    }

    public void showToolbarView(boolean b) {
        if (!b && mCandidatesOnly) showHardwareClipboard(false);
        if (b && mCandidatesOnly && mShowExtractedCandidatesView) {
            mExpandedCandidateView.setData(new ArrayList<>());
            showExtractedCandidatesView(false);
        }
        mCandidateView.showToolbarView(b);
    }

    public void setAsciiMode(boolean asciiMode) {
        if (!isActive()) return;
        mInputView.setAsciiMode(asciiMode);
    }

    public void setSchema(String id) {
        if (!isActive()) return;
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!isActive() || mService.getRime() == null || !mService.getRime().isReady()) return;
                Function.saveString(getContext(), "select_schema_id", id);
                String soft_cursor_key = "soft_cursor";
                Rime.setRimeOption(soft_cursor_key, true); //軟光標
                mService.reloadTheme();
                //mInputView.setKeyboard(id);
                //mCandidateView.setSchema(id);
            }
        });
    }

    public boolean prevCandidate() {
        return mCandidateView.prevCandidate();
    }

    public boolean nextCandidate() {
        return mCandidateView.nextCandidate();
    }

    public void setCandidates(final ArrayList<CandidateItem> items) {
        if (!isActive()) return;
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!isActive()) return;
                mCandidateView.setData(items);
                showToolbarView(items.isEmpty() && !Rime.isComposing() && !Rime.hasMenu());
            }
        });
    }

    public void setSmallMode(boolean value) {
        if (!isActive()) return;
        Config.setSmallMode(value);
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!isActive()) return;
                mService.reloadTheme();
            }
        });
    }

    public void setFloatMode(boolean value) {
        if (!isActive()) return;
        Config.setFloatMode(value);
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!isActive()) return;
                mService.reloadTheme();
            }
        });
    }

    public void setComposition(CharSequence c) {
        if (!isActive()) return;
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!isActive()) return;
                mPreedit.setText(c);
                if(isMenuVisible())mPreedit.setVisibility(INVISIBLE);
            }
        });
    }

    public void addCompositions(ArrayList<String> list) {
        if (!isActive()) return;
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!isActive()) return;
                mPreedit.addCompositions(list);
            }
        });
    }

    public InputView getInputView() {
        return mInputView;
    }

    public CandidateView getCandidateView() {
        return mCandidateView;
    }


    public void onUpdateCursorAnchorInfo(CursorAnchorInfo cursorAnchorInfo) {
        if (!isActive() || cursorAnchorInfo == null) return;
        int i = cursorAnchorInfo.getComposingTextStart();
        RectF bounds = null;
        if ((winPos == WindowsPositionType.LEFT || winPos == WindowsPositionType.LEFT_UP) && i >= 0)
            bounds = cursorAnchorInfo.getCharacterBounds(i);
        if (bounds != null) {
            mPopupRectF.set(bounds);
        } else {
            float x = cursorAnchorInfo.getInsertionMarkerHorizontal();
            mPopupRectF.set(x, cursorAnchorInfo.getInsertionMarkerTop(),
                    x, cursorAnchorInfo.getInsertionMarkerBottom());
        }
        if (cursorAnchorInfo.getMatrix() != null)
            cursorAnchorInfo.getMatrix().mapRect(mPopupRectF);
        mCursorAnchorValid = finite(mPopupRectF.left) && finite(mPopupRectF.top)
                && finite(mPopupRectF.right) && finite(mPopupRectF.bottom);
        if (!mCursorAnchorValid) mPopupRectF.setEmpty();
        if (mCandidatesOnly && mRepositionPreedit != null) mRepositionPreedit.run();
    }

    private static boolean finite(float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }

    private boolean isWinFixed() {
        return winPos != WindowsPositionType.LEFT && winPos != WindowsPositionType.RIGHT && winPos != WindowsPositionType.LEFT_UP && winPos != WindowsPositionType.RIGHT_UP;
    }

    public void updateWindow(int offsetX, int offsetY) {
        winPos = WindowsPositionType.DRAG;
        winX = offsetX;
        winY = offsetY;
        mPreedit.setTranslationX(winX);
        mPreedit.setTranslationY(winY);
    }


}
