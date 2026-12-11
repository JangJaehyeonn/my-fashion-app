package com.fashionapp.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** FR-43 (#143): the story card collage fills at least 60% of the card height; the feed card stays as it was. */
class OutfitShareLayoutTest {

    private val delta = 0.01f

    @Test
    fun `story week grid covers at least 60 percent of the card height for 3 to 7 recorded days`() {
        // 3..5 days add the summary cell; 6 and 7 days do not
        val cellCounts = listOf(4, 5, 6, 6, 7)
        cellCounts.forEach { count ->
            val cells = OutfitShareLayout.weekCells(ShareRatio.STORY, count)
            val share = OutfitShareLayout.heightShare(ShareRatio.STORY, cells)
            assertTrue("cells=$count share=$share", share >= OutfitShareLayout.STORY_MIN_COLLAGE_SHARE)
        }
    }

    @Test
    fun `story week grid reaches down to the footer without empty space`() {
        val cells = OutfitShareLayout.weekCells(ShareRatio.STORY, 4)

        assertEquals(190f, cells.first().top, delta)
        assertEquals(1920f - 170f, cells.last().bottom, delta)
        assertEquals(771f, cells.first().height, delta)
    }

    @Test
    fun `story situation collage covers at least 60 percent of the card height`() {
        val area = OutfitShareLayout.situationCollage(ShareRatio.STORY)

        assertTrue(area.height / ShareRatio.STORY.height >= OutfitShareLayout.STORY_MIN_COLLAGE_SHARE)
    }

    @Test
    fun `feed week grid keeps its original cell sizes`() {
        val two = OutfitShareLayout.weekCells(ShareRatio.FEED, 4)
        assertEquals(CardBox(64f, 190f, 369.33f, 676f), two[0].rounded())
        assertEquals(CardBox(64f, 694f, 369.33f, 1180f), two[3].rounded())

        val three = OutfitShareLayout.weekCells(ShareRatio.FEED, 7)
        assertEquals(318f, three[0].height, delta)
        assertEquals(1180f, three[6].bottom, delta)
    }

    @Test
    fun `feed situation collage keeps its original area`() {
        assertEquals(CardBox(64f, 300f, 1016f, 1150f), OutfitShareLayout.situationCollage(ShareRatio.FEED))
    }

    @Test
    fun `piece names wrap to at most two lines`() {
        assertEquals(2, OutfitShareLayout.NAMES_MAX_LINES)
    }

    private fun CardBox.rounded() = CardBox(r(left), r(top), r(right), r(bottom))

    private fun r(value: Float) = Math.round(value * 100) / 100f
}
