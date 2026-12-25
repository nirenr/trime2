/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.candidate;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.ColorDrawable;
import com.osfans.trime.keyboard.LiquidGlassFrameLayout;
import android.view.MenuItem;
import android.view.SubMenu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.flexbox.FlexboxLayoutManager;
import com.osfans.trime.Config;
import com.osfans.trime.TrimeService;
import com.osfans.trime.core.CandidateItem;
import com.osfans.trime.core.Rime;
import com.osfans.trime.theme.KeyStyle;
import com.osfans.trime.theme.ThemeManager;
import com.osfans.trime.util.Function;

import java.util.ArrayList;

public class FlexboxCandidateAdapter extends RecyclerView.Adapter<FlexboxCandidateAdapter.CandidateViewHolder> {

    private final ArrayList<CandidateItem> mData;
    private final KeyStyle mCandidateStyle;
    private final KeyStyle mCommentStyle;
    private final KeyStyle mFeedbackStyle;
    private boolean mIsLoading;

    public FlexboxCandidateAdapter(ArrayList<CandidateItem> data) {
        this.mData = data;
        KeyStyle bar = ThemeManager.getStyle().getKeyStyle("candidate");
        KeyStyle expanded = bar.getKeyStyle("expanded", bar);
        mFeedbackStyle=expanded;
        mCandidateStyle = expanded.getBoolean("glass_panel_styles", false) ? expanded : bar;
        mCommentStyle = mCandidateStyle.getKeyStyle("comment",mCandidateStyle);
    }

    @NonNull
    @Override
    public FlexboxCandidateAdapter.CandidateViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Context context = parent.getContext();
        // 1. 创建容器（相当于 XML 里的 LinearLayout）
        LinearLayout layout = new LinearLayout(context);
        // 在 onCreateViewHolder 里的 layout 设置之后添加
        TypedValue outValue = new TypedValue();
        context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, outValue, true);
        layout.setBackgroundResource(outValue.resourceId);
        layout.setClickable(true);
        layout.setGravity(Gravity.CENTER);
        layout.setOrientation(LinearLayout.VERTICAL);
        int dp = ThemeManager.dp2px(12);
        int dp2 = ThemeManager.dp2px(6);
        layout.setPadding(dp, dp2, dp, dp2);
        // 关键：必须使用 FlexboxLayoutManager.LayoutParams
        // 宽度设为 WRAP_CONTENT，高度设为 WRAP_CONTENT
        FlexboxLayoutManager.LayoutParams lp = new FlexboxLayoutManager.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        //lp.setFlexBasisPercent(0.2f);
        lp.setFlexGrow(1.0f);
        layout.setLayoutParams(lp);

        // 2. 创建并配置 TextView (关键：必须给子 View 设置 LayoutParams)
        LinearLayout.LayoutParams childLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);

        TextView tvComment = new TextView(context);
        tvComment.setIncludeFontPadding(false);
        tvComment.setTextColor(mCommentStyle.getTextColor(0xff444444));
        tvComment.setTextSize(TypedValue.COMPLEX_UNIT_DIP,mCommentStyle.getTextSize(12));
        tvComment.setLayoutParams(childLp);
        tvComment.setTypeface(mCommentStyle.getFont());

        TextView tvText = new TextView(context);
        tvText.setIncludeFontPadding(false);
        tvText.setTextColor(mCandidateStyle.getTextColor(0xff000000));
        tvText.setTextSize(TypedValue.COMPLEX_UNIT_DIP,mCandidateStyle.getTextSize(22));
        tvText.setLayoutParams(childLp);
        tvText.setTypeface(mCandidateStyle.getFont());

        layout.addView(tvComment);
        layout.addView(tvText);

        View face = layout;
        if (mCandidateStyle.getBoolean("glass_panel_styles", false)) {
            // 展开候选没有持久高亮索引，普通项透明，按压时高亮。
            StateListDrawable feedback = new StateListDrawable();
            feedback.addState(new int[]{android.R.attr.state_pressed},
                    mCandidateStyle.getKeyStyle("pressed", mCandidateStyle).getBackground(0x30FFFFFF));
            feedback.addState(new int[]{}, new ColorDrawable(0));
            layout.setBackground(feedback);
            if (mCandidateStyle.getBoolean("liquid_glass", false)
                    && mCandidateStyle.getBoolean("glass_items", true)) {
                LiquidGlassFrameLayout glass = new LiquidGlassFrameLayout(context);
                glass.configure(mCandidateStyle.getStyle("glass_item", mCandidateStyle));
                glass.setHighlightOnly(mCandidateStyle.getBoolean("glass_highlight_only", true));
                layout.setBackground(null);
                layout.setClickable(false);
                glass.setBackground(feedback);
                glass.setLayoutParams(lp);
                glass.addView(layout, new FrameLayout.LayoutParams(-2, -2));
                glass.setOnTouchListener((v, event) -> {
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            glass.setGlassHotspot(event.getX(), event.getY());
                            glass.setGlassPressed(true); break;
                        case MotionEvent.ACTION_MOVE:
                            glass.setGlassHotspot(event.getX(), event.getY()); break;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            glass.setGlassPressed(false); break;
                    }
                    return false;
                });
                face = glass;
            }
        }
        FlexboxCandidateAdapter.CandidateViewHolder holder = new FlexboxCandidateAdapter.CandidateViewHolder(face, tvComment, tvText);
        if (mCandidateStyle.getBoolean("glass_panel_styles", false)) {
            int normal = mCandidateStyle.getTextColor(0xff000000);
            int active = mCandidateStyle.getKeyStyle("pressed", mCandidateStyle).getTextColor(normal);
            tvText.setTextColor(new android.content.res.ColorStateList(
                    new int[][]{new int[]{android.R.attr.state_pressed}, new int[]{}}, new int[]{active, normal}));
            tvText.setDuplicateParentStateEnabled(true);
            if (face != layout) layout.setDuplicateParentStateEnabled(true);
        }

        // 在这里只设置一次监听器
        CandidateFeedback.bind(holder.itemView);
        holder.itemView.setOnClickListener(v -> {
            int position = holder.getBindingAdapterPosition(); // 获取当前实时位置
            if (position != RecyclerView.NO_POSITION && mData != null) {
                CandidateItem item = mData.get(position);
                CandidateFeedback.play(v, mFeedbackStyle);
                if (item.getIndex() == -1) {
                    TrimeService.getInstance().commitTextAndClearComposition(item.getText());
                    TrimeService.getInstance().setCandidates(null);
                } else {
                    TrimeService.getInstance().selectCandidate(item.getIndex());
                }
            }
        });
        holder.itemView.setOnLongClickListener(v -> {
            int position = holder.getBindingAdapterPosition(); // 获取当前实时位置
            if (position != RecyclerView.NO_POSITION && mData != null) {
                CandidateItem candidateItem = mData.get(position);
                PopupMenu popupMenu = new PopupMenu(context, holder.itemView);
                if (candidateItem.getIndex() != -1) {
                    popupMenu.getMenu().add("忘记该词").setOnMenuItemClickListener(new MenuItem.OnMenuItemClickListener() {
                        @Override
                        public boolean onMenuItemClick(@NonNull MenuItem item) {
                            Rime.forgetRimeCandidate(position);
                            TrimeService.getInstance().getRime().clearComposition();
                            return true;
                        }
                    });
                }
                popupMenu.getMenu().add("问AI").setOnMenuItemClickListener(new MenuItem.OnMenuItemClickListener() {
                    @Override
                    public boolean onMenuItemClick(@NonNull MenuItem item) {
                        Function.handle(TrimeService.getInstance(), "gpt", "查询以下字词的读音,解释和字源：" + candidateItem.getText());
                        return true;
                    }
                });
                popupMenu.getMenu().add("查编码").setOnMenuItemClickListener(new MenuItem.OnMenuItemClickListener() {
                    @Override
                    public boolean onMenuItemClick(@NonNull MenuItem item) {
                        Function.handle(TrimeService.getInstance(), "gpt", "输出不少于十种输入方案以下字词的编码：" + candidateItem.getText());
                        return true;
                    }
                });
                SubMenu subMenu = popupMenu.getMenu().addSubMenu("翻译");
                String[] langs = new String[]{
                        "英语",
                        "西班牙语",
                        "俄语",
                        "法语",
                        "葡萄牙语",
                        "阿拉伯语",
                        "日语",
                        "韩语",
                };
                for (String lang : langs) {
                    subMenu.add(lang).setOnMenuItemClickListener(new MenuItem.OnMenuItemClickListener() {
                        @Override
                        public boolean onMenuItemClick(@NonNull MenuItem item) {
                            Function.handle(TrimeService.getInstance(), "gpt", "将以下字词翻译为"+lang+"：" + candidateItem.getText());
                            return true;
                        }
                    });
                }

                popupMenu.getMenu().add("取消").setOnMenuItemClickListener(new MenuItem.OnMenuItemClickListener() {
                    @Override
                    public boolean onMenuItemClick(@NonNull MenuItem item) {
                        popupMenu.dismiss();
                        return true;
                    }
                });
                popupMenu.show();

            }
            return true;
        });
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull FlexboxCandidateAdapter.CandidateViewHolder holder, int position) {
        if (holder.itemView instanceof LiquidGlassFrameLayout)
            ((LiquidGlassFrameLayout) holder.itemView).resetGlass();
        final CandidateItem data = mData.get(position);
        if (!hasComment(mData) || !Config.isStyleStateEnabled(mCommentStyle.getBoolean("show", true), Config.is_hide_comment())) {
            holder.tvComment.setVisibility(View.GONE);
        } else {
            holder.tvComment.setVisibility(View.VISIBLE);
            holder.tvComment.setText(data.getComment());
        }

        holder.tvText.setText(data.getText());
        holder.itemView.setContentDescription(data.getText());
        // 2. 强制处理宽度更新
        holder.itemView.post(() -> {
            ViewGroup.LayoutParams lp = holder.itemView.getLayoutParams();
            if (lp != null) {
                lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                holder.itemView.setLayoutParams(lp);
                // 关键：强制要求父容器重新布局
                //holder.itemView.requestLayout();
            }
        });
        // 检查是否滑到了最后三项（提前加载，体验更好）
        if (position >= getItemCount() - 10) {
            // 使用 post 避免在布局阶段刷新
            holder.itemView.post(this::loadNextPage);
        }
    }

    @Override public void onViewRecycled(@NonNull CandidateViewHolder holder) {
        if (holder.itemView instanceof LiquidGlassFrameLayout)
            ((LiquidGlassFrameLayout) holder.itemView).resetGlass();
        super.onViewRecycled(holder);
    }

    private boolean hasComment(ArrayList<CandidateItem> data) {
        int step = data.size() / 16;
        if (step == 0)
            step = 1;
        for (int i = 0; i < data.size(); i += step) {
            if (!TextUtils.isEmpty(data.get(i).getComment()))
                return true;
        }
        return false;
    }

    private void loadNextPage() {
        if (mIsLoading) return;
        mIsLoading = true;
        ArrayList<CandidateItem> cand = CandidatesManager.next();
        if (!cand.isEmpty()) {
            int startPos = mData.size();
            mData.addAll(cand);
            // 不要 notifyDataSetChanged()，只通知新增的部分，性能更好
            notifyItemRangeInserted(startPos, cand.size());
        }
        mIsLoading = false;
    }

    @Override
    public int getItemCount() {
        return mData == null ? 0 : mData.size();
    }

    @SuppressLint("NotifyDataSetChanged")
    public void setData(ArrayList<CandidateItem> next) {
        mData.clear();
        mData.addAll(next);
        notifyDataSetChanged();
    }

    public ArrayList<CandidateItem> getData() {
        return mData;
    }

    public static class CandidateViewHolder extends RecyclerView.ViewHolder {

        public final TextView tvComment;
        public final TextView tvText;

        public CandidateViewHolder(@NonNull View itemView, TextView tvComment, TextView tvText) {
            super(itemView);
            this.tvComment = tvComment;
            this.tvText = tvText;
        }
    }
}
