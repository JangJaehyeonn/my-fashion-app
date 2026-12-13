package com.fashionapp.ui.outfittryon

/** FR-45 result screen: whether the two buttons fit side by side with their labels on one line. */
object ResultButtonLayout {

    /**
     * True when the widest label plus the button's inner padding fits half of the row (minus the gap between the
     * buttons). Otherwise the buttons stack, so the text is never shrunk, wrapped or cut.
     */
    fun fitsSideBySide(labelWidthPx: Int, rowWidthPx: Int, gapPx: Int, paddingPx: Int): Boolean {
        val half = (rowWidthPx - gapPx) / 2
        return labelWidthPx + paddingPx <= half
    }
}
