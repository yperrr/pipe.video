package pipe.video.app.ta

import java.io.File
import java.io.RandomAccessFile

/** Container and per-track durations, in milliseconds. */
data class Mp4Durations(
    val containerMs: Long,
    val videoMs: Long?,
    val audioMs: Long?,
) {
    /** How far the two media tracks disagree — 0 when one of them is absent. */
    val trackSpreadMs: Long
        get() = if (videoMs != null && audioMs != null) kotlin.math.abs(videoMs - audioMs) else 0
}

/**
 * Reads durations straight out of the MP4 header.
 *
 * ffmpeg reports the container duration to a centisecond and says nothing about
 * individual tracks, yet a stream copy's damage shows up precisely there: it can
 * leave audio and video different lengths. Parsing `mvhd`/`mdhd` gives exact
 * values from an independent source, so an assembly test is not measuring the
 * code it is testing.
 */
object Mp4Reader {

    fun read(file: File): Mp4Durations? = RandomAccessFile(file, "r").use { raf ->
        val moov = findBox(raf, 0, raf.length(), "moov") ?: return null
        val mvhd = findBox(raf, moov.contentStart, moov.end, "mvhd") ?: return null
        val container = readHeaderDuration(raf, mvhd.contentStart) ?: return null

        var video: Long? = null
        var audio: Long? = null
        forEachBox(raf, moov.contentStart, moov.end) { box ->
            if (box.type != "trak") return@forEachBox
            val mdia = findBox(raf, box.contentStart, box.end, "mdia") ?: return@forEachBox
            val mdhd = findBox(raf, mdia.contentStart, mdia.end, "mdhd") ?: return@forEachBox
            val duration = readHeaderDuration(raf, mdhd.contentStart) ?: return@forEachBox
            val hdlr = findBox(raf, mdia.contentStart, mdia.end, "hdlr") ?: return@forEachBox
            when (readFourCc(raf, hdlr.contentStart + 8)) {
                "vide" -> video = duration
                "soun" -> audio = duration
            }
        }
        Mp4Durations(container, video, audio)
    }

    private data class Box(val type: String, val start: Long, val end: Long) {
        /** Payload start: past the 8-byte size+type header. */
        val contentStart: Long get() = start + 8
    }

    private fun forEachBox(raf: RandomAccessFile, from: Long, to: Long, action: (Box) -> Unit) {
        var offset = from
        while (offset + 8 <= to) {
            raf.seek(offset)
            var size = raf.readInt().toLong() and 0xFFFFFFFFL
            val type = readFourCc(raf, offset + 4) ?: return
            // size 1 means the real 64-bit size follows the header; 0 means "to EOF".
            if (size == 1L) { raf.seek(offset + 8); size = raf.readLong() }
            if (size == 0L) size = to - offset
            if (size < 8) return
            action(Box(type, offset, minOf(offset + size, to)))
            offset += size
        }
    }

    private fun findBox(raf: RandomAccessFile, from: Long, to: Long, type: String): Box? {
        var found: Box? = null
        forEachBox(raf, from, to) { if (found == null && it.type == type) found = it }
        return found
    }

    private fun readFourCc(raf: RandomAccessFile, at: Long): String? {
        raf.seek(at)
        val b = ByteArray(4)
        if (raf.read(b) != 4) return null
        return String(b, Charsets.ISO_8859_1)
    }

    /**
     * Timescale and duration out of an `mvhd`/`mdhd` payload, which share a layout.
     * Version 1 widens the timestamps, pushing both fields further along.
     */
    private fun readHeaderDuration(raf: RandomAccessFile, contentStart: Long): Long? {
        raf.seek(contentStart)
        val version = raf.readByte().toInt()
        val (timescaleAt, durationIs64) = if (version == 1) contentStart + 20 to true
        else contentStart + 12 to false
        raf.seek(timescaleAt)
        val timescale = raf.readInt().toLong() and 0xFFFFFFFFL
        if (timescale == 0L) return null
        val duration = if (durationIs64) raf.readLong() else raf.readInt().toLong() and 0xFFFFFFFFL
        return duration * 1000 / timescale
    }
}
