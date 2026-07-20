package pipe.video.app.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.io.File

/**
 * Draws Impact-style captions (white, heavy black outline, centered, wrapped).
 * Shared by the final PNG render (ffmpeg overlay) and the live preview overlay,
 * so what you position on the preview is exactly what gets burned in.
 */
object SubtitleRenderer {

    /**
     * Draws [text] onto [canvas] for a frame of [width]×[height]. [yFraction] is
     * the vertical center of the text block (0=top, 1=bottom); [sizeFraction] the
     * text size as a fraction of the frame height.
     */
    fun drawCaption(
        canvas: Canvas,
        width: Float,
        height: Float,
        text: String,
        yFraction: Float,
        sizeFraction: Float,
    ) {
        if (text.isBlank() || width <= 0f || height <= 0f) return
        val textSize = (height * sizeFraction).coerceAtLeast(12f)
        val typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            this.typeface = typeface
            textAlign = Paint.Align.CENTER
        }
        val stroke = Paint(fill).apply {
            style = Paint.Style.STROKE
            strokeWidth = textSize / 9f
            color = Color.BLACK
        }

        val lines = wrap(text.trim().uppercase(), fill, width * 0.92f)
        val lineHeight = textSize * 1.15f
        val blockHeight = lines.size * lineHeight
        // Anchor = block center at yFraction, clamped so the block stays on screen.
        val top = (height * yFraction - blockHeight / 2f)
            .coerceIn(height * 0.02f, (height * 0.98f - blockHeight).coerceAtLeast(height * 0.02f))
        var y = top + textSize
        val cx = width / 2f
        lines.forEach { line ->
            canvas.drawText(line, cx, y, stroke)
            canvas.drawText(line, cx, y, fill)
            y += lineHeight
        }
    }

    /** Renders a transparent PNG of [width]×[height] carrying the caption. */
    fun render(
        width: Int,
        height: Int,
        text: String,
        yFraction: Float,
        sizeFraction: Float,
        outFile: File,
    ): File? {
        if (width <= 0 || height <= 0 || text.isBlank()) return null
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        drawCaption(Canvas(bitmap), width.toFloat(), height.toFloat(), text, yFraction, sizeFraction)
        return runCatching {
            outFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            outFile
        }.getOrNull().also { bitmap.recycle() }
    }

    /** Greedy word-wrap using the paint's measured widths. */
    private fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        words.forEach { word ->
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                current = StringBuilder(candidate)
            } else {
                lines.add(current.toString())
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
    }
}
