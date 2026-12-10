package com.fashionapp.ui.home

import com.fashionapp.data.model.ClosetOutfit
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.ui.common.OutfitCollageLayout
import com.fashionapp.ui.common.OutfitCollageText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LookCardCollageTest {

    private fun clothes(id: String, category: ClothesCategory, name: String?, color: String? = null) =
        Clothes(id, "/api/images/$id.png", category, color, name, createdAt = null)

    private val coat = clothes("coat", ClothesCategory.OUTER, "트렌치코트")
    private val top = clothes("top", ClothesCategory.TOP, "흰 셔츠")
    private val pants = clothes("pants", ClothesCategory.BOTTOM, null, color = "네이비")
    private val shoes = clothes("shoes", ClothesCategory.SHOES, "로퍼")

    @Test
    fun `look card becomes collage pieces with names in display order`() {
        val look = ClosetOutfit(listOf(shoes, pants, top, coat), "가을 출근", "미니멀").toLookCard()
        val pieces = look.collagePieces()

        assertEquals(listOf("coat", "top", "pants", "shoes"), pieces.map { it.key })
        assertEquals(listOf("트렌치코트", "흰 셔츠", "네이비 하의", "로퍼"), pieces.map { it.name })
        assertEquals("/api/images/coat.png", pieces.first().image)
        assertTrue(pieces.none { it.isNew })
        assertEquals("코디: 트렌치코트 · 흰 셔츠 · 네이비 하의 · 로퍼", OutfitCollageText.contentDescription(pieces))
    }

    @Test
    fun `the same look always lays out the same way`() {
        val first = ClosetOutfit(listOf(top, pants, shoes), "편한 하루", "캐주얼").toLookCard().collagePieces()
        val again = ClosetOutfit(listOf(top, pants, shoes), "편한 하루", "캐주얼").toLookCard().collagePieces()
        assertEquals(OutfitCollageLayout.place(first), OutfitCollageLayout.place(again))
    }
}
