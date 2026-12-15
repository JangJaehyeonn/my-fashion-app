package com.fashionapp

import org.junit.Assert.assertEquals
import org.junit.Test

class ApplicationIdTest {

    @Test
    fun applicationIdIsWearon() {
        assertEquals("com.wearon.app", BuildConfig.APPLICATION_ID)
    }
}
