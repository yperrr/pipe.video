package pipe.video.app.util

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/**
 * Helpers to convert between milliseconds and a `HH:MM:SS.mmm` timecode string,
 * used both for display and for manual timecode entry in the trim screen.
 */
object TimeCode {

    /** Formats ms as `H:MM:SS.mmm` (hours dropped when zero) for editable fields. */
    fun format(ms: Long, withMillis: Boolean = true): String {
        val totalMs = ms.coerceAtLeast(0)
        val hours = totalMs / 3_600_000
        val minutes = (totalMs % 3_600_000) / 60_000
        val seconds = (totalMs % 60_000) / 1000
        val millis = totalMs % 1000
        val base = if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
        return if (withMillis) String.format(Locale.US, "%s.%03d", base, millis) else base
    }

    /** Compact label like `1:23` or `1:02:03` for chips/badges. */
    fun formatShort(ms: Long): String = format(ms, withMillis = false)

    /** yt-dlp `--download-sections` wants seconds with decimals, e.g. `12.500`. */
    fun toSeconds(ms: Long): String = String.format(Locale.US, "%.3f", ms / 1000.0)

    /**
     * Parses a flexible timecode into ms. Accepts `SS`, `MM:SS`, `HH:MM:SS`,
     * each optionally with a `.mmm` fraction. Returns null if unparseable.
     */
    fun parse(input: String): Long? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split(":")
        if (parts.size > 3) return null
        // Exact decimal arithmetic. Going through a Double truncated about one
        // hundredth in a hundred by a millisecond: "2.01" is 2.00999… in binary,
        // so it came back as 2009 ms and the field then displayed 0:02.009.
        return try {
            var total = BigDecimal.ZERO
            for (part in parts) {
                total = total.multiply(SIXTY).add(BigDecimal(part.trim().replace(',', '.')))
            }
            total.movePointRight(3)
                .setScale(0, RoundingMode.HALF_UP)
                .toLong()
                .coerceAtLeast(0)
        } catch (e: NumberFormatException) {
            null
        } catch (e: ArithmeticException) {
            null
        }
    }

    private val SIXTY = BigDecimal(60)
}
