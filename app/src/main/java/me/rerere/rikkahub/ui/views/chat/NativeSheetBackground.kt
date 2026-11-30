package me.rerere.rikkahub.ui.views.chat

import android.content.res.ColorStateList
import android.view.View
import androidx.annotation.ColorInt
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel

/**
 * 底部抽屉的底板形状。
 *
 * 为什么要有这个：`BottomSheetDialog` 的 `design_bottom_sheet` 自带一份
 * 带形状的背景，但两个弹层都在 `applyColors` 里用 `setBackgroundColor` 换底色 ——
 * 那是替换整个 drawable，圆角跟着一起没了，顶部就成了 0dp 的直角。
 * 这里按同一份形状重造背景，只换填充色。
 *
 * 顶部两角 24dp、下沿平贴：下沿本来就在屏幕外，圆了也看不见；
 * 反过来，抽屉内容不足以铺满时那两条弧会露出来。
 */
internal object NativeSheetBackground {

    /** 顶部圆角。与其它 Modal Bottom Sheet 保持一致。 */
    private const val CORNER_DP = 24f

    /**
     * @param sheet   弹层的底板 View（`R.id.design_bottom_sheet`）
     * @param color   填充色，走运行期调色板
     * @param density 屏幕密度，用来把 dp 折成 px
     */
    @JvmStatic
    fun apply(sheet: View, @ColorInt color: Int, density: Float) {
        val radius = CORNER_DP * density
        val shape = ShapeAppearanceModel.Builder()
            .setTopLeftCorner(CornerFamily.ROUNDED, radius)
            .setTopRightCorner(CornerFamily.ROUNDED, radius)
            .setBottomLeftCorner(CornerFamily.ROUNDED, 0f)
            .setBottomRightCorner(CornerFamily.ROUNDED, 0f)
            .build()
        val background = MaterialShapeDrawable(shape)
        background.fillColor = ColorStateList.valueOf(color)
        sheet.background = background
    }
}
