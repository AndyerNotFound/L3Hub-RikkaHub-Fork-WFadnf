package me.rerere.rikkahub.ui.views.chat;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * 收放动画器：一块内容在「高度 0 ↔ 自然高度」之间过渡，透明度与动态模糊走同一条时间线。
 *
 * <p>对齐 Compose 侧的 {@code MotionExpandCollapse}：
 *
 * <ul>
 *   <li>展开从顶边长出、收起往顶边收（LayoutParams.height 只改报告高度，内容贴顶裁切）；</li>
 *   <li>收起时内容已经在屏上，模糊从清晰推到最大；展开时内容从零长出来，
 *       起始一帧就糊满也看不见，随后落回清晰——两侧同一时长同一条曲线；</li>
 *   <li>动画播完把高度交还给 {@code WRAP_CONTENT}：流式追加不再被钉在动画值上。</li>
 * </ul>
 *
 * <p>模糊用预生成的 RenderEffect 阶梯（{@link #blurAt}），逐帧只取档不分配；
 * API 31 以下没有 RenderEffect，或用户关了动态模糊，都退化为纯高度 + 透明度。
 */
public final class ChainOfThoughtMotion {

    /** FastOutSlowInEasing 的 PathInterpolator 版：View 侧与 Compose 的 FastOutSlowIn 同形。 */
    private static final Interpolator SPATIAL = new PathInterpolator(0.4f, 0f, 0.2f, 1f);

    /** 模糊阶梯档数，与 rememberMotionBlurSteps 的默认档数一致。 */
    private static final int BLUR_STEPS = 8;

    /** 一次收放的全部参数；由宿主（卡片 / 步骤行）持有并下发。 */
    public static final class Params {
        public final int durationMillis;
        public final boolean animationsEnabled;
        public final boolean blurEnabled;
        public final float blurMaxPx;

        public Params(int durationMillis, boolean animationsEnabled, boolean blurEnabled, float blurMaxPx) {
            this.durationMillis = Math.max(1, durationMillis);
            this.animationsEnabled = animationsEnabled;
            this.blurEnabled = blurEnabled;
            this.blurMaxPx = Math.max(0f, blurMaxPx);
        }
    }

    /** 模糊阶梯缓存：key 是最大半径（px），值是 [null, 最糊…最浅] 的取档表。 */
    private static final Map<Float, RenderEffect[]> BLUR_LADDERS = new HashMap<>();

    private final View target;
    private Params params;
    private ValueAnimator animator;
    private boolean blurApplied;

    /** 逻辑上的可见态：动画目标，不等价于当前 View.VISIBLE。 */
    private boolean visible;

    ChainOfThoughtMotion(View target, Params params) {
        this.target = target;
        this.params = params;
        this.visible = target.getVisibility() == View.VISIBLE;
    }

    void updateParams(Params newParams) {
        this.params = newParams;
    }

    boolean isVisible() {
        return visible;
    }

    boolean isAnimating() {
        return animator != null;
    }

    /**
     * 把内容带到目标可见态。正在进行中的动画被打断后从当前高度接着走，
     * 不会先跳回端点再重来（与 Compose 侧被拦截后继续走的行为一致）。
     */
    void setVisible(boolean value, boolean animate) {
        setVisible(value, animate, null);
    }

    /**
     * 同上；{@code onEnd} 在「自然结束」（非打断）后回调一次，
     * 收起方用它把内容视图摘下来——收起途中内容还得在屏上。
     */
    void setVisible(boolean value, boolean animate, @Nullable Runnable onEnd) {
        // 已在目标端点就不动：折叠区开合会对常驻尾行反复下达「可见」，
        // 不做幂等的话每开合一次尾行都要从零重长一遍
        if (visible == value && isAtRest(value) && !isAnimating()) {
            if (onEnd != null) {
                onEnd.run();
            }
            return;
        }
        visible = value;
        cancel();
        int natural = measureNaturalHeight();
        if (!animate || !params.animationsEnabled || natural <= 0) {
            snapTo(value);
            if (onEnd != null) {
                onEnd.run();
            }
            return;
        }

        final ViewGroup.LayoutParams lp = layoutParamsOf(target);
        int current = lp.height;
        // 当前高度可能是 WRAP_CONTENT / MATCH_PARENT（还没被动画过）或上一次动画的残留值
        int startHeight = value
                ? clampHeight(current, 0, natural)
                : (isReportedHeight(current) ? clampHeight(current, 0, natural) : natural);
        int endHeight = value ? natural : 0;
        if (startHeight == endHeight) {
            snapTo(value);
            if (onEnd != null) {
                onEnd.run();
            }
            return;
        }

        target.setVisibility(View.VISIBLE);
        // 透明度也从当前值接续：中断续走时两条线（高度、透明度）都不跳变
        final float startAlpha = target.getAlpha();
        final float endAlpha = value ? 1f : 0f;

        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(params.durationMillis);
        animator.setInterpolator(SPATIAL);
        final int start = startHeight;
        final int end = endHeight;
        animator.addUpdateListener(animation -> {
            float progress = (float) animation.getAnimatedValue();
            int height = Math.round(start + (end - start) * progress);
            float alpha = startAlpha + (endAlpha - startAlpha) * progress;
            applyVisual(height, alpha);
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled = false;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                animator = null;
                if (cancelled) {
                    return; // 打断交给下一次 setVisible 接手，不落端点
                }
                if (visible) {
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    target.setAlpha(1f);
                    setBlur(0f);
                } else {
                    lp.height = 0;
                    target.setAlpha(0f);
                    target.setVisibility(View.GONE);
                    setBlur(0f);
                }
                target.requestLayout();
                if (onEnd != null) {
                    onEnd.run();
                }
            }
        });
        animator.start();
    }

    /** 停掉动画并直接落到端点。 */
    void snapTo(boolean value) {
        cancel();
        visible = value;
        ViewGroup.LayoutParams lp = layoutParamsOf(target);
        if (value) {
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            target.setAlpha(1f);
            if (target.getVisibility() != View.VISIBLE) {
                target.setVisibility(View.VISIBLE);
            }
        } else {
            lp.height = 0;
            target.setAlpha(0f);
            target.setVisibility(View.GONE);
        }
        setBlur(0f);
        target.requestLayout();
    }

    void cancel() {
        if (animator != null) {
            animator.cancel(); // onAnimationEnd 里已把 animator 置空
            animator = null;
        }
    }

    /** 按当前高度与透明度落帧；模糊量取透明度的补，两侧方向自动对齐。 */
    private void applyVisual(int height, float alpha) {
        ViewGroup.LayoutParams lp = layoutParamsOf(target);
        if (lp.height != height) {
            lp.height = height;
            target.requestLayout();
        }
        float clamped = Math.max(0f, Math.min(1f, alpha));
        target.setAlpha(clamped);
        setBlur(1f - clamped);
    }

    private void setBlur(float amount) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return;
        }
        RenderEffect effect = null;
        if (params.blurEnabled && params.blurMaxPx > 0f && amount > 0f) {
            effect = blurAt(amount, params.blurMaxPx);
        }
        if (effect != null || blurApplied) {
            target.setRenderEffect(effect);
        }
        blurApplied = effect != null;
    }

    /** 量一次自然高度（放开高度限制）。 */
    private int measureNaturalHeight() {
        int width = target.getWidth();
        if (width <= 0) {
            // 父容器可能还没挂上，也可能不是 ViewGroup（理论上不会，但强转崩过就别赌）
            ViewParent rawParent = target.getParent();
            ViewGroup parent = rawParent instanceof ViewGroup ? (ViewGroup) rawParent : null;
            if (parent != null && parent.getWidth() > 0) {
                width = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
            } else {
                width = target.getResources().getDisplayMetrics().widthPixels;
            }
        }
        target.measure(
                View.MeasureSpec.makeMeasureSpec(Math.max(1, width), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        );
        return target.getMeasuredHeight();
    }

    /**
     * 取这个 View 的 LayoutParams；没有就造一份挂上去。
     *
     * <p>为什么可能没有：这些内容视图是运行时 new 出来再 addView 的，
     * 而 AndroidViewHolder 在 {@code onAttachedToWindow} 里就会跑一次更新 ——
     * 那一刻 View 可能还没被父容器接管，{@code getLayoutParams()} 返回 null。
     * 直接读 {@code lp.height} 就是线上那颗
     * {@code NullPointerException: Attempt to read from field 'int ViewGroup$LayoutParams.height' on a null object reference}。
     *
     * <p>造出来的是 {@code WRAP_CONTENT}：还没被动画碰过的视图本来就该是自适应高度，
     * 挂上去之后父容器的下一次布局会正常接管它。
     */
    @NonNull
    private static ViewGroup.LayoutParams layoutParamsOf(@NonNull View target) {
        ViewGroup.LayoutParams lp = target.getLayoutParams();
        if (lp != null) {
            return lp;
        }
        lp = new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        target.setLayoutParams(lp);
        return lp;
    }

    private static boolean isReportedHeight(int height) {
        return height >= 0; // WRAP_CONTENT(-2) / MATCH_PARENT(-1) 不算已报告的数值高度
    }

    /** 是否已经稳稳落在目标端点（没有动画值残留）。 */
    private boolean isAtRest(boolean value) {
        ViewGroup.LayoutParams lp = target.getLayoutParams();
        // 还没挂进父容器时没有 LayoutParams —— 那就是「不在静止态」，
        // 让调用方照常走一次 setVisible，别在这里判成已就位
        if (lp == null) {
            return false;
        }
        if (value) {
            return target.getVisibility() == View.VISIBLE && !isReportedHeight(lp.height);
        }
        return target.getVisibility() == View.GONE && lp.height == 0;
    }

    private static int clampHeight(int height, int min, int max) {
        if (!isReportedHeight(height)) {
            return min;
        }
        return Math.max(min, Math.min(max, height));
    }

    /**
     * 取模糊阶梯里最近的一档；amount=0 返回 null（不糊）。
     * 与 rememberMotionBlurSteps 同一构造：amount=0 是空档，其余按最大半径均分。
     */
    private static RenderEffect blurAt(float amount, float maxPx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || maxPx <= 0f) {
            return null;
        }
        RenderEffect[] ladder = BLUR_LADDERS.get(maxPx);
        if (ladder == null) {
            if (BLUR_LADDERS.size() >= 16) {
                BLUR_LADDERS.clear();
            }
            ladder = new RenderEffect[BLUR_STEPS + 1];
            ladder[0] = null;
            for (int i = 1; i <= BLUR_STEPS; i++) {
                float radius = maxPx * i / (float) BLUR_STEPS;
                ladder[i] = RenderEffect
                        .createBlurEffect(radius, radius, Shader.TileMode.DECAL);
            }
            BLUR_LADDERS.put(maxPx, ladder);
        }
        float clamped = Math.max(0f, Math.min(1f, amount));
        return ladder[Math.round(clamped * BLUR_STEPS)];
    }
}
