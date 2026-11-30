package me.rerere.rikkahub.ui.views.chat

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import com.google.android.material.button.MaterialButton
import me.rerere.rikkahub.R
import kotlin.math.min
import kotlin.math.roundToInt

/** 一颗受窗口约束的原生菜单；底色与文字跟运行期调色板走，API 26 上也是。 */
internal object NativeChatPopup {

    /**
     * 一行菜单项。
     *
     * 字段用 `@JvmField`，因为 Java 侧（[NativeChatHeader]）直接读 `.label`、`new Entry(...)`。
     */
    class Entry(
        @JvmField val label: CharSequence,
        @JvmField val enabled: Boolean,
        @JvmField val checked: Boolean,
        @JvmField val destructive: Boolean,
        @JvmField val action: Runnable,
    )

    @JvmStatic
    fun show(
        anchor: View,
        theme: NativeChatTheme,
        entries: List<Entry>,
        animationsEnabled: Boolean,
    ): PopupWindow {
        val density = anchor.resources.displayMetrics.density
        val padding = (8 * density).roundToInt()
        val context = anchor.context

        val rows = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        val scroll = ScrollView(context).apply {
            isFillViewport = false
            addView(rows)
        }
        val background = GradientDrawable().apply {
            setColor(theme.surfaceContainerHigh)
            cornerRadius = 20 * density
        }
        val popup = PopupWindow(
            scroll,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true,
        ).apply {
            setBackgroundDrawable(background)
            elevation = 8 * density
            isOutsideTouchable = true
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            // Fade through：入场缩放淡入、退场纯淡出（见 res/values/l3_native_popup_anim.xml）。
            // 用户关掉动效时这里退回 0，不做动画。
            animationStyle = if (animationsEnabled) R.style.Animation_L3Hub_NativeChatPopup else 0
        }

        for (entry in entries) {
            val row = LayoutInflater.from(context)
                .inflate(R.layout.l3_native_popup_row, rows, false) as MaterialButton
            row.text = if (entry.checked) "\u2713  ${entry.label}" else entry.label
            row.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            row.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            row.minWidth = 0
            row.maxLines = 2
            row.insetTop = 0
            row.insetBottom = 0
            row.cornerRadius = (12 * density).roundToInt()
            row.setPadding(
                (16 * density).roundToInt(),
                padding,
                (16 * density).roundToInt(),
                padding,
            )
            row.minimumHeight = (48 * density).roundToInt()
            row.isEnabled = entry.enabled
            row.backgroundTintList = ColorStateList.valueOf(
                if (entry.destructive) theme.errorContainer else Color.TRANSPARENT,
            )
            row.setTextColor(
                when {
                    !entry.enabled -> (theme.onSurface and 0x00ffffff) or 0x61000000
                    entry.destructive -> theme.onErrorContainer
                    else -> theme.onSurface
                },
            )
            row.rippleColor = ColorStateList.valueOf((theme.primary and 0x00ffffff) or 0x1f000000)
            row.setOnClickListener {
                popup.dismiss()
                if (entry.enabled) entry.action.run()
            }
            rows.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        val visible = Rect()
        anchor.getWindowVisibleDisplayFrame(visible)
        var availableWidth = visible.width()
        if (availableWidth <= 0) availableWidth = anchor.resources.displayMetrics.widthPixels
        val width = min(
            (320 * density).roundToInt(),
            (availableWidth - padding * 2).coerceAtLeast(1),
        )
        rows.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        var availableHeight = visible.height()
        if (availableHeight <= 0) availableHeight = anchor.resources.displayMetrics.heightPixels
        popup.width = width
        popup.height = min(rows.measuredHeight, (availableHeight * 3 / 4).coerceAtLeast(1))
        popup.showAsDropDown(anchor, 0, 0, Gravity.END)
        return popup
    }
}
