package me.rerere.rikkahub.ui.views.chat;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.RippleDrawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.dynamicanimation.animation.SpringForce;

import com.google.android.material.shape.ClampedCornerSize;
import com.google.android.material.shape.CornerFamily;
import com.google.android.material.shape.CornerSize;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.google.android.material.shape.StateListCornerSize;
import com.google.android.material.shape.StateListShapeAppearanceModel;

/**
 * 用户消息气泡：Material 的「可拼接 button」形态 + 按压反馈 + 圆角弹簧形变。
 *
 * <p>形态由 {@link UserBubbleShape} 解出的四角半径决定（圆角 / 尖角按单条、多条首中尾分配），
 * 用 {@link MaterialShapeDrawable} 逐角画出来。给这颗 drawable 挂一份
 * {@link StateListShapeAppearanceModel}（默认 = 静止形、{@code state_pressed} = 按下形），
 * 再挂一支 {@link SpringForce} 圆角弹簧——这正是 {@code MaterialButton} 内部按下「挤压」用的
 * 那套机制：View 的 pressed 态一变，drawable 的 {@code onStateChange} 就把圆角用弹簧弹到按下形，
 * 松手再弹回。尖角在两种形态里半径相同，所以接缝不动、只有圆角在收。
 *
 * <p>按压反馈靠前景 {@link RippleDrawable}（等形状的 {@link MaterialShapeDrawable} 当遮罩，
 * 水波纹只落在气泡形状里）；正文不经过形状裁剪层，和 Compose 版把 ripple 单独 clip 的做法一致。
 *
 * <p>气泡里只有一个子 View：由 Kotlin 桥塞进来的 {@code ComposeView}（正文、附件、OCR 卡照旧用
 * Compose 渲染）。本类只管外壳的形状与手感，不碰内容。
 */
public final class UserMessageBubbleView extends FrameLayout {

    private final MaterialShapeDrawable bubbleDrawable = new MaterialShapeDrawable();
    private final MaterialShapeDrawable rippleMask = new MaterialShapeDrawable();
    private final int touchSlop;

    private RippleDrawable rippleForeground;

    /** 与 {@code MaterialButton} 同一套手感：中刚度、低阻尼，按下去带一点回弹。 */
    private final SpringForce cornerSpring = new SpringForce()
            .setDampingRatio(SpringForce.DAMPING_RATIO_LOW_BOUNCY)
            .setStiffness(SpringForce.STIFFNESS_MEDIUM);

    private int bubbleColor = Color.LTGRAY;
    private int rippleColor = 0x1F000000;

    private boolean joinedToPrevious;
    private boolean joinedToNext;
    private boolean interactive = true;
    private boolean cut;
    private float cornerScale = 1f;

    public UserMessageBubbleView(@NonNull Context context) {
        this(context, null);
    }

    public UserMessageBubbleView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(true);
        setFocusable(true);
        bubbleDrawable.setFillColor(ColorStateList.valueOf(bubbleColor));
        rippleMask.setFillColor(ColorStateList.valueOf(Color.WHITE));
        setBackground(bubbleDrawable);
        rebuild();
    }

    /**
     * 交给 Kotlin 桥每轮设置：颜色、拼接位置、是否可交互、圆角风格与缩放。
     *
     * @param bubbleColor 气泡底色（已含 bubbleOpacity 的 ARGB）
     * @param rippleColor 水波纹颜色（含 alpha）
     * @param joinedToPrevious 与上一条同角色消息相邻（本气泡是「多条·中/尾」）
     * @param joinedToNext 与下一条同角色消息相邻（本气泡是「多条·首/中」）
     * @param interactive 是否有点按 / 长按（决定要不要挂按下形变与水波纹）
     * @param cut true = {@code CornerStyle.CUT} 切角，false = 圆角
     * @param cornerScale 全局圆角缩放（{@code LocalCornerScale}）
     */
    public void setAppearance(
            int bubbleColor,
            int rippleColor,
            boolean joinedToPrevious,
            boolean joinedToNext,
            boolean interactive,
            boolean cut,
            float cornerScale) {
        float safeScale = Float.isNaN(cornerScale) || Float.isInfinite(cornerScale)
                ? 1f : Math.max(0f, cornerScale);
        boolean shapeChanged = this.joinedToPrevious != joinedToPrevious
                || this.joinedToNext != joinedToNext
                || this.interactive != interactive
                || this.cut != cut
                || Float.compare(this.cornerScale, safeScale) != 0;
        boolean fillChanged = this.bubbleColor != bubbleColor;
        boolean rippleChanged = this.rippleColor != rippleColor;
        this.bubbleColor = bubbleColor;
        this.rippleColor = rippleColor;
        this.joinedToPrevious = joinedToPrevious;
        this.joinedToNext = joinedToNext;
        this.interactive = interactive;
        this.cut = cut;
        this.cornerScale = safeScale;
        if (fillChanged) {
            bubbleDrawable.setFillColor(ColorStateList.valueOf(bubbleColor));
        }
        if (shapeChanged) {
            rebuild();
        } else if (rippleChanged && rippleForeground != null) {
            rippleForeground.setColor(ColorStateList.valueOf(rippleColor));
        }
    }

    /** 挂正文。桥只会在 factory 里调一次，之后内容靠自身 Compose 重组刷新。 */
    public void setContent(@NonNull View content) {
        removeAllViews();
        addView(content, new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** 子内容可独立点击：只镜像按压反馈，不拦截附件、链接或展开按钮的事件。 */
    @Override
    public boolean dispatchTouchEvent(@NonNull MotionEvent event) {
        if (interactive && isEnabled()) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    drawableHotspotChanged(event.getX(), event.getY());
                    setPressed(true);
                    break;
                case MotionEvent.ACTION_MOVE:
                    // 不因气泡内的轻微移位掐掉长按；列表滚动仍由 ACTION_CANCEL 取消。
                    if (event.getX() < -touchSlop || event.getX() >= getWidth() + touchSlop
                            || event.getY() < -touchSlop
                            || event.getY() >= getHeight() + touchSlop) {
                        setPressed(false);
                    }
                    break;
                default:
                    break;
            }
        }
        boolean handled = super.dispatchTouchEvent(event);
        if (!handled || event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            setPressed(false);
        }
        return handled;
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        if (rippleMask != null) {
            // 显式同步，避免依赖平台是否将 foreground 的 pressed 态传给 mask。
            rippleMask.setState(getDrawableState());
        }
    }

    @Override
    public void onRtlPropertiesChanged(int layoutDirection) {
        super.onRtlPropertiesChanged(layoutDirection);
        // View 构造时也可能回调，此时字段尚未初始化。
        if (bubbleDrawable != null && rippleMask != null) {
            rebuild();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        setPressed(false);
        if (rippleForeground != null) {
            rippleForeground.jumpToCurrentState();
        }
        super.onDetachedFromWindow();
    }

    /**
     * 重算形状。两个受限 API（{@code setShapeAppearance} / {@code setCornerSpringForce}）是
     * MaterialButton 内部按下形变用的同一套，包内已有多处在 {@code @SuppressLint("RestrictedApi")}
     * 下这么接；这里同样处理，避免把整套材质按钮复制一遍。
     */
    @SuppressLint("RestrictedApi")
    private void rebuild() {
        float density = getResources().getDisplayMetrics().density;
        boolean[] sharp = UserBubbleShape.sharpCorners(joinedToPrevious, joinedToNext);

        float[] restingDp = UserBubbleShape.restingRadiusDp(
                sharp, UserBubbleShape.ROUND_RADIUS_DP, UserBubbleShape.SHARP_RADIUS_DP);
        float[] pressedDp = UserBubbleShape.pressedRadiusDp(
                sharp, UserBubbleShape.ROUND_RADIUS_DP, UserBubbleShape.SHARP_RADIUS_DP);
        scale(restingDp, cornerScale);
        scale(pressedDp, cornerScale);

        ShapeAppearanceModel resting = buildModel(restingDp, density);
        ShapeAppearanceModel pressed = buildModel(pressedDp, density);

        setClickable(interactive);
        setFocusable(interactive);
        if (interactive) {
            // Builder(resting) 已在首位加入 wildcard，不能再追加 pressed shape。
            // 使用 Material 原生的逐角 stateful size 覆盖，仍由 drawable 的圆角弹簧驱动。
            StateListShapeAppearanceModel stateful =
                    new StateListShapeAppearanceModel.Builder(resting)
                            .setCornerSizeOverride(new PressedCornerSize(
                                    resting.getTopLeftCornerSize(), pressed.getTopLeftCornerSize()),
                                    ShapeAppearanceModel.CORNER_TOP_LEFT)
                            .setCornerSizeOverride(new PressedCornerSize(
                                    resting.getTopRightCornerSize(), pressed.getTopRightCornerSize()),
                                    ShapeAppearanceModel.CORNER_TOP_RIGHT)
                            .setCornerSizeOverride(new PressedCornerSize(
                                    resting.getBottomRightCornerSize(), pressed.getBottomRightCornerSize()),
                                    ShapeAppearanceModel.CORNER_BOTTOM_RIGHT)
                            .setCornerSizeOverride(new PressedCornerSize(
                                    resting.getBottomLeftCornerSize(), pressed.getBottomLeftCornerSize()),
                                    ShapeAppearanceModel.CORNER_BOTTOM_LEFT)
                            .build();
            applyShape(bubbleDrawable, resting, stateful);
            applyShape(rippleMask, resting, stateful);
            updateRipple();
        } else {
            setPressed(false);
            setLongClickable(false);
            bubbleDrawable.setShapeAppearanceModel(resting);
            rippleMask.setShapeAppearanceModel(resting);
            if (rippleForeground != null) {
                rippleForeground.jumpToCurrentState();
            }
            setForeground(null);
            rippleForeground = null;
        }
        refreshDrawableState();
        invalidate();
    }

    @SuppressLint("RestrictedApi")
    private void applyShape(
            MaterialShapeDrawable drawable,
            ShapeAppearanceModel resting,
            @Nullable StateListShapeAppearanceModel stateful) {
        drawable.setShapeAppearanceModel(resting);
        if (stateful != null && stateful.isStateful()) {
            drawable.setShapeAppearance(stateful);
            drawable.setCornerSpringForce(cornerSpring);
        }
    }

    /** 遮罩与底色共享状态形状及弹簧参数，拼接态、风格或按压改变时同步更新。 */
    private void updateRipple() {
        if (rippleForeground == null) {
            rippleForeground = new RippleDrawable(
                    ColorStateList.valueOf(rippleColor), null, rippleMask);
            setForeground(rippleForeground);
        } else {
            rippleForeground.setColor(ColorStateList.valueOf(rippleColor));
        }
    }

    private static void scale(float[] values, float factor) {
        if (factor == 1f) return;
        for (int i = 0; i < values.length; i++) {
            values[i] *= factor;
        }
    }

    /**
     * 逐角造形状。角位沿用 {@link UserBubbleShape} 的 start / end 命名；RTL 时左右镜像，
     * 和 Compose 的 {@code topStart/topEnd} 行为对齐。
     */
    @SuppressLint("RestrictedApi")
    private ShapeAppearanceModel buildModel(float[] radiusDp, float density) {
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        int topStart = rtl ? UserBubbleShape.TOP_END : UserBubbleShape.TOP_START;
        int topEnd = rtl ? UserBubbleShape.TOP_START : UserBubbleShape.TOP_END;
        int bottomStart = rtl ? UserBubbleShape.BOTTOM_END : UserBubbleShape.BOTTOM_START;
        int bottomEnd = rtl ? UserBubbleShape.BOTTOM_START : UserBubbleShape.BOTTOM_END;

        int family = cut ? CornerFamily.CUT : CornerFamily.ROUNDED;
        return new ShapeAppearanceModel.Builder()
                .setTopLeftCorner(family, new ClampedCornerSize(radiusDp[topStart] * density))
                .setTopRightCorner(family, new ClampedCornerSize(radiusDp[topEnd] * density))
                .setBottomRightCorner(family, new ClampedCornerSize(radiusDp[bottomEnd] * density))
                .setBottomLeftCorner(family, new ClampedCornerSize(radiusDp[bottomStart] * density))
                .build();
    }

    /** 两态角尺寸；不依赖 XML，避免 wildcard 抢先匹配 pressed。 */
    @SuppressLint("RestrictedApi")
    private static final class PressedCornerSize extends StateListCornerSize {
        private final CornerSize resting;
        private final CornerSize pressed;

        PressedCornerSize(CornerSize resting, CornerSize pressed) {
            this.resting = resting;
            this.pressed = pressed;
        }

        @Override
        public boolean isStateful() {
            return !resting.equals(pressed);
        }

        @NonNull
        @Override
        public CornerSize getDefaultCornerSize() {
            return resting;
        }

        @NonNull
        @Override
        public CornerSize getCornerSizeForState(@NonNull int[] stateSet) {
            for (int state : stateSet) {
                if (state == android.R.attr.state_pressed) return pressed;
            }
            return resting;
        }

        @NonNull
        @Override
        public StateListCornerSize withTransformedCornerSizes(
                @NonNull ShapeAppearanceModel.CornerSizeUnaryOperator op) {
            return new PressedCornerSize(op.apply(resting), op.apply(pressed));
        }
    }
}
