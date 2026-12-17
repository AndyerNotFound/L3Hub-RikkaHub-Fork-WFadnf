package me.rerere.rikkahub.ui.activity

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.PixelCopy
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.roundToInt
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.slideDurationMillis

// 只在点击时读取当前窗口位置，不在滚动时写入 Compose 状态。
internal class ContainerSource(
    val shape: Shape = RectangleShape,
    val snapshot: ContainerSnapshot? = null,
) {
    private var coordinates: LayoutCoordinates? = null
    val modifier = Modifier.onPlaced { coordinates = it }

    fun bounds(): Rect? {
        snapshot?.let { return it.bounds }
        val box = coordinates?.takeIf { it.isAttached }?.boundsInWindow() ?: return null
        return Rect(box.left.roundToInt(), box.top.roundToInt(), box.right.roundToInt(), box.bottom.roundToInt())
            .takeUnless { it.isEmpty }
    }
}

// Popup 位于独立窗口，关闭前保存其在宿主窗口内的位置与实际内容。
internal data class ContainerSnapshot(val bounds: Rect, val bitmap: Bitmap)

/** 只为点中的那一行建立共享元素，不给每个分页项套 AndroidView 或额外的 Compose 树。 */
private class RowTransition(private val name: String) {
    var launching = false
    private var source: ImageView? = null

    fun clear() {
        launching = false
        source?.let { (it.parent as? FrameLayout)?.removeView(it) }
        source = null
    }

    fun attach(activity: Activity, bounds: Rect, bitmap: Bitmap): View? {
        val parent = activity.findViewById<View>(android.R.id.content) as? FrameLayout ?: return null
        if (!parent.isAttachedToWindow) return null
        val origin = IntArray(2)
        parent.getLocationInWindow(origin)
        val left = bounds.left - origin[0]
        val top = bounds.top - origin[1]
        val params = FrameLayout.LayoutParams(bounds.width(), bounds.height(), Gravity.TOP or Gravity.LEFT)
        params.leftMargin = left
        params.topMargin = top
        // 放在首页下方，只参与系统的共享元素快照；返回时不会遮住已更新或移动的会话。
        return ImageView(activity).also { view ->
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            view.transitionName = name
            view.setImageBitmap(bitmap)
            parent.addView(view, 0, params)
            view.layout(left, top, left + bounds.width(), top + bounds.height())
            source = view
        }
    }
}

@Composable
internal fun rememberContainerLauncher(
    name: String,
    onResult: (ActivityResult) -> Unit,
): (Intent, ContainerSource) -> Unit {
    val activity = checkNotNull(LocalActivity.current)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val transition = remember(activity, name) { RowTransition(name) }
    DisposableEffect(transition) { onDispose { transition.clear() } }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        transition.clear()
        onResult(it)
    }
    val duration = if (LocalAnimationsEnabled.current) slideDurationMillis().toLong() else 0L
    // 容器变换的底色就是目标页的底色；不跟着 surface 走，展开结束才不会突然换底色
    val color = me.rerere.rikkahub.ui.theme.LocalUiSlots.current.topBar.toArgb()
    return open@{ intent, row ->
        if (transition.launching) return@open
        transition.launching = true
        fun launch(source: View?) {
            if (!transition.launching || activity.isFinishing || activity.isDestroyed ||
                !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            ) {
                transition.clear()
                return
            }
            if (source != null) {
                val size = Size(source.width.toFloat(), source.height.toFloat())
                val outline = row.shape.createOutline(size, direction, density)
                val corners = (outline as? Outline.Rounded)?.roundRect?.let {
                    floatArrayOf(it.topLeftCornerRadius.x, it.topRightCornerRadius.x,
                        it.bottomRightCornerRadius.x, it.bottomLeftCornerRadius.x)
                }
                launcher.launch(intent, activity.containerOptions(intent, source, duration, color, corners = corners))
            } else {
                launcher.launch(intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
            }
        }
        val bounds = row.bounds()
        if (bounds == null || duration == 0L || !ValueAnimator.areAnimatorsEnabled()) {
            if (bounds == null && duration > 0L && ValueAnimator.areAnimatorsEnabled()) {
                // 没有来源视图（例如从轮盘进设置）：从底部中央一个 FAB 大小的块展开，不直接硬切
                val w = activity.window.decorView.width
                val h = activity.window.decorView.height
                if (w > 0 && h > 0) {
                    val size = (56 * density.density).roundToInt().coerceAtMost(minOf(w, h))
                    val margin = (80 * density.density).roundToInt().coerceAtMost(h - size)
                    val rect = Rect((w - size) / 2, h - size - margin, (w + size) / 2, h - margin)
                    val bmp = Bitmap.createBitmap(rect.width(), rect.height(), Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(color)
                    launch(transition.attach(activity, rect, bmp))
                    return@open
                }
            }
            launch(null)
            return@open
        }
        row.snapshot?.let {
            launch(transition.attach(activity, bounds, it.bitmap))
            return@open
        }
        val bitmap = Bitmap.createBitmap(bounds.width(), bounds.height(), Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(activity.window, Rect(bounds), bitmap, { result ->
                if (transition.launching) {
                    val source = if (result == PixelCopy.SUCCESS && row.bounds() == bounds) {
                        transition.attach(activity, bounds, bitmap)
                    } else null
                    launch(source)
                }
            }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            // 窗口还没有可复制的 surface，仍然打开同一个聊天窗口。
            launch(null)
        }
    }
}
