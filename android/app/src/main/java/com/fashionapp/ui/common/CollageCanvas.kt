package com.fashionapp.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.fashionapp.ui.theme.WearonColors
import kotlin.math.min

/**
 * FR-40 collage drawn on an android [Canvas] (share cards FR-43, outfit board FR-45): same layout as the app's
 * OutfitCollage. Transparent photos sit as they are; opaque ones on a white rounded card with a light shadow.
 */
object CollageCanvas {

    private const val PIECE_CORNER = 14f
    private const val DEFAULT_PHOTO_SIZE = 600

    private val white = WearonColors.White.toArgb()
    private val line = WearonColors.Line.toArgb()

    /** Loads the given Coil models as software bitmaps. A photo that fails to load is left out. */
    suspend fun loadPhotos(context: Context, models: List<Any>, size: Int = DEFAULT_PHOTO_SIZE): Map<Any, Bitmap> {
        val photos = mutableMapOf<Any, Bitmap>()
        models.distinct().forEach { model ->
            val request = ImageRequest.Builder(context).data(model).allowHardware(false).size(size).build()
            val result = context.imageLoader.execute(request)
            if (result is SuccessResult) photos[model] = result.drawable.toBitmap()
        }
        return photos
    }

    fun drawCollage(canvas: Canvas, area: RectF, pieces: List<CollagePiece>, photos: Map<Any, Bitmap>) {
        OutfitCollageLayout.place(pieces).forEach { (piece, rect) ->
            val box = RectF(
                area.left + area.width() * rect.left, area.top + area.height() * rect.top,
                area.left + area.width() * rect.right, area.top + area.height() * rect.bottom
            )
            val photo = piece.image?.let { photos[it] }
            if (photo == null) {
                canvas.drawRoundRect(box, PIECE_CORNER, PIECE_CORNER, fill(line))
            } else {
                drawPiece(canvas, box, photo)
            }
        }
    }

    /** Fits (contain) the photo in its box. Opaque photos sit on a white rounded card with a light shadow. */
    private fun drawPiece(canvas: Canvas, box: RectF, photo: Bitmap) {
        val transparent = ImageTransparency.hasTransparentCorners(photo.width, photo.height) { x, y ->
            photo.getPixel(x, y) ushr 24
        }
        val pad = if (transparent) 0f else 8f
        val fitted = contain(photo.width, photo.height, RectF(box.left + pad, box.top + pad, box.right - pad, box.bottom - pad))
        if (!transparent) {
            val card = RectF(fitted.left - pad, fitted.top - pad, fitted.right + pad, fitted.bottom + pad)
            val cardPaint = fill(white).apply { setShadowLayer(8f, 0f, 6f, SHADOW) }
            canvas.drawRoundRect(card, PIECE_CORNER, PIECE_CORNER, cardPaint)
        }
        canvas.drawBitmap(photo, Rect(0, 0, photo.width, photo.height), fitted, Paint(Paint.FILTER_BITMAP_FLAG))
    }

    /** [box] shrunk to the source aspect ratio and centered (contain). */
    fun contain(srcWidth: Int, srcHeight: Int, box: RectF): RectF {
        if (srcWidth <= 0 || srcHeight <= 0) return box
        val scale = min(box.width() / srcWidth, box.height() / srcHeight)
        val w = srcWidth * scale
        val h = srcHeight * scale
        val left = box.left + (box.width() - w) / 2
        val top = box.top + (box.height() - h) / 2
        return RectF(left, top, left + w, top + h)
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    // drop-shadow 0 6 8 #0000001F (ui-spec '코디 그림')
    private const val SHADOW = 0x1F000000
}
