package me.rerere.rikkahub.ui.views.chat;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.shape.CornerFamily;
import com.google.android.material.shape.ShapeAppearanceModel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import me.rerere.rikkahub.R;

/**
 * 思维链卡片（Java View 版）：思考步骤、工具调用与运行通知共用的折叠卡。
 *
 * <p>结构：
 *
 * <pre>
 * MaterialCardView（surfaceContainerHigh 底、20dp 自适应圆角、可选描边）
 * └ contentRoot（垂直 LinearLayout，水平 12dp / 纵向 4dp，clipChildren）
 *    ├ toggleRow（开关行：24dp 图标位 + labelMedium 文字，只在可折叠时出现）
 *    └ rowsBox（步骤行容器；行按位次决定可见性，折叠区收放逐行动画）
 * </pre>
 *
 * <p>与 Compose 版 {@code ChainOfThought.kt} 的关键差异（也就是这颗卡要修的 bug）：
 * 步骤行按 id 复用，行实例一旦创建就不再换——折叠区收起时只是把「最早的那几行」
 * 高度收到 0；再展开时同一批行原样回来，点击监听、展开态、指示器状态全在。
 * Compose 版把折叠步骤放在 AnimatedVisibility 里，展开一次就换一批全新组合，
 * 早前步骤的点击与展开态跟着丢，才会出现「全部展开后早前步骤展不开」。
 *
 * <p>头部与内容单元由桥接层（Compose 侧）通过 {@link StepBinder} 提供：
 * 行首次创建时给头部视图，首次展开时才给内容视图（一般是 ComposeView，
 * 收起动画播完即释放）。Java 侧只管结构、连线、收放与点击路由。
 */
public final class ChainOfThoughtCard extends MaterialCardView {

    /** 行首次创建 / 首次展开时，向桥接层要视图。 */
    public interface StepBinder {
        /**
         * 行首次创建时给头部单元（含图标、标题、附加信息、进度行）。
         * 复用的行不会再调——头部内容自己跟着状态走。
         */
        @NonNull
        View createHeader(@NonNull String id, int index);

        /** 行首次展开时给内容视图；给 null 视为没有内容。 */
        @Nullable
        View createContent(@NonNull String id, int index);

        /** 这一步有没有可展开的内容。 */
        boolean isExpandable(@NonNull String id, int index);

        /** 新步骤的初始展开态（工具卡跟随「显示工具输出」设置）。 */
        boolean initiallyExpanded(@NonNull String id, int index);

        /** 头部点击只上报不切换（工具详情、思考段运行中三态）。 */
        boolean isTapOnly(@NonNull String id, int index);

        /** 头部是否可点（没有内容但要点开详情的工具卡也为 true）。 */
        boolean isHeaderClickable(@NonNull String id, int index);
    }

    /** 用户点击引发的步骤状态变化，桥接层用它镜像到 Compose 指示器与策略。 */
    public interface OnStepListener {
        /** 自收放步骤被点了，卡片已翻到 {@code expanded}。 */
        void onStepToggle(@NonNull String id, boolean expanded);

        /** 上报型步骤被点了：去哪、翻什么，由桥接层定。 */
        void onStepTap(@NonNull String id);
    }

    /** 开关行箭头由桥接层画（HugeIcons 是编译期字节码，Java 侧拿不到 pathData）。 */
    public interface ToggleIconBinder {
        void bindToggleIcon(@NonNull FrameLayout slot);
    }

    private static final int INVALID_COLOR = Integer.MIN_VALUE;

    private final LinearLayout contentRoot;
    private final LinearLayout toggleRow;
    private final FrameLayout toggleIconSlot;
    private final TextView toggleLabel;
    private final LinearLayout rowsBox;

    private final ChainOfThoughtModelState model = new ChainOfThoughtModelState();
    private final Map<String, ChainOfThoughtStepRow> rows = new HashMap<>();

    @Nullable
    private StepBinder binder;
    @Nullable
    private OnStepListener stepListener;
    @Nullable
    private ToggleIconBinder toggleIconBinder;

    private ChainOfThoughtMotion.Params chainMotionParams =
            new ChainOfThoughtMotion.Params(200, true, false, 0f);
    private ChainOfThoughtMotion.Params contentMotionParams =
            new ChainOfThoughtMotion.Params(200, true, false, 0f);

    private int lineColor = INVALID_COLOR;
    private int stepRippleColor = INVALID_COLOR;
    private int toggleRippleColor = INVALID_COLOR;

    public ChainOfThoughtCard(@NonNull Context context) {
        super(context);

        float density = context.getResources().getDisplayMetrics().density;

        contentRoot = new LinearLayout(context);
        contentRoot.setOrientation(LinearLayout.VERTICAL);
        contentRoot.setClipChildren(true);
        contentRoot.setPadding(
                Math.round(12 * density),
                Math.round(4 * density),
                Math.round(12 * density),
                Math.round(4 * density));
        addView(contentRoot);

        // 开关行：一行一条，收起来写「再显示 N 步」，展开写「收起」
        toggleRow = new LinearLayout(context);
        toggleRow.setOrientation(LinearLayout.HORIZONTAL);
        toggleRow.setGravity(Gravity.CENTER_VERTICAL);
        toggleRow.setClickable(true);
        toggleRow.setFocusable(true);
        int vertical = Math.round(4 * density);
        toggleRow.setPadding(0, vertical, 0, vertical);
        toggleRow.setOnClickListener(v -> setChainExpanded(!model.isChainExpanded(), true));
        contentRoot.addView(toggleRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        toggleIconSlot = new FrameLayout(context);
        toggleIconSlot.setLayoutParams(new LinearLayout.LayoutParams(
                Math.round(24 * density), Math.round(24 * density)));
        toggleRow.addView(toggleIconSlot);

        toggleLabel = new TextView(context);
        toggleLabel.setTextAppearance(
                com.google.android.material.R.style.TextAppearance_Material3_LabelMedium);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelParams.setMarginStart(Math.round(8 * density));
        toggleLabel.setLayoutParams(labelParams);
        toggleRow.addView(toggleLabel);

        rowsBox = new LinearLayout(context);
        rowsBox.setOrientation(LinearLayout.VERTICAL);
        rowsBox.setClipChildren(true);
        contentRoot.addView(rowsBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setCardElevation(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 1f, getResources().getDisplayMetrics()));
        // 折叠区收放靠「高度小于内容自然高度」裁切，容器必须裁子 View
        setClipChildren(true);
        setClipToPadding(true);
    }

    // ------------------------------------------------------------------ 外观

    /**
     * 卡片底色、圆角与描边。圆角跟随 Compose 侧的自适应形状：
     * 全宽模式直角，切角风格给 {@code cutCorners}，波浪/方圆一类的
     * 特殊轮廓在 View 侧退化为普通圆角。
     */
    public void setAppearance(int containerColor, float radiusPx, boolean cutCorners,
                              int strokeColor, float strokeWidthPx) {
        setCardBackgroundColor(containerColor);
        ShapeAppearanceModel.Builder builder = getShapeAppearanceModel().toBuilder();
        if (cutCorners) {
            builder.setAllCorners(CornerFamily.CUT, Math.max(0f, radiusPx));
        } else {
            builder.setAllCorners(CornerFamily.ROUNDED, Math.max(0f, radiusPx));
        }
        setShapeAppearanceModel(builder.build());
        setStrokeWidth(Math.round(Math.max(0f, strokeWidthPx)));
        setStrokeColor(strokeColor);
    }

    /**
     * 收放动画参数（时长、动效开关、模糊）。折叠区与步骤内容各一份——
     * 模糊基准不同（6dp / 5dp），其余同档。下发到所有行，后续新建的行也用它。
     */
    public void setMotionParams(@NonNull ChainOfThoughtMotion.Params chainParams,
                                @NonNull ChainOfThoughtMotion.Params contentParams) {
        this.chainMotionParams = chainParams;
        this.contentMotionParams = contentParams;
        for (ChainOfThoughtStepRow row : rows.values()) {
            row.updateMotionParams(chainParams, contentParams);
        }
    }

    /** 时间线连线颜色与两处水波纹的底色。 */
    public void setColors(int lineColor, int stepRippleColor, int toggleRippleColor,
                          int toggleTextColor) {
        this.lineColor = lineColor;
        this.stepRippleColor = stepRippleColor;
        this.toggleRippleColor = toggleRippleColor;
        toggleLabel.setTextColor(toggleTextColor);
        for (ChainOfThoughtStepRow row : rows.values()) {
            applyRowChrome(row);
        }
        applyToggleRipple();
    }

    public void setToggleIconBinder(@Nullable ToggleIconBinder binder) {
        this.toggleIconBinder = binder;
        toggleIconSlot.removeAllViews();
        if (binder != null) {
            binder.bindToggleIcon(toggleIconSlot);
        }
    }

    public void setStepBinder(@Nullable StepBinder binder) {
        this.binder = binder;
    }

    public void setOnStepListener(@Nullable OnStepListener listener) {
        this.stepListener = listener;
    }

    // ------------------------------------------------------------------ 提交

    /**
     * 提交一批步骤 id。已有行原样复用（不重挂、不丢状态），新行插入到正确位次，
     * 消失的行释放移除。流式输出高频调用这里是安静的；折叠区开合才带动画。
     */
    public void submit(@NonNull List<String> ids, int collapsedVisibleCount, boolean animate) {
        model.submit(ids, collapsedVisibleCount, null);

        // 摘掉这轮没再出现的行
        List<String> removed = new ArrayList<>();
        for (String id : rows.keySet()) {
            if (!ids.contains(id)) {
                removed.add(id);
            }
        }
        for (String id : removed) {
            ChainOfThoughtStepRow row = rows.remove(id);
            if (row != null) {
                row.release();
                rowsBox.removeView(row);
            }
        }

        // 逐位次补齐：只 addView 缺的行，绝不挪已有行（挪动会把 ComposeView 从窗口摘下来）
        List<String> order = model.ids();
        for (int i = 0; i < order.size(); i++) {
            String id = order.get(i);
            ChainOfThoughtStepRow row = rows.get(id);
            if (row == null) {
                row = createRow(id, i);
                rows.put(id, row);
                rowsBox.addView(row, Math.min(i, rowsBox.getChildCount()),
                        new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        }

        applyLayout(animate);
    }

    @NonNull
    private ChainOfThoughtStepRow createRow(@NonNull String id, int index) {
        ChainOfThoughtStepRow row = new ChainOfThoughtStepRow(
                getContext(), id, chainMotionParams, contentMotionParams);
        row.setHost(new RowHost());
        applyRowChrome(row);
        if (binder != null) {
            row.attachHeader(binder.createHeader(id, index));
            row.setTapOnly(binder.isTapOnly(id, index));
            row.setHeaderClickable(binder.isHeaderClickable(id, index));
            if (binder.isExpandable(id, index)) {
                row.setContentFactory(() -> binder == null
                        ? null
                        : binder.createContent(id, indexOf(id)));
            }
            row.setExpanded(binder.initiallyExpanded(id, index), false);
        } else {
            row.setHeaderClickable(false);
        }
        // 新行按当前折叠区状态落位：折叠区收着的时候，早前步骤直接收进折叠区
        int position = indexOf(id);
        row.applyRowVisible(model.isVisibleIndex(position), false);
        return row;
    }

    private int indexOf(@NonNull String id) {
        return model.ids().indexOf(id);
    }

    private void applyRowChrome(@NonNull ChainOfThoughtStepRow row) {
        if (lineColor != INVALID_COLOR) {
            row.setLineColor(lineColor);
        }
        if (stepRippleColor != INVALID_COLOR) {
            row.setRippleColor(stepRippleColor);
        }
    }

    /**
     * 按当前模型重排可见性、连线与开关行。折叠区开合时这些旗标要立刻跟上
     * （Compose 版在展开那一拍就把 isFirst 翻过来了），动画只是高度跟着走。
     */
    private void applyLayout(boolean animate) {
        List<String> order = model.ids();
        int firstVisible = model.firstVisibleIndex();
        for (int i = 0; i < order.size(); i++) {
            ChainOfThoughtStepRow row = rows.get(order.get(i));
            if (row == null) {
                continue;
            }
            row.applyRowVisible(model.isVisibleIndex(i), animate);
            row.setLineFlags(i > firstVisible, i < order.size() - 1);
        }
        refreshToggle();
    }

    private void refreshToggle() {
        boolean canCollapse = model.canCollapse();
        toggleRow.setVisibility(canCollapse ? View.VISIBLE : View.GONE);
        if (!canCollapse) {
            return;
        }
        if (model.isChainExpanded()) {
            toggleLabel.setText(getContext().getString(R.string.chain_of_thought_collapse));
        } else {
            toggleLabel.setText(getContext().getString(
                    R.string.chain_of_thought_show_more_steps, model.hiddenCount()));
        }
        float targetRotation = model.isChainExpanded() ? 0f : 180f;
        if (chainMotionParams.animationsEnabled && toggleRow.isAttachedToWindow()
                && toggleIconSlot.getRotation() != targetRotation) {
            toggleIconSlot.animate()
                    .rotation(targetRotation)
                    .setDuration(chainMotionParams.durationMillis)
                    .start();
        } else {
            toggleIconSlot.setRotation(targetRotation);
        }
    }

    private void applyToggleRipple() {
        if (toggleRippleColor == INVALID_COLOR) {
            return;
        }
        GradientDrawable shape = new GradientDrawable();
        float density = getResources().getDisplayMetrics().density;
        shape.setCornerRadius(8 * density);
        shape.setColor(Color.TRANSPARENT);
        toggleRow.setBackground(new RippleDrawable(
                ColorStateList.valueOf(toggleRippleColor), shape, shape));
    }

    // ------------------------------------------------------------------ 状态

    /** 折叠区开关。用户点开关行走这里；桥接层也可以显式调。 */
    public void setChainExpanded(boolean value, boolean animate) {
        if (model.isChainExpanded() == value) {
            return;
        }
        model.setChainExpanded(value);
        applyLayout(animate);
    }

    public boolean isChainExpanded() {
        return model.isChainExpanded();
    }

    /** 桥接层推送步骤展开态（策略同步、三态翻译）。 */
    public void setStepExpanded(@NonNull String id, boolean expanded, boolean animate) {
        ChainOfThoughtStepRow row = rows.get(id);
        if (row == null || row.isExpanded() == expanded) {
            model.setExpanded(id, expanded);
            return;
        }
        model.setExpanded(id, expanded);
        row.setExpanded(expanded, animate);
    }

    /** 桥接层推送内容钉住态（思考段预览、工具输出开关）。值没变时是安静登记。 */
    public void setStepContentPinned(@NonNull String id, boolean pinned, boolean animate) {
        ChainOfThoughtStepRow row = rows.get(id);
        if (row == null || row.isContentPinned() == pinned) {
            model.setContentPinned(id, pinned);
            return;
        }
        model.setContentPinned(id, pinned);
        row.setContentPinned(pinned, animate);
    }

    public boolean isStepExpanded(@NonNull String id) {
        return model.isExpanded(id);
    }

    // ------------------------------------------------------------------ 回调

    private final class RowHost implements ChainOfThoughtStepRow.Host {
        @Override
        public void onStepToggle(@NonNull ChainOfThoughtStepRow row) {
            boolean next = !row.isExpanded();
            model.setExpanded(row.id, next);
            row.setExpanded(next, true);
            if (stepListener != null) {
                stepListener.onStepToggle(row.id, next);
            }
        }

        @Override
        public void onStepTap(@NonNull ChainOfThoughtStepRow row) {
            if (stepListener != null) {
                stepListener.onStepTap(row.id);
            }
        }
    }

    /**
     * 释放：停动画、摘内容、断监听、清登记。由桥接层在 AndroidView 的
     * {@code onRelease}（View 节点离开组合）时调用——临时 detach 不能清，
     * 否则重挂后行不会重建，卡片就成空壳了。
     */
    public void release() {
        for (ChainOfThoughtStepRow row : rows.values()) {
            row.release();
        }
        rows.clear();
        model.clear();
        toggleRow.setOnClickListener(null);
    }
}
