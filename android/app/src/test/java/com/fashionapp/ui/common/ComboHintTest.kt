package com.fashionapp.ui.common

import com.fashionapp.data.model.ClosetSummary
import com.fashionapp.data.model.ClothesCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** FR-39: the zero-combo line uses the server's missing kinds with the right object particle. */
class ComboHintTest {

    @Test
    fun `shoes takes 을 because 발 ends in a consonant`() {
        assertEquals("신발을 1벌 등록하면 코디를 만들 수 있어요", ComboHint.text(0, listOf(ClothesCategory.SHOES)))
    }

    @Test
    fun `top and bottom take 를 because 의 has no final consonant`() {
        assertEquals("상의를 1벌 등록하면 코디를 만들 수 있어요", ComboHint.text(0, listOf(ClothesCategory.TOP)))
        assertEquals("하의를 1벌 등록하면 코디를 만들 수 있어요", ComboHint.text(0, listOf(ClothesCategory.BOTTOM)))
    }

    @Test
    fun `several kinds are joined with a middle dot and register one of each`() {
        assertEquals(
            "하의·신발을 1벌씩 등록하면 코디를 만들 수 있어요",
            ComboHint.text(0, listOf(ClothesCategory.BOTTOM, ClothesCategory.SHOES))
        )
        assertEquals(
            "상의·하의를 1벌씩 등록하면 코디를 만들 수 있어요",
            ComboHint.text(0, listOf(ClothesCategory.TOP, ClothesCategory.BOTTOM))
        )
    }

    @Test
    fun `no line when combos exist, nothing is missing or the count is unknown`() {
        assertNull(ComboHint.text(3, listOf(ClothesCategory.SHOES)))
        assertNull(ComboHint.text(0, emptyList()))
        assertNull(ComboHint.text(null, listOf(ClothesCategory.SHOES)))
    }

    @Test
    fun `the summary drops unknown kinds and an old server means nothing missing`() {
        assertEquals(listOf(ClothesCategory.SHOES), ClosetSummary(0, listOf(null, ClothesCategory.SHOES)).missing)
        assertEquals(emptyList<ClothesCategory>(), ClosetSummary(0).missing)
    }

    @Test
    fun `particle follows the last syllable`() {
        assertEquals("을", ComboHint.objectParticle("신발"))
        assertEquals("를", ComboHint.objectParticle("아우터"))
        assertEquals("를", ComboHint.objectParticle(""))
    }
}
