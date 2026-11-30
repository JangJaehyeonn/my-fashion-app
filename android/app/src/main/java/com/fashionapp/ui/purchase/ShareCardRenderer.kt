package com.fashionapp.ui.purchase

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import com.fashionapp.ui.theme.WearonColors
import java.io.File

/**
 * FR-33: draws the share card on the device and hands it to the Android share sheet.
 * The image stays in the app cache ("share/", see res/xml/file_paths.xml) and is never uploaded.
 */
object ShareCardRenderer {

    private const val DIR = "share"
    private const val FILE = "wearon_result.png"
    private const val MARGIN = 72f
    private const val PHOTO_BOTTOM = 700f
    private const val CORNER = 24f

    private val ink = WearonColors.Ink.toArgb()
    private val ivory = WearonColors.Ivory.toArgb()
    private val beige = WearonColors.Beige.toArgb()
    private val sub = WearonColors.SubText.toArgb()

    /** Renders [content] (with the analysed photo, if any) and returns a FileProvider uri to the PNG. */
    fun save(context: Context, content: ShareCardContent, photoJpeg: ByteArray?): Uri {
        val bitmap = render(content, photoJpeg)
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        val file = File(dir, FILE)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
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
        return Intent.createChooser(send, "결과 공유")
    }

    fun render(content: ShareCardContent, photoJpeg: ByteArray?): Bitmap {
        val width = ShareCardFormatter.WIDTH
        val height = ShareCardFormatter.HEIGHT
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(ivory)
        val inner = width - MARGIN * 2

        drawPhoto(canvas, RectF(MARGIN, MARGIN, width - MARGIN, PHOTO_BOTTOM), photoJpeg)

        val title = textPaint(48f, ink, bold = true)
        canvas.drawText(ellipsize(content.title, title, inner), MARGIN, 780f, title)

        val plus = textPaint(170f, ink, bold = true)
        canvas.drawText(content.plusText, MARGIN, 960f, plus)
        val unit = textPaint(52f, ink, bold = true)
        canvas.drawText(content.plusUnit, MARGIN + plus.measureText(content.plusText) + 20f, 960f, unit)

        val change = textPaint(44f, ink, bold = false)
        canvas.drawText(content.comboChangeText, MARGIN, 1040f, change)

        content.verdict?.let { drawBadge(canvas, it, top = 1080f) }
        content.costPerWearText?.let {
            val cost = textPaint(36f, sub, bold = false)
            canvas.drawText(ellipsize(it, cost, inner), MARGIN, 1222f, cost)
        }

        val logo = textPaint(44f, ink, bold = true).apply {
            letterSpacing = 0.3f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(content.logo, width / 2f, height - 56f, logo)
        return bitmap
    }

    /** Verdict card tone with the badge inside, same colors as the FR-18 result card. */
    private fun drawBadge(canvas: Canvas, style: VerdictStyle, top: Float) {
        val (cardColor, _) = VerdictColors.card(style.card)
        val (badgeColor, badgeTextColor) = VerdictColors.badge(style.badge)
        val label = textPaint(38f, badgeTextColor.toArgb(), bold = true)
        val badgeWidth = label.measureText(style.label) + 48f
        val card = RectF(MARGIN, top, MARGIN + badgeWidth + 48f, top + 100f)
        canvas.drawRoundRect(card, CORNER, CORNER, fill(cardColor.toArgb()))
        if (style.card == VerdictCardTone.WHITE) {
            canvas.drawRoundRect(card, CORNER, CORNER, stroke(WearonColors.Line.toArgb()))
        }
        val badge = RectF(card.left + 24f, card.top + 22f, card.left + 24f + badgeWidth, card.bottom - 22f)
        canvas.drawRoundRect(badge, 12f, 12f, fill(badgeColor.toArgb()))
        val baseline = badge.centerY() - (label.descent() + label.ascent()) / 2
        canvas.drawText(style.label, badge.left + 24f, baseline, label)
    }

    /** Center-crops the photo into [area]; a beige placeholder when there is no readable photo. */
    private fun drawPhoto(canvas: Canvas, area: RectF, jpeg: ByteArray?) {
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(area, CORNER, CORNER, Path.Direction.CW) })
        canvas.drawColor(beige)
        val photo = jpeg?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        if (photo != null) {
            canvas.drawBitmap(photo, centerCrop(photo.width, photo.height, area), area, Paint(Paint.FILTER_BITMAP_FLAG))
            photo.recycle()
        }
        canvas.restore()
    }

    private fun centerCrop(srcWidth: Int, srcHeight: Int, area: RectF): Rect {
        val areaRatio = area.width() / area.height()
        return if (srcWidth.toFloat() / srcHeight > areaRatio) {
            val cropWidth = (srcHeight * areaRatio).toInt()
            val left = (srcWidth - cropWidth) / 2
            Rect(left, 0, left + cropWidth, srcHeight)
        } else {
            val cropHeight = (srcWidth / areaRatio).toInt()
            val top = (srcHeight - cropHeight) / 2
            Rect(0, top, srcWidth, top + cropHeight)
        }
    }

    private fun ellipsize(text: String, paint: TextPaint, width: Float): String =
        TextUtils.ellipsize(text, paint, width, TextUtils.TruncateAt.END).toString()

    private fun textPaint(size: Float, color: Int, bold: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = if (bold) Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) else Typeface.SANS_SERIF
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private fun stroke(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
}
