package me.rerere.rikkahub.ui.views.chat;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.compose.ui.platform.AbstractComposeView;

/**
 * 思维链卡片的单个步骤行。
 *
 * <p>结构（自上而下）：
 *
 * <pre>
 * StepRow（本类，折叠包裹：折叠区收放时整行高度到 0，动画器在本层）
 * └ rowBody（垂直 LinearLayout，时间线连线画在子 View 背后）
 *    ├ headerSlot（头部槽：调用方塞进来的头部单元，竖向 8dp 内边距 + 圆角水波纹）
 *    └ contentWrap（内容收放：高度 0↔自然高度，透明度与模糊走同一条时间线）
 *       └ contentBox（start 32 / top 4 / bottom 8 的缩进，对齐 label 文字）
 *          └ 调用方按需创建的内容视图（一般是 ComposeView）
 * </pre>
 *
 * <p>头部点击分两种去向：默认在本层切换内容展开；{@link #setTapOnly} 打开后
 * 只向宿主上报（工具卡「打开详情」、思考段的运行中三态），内容可见性
 * 完全由桥接层用 {@link #setContentPinned}/{@link #setExpanded} 推。
 *
 * <p>这颗类修的是线上那颗「折叠区展开后早前步骤展不开」：行实例按步骤 id 复用，
 * 展开态存在行上而不是组合里——折叠区收了再开，行还是同一批 View，
 * 点击监听与展开态原样都在，内容照常收放。
 */
final class ChainOfThoughtStepRow extends FrameLayout {

    /** 头部点击的去向由宿主（卡片）转给桥接层。 */
    interface Host {
        /** 自收放步骤的头部被点了：卡片翻展开态。 */
        void onStepToggle(@NonNull ChainOfThoughtStepRow row);

        /** 点击走自定义语义（工具详情、思考段三态）的步骤被点了。 */
        void onStepTap(@NonNull ChainOfThoughtStepRow row);
    }

    /** 内容视图的懒创建。第一次展开才调；收起动画播完视图整个移除并释放。 */
    interface ContentFactory {
        @Nullable
        View createContent();
    }

    final String id;

    private final LinearLayout rowBody;
    private final FrameLayout headerSlot;
    private final FrameLayout contentWrap;
    private final FrameLayout contentBox;

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final ChainOfThoughtMotion rowMotion;

    @Nullable
    private ChainOfThoughtMotion contentMotion;

    @Nullable
    private ContentFactory contentFactory;
    @Nullable
    private View contentView;
    /** 收起动画播完后要摘内容视图：挂在动画结束回调上。 */
    private boolean pendingContentRemoval = false;

    private boolean expanded = false;
    private boolean contentPinned = false;
    /** 头部点击只上报不切换。 */
    private boolean tapOnly = false;

    private boolean showAboveLine = true;
    private boolean showBelowLine = true;

    private final float nodeGapPx;

    @Nullable
    private Host host;

    ChainOfThoughtStepRow(@NonNull Context context, @NonNull String id,
                          @NonNull ChainOfThoughtMotion.Params chainParams,
                          @NonNull ChainOfThoughtMotion.Params contentParams) {
        super(context);
        this.id = id;

        float density = context.getResources().getDisplayMetrics().density;
        nodeGapPx = 10 * density;

        linePaint.setStrokeWidth(Math.max(1f, density));
        linePaint.setStrokeCap(Paint.Cap.ROUND);

        setClipChildren(true);

        rowBody = new LinearLayout(context);
        rowBody.setOrientation(LinearLayout.VERTICAL);
        addView(rowBody, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        headerSlot = new FrameLayout(context);
        int vertical = Math.round(8 * density);
        headerSlot.setPadding(0, vertical, 0, vertical);
        headerSlot.setClickable(true);
        headerSlot.setFocusable(true);
        headerSlot.setOnClickListener(v -> {
            if (host == null) {
                return;
            }
            if (tapOnly) {
                host.onStepTap(this);
            } else {
                host.onStepToggle(this);
            }
        });
        rowBody.addView(headerSlot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        contentWrap = new FrameLayout(context);
        contentWrap.setClipChildren(true);
        contentWrap.setVisibility(View.GONE);
        rowBody.addView(contentWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));

        contentBox = new FrameLayout(context);
        contentBox.setPadding(
                Math.round(32 * density),
                Math.round(4 * density),
                0,
                Math.round(8 * density));
        contentWrap.addView(contentBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 两个动画器各拿一份参数：折叠区与内容收放同档同曲线，模糊基准不同（6dp / 5dp）
        rowMotion = new ChainOfThoughtMotion(this, chainParams);
        contentMotion = new ChainOfThoughtMotion(contentWrap, contentParams);
    }

    /** 动效参数变化（档位、模糊开关）时由卡片统一下发。 */
    void updateMotionParams(@NonNull ChainOfThoughtMotion.Params chainParams,
                            @NonNull ChainOfThoughtMotion.Params contentParams) {
        rowMotion.updateParams(chainParams);
        if (contentMotion != null) {
            contentMotion.updateParams(contentParams);
        }
    }

    void setHost(@Nullable Host host) {
        this.host = host;
    }

    /** 头部单元（调用方构建，一般是 ComposeView）挂进头部槽。 */
    void attachHeader(@NonNull View header) {
        headerSlot.removeAllViews();
        if (header.getParent() instanceof ViewGroup) {
            ((ViewGroup) header.getParent()).removeView(header);
        }
        headerSlot.addView(header, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    void setContentFactory(@Nullable ContentFactory factory) {
        if (contentFactory == factory) {
            return;
        }
        contentFactory = factory;
        if (factory == null) {
            removeContentView();
        }
        refreshContent(false);
    }

    /** 头部点击是否只上报不切换（工具详情、思考段运行中三态）。 */
    void setTapOnly(boolean tapOnly) {
        this.tapOnly = tapOnly;
    }

    /** 头部槽是否可点：有内容或者有自定义语义的步骤才接收点击。 */
    void setHeaderClickable(boolean clickable) {
        headerSlot.setClickable(clickable);
        headerSlot.setFocusable(clickable);
    }

    /** 时间线连线颜色（outlineVariant）。 */
    void setLineColor(int color) {
        if (linePaint.getColor() != color) {
            linePaint.setColor(color);
            invalidate();
        }
    }

    /** 头部槽的圆角水波纹底（onSurface 的状态层色）。 */
    void setRippleColor(int color) {
        GradientDrawable shape = new GradientDrawable();
        float density = getResources().getDisplayMetrics().density;
        shape.setCornerRadius(8 * density);
        shape.setColor(Color.TRANSPARENT);
        RippleDrawable ripple = new RippleDrawable(
                ColorStateList.valueOf(color), shape, shape);
        headerSlot.setBackground(ripple);
    }

    /**
     * 连线旗标：上方是否接上一行、下方是否接下一行。
     * 折叠区收起时，第一条可见行上方不画线（与 Compose 版 isFirst 语义一致）。
     */
    void setLineFlags(boolean above, boolean below) {
        if (showAboveLine != above || showBelowLine != below) {
            showAboveLine = above;
            showBelowLine = below;
            invalidate();
        }
    }

    /** 折叠区对本行的可见性（整行高度收放）。 */
    void applyRowVisible(boolean visible, boolean animate) {
        rowMotion.setVisible(visible, animate);
    }

    boolean isRowVisible() {
        return rowMotion.isVisible();
    }

    /** 展开态：自收放步骤由卡片翻转；受控步骤由桥接层推送同步指示器与内容。 */
    void setExpanded(boolean value, boolean animate) {
        expanded = value;
        refreshContent(animate);
    }

    boolean isExpanded() {
        return expanded;
    }

    /** 策略钉住的内容可见性（思考段预览、工具输出开关）。与展开态取或。 */
    void setContentPinned(boolean value, boolean animate) {
        contentPinned = value;
        refreshContent(animate);
    }

    boolean isContentPinned() {
        return contentPinned;
    }

    private void refreshContent(boolean animate) {
        if (contentMotion == null) {
            return;
        }
        boolean visible = (expanded || contentPinned) && contentFactory != null;
        if (visible) {
            pendingContentRemoval = false;
            ensureContentView();
            if (contentView == null) {
                return; // 工厂没给出内容（不该发生），不摆空壳
            }
            if (contentWrap.getVisibility() != View.VISIBLE
                    || !isReportedHeight(reportedHeight(contentWrap))
                    || reportedHeight(contentWrap) == 0) {
                contentMotion.setVisible(true, animate);
            }
        } else if (contentWrap.getVisibility() == View.VISIBLE
                || isReportedHeight(reportedHeight(contentWrap))) {
            // 先播收起，动画结束再摘视图：收起途中内容还得在屏上
            pendingContentRemoval = true;
            contentMotion.setVisible(false, animate, this::removeContentViewIfHidden);
        } else {
            removeContentViewIfHidden();
        }
    }

    /**
     * 这个 View 当前报告的高度；没有 LayoutParams 时按 {@code WRAP_CONTENT} 算。
     *
     * <p>为什么可能没有：内容视图是运行时 addView 进来的，而 AndroidViewHolder 在
     * {@code onAttachedToWindow} 里就会跑一次更新 —— 那一刻 View 可能还没被父容器接管，
     * {@code getLayoutParams()} 返回 null，直接读 {@code .height} 就是线上那颗空指针。
     * 当成 WRAP_CONTENT 正好符合「还没被动画钉住」这个事实。
     */
    private static int reportedHeight(@NonNull View view) {
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        return lp != null ? lp.height : ViewGroup.LayoutParams.WRAP_CONTENT;
    }

    private void removeContentViewIfHidden() {
        boolean visible = (expanded || contentPinned) && contentFactory != null;
        if (!visible) {
            removeContentView();
        }
    }

    private void ensureContentView() {
        if (contentView != null || contentFactory == null) {
            return;
        }
        View created = contentFactory.createContent();
        if (created == null) {
            return;
        }
        contentView = created;
        if (created.getParent() instanceof ViewGroup) {
            ((ViewGroup) created.getParent()).removeView(created);
        }
        contentBox.addView(created, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void removeContentView() {
        pendingContentRemoval = false;
        if (contentView != null) {
            contentBox.removeView(contentView);
            if (contentView instanceof AbstractComposeView) {
                // Compose 内容随收起释放，展开那一下重新组合；
                // 与 Compose 版 AnimatedVisibility 摘除内容的行为对等
                ((AbstractComposeView) contentView).disposeComposition();
            }
            contentView = null;
        }
        if (contentMotion != null) {
            contentMotion.cancel();
            contentMotion.snapTo(false);
        }
    }

    private static boolean isReportedHeight(int height) {
        return height >= 0; // WRAP_CONTENT(-2) / MATCH_PARENT(-1) 不算已报告的数值高度
    }

    /** 连线画在子 View 背后：先画线再交给孩子。 */
    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        float x = 12 * getResources().getDisplayMetrics().density;
        float nodeCenter = headerSlot.getHeight() / 2f;
        if (nodeCenter > 0 && getHeight() > 0) {
            if (showAboveLine) {
                canvas.drawLine(x, 0f, x, Math.max(0f, nodeCenter - nodeGapPx), linePaint);
            }
            if (showBelowLine) {
                canvas.drawLine(x, nodeCenter + nodeGapPx, x, getHeight(), linePaint);
            }
        }
        super.dispatchDraw(canvas);
    }

    /** 释放：停动画、摘内容、断监听。行被丢弃时由卡片调用。 */
    void release() {
        rowMotion.cancel();
        if (contentMotion != null) {
            contentMotion.cancel();
        }
        removeContentView();
        headerSlot.setOnClickListener(null);
        host = null;
    }
}
