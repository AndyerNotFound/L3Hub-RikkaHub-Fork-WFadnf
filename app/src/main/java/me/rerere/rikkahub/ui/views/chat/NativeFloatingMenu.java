package me.rerere.rikkahub.ui.views.chat;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.OnBackPressedDispatcherOwner;
import androidx.activity.ViewTreeOnBackPressedDispatcherOwner;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.transition.Transition;
import androidx.transition.TransitionListenerAdapter;
import androidx.transition.TransitionManager;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.transition.MaterialContainerTransform;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import me.rerere.rikkahub.R;

/**
 * Chat shortcuts. The card is attached above Compose in the same window so the Material
 * transition can draw the actual FAB and card, not a rectangle standing in for the button.
 */
public final class NativeFloatingMenu extends FrameLayout {

    private enum Phase { PLACING, OPENING, OPEN, CLOSING }

    private static final int[][] RIPPLE_STATES = {
        {android.R.attr.state_pressed, android.R.attr.state_enabled},
        {android.R.attr.state_focused, android.R.attr.state_enabled},
        {android.R.attr.state_hovered, android.R.attr.state_enabled},
        {android.R.attr.state_enabled}
    };

    private final FloatingActionButton button;
    private final NativeSelectMenu rows;
    private final int defaultButtonSize;
    private final int defaultIconSize;
    @Nullable private final ColorStateList defaultRipple;
    @Nullable private NativeChatTheme theme;
    @Nullable private OpenMenu openMenu;
    private List<String> labels = Collections.emptyList();
    private List<?> itemKeys = Collections.emptyList();
    private float scale = 1f;
    private boolean visible = true;
    private boolean animationsEnabled = true;
    private int durationMillis = 300;

    public NativeFloatingMenu(@NonNull Context context) {
        super(context);
        // 只活在 Scaffold 的悬浮按钮槽里：收缩到按钮本身，让 Scaffold 的
        // 16dp 端边距按标准算法落位（match_parent 会被算成负偏移）。
        setLayoutParams(new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        setClipChildren(false);
        setClipToPadding(false);
        LayoutInflater.from(context).inflate(R.layout.l3_native_floating_menu, this, true);
        button = findViewById(R.id.l3_native_floating_menu_button);
        // 尺寸基准来自布局里的 Small 样式（40dp 容器 / 24dp 图标，M3 Expressive
        // md.comp.fab.small）；fallback 只是样式链失效时的兜底。
        int customSize = button.getCustomSize();
        defaultButtonSize = customSize > 0 ? customSize : dp(40);
        int iconSize = button.getDrawable() != null
                ? button.getDrawable().getIntrinsicWidth() : 0;
        defaultIconSize = iconSize > 0 ? iconSize : dp(24);
        defaultRipple = button.getRippleColorStateList();
        rows = new NativeSelectMenu(context);
        button.setOnClickListener(v -> open());
    }

    public void setItems(@NonNull List<String> labels, @NonNull List<?> itemKeys,
            @NonNull List<Runnable> actions, @NonNull NativeSelectMenu.IconBinder icons) {
        if (labels.size() != actions.size() || labels.size() != itemKeys.size()) {
            throw new IllegalArgumentException("Shortcut labels, keys and actions must match");
        }
        boolean rebuild = !this.labels.equals(labels) || !this.itemKeys.equals(itemKeys);
        if (rebuild) dismiss();
        this.labels = Collections.unmodifiableList(new ArrayList<>(labels));
        this.itemKeys = Collections.unmodifiableList(new ArrayList<>(itemKeys));
        if (rebuild) {
            rows.clearItems();
            for (int i = 0; i < labels.size(); i++) {
                rows.addItem(labels.get(i), null, false, actions.get(i));
            }
        }
        rows.setIconBinder(icons);
    }

    public void clearItems() {
        dismiss();
        labels = Collections.emptyList();
        itemKeys = Collections.emptyList();
        rows.clearItems();
        rows.setIconBinder(null);
    }

    public void setTheme(@NonNull NativeChatTheme theme) {
        if (this.theme == theme) return;
        dismiss();
        this.theme = theme;
        rows.setTheme(theme);
        // Use the same color roles as the official Expressive style, from the active app palette.
        button.setBackgroundTintList(ColorStateList.valueOf(theme.primaryContainer));
        button.setImageTintList(ColorStateList.valueOf(theme.onPrimaryContainer));
        if (defaultRipple != null) {
            int[] colors = new int[RIPPLE_STATES.length];
            for (int i = 0; i < colors.length; i++) {
                int alpha = Color.alpha(defaultRipple.getColorForState(
                        RIPPLE_STATES[i], defaultRipple.getDefaultColor()));
                colors[i] = (theme.onPrimaryContainer & 0x00ffffff) | (alpha << 24);
            }
            button.setRippleColor(new ColorStateList(RIPPLE_STATES, colors));
        }
    }

    public void setMotion(boolean enabled, int durationMillis) {
        animationsEnabled = enabled;
        this.durationMillis = Math.max(1, durationMillis);
    }

    public void setScale(float value) {
        float next = Float.isNaN(value) ? 1f : Math.max(0.8f, Math.min(1.4f, value));
        if (Math.abs(next - scale) < 0.001f) return;
        dismiss();
        scale = next;
        button.setCustomSize(Math.round(defaultButtonSize * scale));
        button.setMaxImageSize(Math.round(defaultIconSize * scale));
    }

    public void setVisible(boolean show) {
        if (visible == show) return;
        visible = show;
        if (!show) dismiss();
        animate().cancel();
        if (!shouldAnimate() || !isLaidOut()) {
            setAlpha(show ? 1f : 0f);
            setVisibility(show ? VISIBLE : GONE);
            return;
        }
        if (show) setVisibility(VISIBLE);
        animate().alpha(show ? 1f : 0f)
                .setDuration(Math.max(1, durationMillis * 2 / 3))
                .withEndAction(() -> {
                    if (!visible) setVisibility(GONE);
                })
                .start();
    }

    public void dismiss() {
        if (openMenu != null) {
            openMenu.pendingAction = null;
            finish(openMenu, null);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        dismiss();
        super.onDetachedFromWindow();
    }

    private boolean shouldAnimate() {
        return animationsEnabled && ValueAnimator.areAnimatorsEnabled();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void open() {
        if (openMenu != null || !visible || labels.isEmpty() || !button.isLaidOut()
                || !button.isAttachedToWindow()) return;
        View root = getRootView();
        View content = root.findViewById(android.R.id.content);
        if (!(content instanceof FrameLayout)) return;
        OpenMenu menu = new OpenMenu((FrameLayout) content);
        openMenu = menu;

        if (theme != null) {
            menu.panel.setCardBackgroundColor(theme.surfaceContainer);
            // 不描边：这个面板也会被容器变换从按钮长出来，而变换画的形状只有填充色。
            // 描边是卡片沿轮廓内侧自己描的一圈，收尾那几帧会浮在形状外面。
            // 层次交给 cardElevation 的阴影
            menu.panel.setStrokeWidth(0);
        }
        rows.bindRows(menu.layer.findViewById(R.id.l3_native_floating_menu_items), action -> {
            if (menu.phase == Phase.OPEN || menu.phase == Phase.OPENING) close(menu, action);
        });
        menu.layer.setOnClickListener(v -> close(menu, null));
        OnBackPressedDispatcherOwner owner = ViewTreeOnBackPressedDispatcherOwner.get(this);
        if (owner != null) owner.getOnBackPressedDispatcher().addCallback(menu.backCallback);

        for (int i = 0; i < menu.content.getChildCount(); i++) {
            View child = menu.content.getChildAt(i);
            menu.accessibility.put(child, child.getImportantForAccessibility());
            child.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        menu.content.addView(menu.layer);
        if (!isInTouchMode()) menu.layer.requestFocus();
        OneShotPreDrawListener.add(menu.layer, () -> placePanel(menu, root));
    }

    private void placePanel(@NonNull OpenMenu menu, @NonNull View root) {
        if (openMenu != menu) return;
        int[] location = new int[2];
        menu.layer.getLocationOnScreen(location);
        Rect safe = NativeSelectMenu.safeBoundsInLayer(root, menu.layer, location);
        if (safe.isEmpty()) {
            finish(menu, null);
            return;
        }
        int[] anchorLocation = new int[2];
        button.getLocationOnScreen(anchorLocation);
        int x = anchorLocation[0] - location[0];
        int y = anchorLocation[1] - location[1];
        Rect anchor = new Rect(x, y, x + button.getWidth(), y + button.getHeight());
        LinearLayout items = menu.layer.findViewById(R.id.l3_native_floating_menu_items);
        Rect bounds = rows.menuBounds(items, safe, anchor,
                getLayoutDirection() != LAYOUT_DIRECTION_RTL, true);

        // The invisible card gets its final bounds first. Then both views are laid out when
        // TransitionManager captures the start and end values.
        menu.panel.addOnLayoutChangeListener(new OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                    int oldLeft, int oldTop, int oldRight, int oldBottom) {
                view.removeOnLayoutChangeListener(this);
                if (openMenu == menu) reveal(menu);
            }
        });
        NativeSelectMenu.place(menu.panel, bounds.left, bounds.top, bounds.width(), bounds.height());
    }

    private void reveal(@NonNull OpenMenu menu) {
        if (shouldAnimate()) {
            menu.phase = Phase.OPENING;
            transform(menu, true, () -> onOpened(menu));
        }
        button.setVisibility(INVISIBLE); // Keep the FAB's layout slot for the return transform.
        menu.panel.setVisibility(VISIBLE);
        if (menu.phase == Phase.PLACING) onOpened(menu);
    }

    private void onOpened(@NonNull OpenMenu menu) {
        menu.phase = Phase.OPEN;
        menu.panel.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        ViewCompat.setAccessibilityPaneTitle(menu.panel,
                getResources().getText(R.string.setting_display_page_floating_bar_title));
        if (menu.closeRequested) {
            close(menu, menu.pendingAction);
            return;
        }
        if (!isInTouchMode()) menu.panel.requestFocus();
    }

    private void close(@NonNull OpenMenu menu, @Nullable Runnable action) {
        if (openMenu != menu || menu.phase == Phase.CLOSING) return;
        if (menu.phase == Phase.OPENING) {
            if (!menu.closeRequested) {
                menu.closeRequested = true;
                menu.pendingAction = action;
            }
            return;
        }
        if (menu.phase != Phase.OPEN || !shouldAnimate()) {
            finish(menu, action);
            return;
        }
        menu.pendingAction = action;
        menu.phase = Phase.CLOSING;
        transform(menu, false, () -> finish(menu, menu.pendingAction));
        menu.panel.setVisibility(INVISIBLE);
        button.setVisibility(VISIBLE);
    }

    private void transform(@NonNull OpenMenu menu, boolean opening, @NonNull Runnable onEnd) {
        View start = opening ? button : menu.panel;
        View end = opening ? menu.panel : button;
        MaterialContainerTransform transition = new MaterialContainerTransform(getContext(), opening);
        transition.setStartView(start);
        transition.setEndView(end);
        // Explicit targeting avoids capturing every view under the Activity content root.
        transition.addTarget(end);
        transition.setScrimColor(Color.TRANSPARENT);
        // 同 NativeSelectMenu：这块 drawable 默认会照 end 的 elevation 画阴影
        // （面板 cardElevation 3dp），边缘多出一圈深色，看起来像描边
        transition.setElevationShadowEnabled(false);
        transition.setDuration(durationMillis);
        transition.addListener(new TransitionListenerAdapter() {
            @Override
            public void onTransitionEnd(@NonNull Transition ended) {
                ended.removeListener(this);
                // Let the library restore the real views and remove its drawable before cleanup.
                if (openMenu == menu) menu.layer.post(() -> {
                    if (openMenu == menu) onEnd.run();
                });
            }

            @Override
            public void onTransitionCancel(@NonNull Transition ended) {
                ended.removeListener(this);
                button.setAlpha(1f);
                menu.panel.setAlpha(1f);
                if (openMenu == menu) menu.layer.post(() -> {
                    if (openMenu == menu) onEnd.run();
                });
            }
        });
        // Explicit targets include the external FAB; draw their morph in the shared content ancestor.
        // Keep this scene root paired with endTransitions(menu.layer) in finish().
        transition.setDrawingViewId(menu.content.getId());
        TransitionManager.beginDelayedTransition(menu.layer, transition);
    }

    private void finish(@NonNull OpenMenu menu, @Nullable Runnable action) {
        openMenu = null;
        if (menu.phase == Phase.OPENING || menu.phase == Phase.CLOSING) {
            TransitionManager.endTransitions(menu.layer);
        }
        if (action == null) action = menu.pendingAction;
        menu.pendingAction = null;
        menu.backCallback.remove();
        menu.content.removeView(menu.layer);
        for (Map.Entry<View, Integer> entry : menu.accessibility.entrySet()) {
            entry.getKey().setImportantForAccessibility(entry.getValue());
        }
        button.setAlpha(1f);
        button.setVisibility(VISIBLE);
        View focusTarget = menu.focusedView;
        if (focusTarget != null && focusTarget.isAttachedToWindow() && focusTarget.isFocusable()) {
            focusTarget.requestFocus();
        } else if (visible && !isInTouchMode() && isAttachedToWindow()) {
            button.requestFocus();
        }
        if (action != null) action.run();
    }

    private final class OpenMenu {
        final FrameLayout content;
        final FrameLayout layer;
        final MaterialCardView panel;
        @Nullable final View focusedView;
        final Map<View, Integer> accessibility = new HashMap<>();
        final OnBackPressedCallback backCallback = new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                close(OpenMenu.this, null);
            }
        };
        Phase phase = Phase.PLACING;
        boolean closeRequested;
        @Nullable Runnable pendingAction;

        OpenMenu(@NonNull FrameLayout content) {
            this.content = content;
            focusedView = content.findFocus();
            layer = (FrameLayout) LayoutInflater.from(getContext())
                    .inflate(R.layout.l3_native_floating_menu_panel, content, false);
            layer.setFocusableInTouchMode(true);
            layer.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            panel = layer.findViewById(R.id.l3_native_floating_menu_panel);
            panel.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
    }
}
