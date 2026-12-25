package me.rerere.rikkahub.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceSeparationTest {
    private val Color.bits: Long get() = toArgb().toLong() and 0xFFFFFFFFL

    @Test
    fun `wcag contrast ratio matches reference values and is symmetric`() {
        val white = Color(0xFFFFFFFFL)
        val black = Color(0xFF000000L)
        assertEquals(21.0, contrastRatio(black, white), 0.0001)
        assertEquals(1.0, contrastRatio(white, white), 0.0001)
        assertEquals(contrastRatio(white, black), contrastRatio(black, white), 0.000001)
    }

    @Test
    fun `compositeOver blends translucent foreground over background into opaque color`() {
        val halfWhite = Color(0x80FFFFFFL)
        val black = Color(0xFF000000L)
        val blended = compositeOver(black, halfWhite)
        assertEquals(1f, blended.alpha, 0.0001f)
        assertEquals(0.5f, blended.red, 0.01f)
        assertEquals(0.5f, blended.green, 0.01f)
        assertEquals(0.5f, blended.blue, 0.01f)
    }

    @Test
    fun `strong tonal separation needs no border`() {
        // Sakura light: surfaceContainerHighest on background (~1.23:1)
        val card = Color(0xFFF0DEDFL)
        val bg = Color(0xFFFFF8F7L)
        assertTrue(contrastRatio(card, bg) >= TONAL_SEPARATION_MIN)
        assertNull(resolveSeparationBorderColor(card, bg, Color(0xFFD7C1C3L), Color(0xFF847374L)))
    }

    @Test
    fun `weak tonal contrast uses outlineVariant when it is visible`() {
        val row = Color(0xFFFFF0F1L)
        val bg = Color(0xFFFFF8F7L)
        val outlineVariant = Color(0xFFD7C1C3L)
        assertTrue(contrastRatio(row, bg) < TONAL_SEPARATION_MIN)

        val border = resolveSeparationBorderColor(row, bg, outlineVariant, Color(0xFF847374L))
        assertNotNull(border)
        assertEquals(outlineVariant.bits, border!!.bits)
        assertTrue(contrastRatio(border, bg) >= BORDER_VISIBILITY_MIN)
    }

    @Test
    fun `faint outlineVariant falls back to border slot`() {
        // Minimal light: surfaceContainerHighest on white is 1.192:1 (< 1.20), and outlineVariant is too pale.
        val card = Color(0xFFEAEBEEL)
        val bg = Color(0xFFFFFFFFL)
        val borderSlot = Color(0xFFC7CACFL)
        val border = resolveSeparationBorderColor(card, bg, Color(0xFFE8E9ECL), borderSlot)

        assertNotNull(border)
        assertEquals(borderSlot.bits, border!!.bits)
        assertTrue(contrastRatio(border, bg) >= BORDER_VISIBILITY_MIN)
    }

    @Test
    fun `AMOLED identical black slots always get a visible border`() {
        val black = Color(0xFF000000L)
        val outlineVariant = Color(0xFF524345L)
        val borderSlot = Color(0xFF847374L)

        val normalAmoled = resolveSeparationBorderColor(black, black, outlineVariant, borderSlot)
        assertNotNull(normalAmoled)
        assertTrue(contrastRatio(normalAmoled!!, black) >= BORDER_VISIBILITY_MIN)

        val bothOutlineDark = resolveSeparationBorderColor(black, black, black, borderSlot)
        assertEquals(borderSlot.bits, bothOutlineDark!!.bits)
    }

    @Test
    fun `uiSlotsFrom separates card and listItem from pageBackground across light dark and palette schemes`() {
        val purpleScheme = paletteColorScheme(
            dark = false,
            primary = 0xFF6750A4L,
            secondary = 0xFF625B71L,
            tertiary = 0xFF7D5260L,
            error = 0xFFB3261EL,
            neutral = 0xFF6750A4L,
            neutralVariant = 0xFF625B71L,
        )
        val monoDark = paletteColorScheme(
            dark = true,
            primary = 0xFF5C5C5CL,
            secondary = 0xFF5C5C5CL,
            tertiary = 0xFF5C5C5CL,
            error = 0xFFBA1A1AL,
            neutral = 0xFF5C5C5CL,
            neutralVariant = 0xFF5C5C5CL,
        )
        val schemes: List<ColorScheme> = listOf(lightColorScheme(), darkColorScheme(), purpleScheme, monoDark)

        for (scheme in schemes) {
            val slots = uiSlotsFrom(scheme)
            assertEquals(scheme.background.bits, slots.pageBackground.bits)
            assertEquals(scheme.surfaceContainerHighest.bits, slots.card.bits)
            assertEquals(scheme.surfaceContainer.bits, slots.listItem.bits)
            assertNotEquals(slots.card.bits, slots.pageBackground.bits)
            assertNotEquals(slots.listItem.bits, slots.pageBackground.bits)

            for (container in listOf(slots.card, slots.listItem)) {
                val border = resolveSeparationBorderColor(
                    container = container,
                    background = slots.pageBackground,
                    outlineVariant = scheme.outlineVariant,
                    borderSlot = slots.border,
                )
                if (contrastRatio(container, slots.pageBackground) >= TONAL_SEPARATION_MIN) {
                    assertNull(border)
                } else {
                    assertNotNull(border)
                    assertTrue(contrastRatio(border!!, slots.pageBackground) >= 1.3)
                }
            }
        }

        val black = Color(0xFF000000L)
        val amoledScheme = darkColorScheme().copy(
            background = black,
            surface = black,
            surfaceBright = black,
            surfaceContainerLowest = black,
            surfaceContainerLow = black,
            surfaceContainer = black,
            surfaceContainerHigh = black,
            surfaceContainerHighest = black,
        )
        val amoledSlots = uiSlotsFrom(amoledScheme)
        for (container in listOf(amoledSlots.card, amoledSlots.listItem)) {
            val border = resolveSeparationBorderColor(
                container = container,
                background = amoledSlots.pageBackground,
                outlineVariant = amoledScheme.outlineVariant,
                borderSlot = amoledSlots.border,
            )
            assertNotNull(border)
            assertTrue(contrastRatio(border!!, amoledSlots.pageBackground) >= BORDER_VISIBILITY_MIN)
        }
    }

    @Test
    fun `user UiSlotColors overrides still take precedence over defaults`() {
        val base = uiSlotsFrom(lightColorScheme())
        val custom = UiSlotColors(
            card = 0xFF123456L,
            listItem = 0xFF654321L,
            border = 0xFF112233L,
        ).overlay(base)

        assertEquals(Color(0xFF123456L).bits, custom.card.bits)
        assertEquals(Color(0xFF654321L).bits, custom.listItem.bits)
        assertEquals(Color(0xFF112233L).bits, custom.border.bits)
        assertEquals(base.pageBackground.bits, custom.pageBackground.bits)
    }
}
