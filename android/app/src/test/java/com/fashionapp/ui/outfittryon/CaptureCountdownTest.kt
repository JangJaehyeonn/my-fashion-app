package com.fashionapp.ui.outfittryon

import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** FR-45: 3-second automatic shot when all checks pass, and the outfit selection rules. */
class CaptureCountdownTest {

    @Test
    fun `all checks passing for 3 seconds fires once`() {
        val countdown = CaptureCountdown()

        assertEquals(CountdownState.Counting(3), countdown.onFrame(ready = true, nowMillis = 10_000))
        assertEquals(CountdownState.Counting(3), countdown.onFrame(ready = true, nowMillis = 10_500))
        assertEquals(CountdownState.Counting(2), countdown.onFrame(ready = true, nowMillis = 11_000))
        assertEquals(CountdownState.Counting(1), countdown.onFrame(ready = true, nowMillis = 12_400))
        assertEquals(CountdownState.Fire, countdown.onFrame(ready = true, nowMillis = 13_000))
        // stays idle after the shot until reset
        assertEquals(CountdownState.Idle, countdown.onFrame(ready = true, nowMillis = 16_500))
    }

    @Test
    fun `a failing check resets the countdown`() {
        val countdown = CaptureCountdown()
        countdown.onFrame(ready = true, nowMillis = 0)
        countdown.onFrame(ready = true, nowMillis = 2_500)

        assertEquals(CountdownState.Idle, countdown.onFrame(ready = false, nowMillis = 2_800))
        assertEquals(CountdownState.Counting(3), countdown.onFrame(ready = true, nowMillis = 3_000))
        assertEquals(CountdownState.Counting(1), countdown.onFrame(ready = true, nowMillis = 5_900))
        assertEquals(CountdownState.Fire, countdown.onFrame(ready = true, nowMillis = 6_000))
    }

    @Test
    fun `reset after a shot allows the next countdown`() {
        val countdown = CaptureCountdown()
        countdown.onFrame(ready = true, nowMillis = 0)
        assertEquals(CountdownState.Fire, countdown.onFrame(ready = true, nowMillis = 3_000))

        countdown.reset()

        assertEquals(CountdownState.Counting(3), countdown.onFrame(ready = true, nowMillis = 9_000))
    }

    private fun piece(id: String, category: ClothesCategory) =
        Clothes(id = id, imageUrl = "/img/$id.jpg", category = category, color = "블랙", name = id, createdAt = null)

    @Test
    fun `a look keeps its outer, top, bottom and shoes and leaves bags out`() {
        val look = listOf(
            piece("bag", ClothesCategory.ETC),
            piece("shoes", ClothesCategory.SHOES),
            piece("top", ClothesCategory.TOP),
            piece("top2", ClothesCategory.TOP),
            piece("bottom", ClothesCategory.BOTTOM),
            piece("coat", ClothesCategory.OUTER)
        )

        val selection = OutfitSelection.of(look)

        assertEquals(listOf("coat", "top", "bottom", "shoes"), selection.ids)
        assertEquals(4, selection.count)
    }

    @Test
    fun `picking replaces the slot, unwearable kinds are ignored, removing empties the slot`() {
        val selection = OutfitSelection()
            .with(piece("top", ClothesCategory.TOP))
            .with(piece("top2", ClothesCategory.TOP))
            .with(piece("bag", ClothesCategory.ETC))
            .with(piece("?", ClothesCategory.UNCLASSIFIED))

        assertEquals(listOf("top2"), selection.ids)
        assertTrue(selection.without(ClothesCategory.TOP).isEmpty)
        assertNull(selection[ClothesCategory.SHOES])
    }

    @Test
    fun `start button label and rule`() {
        assertEquals("3벌 입혀보기", OutfitTryOnCopy.startLabel(3))
        assertEquals(false, OutfitTryOnCopy.canStart(0, isProcessing = false, remaining = 3))
        assertEquals(true, OutfitTryOnCopy.canStart(1, isProcessing = false, remaining = null))
        assertEquals(false, OutfitTryOnCopy.canStart(2, isProcessing = false, remaining = 0))
        assertEquals(false, OutfitTryOnCopy.canStart(2, isProcessing = true, remaining = 2))
        assertEquals("+ 아우터 고르기", OutfitTryOnCopy.slotPick(ClothesCategory.OUTER))
        // issue #152: one short line so the outlined button never wraps
        assertEquals("다시 만들기 · 2회", OutfitTryOnCopy.retryLabel(2))
        assertEquals("다시 만들기", OutfitTryOnCopy.retryLabel(null))
        assertEquals("이번 주 내 사진 입어보기 2 / 3회 남음", OutfitTryOnCopy.weeklyLine(2))
    }
}
