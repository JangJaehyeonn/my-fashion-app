package com.fashionapp.ui.mypage

import org.junit.Assert.assertEquals
import org.junit.Test

class LoginMethodLabelTest {

    @Test
    fun `local provider shows id login`() {
        assertEquals("아이디 로그인", LoginMethodLabel.of("local"))
    }

    @Test
    fun `google provider shows Google`() {
        assertEquals("Google", LoginMethodLabel.of("google"))
    }

    @Test
    fun `kakao provider shows Kakao`() {
        assertEquals("Kakao", LoginMethodLabel.of("kakao"))
    }

    @Test
    fun `provider value is matched case-insensitively`() {
        assertEquals("Google", LoginMethodLabel.of("GOOGLE"))
        assertEquals("Kakao", LoginMethodLabel.of(" Kakao "))
    }

    @Test
    fun `unknown or missing provider shows nothing`() {
        assertEquals("", LoginMethodLabel.of(null))
        assertEquals("", LoginMethodLabel.of("naver"))
    }
}
