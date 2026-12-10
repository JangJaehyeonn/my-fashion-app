package com.fashionapp.ui.purchase

import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.PurchaseItem
import com.fashionapp.data.model.PurchaseOutfit
import com.fashionapp.ui.common.OutfitCollageText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PurchaseResultFormatterTest {

    @Test
    fun `cost per wear line is shown when the server sends it`() {
        val result = sampleResult().copy(price = 59_000, costPerWear = 2_950, expectedWears = 20)
        val ui = PurchaseResultFormatter.format(result, emptyMap())
        assertEquals("한 번 입을 때 약 2,950원 · 1년에 예상 20회", ui.costPerWearText)
        assertTrue(ui.hasCostPerWear)
        assertEquals("59,000원 · 직접 입력", ui.priceText)
    }

    @Test
    fun `null cost per wear shows the waiting message`() {
        val ui = PurchaseResultFormatter.format(sampleResult(), emptyMap())
        assertEquals(PurchaseResultFormatter.MSG_COST_PENDING, ui.costPerWearText)
        assertFalse(ui.hasCostPerWear)
        assertNull(ui.priceText)
    }

    @Test
    fun `unknown attributes are left out of the chips`() {
        val result = sampleResult().copy(
            item = PurchaseItem(ClothesCategory.OUTER, null, "트렌치", "레귤러", null, null, "FALL")
        )
        assertEquals(listOf("아우터", "레귤러", "가을"), PurchaseResultFormatter.attributeChips(result))
    }

    @Test
    fun `gap box only when the server sends a gap`() {
        assertNull(PurchaseResultFormatter.format(sampleResult(), emptyMap()).gap)
        val ui = PurchaseResultFormatter.format(sampleResult().copy(gap = "밝은 하의가 없어요"), emptyMap())
        assertEquals("밝은 하의가 없어요", ui.gap)
    }

    @Test
    fun `combo line depends on whether combos grow`() {
        assertEquals(PurchaseResultFormatter.MSG_COMBO_UP, PurchaseResultFormatter.format(sampleResult(plus = 3), emptyMap()).comboLine)
        assertEquals(PurchaseResultFormatter.MSG_COMBO_SAME, PurchaseResultFormatter.format(sampleResult(plus = 0), emptyMap()).comboLine)
    }

    @Test
    fun `combo title says combos do not grow when plus is zero`() {
        assertEquals("이 옷으로는 코디가 늘지 않아요", PurchaseResultFormatter.format(sampleResult(plus = 0), emptyMap()).comboTitle)
    }

    @Test
    fun `combo title keeps the growing wording when plus is one or more`() {
        assertEquals("이 옷을 사면 코디가 늘어나요", PurchaseResultFormatter.format(sampleResult(plus = 1), emptyMap()).comboTitle)
        assertEquals("이 옷을 사면 코디가 늘어나요", PurchaseResultFormatter.format(sampleResult(plus = 3), emptyMap()).comboTitle)
    }

    private fun closetPiece(id: String, category: ClothesCategory, name: String?, color: String? = null) =
        Clothes(id, "/api/images/$id.png", category, color, name, createdAt = null)

    @Test
    fun `combos show at most four representatives for the 2-column grid`() {
        val outfits = (1..6).map { PurchaseOutfit(listOf("jeans"), "코디 $it") }
        val ui = PurchaseResultFormatter.format(sampleResult().copy(outfits = outfits), emptyMap())
        assertEquals(listOf("코디 1", "코디 2", "코디 3", "코디 4"), ui.outfits.map { it.label })
    }

    @Test
    fun `combo collage puts the new piece first, marked new, with closet kinds and names`() {
        val closet = listOf(
            closetPiece("jeans", ClothesCategory.BOTTOM, "연청 청바지"),
            closetPiece("boots", ClothesCategory.SHOES, null, color = "검정")
        ).associateBy { it.id }
        val photo = byteArrayOf(1, 2, 3)
        val result = sampleResult().copy(outfits = listOf(PurchaseOutfit(listOf("jeans", "boots"), "출근")))

        val card = PurchaseResultFormatter.format(result, closet, photo).outfits.single()

        val newPiece = card.pieces.first()
        assertTrue(newPiece.isNew)
        assertEquals("울 니트", newPiece.name)
        assertEquals(ClothesCategory.TOP, newPiece.category)
        assertSame(photo, newPiece.image)
        assertEquals(listOf("jeans", "boots"), card.pieces.drop(1).map { it.key })
        assertEquals(listOf(ClothesCategory.BOTTOM, ClothesCategory.SHOES), card.pieces.drop(1).map { it.category })
        assertTrue(card.pieces.drop(1).none { it.isNew })
        assertEquals("울 니트 · 연청 청바지 · 검정 신발", card.namesText)
        assertEquals(
            "코디: 울 니트 · 연청 청바지 · 검정 신발, 새 옷 울 니트 포함",
            OutfitCollageText.contentDescription(card.pieces)
        )
    }

    @Test
    fun `closet pieces not loaded yet are placeholders named 내 옷`() {
        val result = sampleResult().copy(outfits = listOf(PurchaseOutfit(listOf("jeans"), null)))
        val piece = PurchaseResultFormatter.format(result, emptyMap()).outfits.single().pieces[1]
        assertEquals(PurchaseResultFormatter.DEFAULT_CLOSET_NAME, piece.name)
        assertNull(piece.category)
        assertNull(piece.image)
    }
}
