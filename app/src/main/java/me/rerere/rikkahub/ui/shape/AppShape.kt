package me.rerere.rikkahub.ui.shape

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density

/**
 * 把一档 M3 形状按倍率缩放四角。
 *
 * 曾经这里还有七种轮廓（圆角 / 切角 / 超椭圆 / 连续圆角 / 波浪 / 凹角 / 缺口），
 * 是从 ImageToolbox 搬来的；那套在用户气泡上只生效了两种、其余五种静默退化，
 * 已经整块移除。现在只留「边角大小」这一档真正在用的能力。
 */
internal fun scaledShape(shape: CornerBasedShape, scale: Float, density: Density): CornerBasedShape {
    if (scale == 1f) return shape
    fun corner(size: CornerSize): CornerSize = CornerSize(scaleCornerDp(size, scale, density))
    return RoundedCornerShape(
        topStart = corner(shape.topStart),
        topEnd = corner(shape.topEnd),
        bottomEnd = corner(shape.bottomEnd),
        bottomStart = corner(shape.bottomStart),
    )
}

/**
 * 单个角按倍率缩放，结果以 dp 表达。
 *
 * `CornerSize` 的公开取值入口只有 `toPx(shapeSize, density)`：dp 角的结果与
 * `shapeSize` 无关，百分比角则按 `minDimension` 折算。M3 的五档形状（本函数的唯一
 * 调用路径）全是 dp 角，所以这里给一个固定探针尺寸只是为了让 `toPx` 有定义 ——
 * 百分比角（如 `CircleShape`）不走这条路径。
 *
 * 夹到非负：弹簧动画会过冲，`RoundedCornerShape` 见到负半径直接抛异常。
 */
private fun scaleCornerDp(size: CornerSize, scale: Float, density: Density): Float {
    val px = size.toPx(PROBE_SIZE, density) * scale
    return (px / density.density).coerceAtLeast(0f)
}

/** 探针尺寸。dp 角与它无关，只为满足 `toPx` 的签名。 */
private val PROBE_SIZE = Size(1000f, 1000f)
