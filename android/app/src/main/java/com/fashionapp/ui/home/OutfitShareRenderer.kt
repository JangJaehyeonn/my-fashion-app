package com.fashionapp.ui.home

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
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
import com.fashionapp.ui.common.CollageCanvas
import com.fashionapp.ui.common.CollagePiece
import com.fashionapp.ui.theme.WearonColors
import java.io.File

/**
 * FR-43: draws an outfit share card (week or situation) on the device and hands it to the share sheet,
 * the same way as the FR-33 result card. The PNG stays in the app cache ("share/") and is never uploaded.
 */
object OutfitShareRenderer {

    private const val DIR = "share"
    private const val FILE = "wearon_outfit.png"
    private const val MARGIN = OutfitShareLayout.MARGIN
    private const val CELL_CORNER = 28f
    private const val PHOTO_SIZE = 600
    private const val RESULT_PHOTO_SIZE = 1400
    private const val AVATAR_LABEL_HEIGHT = 64f

    private val ink = WearonColors.Ink.toArgb()
    private val ivory = WearonColors.Ivory.toArgb()
    private val beige = WearonColors.Beige.toArgb()
    private val sub = WearonColors.SubText.toArgb()
    private val accent = WearonColors.Accent.toArgb()
    private val tint = WearonColors.TintLavender.toArgb()
    private val hero = WearonColors.HeroGradient.map { it.toArgb() }.toIntArray()

    /** Loads every photo the card draws (software bitmaps). A photo that fails to load is left out. */
    suspend fun loadPhotos(context: Context, content: OutfitShareContent): Map<Any, Bitmap> {
        val models = when (content) {
            // FR-48: a day with an avatar result draws that photo only
            is OutfitShareContent.Week -> content.cells.flatMap { cell ->
                cell.photo?.let { listOf(it) } ?: cell.pieces.mapNotNull { it.image }
            }
            // FR-45: the try-on result is drawn larger than a piece
            is OutfitShareContent.Situation -> content.photo?.let { listOf(it) }
                ?: content.pieces.mapNotNull { it.image }
        }
        val size = if (content is OutfitShareContent.Situation && content.photo != null) RESULT_PHOTO_SIZE else PHOTO_SIZE
        return CollageCanvas.loadPhotos(context, models, size)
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
        content.cells.forEachIndexed { index, cell ->
            if (content.avatar) drawAvatarDayCell(canvas, rects[index], cell, photos)
            else drawDayCell(canvas, rects[index], cell, photos)
        }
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

    /**
     * FR-48 avatar day: the avatar result fills the cell (a failed day draws its collage instead),
     * the day letter sits under it.
     */
    private fun drawAvatarDayCell(canvas: Canvas, cell: RectF, day: ShareDayCell, photos: Map<Any, Bitmap>) {
        canvas.drawRoundRect(cell, CELL_CORNER, CELL_CORNER, fill(beige))
        val area = RectF(cell.left, cell.top, cell.right, cell.bottom - AVATAR_LABEL_HEIGHT)
        val photo = day.photo?.let { photos[it] }
        if (photo != null) {
            drawResultPhoto(canvas, area, photo)
        } else {
            drawCollage(canvas, RectF(area.left + 10f, area.top + 10f, area.right - 10f, area.bottom - 4f), day.pieces, photos)
        }
        val label = textPaint(34f, ink, bold = true).apply { textAlign = Paint.Align.CENTER }
        val labelBox = RectF(cell.left, area.bottom, cell.right, cell.bottom)
        canvas.drawText(day.dayLabel, labelBox.centerX(), baseline(labelBox, label), label)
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
        val resultPhoto = content.photo?.let { photos[it] }
        if (resultPhoto != null) {
            drawResultPhoto(canvas, area, resultPhoto)
        } else {
            drawCollage(canvas, RectF(area.left + 16f, area.top + 16f, area.right - 16f, area.bottom - 16f), content.pieces, photos)
        }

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

    // ---- FR-40 collage on a canvas: same layout as the app's OutfitCollage (shared with the FR-45 board) ----

    private fun drawCollage(canvas: Canvas, area: RectF, pieces: List<CollagePiece>, photos: Map<Any, Bitmap>) =
        CollageCanvas.drawCollage(canvas, area, pieces, photos)

    /** FR-45: the try-on result photo fills the collage area (contain), clipped to its rounded corners. */
    private fun drawResultPhoto(canvas: Canvas, area: RectF, photo: Bitmap) {
        val fitted = CollageCanvas.contain(photo.width, photo.height, area)
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(area, CELL_CORNER, CELL_CORNER, Path.Direction.CW) })
        canvas.drawBitmap(photo, Rect(0, 0, photo.width, photo.height), fitted, Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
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
