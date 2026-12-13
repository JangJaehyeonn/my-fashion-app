package com.fashionapp.ui.outfittryon

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import androidx.compose.ui.graphics.toArgb
import com.fashionapp.ui.common.CollageCanvas
import com.fashionapp.ui.common.CollagePiece
import com.fashionapp.ui.theme.WearonColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * FR-45 outfit board: the picked pieces in the FR-40 flat-lay layout on an opaque white 1024×1280 PNG.
 * This one image is the garmentImage of an outfit fitting (person photo + board = 2 input images).
 */
object OutfitBoardRenderer {

    const val WIDTH = 1024
    const val HEIGHT = 1280
    private const val MARGIN = 24f
    private const val PHOTO_SIZE = 700

    private val white = WearonColors.White.toArgb()

    suspend fun renderPng(context: Context, pieces: List<CollagePiece>): ByteArray {
        val photos = CollageCanvas.loadPhotos(context, pieces.mapNotNull { it.image }, PHOTO_SIZE)
        return withContext(Dispatchers.Default) {
            val bitmap = render(pieces, photos)
            ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                bitmap.recycle()
                out.toByteArray()
            }
        }
    }

    fun render(pieces: List<CollagePiece>, photos: Map<Any, Bitmap>): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        // not transparent: the model reads a plain white board more reliably
        canvas.drawColor(white)
        CollageCanvas.drawCollage(canvas, RectF(MARGIN, MARGIN, WIDTH - MARGIN, HEIGHT - MARGIN), pieces, photos)
        return bitmap
    }
}
