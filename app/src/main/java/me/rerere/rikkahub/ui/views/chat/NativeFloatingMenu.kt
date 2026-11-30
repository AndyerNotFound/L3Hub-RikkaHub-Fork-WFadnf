package me.rerere.rikkahub.ui.views.chat

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.core.view.OneShotPreDrawListener
import androidx.core.view.ViewCompat
import androidx.transition.Transition
import androidx.transition.TransitionListenerAdapter
import androidx.transition.TransitionManager
import com.google.android.material.card.MaterialCardView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.transition.MaterialContainerTransform
import me.rerere.rikkahub.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 聊天页的快捷入口：一颗 FAB，点开长成一张菜单卡。
 *
 * 卡片挂在 Compose 之上的同一个窗口里 —— 这样 [MaterialContainerTransform] 画的是
 * 真实的 FAB 和真实的卡片，而不是用矩形替身。跨窗口（比如 `PopupWindow`）做不到这一点：
 * 变换的起点和终点必须同属一个 `ViewGroup`，否则它只能退化成淡入。
 *
 * 为什么不用 Compose 的 `FloatingActionButton` + `AnimatedVisibility`：容器变换的形状
 * 是「按钮的圆角矩形 → 卡片的圆角矩形」逐帧插值出来的，Compose 侧拿不到按钮的屏幕矩形，
 * 也没法把同一个 drawable 画到两个不同层级上。
 */
class NativeFloatingMenu(context: Context) : FrameLayout(context) {

    private enum class Phase { PLACING, OPENING, OPEN, CLOSING }

    private val button: FloatingActionButton
    private val rows: NativeSelectMenu
    private val defaultButtonSize: Int
    private val defaultIconSize: Int
    private val defaultRipple: ColorStateList?
    private var theme: NativeChatTheme? = null
    private var openMenu: OpenMenu? = null
    private var labels: List<String> = emptyList()
    private var itemKeys: List<Any> = emptyList()
    private var scale = 1f
    private var visible = true
    private var animationsEnabled = true
    private var durationMillis = 300

    init {
        // 只活在 Scaffold 的悬浮按钮槽里：收缩到按钮本身，让 Scaffold 的
        // 16dp 端边距按标准算法落位（match_parent 会被算成负偏移）。
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        clipChildren = false
        clipToPadding = false
        LayoutInflater.from(context).inflate(R.layout.l3_native_floating_menu, this, true)
        button = findViewById(R.id.l3_native_floating_menu_button)
        // 尺寸基准来自布局里的 Small 样式（40dp 容器 / 24dp 图标，M3 Expressive
        // md.comp.fab.small）；fallback 只是样式链失效时的兜底。
        val customSize = button.customSize
        defaultButtonSize = if (customSize > 0) customSize else dp(40)
        val iconSize = button.drawable?.intrinsicWidth ?: 0
        defaultIconSize = if (iconSize > 0) iconSize else dp(24)
        defaultRipple = button.rippleColorStateList
        rows = NativeSelectMenu(context)
        button.setOnClickListener { expand() }
    }

    fun setItems(
        labels: List<String>,
        itemKeys: List<Any>,
        actions: List<() -> Unit>,
        icons: NativeSelectMenu.IconBinder,
    ) {
        require(labels.size == actions.size && labels.size == itemKeys.size) {
            "Shortcut labels, keys and actions must match"
        }
        val rebuild = this.labels != labels || this.itemKeys != itemKeys
        if (rebuild) dismiss()
        this.labels = labels.toList()
        this.itemKeys = itemKeys.toList()
        if (rebuild) {
            rows.clearItems()
            for (i in labels.indices) {
                rows.addItem(labels[i], null, false, actions[i])
            }
        }
        rows.setIconBinder(icons)
    }

    fun clearItems() {
        dismiss()
        labels = emptyList()
        itemKeys = emptyList()
        rows.clearItems()
        rows.setIconBinder(null)
    }

    fun setTheme(theme: NativeChatTheme) {
        if (this.theme === theme) return
        dismiss()
        this.theme = theme
        rows.setTheme(theme)
        // 与官方 Expressive 样式同一套色角色，取自当前生效的调色板。
        button.backgroundTintList = ColorStateList.valueOf(theme.primaryContainer)
        button.imageTintList = ColorStateList.valueOf(theme.onPrimaryContainer)
        val ripple = defaultRipple
        if (ripple != null) {
            val colors = IntArray(RIPPLE_STATES.size)
            for (i in colors.indices) {
                val alpha = Color.alpha(ripple.getColorForState(RIPPLE_STATES[i], ripple.defaultColor))
                colors[i] = (theme.onPrimaryContainer and 0x00ffffff) or (alpha shl 24)
            }
            button.setRippleColor(ColorStateList(RIPPLE_STATES, colors))
        }
    }

    fun setMotion(enabled: Boolean, durationMillis: Int) {
        animationsEnabled = enabled
        this.durationMillis = max(1, durationMillis)
    }

    fun setScale(value: Float) {
        val next = if (value.isNaN()) 1f else max(0.8f, min(1.4f, value))
        if (abs(next - scale) < 0.001f) return
        dismiss()
        scale = next
        button.customSize = (defaultButtonSize * scale).roundToInt()
        button.setMaxImageSize((defaultIconSize * scale).roundToInt())
    }

    fun setVisible(show: Boolean) {
        if (visible == show) return
        visible = show
        if (!show) dismiss()
        animate().cancel()
        if (!shouldAnimate() || !isLaidOut) {
            alpha = if (show) 1f else 0f
            visibility = if (show) View.VISIBLE else View.GONE
            return
        }
        if (show) visibility = View.VISIBLE
        animate().alpha(if (show) 1f else 0f)
            .setDuration(max(1, durationMillis * 2 / 3).toLong())
            .withEndAction { if (!visible) visibility = View.GONE }
            .start()
    }

    fun dismiss() {
        val menu = openMenu ?: return
        menu.pendingAction = null
        finish(menu, null)
    }

    override fun onDetachedFromWindow() {
        dismiss()
        super.onDetachedFromWindow()
    }

    private fun shouldAnimate(): Boolean =
        animationsEnabled && ValueAnimator.areAnimatorsEnabled()

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private fun expand() {
        if (openMenu != null || !visible || labels.isEmpty()) return
        if (!button.isLaidOut || !button.isAttachedToWindow) return
        val root = rootView
        val content = root.findViewById<View>(android.R.id.content)
        if (content !is FrameLayout) return
        val menu = OpenMenu(content)
        openMenu = menu

        theme?.let { active ->
            menu.panel.setCardBackgroundColor(active.surfaceContainer)
            // 不描边：这个面板也会被容器变换从按钮长出来，而变换画的形状只有填充色。
            // 描边是卡片沿轮廓内侧自己描的一圈，收尾那几帧会浮在形状外面。
            // 层次交给 cardElevation 的阴影
            menu.panel.strokeWidth = 0
        }
        rows.bindRows(menu.layer.findViewById(R.id.l3_native_floating_menu_items)) { action ->
            if (menu.phase == Phase.OPEN || menu.phase == Phase.OPENING) close(menu, action)
        }
        menu.layer.setOnClickListener { close(menu, null) }
        findViewTreeOnBackPressedDispatcherOwner()
            ?.onBackPressedDispatcher
            ?.addCallback(menu.backCallback)

        for (i in 0 until menu.content.childCount) {
            val child = menu.content.getChildAt(i)
            menu.accessibility[child] = child.importantForAccessibility
            child.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        menu.content.addView(menu.layer)
        if (!isInTouchMode) menu.layer.requestFocus()
        OneShotPreDrawListener.add(menu.layer) { placePanel(menu, root) }
    }

    private fun placePanel(menu: OpenMenu, root: View) {
        if (openMenu !== menu) return
        val location = IntArray(2)
        menu.layer.getLocationOnScreen(location)
        val safe = NativeSelectMenu.safeBoundsInLayer(root, menu.layer, location)
        if (safe.isEmpty) {
            finish(menu, null)
            return
        }
        val anchorLocation = IntArray(2)
        button.getLocationOnScreen(anchorLocation)
        val x = anchorLocation[0] - location[0]
        val y = anchorLocation[1] - location[1]
        val anchor = Rect(x, y, x + button.width, y + button.height)
        val items = menu.layer.findViewById<LinearLayout>(R.id.l3_native_floating_menu_items)
        val bounds = NativeSelectMenu.menuBounds(
            items,
            safe,
            anchor,
            layoutDirection != View.LAYOUT_DIRECTION_RTL,
            true,
            resources.displayMetrics.density,
        )

        // 先把不可见的卡片摆到最终位置，变换捕获起止值时两个 View 才有同一套布局。
        menu.panel.addOnLayoutChangeListener(
            object : View.OnLayoutChangeListener {
                override fun onLayoutChange(
                    view: View,
                    left: Int,
                    top: Int,
                    right: Int,
                    bottom: Int,
                    oldLeft: Int,
                    oldTop: Int,
                    oldRight: Int,
                    oldBottom: Int,
                ) {
                    view.removeOnLayoutChangeListener(this)
                    if (openMenu === menu) reveal(menu)
                }
            },
        )
        NativeSelectMenu.place(menu.panel, bounds.left, bounds.top, bounds.width(), bounds.height())
    }

    private fun reveal(menu: OpenMenu) {
        if (shouldAnimate()) {
            menu.phase = Phase.OPENING
            transform(menu, true) { onOpened(menu) }
        }
        // 保留 FAB 的布局槽位，收起时才有东西可缩回去。
        button.visibility = View.INVISIBLE
        menu.panel.visibility = View.VISIBLE
        if (menu.phase == Phase.PLACING) onOpened(menu)
    }

    private fun onOpened(menu: OpenMenu) {
        menu.phase = Phase.OPEN
        menu.panel.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        ViewCompat.setAccessibilityPaneTitle(
            menu.panel,
            resources.getText(R.string.setting_display_page_floating_bar_title),
        )
        if (menu.closeRequested) {
            close(menu, menu.pendingAction)
            return
        }
        if (!isInTouchMode) menu.panel.requestFocus()
    }

    private fun close(menu: OpenMenu, action: (() -> Unit)?) {
        if (openMenu !== menu || menu.phase == Phase.CLOSING) return
        if (menu.phase == Phase.OPENING) {
            if (!menu.closeRequested) {
                menu.closeRequested = true
                menu.pendingAction = action
            }
            return
        }
        if (menu.phase != Phase.OPEN || !shouldAnimate()) {
            finish(menu, action)
            return
        }
        menu.pendingAction = action
        menu.phase = Phase.CLOSING
        transform(menu, false) { finish(menu, menu.pendingAction) }
        menu.panel.visibility = View.INVISIBLE
        button.visibility = View.VISIBLE
    }

    private fun transform(menu: OpenMenu, opening: Boolean, onEnd: () -> Unit) {
        val start = if (opening) button else menu.panel
        val end = if (opening) menu.panel else button
        val transition = MaterialContainerTransform(context, opening)
        transition.startView = start
        transition.endView = end
        // 显式指定目标，免得去捕获 Activity 内容根下的每一个 View。
        transition.addTarget(end)
        transition.scrimColor = Color.TRANSPARENT
        // 同 NativeSelectMenu：这块 drawable 默认会照 end 的 elevation 画阴影
        // （面板 cardElevation 3dp），边缘多出一圈深色，看起来像描边
        transition.isElevationShadowEnabled = false
        transition.duration = durationMillis.toLong()
        transition.addListener(object : TransitionListenerAdapter() {
            override fun onTransitionEnd(ended: Transition) {
                ended.removeListener(this)
                // 让库先把真身恢复、把它的 drawable 摘掉，再做清理。
                if (openMenu === menu) menu.layer.post { if (openMenu === menu) onEnd() }
            }

            override fun onTransitionCancel(ended: Transition) {
                ended.removeListener(this)
                button.alpha = 1f
                menu.panel.alpha = 1f
                if (openMenu === menu) menu.layer.post { if (openMenu === menu) onEnd() }
            }
        })
        // 显式目标里有外部那颗 FAB，把它们的形变画到共同的 content 祖先上。
        // 这里挂的场景根要与 finish() 里的 endTransitions(menu.layer) 成对。
        transition.drawingViewId = menu.content.id
        TransitionManager.beginDelayedTransition(menu.layer, transition)
    }

    private fun finish(menu: OpenMenu, action: (() -> Unit)?) {
        openMenu = null
        if (menu.phase == Phase.OPENING || menu.phase == Phase.CLOSING) {
            TransitionManager.endTransitions(menu.layer)
        }
        val pending = action ?: menu.pendingAction
        menu.pendingAction = null
        menu.backCallback.remove()
        menu.content.removeView(menu.layer)
        for ((view, value) in menu.accessibility) {
            view.importantForAccessibility = value
        }
        button.alpha = 1f
        button.visibility = View.VISIBLE
        val focusTarget = menu.focusedView
        if (focusTarget != null && focusTarget.isAttachedToWindow && focusTarget.isFocusable) {
            focusTarget.requestFocus()
        } else if (visible && !isInTouchMode && isAttachedToWindow) {
            button.requestFocus()
        }
        pending?.invoke()
    }

    private inner class OpenMenu(val content: FrameLayout) {
        val layer: FrameLayout = LayoutInflater.from(context)
            .inflate(R.layout.l3_native_floating_menu_panel, content, false) as FrameLayout
        val panel: MaterialCardView
        val focusedView: View? = content.findFocus()
        val accessibility = HashMap<View, Int>()
        val backCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                close(this@OpenMenu, null)
            }
        }
        var phase = Phase.PLACING
        var closeRequested = false
        var pendingAction: (() -> Unit)? = null

        init {
            layer.isFocusableInTouchMode = true
            layer.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            panel = layer.findViewById(R.id.l3_native_floating_menu_panel)
            panel.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
    }

    private companion object {
        val RIPPLE_STATES: Array<IntArray> = arrayOf(
            intArrayOf(android.R.attr.state_pressed, android.R.attr.state_enabled),
            intArrayOf(android.R.attr.state_focused, android.R.attr.state_enabled),
            intArrayOf(android.R.attr.state_hovered, android.R.attr.state_enabled),
            intArrayOf(android.R.attr.state_enabled),
        )
    }
}
