package me.rerere.rikkahub.ui.activity

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.view.View
import androidx.core.app.ActivityOptionsCompat
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.transition.platform.MaterialContainerTransform
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback

private const val EXTRA_DURATION = "settings.duration"
private const val EXTRA_CORNER = "settings.corner"
private const val EXTRA_COLOR = "settings.color"

internal fun Activity.containerOptions(
    intent: Intent,
    source: View,
    durationMs: Long,
    color: Int,
    corner: Float = 0f,
): ActivityOptionsCompat {
    intent.putExtra(EXTRA_DURATION, durationMs).putExtra(EXTRA_CORNER, corner).putExtra(EXTRA_COLOR, color)
    return ActivityOptionsCompat.makeSceneTransitionAnimation(this, source, requireNotNull(source.transitionName))
}

internal fun Activity.installContainerTransform(name: String) {
    val durationMs = intent.getLongExtra(EXTRA_DURATION, 0L)
    if (durationMs <= 0L) return
    checkNotNull(findViewById<View>(android.R.id.content)).transitionName = name
    setEnterSharedElementCallback(MaterialContainerTransformSharedElementCallback())
    window.enterTransition = null
    window.returnTransition = null
    val card = ShapeAppearanceModel.builder().setAllCornerSizes(intent.getFloatExtra(EXTRA_CORNER, 0f)).build()
    val page = ShapeAppearanceModel.builder().build()
    fun transform(entering: Boolean) = MaterialContainerTransform(this, entering).apply {
        addTarget(android.R.id.content)
        duration = durationMs
        setAllContainerColors(intent.getIntExtra(EXTRA_COLOR, 0))
        startShapeAppearanceModel = if (entering) card else page
        endShapeAppearanceModel = if (entering) page else card
        fadeMode = MaterialContainerTransform.FADE_MODE_THROUGH
    }
    window.sharedElementEnterTransition = transform(entering = true)
    window.sharedElementReturnTransition = transform(entering = false)
}

internal fun Activity.finishContainer(animationsEnabled: Boolean) {
    if (animationsEnabled && ValueAnimator.areAnimatorsEnabled() &&
        window.sharedElementReturnTransition is MaterialContainerTransform
    ) {
        finishAfterTransition()
    } else {
        finish()
    }
}
