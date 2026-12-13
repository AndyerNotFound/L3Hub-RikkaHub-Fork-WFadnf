package me.rerere.rikkahub.ui.components.message

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import me.rerere.ai.core.MessageRole
import me.rerere.rikkahub.data.datastore.BackgroundEffectType
import me.rerere.rikkahub.data.datastore.DisplaySetting
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatMessageBubbleStyleTest {
    private val colors = lightColorScheme(
        primary = Color(0xFF6750A4),
        outlineVariant = Color(0xFFCAC4D0),
        tertiary = Color(0xFF7D5260),
    )
    private val bubble = Color(0x806750A4)

    @Test
    fun `user border uses the theme primary color`() {
        assertEquals(colors.primary, chatMessageBubbleBorderColor(MessageRole.USER, false, colors))
    }

    @Test
    fun `assistant border uses the standard outline color`() {
        assertEquals(colors.outlineVariant, chatMessageBubbleBorderColor(MessageRole.ASSISTANT, false, colors))
    }

    @Test
    fun `selected border overrides either role with the same opaque highlight`() {
        for (role in listOf(MessageRole.USER, MessageRole.ASSISTANT)) {
            val selected = chatMessageBubbleBorderColor(role, true, colors)
            assertEquals(colors.tertiary, selected)
            assertEquals(1f, selected.alpha, 0f)
        }
    }

    @Test
    fun `deselection immediately restores each role border`() {
        for (role in listOf(MessageRole.USER, MessageRole.ASSISTANT)) {
            val normal = chatMessageBubbleBorderColor(role, false, colors)
            assertEquals(colors.tertiary, chatMessageBubbleBorderColor(role, true, colors))
            assertEquals(normal, chatMessageBubbleBorderColor(role, false, colors))
        }
    }

    @Test
    fun `theme change updates normal and selected borders without cached colors`() {
        val dark = darkColorScheme(
            primary = Color(0xFFD0BCFF),
            outlineVariant = Color(0xFF49454F),
            tertiary = Color(0xFFEFB8C8),
        )
        for (palette in listOf(colors, dark)) {
            assertEquals(palette.primary, chatMessageBubbleBorderColor(MessageRole.USER, false, palette))
            assertEquals(palette.outlineVariant, chatMessageBubbleBorderColor(MessageRole.ASSISTANT, false, palette))
            assertEquals(palette.tertiary, chatMessageBubbleBorderColor(MessageRole.USER, true, palette))
            assertEquals(palette.tertiary, chatMessageBubbleBorderColor(MessageRole.ASSISTANT, true, palette))
        }
    }

    @Test
    fun `disabled effects preserve the original bubble alpha`() {
        val display = DisplaySetting(
            enableBlurEffect = false,
            backgroundEffectType = BackgroundEffectType.GLASS,
            blurOpacity = 0.2f,
            glassOpacity = 0.3f,
        )
        assertEquals(bubble, chatMessageBubbleTint(bubble, display))
    }

    @Test
    fun `off mode preserves the original alpha even if the effect flag is enabled`() {
        val display = DisplaySetting(
            enableBlurEffect = true,
            backgroundEffectType = BackgroundEffectType.OFF,
            blurOpacity = 0.2f,
            glassOpacity = 0.3f,
        )
        assertEquals(bubble, chatMessageBubbleTint(bubble, display))
    }

    @Test
    fun `blur fallback multiplies the original alpha by only the blur slider`() {
        val display = DisplaySetting(
            enableBlurEffect = true,
            backgroundEffectType = BackgroundEffectType.BLUR,
            blurOpacity = 0.6f,
            glassOpacity = 0.1f,
        )
        assertEquals(bubble.copy(alpha = bubble.alpha * 0.6f), chatMessageBubbleTint(bubble, display))
    }

    @Test
    fun `glass fallback multiplies the original alpha by only the glass slider`() {
        val display = DisplaySetting(
            enableBlurEffect = true,
            backgroundEffectType = BackgroundEffectType.GLASS,
            blurOpacity = 0.9f,
            glassOpacity = 0.2f,
        )
        assertEquals(bubble.copy(alpha = bubble.alpha * 0.2f), chatMessageBubbleTint(bubble, display))
    }

    @Test
    fun `fallback slider bounds match global effect clamping`() {
        for (effect in listOf(BackgroundEffectType.BLUR, BackgroundEffectType.GLASS)) {
            val display = DisplaySetting(enableBlurEffect = true, backgroundEffectType = effect)
            assertEquals(
                bubble.copy(alpha = 0f),
                chatMessageBubbleTint(bubble, display.copy(blurOpacity = -1f, glassOpacity = -1f)),
            )
            assertEquals(bubble, chatMessageBubbleTint(bubble, display.copy(blurOpacity = 2f, glassOpacity = 2f)))
        }
    }

    @Test
    fun `fully transparent bubble remains transparent in all modes`() {
        val transparentBubble = bubble.copy(alpha = 0f)
        for (effect in BackgroundEffectType.entries) {
            val display = DisplaySetting(enableBlurEffect = true, backgroundEffectType = effect)
            assertEquals(transparentBubble, chatMessageBubbleTint(transparentBubble, display))
        }
    }
}
