package me.rerere.rikkahub.ui.views.chat

import android.content.Context
import android.util.AttributeSet
import com.google.android.material.tabs.TabLayout

/**
 * Material 的固定标签条，带一个和 L3Hub 其余部分一致的「关闭动画」开关。
 *
 * 布局里按全限定名引用（`l3_native_chat_header.xml`），所以类名与父类都不能变。
 */
class NativeChatTabs @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : TabLayout(context, attrs) {

    private var animationsEnabled = true

    fun setAnimationsEnabled(enabled: Boolean) {
        animationsEnabled = enabled
        // 关掉动画时把已经排队的动画直接跳到终态，避免残影
        if (!enabled) jumpDrawablesToCurrentState()
    }

    override fun selectTab(tab: Tab?, updateIndicator: Boolean) {
        if (animationsEnabled) {
            super.selectTab(tab, updateIndicator)
            return
        }
        // 指示线不做动画：直接换位置，再把横向滚动跳过去
        super.selectTab(tab, false)
        val position = tab?.position ?: -1
        if (position >= 0) setScrollPosition(position, 0f, true)
    }
}
