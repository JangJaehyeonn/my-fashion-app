package com.fashionapp.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** FR-41: token values match ui-spec and every text/background pair reaches WCAG 4.5:1. */
class ThemeContrastTest {

    @Test
    fun `token values match the ui-spec table`() {
        assertEquals(Color(0xFF2A1B33), WearonColors.Ink)
        assertEquals(Color(0xFFFDFBFE), WearonColors.Ivory)
        assertEquals(Color(0xFFFFFFFF), WearonColors.White)
        assertEquals(Color(0xFFF7F4F8), WearonColors.Beige)
        assertEquals(Color(0xFFD9C7E6), WearonColors.BeigeDeep)
        assertEquals(Color(0xFFEDE4F2), WearonColors.Line)
        assertEquals(Color(0xFF6B5A75), WearonColors.SubText)
        assertEquals(Color(0xFF6B21A8), WearonColors.Accent)
        assertEquals(Color(0xFF7E22CE), WearonColors.Primary)
        assertEquals(Color(0xFFF3E8FF), WearonColors.TintLavender)
        assertEquals(Color(0xFFFBE1F0), WearonColors.TintPink)
        assertEquals(listOf(Color(0xFFC9A2F7), Color(0xFFF3A9D6), Color(0xFFA6E8B8)), WearonColors.HeroGradient)
        assertEquals(listOf(Color(0xFF7E22CE), Color(0xFFBE185D)), WearonColors.ButtonGradient)
        assertEquals(listOf(Color(0xFFEBDDFB), Color(0xFFFBE1F0)), WearonColors.WeatherGradient)
    }

    @Test
    fun `Ink reaches 4_5 on every light surface and on all HeroGradient stops`() {
        val backgrounds = listOf(
            WearonColors.Ivory, WearonColors.White, WearonColors.Beige,
            WearonColors.TintLavender, WearonColors.TintPink
        ) + WearonColors.HeroGradient
        backgrounds.forEach { assertReadable(WearonColors.Ink, it) }
    }

    @Test
    fun `SubText reaches 4_5 on light surfaces and tints`() {
        listOf(
            WearonColors.Ivory, WearonColors.White, WearonColors.Beige,
            WearonColors.TintLavender, WearonColors.TintPink
        ).forEach { assertReadable(WearonColors.SubText, it) }
    }

    @Test
    fun `SubText is not readable on HeroGradient so it must not be used there`() {
        // Documents why ui-spec forbids SubText on the gradient: at least one stop is below 4.5.
        assertTrue(WearonColors.HeroGradient.any { contrast(WearonColors.SubText, it) < MIN_RATIO })
    }

    @Test
    fun `Accent reaches 4_5 on White and TintLavender`() {
        assertReadable(WearonColors.Accent, WearonColors.White)
        assertReadable(WearonColors.Accent, WearonColors.TintLavender)
    }

    @Test
    fun `White reaches 4_5 on Primary and both ButtonGradient ends`() {
        (listOf(WearonColors.Primary) + WearonColors.ButtonGradient).forEach { assertReadable(WearonColors.White, it) }
    }

    @Test
    fun `contrast formula matches known WCAG values`() {
        assertEquals(21.0, contrast(Color.Black, Color.White), 0.01)
        assertEquals(1.0, contrast(WearonColors.Ink, WearonColors.Ink), 0.0001)
    }

    private fun assertReadable(text: Color, background: Color) {
        val ratio = contrast(text, background)
        assertTrue("contrast $text on $background = $ratio", ratio >= MIN_RATIO)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun luminance(c: Color): Double =
        0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)

    private fun channel(v: Float): Double {
        val x = v.toDouble()
        return if (x <= 0.03928) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
    }

    private companion object {
        const val MIN_RATIO = 4.5
    }
}
