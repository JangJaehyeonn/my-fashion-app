package com.fashionapp.ui.home

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import androidx.core.graphics.drawable.toBitmap
import com.fashionapp.ui.common.CollagePiece
import com.fashionapp.ui.common.ImageTransparency
import com.fashionapp.ui.common.OutfitCollageLayout
import com.fashionapp.ui.theme.WearonColors
import java.io.File
import kotlin.math.min

/**
 * FR-43: draws an outfit share card (week or situation) on the device and hands it to the share sheet,
 * the same way as the FR-33 result card. The PNG stays in the app cache ("share/") and is never uploaded.
 */
object OutfitShareRenderer {

    private const val DIR = "share"
    private const val FILE = "wearon_outfit.png"
    private const val MARGIN = OutfitShareLayout.MARGIN
    private const val CELL_CORNER = 28f
    private const val PIECE_CORNER = 14f
    private const val PHOTO_SIZE = 600

    private val ink = WearonColors.Ink.toArgb()
    private val ivory = WearonColors.Ivory.toArgb()
    private val beige = WearonColors.Beige.toArgb()
    private val white = WearonColors.White.toArgb()
    private val sub = WearonColors.SubText.toArgb()
    private val accent = WearonColors.Accent.toArgb()
    private val tint = WearonColors.TintLavender.toArgb()
    private val line = WearonColors.Line.toArgb()
    private val hero = WearonColors.HeroGradient.map { it.toArgb() }.toIntArray()

    /** Loads every photo the card draws (software bitmaps). A photo that fails to load is left out. */
    suspend fun loadPhotos(context: Context, content: OutfitShareContent): Map<Any, Bitmap> {
        val pieces = when (content) {
            is OutfitShareContent.Week -> content.cells.flatMap { it.pieces }
            is OutfitShareContent.Situation -> content.pieces
        }
        val photos = mutableMapOf<Any, Bitmap>()
        pieces.mapNotNull { it.image }.distinct().forEach { model ->
            val request = ImageRequest.Builder(context).data(model).allowHardware(false).size(PHOTO_SIZE).build()
            val result = context.imageLoader.execute(request)
            if (result is SuccessResult) photos[model] = result.drawable.toBitmap()
        }
        return photos
    }

    fun render(content: OutfitShareContent, ratio: ShareRatio, photos: Map<Any, Bitmap>): Bitmap {
        val bitmap = Bitmap.createBitmap(ratio.width, ratio.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(ivory)
        when (content) {
            is OutfitShareContent.Week -> drawWeek(canvas, ratio, content, photos)
            is OutfitShareContent.Situation -> drawSituation(canvas, ratio, content, photos)
        }
        return bitmap
    }

    fun save(context: Context, bitmap: Bitmap): Uri {
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        val file = File(dir, FILE)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    /** Chooser intent that lets the receiving app read [uri] only. */
    fun shareIntent(uri: Uri): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "코디 공유")
    }

    // ---- week card: title + period / 3-column grid of days (+ summary cell) / footer + logo ----

    private fun drawWeek(canvas: Canvas, ratio: ShareRatio, content: OutfitShareContent.Week, photos: Map<Any, Bitmap>) {
        val width = ratio.width.toFloat()
        val height = ratio.height.toFloat()
        val period = textPaint(36f, sub, bold = false).apply { textAlign = Paint.Align.RIGHT }
        canvas.drawText(content.periodText, width - MARGIN, 136f, period)
        val title = textPaint(60f, ink, bold = true)
        val titleWidth = width - MARGIN * 2 - period.measureText(content.periodText) - 24f
        canvas.drawText(ellipsize(content.title, title, titleWidth), MARGIN, 136f, title)

        val cellCount = content.cells.size + if (content.summaryCellText != null) 1 else 0
        val rects = OutfitShareLayout.weekCells(ratio, cellCount).map { it.toRectF() }
        content.cells.forEachIndexed { index, cell -> drawDayCell(canvas, rects[index], cell, photos) }
        content.summaryCellText?.let { drawSummaryCell(canvas, rects[content.cells.size], it) }

        val logo = textPaint(40f, ink, bold = true).apply {
            letterSpacing = 0.2f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(content.logo, width - MARGIN, height - 72f, logo)
        val footer = textPaint(44f, ink, bold = true)
        val footerWidth = width - MARGIN * 2 - logo.measureText(content.logo) - 24f
        canvas.drawText(ellipsize(content.footerText, footer, footerWidth), MARGIN, height - 72f, footer)
    }

    private fun drawDayCell(canvas: Canvas, cell: RectF, day: ShareDayCell, photos: Map<Any, Bitmap>) {
        canvas.drawRoundRect(cell, CELL_CORNER, CELL_CORNER, fill(beige))
        canvas.drawText(day.dayLabel, cell.left + 22f, cell.top + 50f, textPaint(34f, ink, bold = true))
        val area = RectF(cell.left + 10f, cell.top + 66f, cell.right - 10f, cell.bottom - 10f)
        drawCollage(canvas, area, day.pieces, photos)
    }

    private fun drawSummaryCell(canvas: Canvas, cell: RectF, text: String) {
        val gradient = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(cell.left, cell.top, cell.right, cell.bottom, hero, null, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(cell, CELL_CORNER, CELL_CORNER, gradient)
        val paint = textPaint(46f, ink, bold = true)
        val inner = (cell.width() - 40f).toInt()
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, inner)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        canvas.save()
        canvas.translate(cell.left + 20f, cell.centerY() - layout.height / 2f)
        layout.draw(canvas)
        canvas.restore()
    }

    // ---- situation card: chip / "{상황} 코디" / collage / names + logo ----

    private fun drawSituation(
        canvas: Canvas, ratio: ShareRatio, content: OutfitShareContent.Situation, photos: Map<Any, Bitmap>
    ) {
        val width = ratio.width.toFloat()
        val height = ratio.height.toFloat()
        val chip = textPaint(32f, accent, bold = true)
        val chipRect = RectF(MARGIN, MARGIN, MARGIN + chip.measureText(content.chipText) + 56f, MARGIN + 64f)
        canvas.drawRoundRect(chipRect, 32f, 32f, fill(tint))
        canvas.drawText(content.chipText, chipRect.left + 28f, baseline(chipRect, chip), chip)

        val title = textPaint(96f, ink, bold = true)
        canvas.drawText(ellipsize(content.title, title, width - MARGIN * 2), MARGIN, 250f, title)

        val area = OutfitShareLayout.situationCollage(ratio).toRectF()
        canvas.drawRoundRect(area, CELL_CORNER, CELL_CORNER, fill(beige))
        drawCollage(canvas, RectF(area.left + 16f, area.top + 16f, area.right - 16f, area.bottom - 16f), content.pieces, photos)

        val logo = textPaint(40f, ink, bold = true).apply {
            letterSpacing = 0.2f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(content.logo, width - MARGIN, height - 64f, logo)
        // Names wrap to two lines left of the logo, then end with an ellipsis
        val namesWidth = width - MARGIN * 2 - logo.measureText(content.logo) - 32f
        drawNames(canvas, content.namesText, MARGIN, area.bottom + 24f, namesWidth)
    }

    private fun drawNames(canvas: Canvas, text: String, left: Float, top: Float, width: Float) {
        val paint = textPaint(36f, sub, bold = false)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setMaxLines(OutfitShareLayout.NAMES_MAX_LINES)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        canvas.save()
        canvas.translate(left, top)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun CardBox.toRectF() = RectF(left, top, right, bottom)

    // ---- FR-40 collage on a canvas: same layout as the app's OutfitCollage ----

    private fun drawCollage(canvas: Canvas, area: RectF, pieces: List<CollagePiece>, photos: Map<Any, Bitmap>) {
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
            val cardPaint = fill(white).apply { setShadowLayer(8f, 0f, 6f, 0x1F000000) }
            canvas.drawRoundRect(card, PIECE_CORNER, PIECE_CORNER, cardPaint)
        }
        canvas.drawBitmap(photo, Rect(0, 0, photo.width, photo.height), fitted, Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun contain(srcWidth: Int, srcHeight: Int, box: RectF): RectF {
        if (srcWidth <= 0 || srcHeight <= 0) return box
        val scale = min(box.width() / srcWidth, box.height() / srcHeight)
        val w = srcWidth * scale
        val h = srcHeight * scale
        val left = box.left + (box.width() - w) / 2
        val top = box.top + (box.height() - h) / 2
        return RectF(left, top, left + w, top + h)
    }

    private fun baseline(rect: RectF, paint: TextPaint): Float = rect.centerY() - (paint.descent() + paint.ascent()) / 2

    private fun ellipsize(text: String, paint: TextPaint, width: Float): String =
        TextUtils.ellipsize(text, paint, width.coerceAtLeast(0f), TextUtils.TruncateAt.END).toString()

    private fun textPaint(size: Float, color: Int, bold: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = if (bold) Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) else Typeface.SANS_SERIF
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
}
