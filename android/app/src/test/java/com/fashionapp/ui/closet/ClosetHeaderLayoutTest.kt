package com.fashionapp.ui.closet

import com.fashionapp.ui.closet.ClosetHeaderItem.BODY_STATE
import com.fashionapp.ui.closet.ClosetHeaderItem.CHIPS
import com.fashionapp.ui.closet.ClosetHeaderItem.COMBO_HINT
import com.fashionapp.ui.closet.ClosetHeaderItem.NEXT_BEST
import com.fashionapp.ui.closet.ClosetHeaderItem.REGISTER_PROGRESS
import com.fashionapp.ui.closet.ClosetHeaderItem.SAMPLE_NOTICE
import com.fashionapp.ui.closet.ClosetHeaderItem.SORT
import com.fashionapp.ui.closet.ClosetHeaderItem.SUMMARY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** FR-42 (#166): header items are full-width items of the one closet grid, so the whole tab scrolls together. */
class ClosetHeaderLayoutTest {

    private fun headers(
        sample: Boolean = false,
        hint: Boolean = false,
        nextBest: Boolean = false,
        registering: Boolean = false,
        body: ClosetBody = ClosetBody.GRID
    ) = ClosetList.headerItems(sample, hint, nextBest, registering, body)

    @Test
    fun `every header element goes into the grid in the old top-to-bottom order`() {
        assertEquals(
            listOf(SAMPLE_NOTICE, SUMMARY, COMBO_HINT, NEXT_BEST, CHIPS, SORT, REGISTER_PROGRESS),
            headers(sample = true, hint = true, nextBest = true, registering = true)
        )
    }

    @Test
    fun `a plain loaded closet has summary, chips and sort above the cards`() {
        assertEquals(listOf(SUMMARY, CHIPS, SORT), headers())
    }

    @Test
    fun `next best card only shows above a loaded grid`() {
        assertEquals(listOf(SUMMARY, CHIPS, SORT, BODY_STATE), headers(nextBest = true, body = ClosetBody.EMPTY_FILTERED))
        assertEquals(listOf(SUMMARY, NEXT_BEST, CHIPS, SORT), headers(nextBest = true))
    }

    @Test
    fun `loading, failed and empty states sit under the header items in the same scroll`() {
        listOf(ClosetBody.LOADING, ClosetBody.FAILED, ClosetBody.EMPTY, ClosetBody.EMPTY_FILTERED).forEach { body ->
            val items = headers(sample = true, registering = true, body = body)
            assertEquals(BODY_STATE, items.last())
            assertEquals(listOf(SAMPLE_NOTICE, SUMMARY, CHIPS, SORT, REGISTER_PROGRESS, BODY_STATE), items)
        }
    }

    @Test
    fun `changing a chip after scrolling down goes back up to the chip row`() {
        val items = headers(sample = true, hint = true, nextBest = true)
        val chipIndex = items.indexOf(CHIPS)
        assertEquals(4, chipIndex)
        // scrolled into the cards (first visible item is well past the headers)
        assertEquals(chipIndex, ClosetList.scrollTargetOnViewChange(items, firstVisibleIndex = items.size + 6))
        // the chip row itself is at the top edge (partly hidden)
        assertEquals(chipIndex, ClosetList.scrollTargetOnViewChange(items, firstVisibleIndex = chipIndex))
    }

    @Test
    fun `changing a chip while the header is still visible does not move the list`() {
        val items = headers(nextBest = true)
        assertNull(ClosetList.scrollTargetOnViewChange(items, firstVisibleIndex = 0))
        assertNull(ClosetList.scrollTargetOnViewChange(items, firstVisibleIndex = items.indexOf(CHIPS) - 1))
    }
}
