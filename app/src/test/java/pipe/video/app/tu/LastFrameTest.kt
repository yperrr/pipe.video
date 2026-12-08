package pipe.video.app.tu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pipe.video.app.domain.ClipAlignment
import pipe.video.app.domain.TrimRange
import kotlin.math.floor

/**
 * WYSIWYG at the end bound: the still the editor shows when it parks on the end
 * must be the last frame of the exported file.
 *
 * Simulated rather than assumed: frames start every period from an offset, the
 * player (seeked to a whole millisecond) shows the first frame starting at or
 * after it, and the file keeps the frames starting before the cut end. Every
 * millisecond end over a stretch is checked, at the frame rates that matter.
 */
class LastFrameTest {

    private val rates = listOf(24_000f / 1001, 24f, 25f, 30_000f / 1001, 30f, 50f, 60_000f / 1001, 60f)

    /**
     * Frame start times in whole µs, as the player and ffmpeg see them: the ideal
     * grid `k * period + offset`, rounded.
     */
    private fun frameUs(k: Long, periodUs: Double, offsetUs: Double): Long =
        Math.round(k * periodUs + offsetUs)

    /** Start of the first frame at or after [atUs]: what a player seeked there shows. */
    private fun firstFrameAtOrAfter(atUs: Long, periodUs: Double, offsetUs: Double): Long {
        var k = floor((atUs - offsetUs) / periodUs).toLong() - 1
        while (frameUs(k, periodUs, offsetUs) < atUs) k++
        return frameUs(k, periodUs, offsetUs)
    }

    /** Start of the last frame before [cutUs]: the last one a cut there keeps. */
    private fun lastFrameBefore(cutUs: Long, periodUs: Double, offsetUs: Double): Long =
        firstFrameAtOrAfter(cutUs, periodUs, offsetUs).let { next ->
            var k = floor((next - offsetUs) / periodUs).toLong() + 1
            while (frameUs(k, periodUs, offsetUs) >= next) k--
            frameUs(k, periodUs, offsetUs)
        }

    @Test
    fun `the parked frame is the file's last frame`() {
        for (fps in rates) {
            val periodUs = 1_000_000.0 / fps
            for (offsetUs in listOf(0.0, 333.0, periodUs / 2)) {
                for (endMs in 100_000L until 102_000L) {
                    val shown = firstFrameAtOrAfter(
                        ClipAlignment.lastFrameSeekMs(endMs, fps) * 1000, periodUs, offsetUs,
                    )
                    val last = lastFrameBefore(ClipAlignment.cutEndUs(endMs, fps), periodUs, offsetUs)
                    assertEquals("fps=$fps offset=$offsetUs end=$endMs", last, shown)
                }
            }
        }
    }

    @Test
    fun `the cut end stays within a millisecond of the selection`() {
        for (fps in rates) {
            for (endMs in 100_000L until 101_000L) {
                val drift = ClipAlignment.cutEndUs(endMs, fps) - endMs * 1000
                assertTrue("fps=$fps end=$endMs drift=${drift}us", drift in 0..1_000)
            }
        }
    }

    @Test
    fun `without a frame rate the end is used as is`() {
        assertEquals(150_467L, ClipAlignment.lastFrameSeekMs(150_467, 0f))
        assertEquals(150_467_000L, ClipAlignment.cutEndUs(150_467, 0f))
    }

    @Test
    fun `the worked example from the emulator run`() {
        // 60 fps, end 2:30.467: the last frame starting before it is 150.4667 s.
        val seek = ClipAlignment.lastFrameSeekMs(150_467, 60f)
        assertEquals(150_451L, seek)
        assertEquals(150_466_667L, firstFrameAtOrAfter(seek * 1000, 1e6 / 60, 0.0))
    }

    @Test
    fun `the cut windows hold the frames the preview showed, whatever its clock`() {
        // The preview reports frame times a few ms off the download's, and may run
        // at half the download's rate (YouTube's 30 fps renditions of 60 fps
        // videos keep every other frame). Either way the video window must take
        // exactly the shown frames, out of the downloaded stream's frames.
        for (fileFps in rates) {
            val filePeriod = 1_000_000.0 / fileFps
            for (previewDivisor in listOf(1, 2)) {
                val previewPeriod = filePeriod * previewDivisor
                for (gridUs in listOf(0.0, 333.0, filePeriod / 2)) {
                    for (clockUs in listOf(-5_000L, -2_000L, 0L, 2_600L, 5_400L)) {
                        if (kotlin.math.abs(clockUs) >= filePeriod / 2) continue
                        for (startMs in 100_000L until 100_100L) {
                            val endMs = startMs + 7_380
                            val shownStart = firstFrameAtOrAfter(startMs * 1000 - clockUs, previewPeriod, gridUs)
                            val shownEnd = firstFrameAtOrAfter(endMs * 1000 - clockUs, previewPeriod, gridUs)
                            val w = ClipAlignment.cutWindows(
                                TrimRange(startMs, endMs), shownStart + clockUs, shownEnd + clockUs,
                                fileFrameRate = fileFps, previewFrameRate = fileFps / previewDivisor,
                            )
                            val label = "fps=$fileFps/$previewDivisor grid=$gridUs clock=$clockUs start=$startMs"
                            assertEquals(label, shownStart, firstFrameAtOrAfter(w.videoFromUs, filePeriod, gridUs))
                            assertEquals(label, shownEnd, lastFrameBefore(w.videoToUs, filePeriod, gridUs))
                            assertEquals(label, startMs * 1000, w.audioFromUs)
                            assertEquals(label, endMs * 1000, w.audioToUs)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `without the shown frames the windows fall back to the times`() {
        val w = ClipAlignment.cutWindows(TrimRange(140_230, 147_610), -1, -1, 60f, 60f)
        assertEquals(140_230_000L, w.videoFromUs)
        assertEquals(ClipAlignment.cutEndUs(147_610, 60f), w.videoToUs)
    }

    @Test
    fun `a first frame at timestamp zero is a real frame`() {
        // A clip from the very start of a video: its first frame is at 0 µs.
        val w = ClipAlignment.cutWindows(TrimRange(0, 2_000), 0, 1_983_333, 60f, 60f)
        assertEquals(-8_333L, w.videoFromUs)
        assertEquals(1_991_666L, w.videoToUs)
    }
}
