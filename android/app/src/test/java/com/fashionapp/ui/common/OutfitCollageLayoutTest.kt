package com.fashionapp.ui.common

import com.fashionapp.data.model.ClothesCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutfitCollageLayoutTest {

    private fun piece(key: String, category: ClothesCategory?, name: String = key, isNew: Boolean = false) =
        CollagePiece(key, category, name, image = "/api/images/$key.png", isNew = isNew)

    private val coat = piece("coat", ClothesCategory.OUTER, "코트")
    private val knit = piece("knit", ClothesCategory.TOP, "니트")
    private val jeans = piece("jeans", ClothesCategory.BOTTOM, "청바지")
    private val boots = piece("boots", ClothesCategory.SHOES, "부츠")
    private val bag = piece("bag", ClothesCategory.ETC, "가방")

    private fun List<PlacedPiece>.rectOf(key: String) = single { it.piece.key == key }.rect

    private fun overlaps(a: CollageRect, b: CollageRect) =
        a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

    @Test
    fun `same input gives the same layout`() {
        val pieces = listOf(knit, jeans, boots, coat, bag)
        assertEquals(OutfitCollageLayout.place(pieces), OutfitCollageLayout.place(pieces.toList()))
    }

    @Test
    fun `with an outer the outer is top left and the top moves to the top right`() {
        val placed = OutfitCollageLayout.place(listOf(coat, knit, jeans, boots))
        assertEquals(CollageRect(0.04f, 0.03f, 0.50f, 0.50f), placed.rectOf("coat"))
        assertEquals(CollageRect(0.55f, 0.05f, 0.95f, 0.33f), placed.rectOf("knit"))
        assertEquals(CollageRect(0.57f, 0.38f, 0.93f, 0.96f), placed.rectOf("jeans"))
        assertEquals(CollageRect(0.08f, 0.68f, 0.48f, 0.88f), placed.rectOf("boots"))
    }

    @Test
    fun `without an outer the top is top left and the bottom takes the right side`() {
        val placed = OutfitCollageLayout.place(listOf(knit, jeans, boots))
        assertEquals(CollageRect(0.04f, 0.04f, 0.50f, 0.45f), placed.rectOf("knit"))
        assertEquals(CollageRect(0.55f, 0.04f, 0.95f, 0.92f), placed.rectOf("jeans"))
        assertEquals(CollageRect(0.05f, 0.68f, 0.50f, 0.90f), placed.rectOf("boots"))
    }

    @Test
    fun `an extra piece sits small at the middle left, unclassified and unknown kinds too`() {
        val etc = CollageRect(0.08f, 0.50f, 0.45f, 0.66f)
        assertEquals(etc, OutfitCollageLayout.place(listOf(knit, jeans, boots, bag)).rectOf("bag"))
        assertEquals(etc, OutfitCollageLayout.place(listOf(coat, knit, jeans, boots, bag)).rectOf("bag"))
        assertEquals(etc, OutfitCollageLayout.place(listOf(knit, piece("x", null))).rectOf("x"))
        assertEquals(etc, OutfitCollageLayout.place(listOf(knit, piece("u", ClothesCategory.UNCLASSIFIED))).rectOf("u"))
    }

    @Test
    fun `no piece overlaps another, with or without outer and extra`() {
        listOf(
            listOf(coat, knit, jeans, boots, bag),
            listOf(knit, jeans, boots, bag),
            listOf(knit, piece("knit2", ClothesCategory.TOP), jeans, boots)
        ).forEach { pieces ->
            val rects = OutfitCollageLayout.place(pieces).map { it.rect }
            assertEquals(pieces.size, rects.size)
            rects.forEachIndexed { i, a ->
                rects.drop(i + 1).forEach { b -> assertFalse("$a overlaps $b", overlaps(a, b)) }
                assertTrue(a.left >= 0f && a.top >= 0f && a.right <= 1f && a.bottom <= 1f)
            }
        }
    }

    @Test
    fun `drawing order is bottom, top, outer, shoes, extra whatever the input order`() {
        val placed = OutfitCollageLayout.place(listOf(bag, boots, coat, knit, jeans))
        assertEquals(listOf("jeans", "knit", "coat", "boots", "bag"), placed.map { it.piece.key })
    }

    @Test
    fun `two pieces of one kind share the slot side by side in input order`() {
        val shirt = piece("shirt", ClothesCategory.TOP)
        val placed = OutfitCollageLayout.place(listOf(knit, shirt, jeans))
        val first = placed.rectOf("knit")
        val second = placed.rectOf("shirt")
        assertEquals(0.04f, first.left, 1e-6f)
        assertEquals(0.50f, second.right, 1e-6f)
        assertTrue(first.right < second.left)
        assertEquals(first.width, second.width, 1e-6f)
    }

    @Test
    fun `corners all transparent means a cut-out photo`() {
        assertTrue(ImageTransparency.hasTransparentCorners(10, 20) { _, _ -> 0 })
        // the middle is opaque but only the corners count
        assertTrue(ImageTransparency.hasTransparentCorners(3, 3) { x, y -> if (x == 1 && y == 1) 255 else 0 })
    }

    @Test
    fun `opaque corners mean the background is still there`() {
        assertFalse(ImageTransparency.hasTransparentCorners(10, 20) { _, _ -> 255 })
        // one opaque corner is enough to treat it as opaque
        assertFalse(ImageTransparency.hasTransparentCorners(10, 20) { x, y -> if (x == 9 && y == 19) 255 else 0 })
        assertFalse(ImageTransparency.hasTransparentCorners(0, 0) { _, _ -> 0 })
    }

    @Test
    fun `corners are read at the four edges of the image`() {
        val read = mutableListOf<Pair<Int, Int>>()
        ImageTransparency.hasTransparentCorners(4, 6) { x, y -> read += x to y; 0 }
        assertEquals(setOf(0 to 0, 3 to 0, 0 to 5, 3 to 5), read.toSet())
    }

    @Test
    fun `content description lists names joined by a middle dot`() {
        assertEquals("코디: 니트 · 청바지 · 부츠", OutfitCollageText.contentDescription(listOf(knit, jeans, boots)))
    }

    @Test
    fun `content description names the new piece`() {
        val newShirt = piece("new", ClothesCategory.TOP, "흰 셔츠", isNew = true)
        assertEquals(
            "코디: 흰 셔츠 · 청바지 · 부츠, 새 옷 흰 셔츠 포함",
            OutfitCollageText.contentDescription(listOf(newShirt, jeans, boots))
        )
    }
}
