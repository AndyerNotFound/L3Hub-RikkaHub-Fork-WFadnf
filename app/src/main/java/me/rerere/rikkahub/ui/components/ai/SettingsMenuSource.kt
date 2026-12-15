package me.rerere.rikkahub.ui.components.ai

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionOnScreen
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.model.FloatingBarItem
import me.rerere.rikkahub.ui.activity.ContainerSnapshot
import me.rerere.rikkahub.ui.activity.ContainerSource
import me.rerere.rikkahub.ui.components.ui.ActionMenuItem
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled

/** 菜单在 Popup 窗口内，宿主窗口的 PixelCopy 只能得到它下面的聊天内容。 */
@Composable
internal fun SettingsMenuSource(index: Int, count: Int, onSelected: (ContainerSource?) -> Unit) {
    val activity = LocalActivity.current
    val animated = LocalAnimationsEnabled.current && ValueAnimator.areAnimatorsEnabled()
    val shape = ListItemDefaults.segmentedShapes(index = index, count = count).shape
    val layer = if (animated) rememberGraphicsLayer() else null
    val scope = rememberCoroutineScope()
    var capturing by remember { mutableStateOf(false) }
    val anchor = remember { mutableStateOf<LayoutCoordinates?>(null) }
    val modifier = if (layer == null) Modifier else Modifier
        .onPlaced { anchor.value = it }
        .drawWithContent {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
        }
    Box(modifier) {
        val item = FloatingBarItem.SETTINGS
        ActionMenuItem(index = index, count = count, icon = item.icon, label = item.label()) {
            if (capturing) return@ActionMenuItem
            val point = anchor.value?.takeIf { it.isAttached }?.positionOnScreen()
            if (activity == null || layer == null || point == null || !point.isSpecified) {
                onSelected(null)
                return@ActionMenuItem
            }
            val origin = IntArray(2)
            activity.window.decorView.getLocationOnScreen(origin)
            val x = point.x.roundToInt() - origin[0]
            val y = point.y.roundToInt() - origin[1]
            capturing = true
            scope.launch {
                val source = try {
                    val image = layer.toImageBitmap().asAndroidBitmap()
                    // 系统共享元素也可能使用软件 Canvas 绘制快照。
                    val bitmap = if (image.config == Bitmap.Config.HARDWARE) {
                        image.copy(Bitmap.Config.ARGB_8888, false)
                    } else image
                    bitmap?.let {
                        val bounds = Rect(x, y, x + it.width, y + it.height)
                        ContainerSource(shape, ContainerSnapshot(bounds, it))
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: RuntimeException) {
                    null // 无可用图层时仍走正常的设置窗口。
                }
                onSelected(source)
            }
        }
    }
}
