package com.fashionapp.ui.outfittryon

import com.fashionapp.ui.common.CollagePiece

/**
 * Draws the FR-45 outfit board PNG for [pieces]. Injected (FR-48) so the meme card ViewModel can make
 * avatar fittings day by day without a screen Context, and tests can use a fake board.
 */
fun interface OutfitBoardMaker {
    suspend fun png(pieces: List<CollagePiece>): ByteArray
}
