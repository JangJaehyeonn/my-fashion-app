package com.fashionapp.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeTextsTest {

    // FR-30 bug #153: the weather card rounds the same way as the recommendation reason (6.91 -> 7)
    @Test
    fun temperatureText_roundsHalfUp() {
        assertEquals("7°", HomeTexts.temperatureText(6.91))
        assertEquals("6°", HomeTexts.temperatureText(6.49))
        assertEquals("7°", HomeTexts.temperatureText(6.5))
        assertEquals("12°", HomeTexts.temperatureText(12.0))
        assertEquals("-2°", HomeTexts.temperatureText(-2.5))
        assertEquals("-3°", HomeTexts.temperatureText(-2.51))
    }
}
