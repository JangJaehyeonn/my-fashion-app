package com.fashionapp.ui.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** FR-41 (2026-12-11 fix): the login gradient is about 28% of the screen, capped at 240dp, with 32dp chips. */
class LoginHeroLayoutTest {

    @Test
    fun `hero is about 28 percent of the reference 780dp screen`() {
        assertEquals(218, loginHeroHeightDp(780))
    }

    @Test
    fun `hero height is capped at 240dp on tall screens`() {
        assertEquals(240, loginHeroHeightDp(900))
        assertEquals(240, loginHeroHeightDp(1280))
    }

    @Test
    fun `hero stays well below the old 45 percent so the OAuth buttons fit`() {
        listOf(640, 720, 780, 840).forEach { h ->
            assertTrue("height $h", loginHeroHeightDp(h) <= (h * 0.3f).toInt())
        }
    }

    @Test
    fun `strength chips are 32dp tall`() {
        assertEquals(32, LOGIN_CHIP_HEIGHT_DP)
    }
}
