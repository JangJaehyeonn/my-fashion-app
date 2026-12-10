package com.fashionapp.ui.login

import org.junit.Assert.assertEquals
import org.junit.Test

/** FR-41: the login gradient area shows the one-line intro and exactly three strength chips. */
class LoginHeroTextTest {

    @Test
    fun `hero shows the tagline and three strength chips from ui-spec`() {
        assertEquals("잘 사게 도와주는 AI 옷장", LOGIN_TAGLINE)
        assertEquals(
            listOf("매장에서 찍으면 살까 말까 판정", "+N 코디로 얼마나 입을지 숫자로", "날씨에 맞춘 오늘 코디"),
            LOGIN_STRENGTHS
        )
    }
}
