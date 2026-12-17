package me.rerere.rikkahub.ui.components.fab

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Physical left to right, symmetric about the upward axis even for an even count.
internal fun wheelCenters(count: Int, radius: Float): List<Offset> = List(count) { index ->
    val angle = (index - (count - 1) / 2.0) * PI / maxOf(5, count - 1)
    Offset((radius * sin(angle)).toFloat(), (-radius * cos(angle)).toFloat())
}

internal fun wheelTarget(centers: List<Offset>, point: Offset, radius: Float): Int? {
    val distance = point.getDistance()
    if (distance < radius * 0.45f || distance > radius * 1.65f) return null
    val projected = point * (radius / distance)
    val nearest = centers.indices.minByOrNull { (centers[it] - projected).getDistanceSquared() } ?: return null
    return nearest.takeIf { (centers[it] - projected).getDistance() <= radius * 0.34f }
}
