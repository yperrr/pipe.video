package pipe.video.app.tu

import pipe.video.app.domain.ClipAlignment
import pipe.video.app.domain.TrimRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The cut has to agree with itself in three places: the duration the editor shows
 * for the selection, the length asked of ffmpeg, and the file that comes out.
 * These lock that down with the numbers measured on a real device run
 * (2:20.000 -> 2:30.000 of a 5:46 video, segment measured at 13010 ms).
 */
class ClipAlignmentTest {

    private val tenSeconds = TrimRange(startMs = 140_000, endMs = 150_000)

    @Test
    fun `selection length is what the editor displays`() {
        assertEquals(10_000, tenSeconds.durationMs)
    }

    @Test
    fun `cut length is the selection length, never the measured segment`() {
        // The whole point: measurement feeds the head offset, never the duration.
        assertEquals(tenSeconds.durationMs, ClipAlignment.cutDurationMs(tenSeconds))
    }

    @Test
    fun `downloaded section is padded past the end bound`() {
        assertEquals(153_000, ClipAlignment.sectionEndMs(tenSeconds.endMs))
    }

    @Test
    fun `head is the excess over selection plus padding`() {
        // Real measurement from the device: 13010 ms for a 13000 ms request.
        assertEquals(10, ClipAlignment.headMs(measuredMs = 13_010, clipMs = 10_000))
    }

    @Test
    fun `head is zero when the segment is exactly as asked`() {
        assertEquals(0, ClipAlignment.headMs(measuredMs = 13_000, clipMs = 10_000))
    }

    @Test
    fun `head never goes negative when the tail came up short`() {
        // yt-dlp delivered less padding than requested; blaming the head for it
        // would seek backwards past the start of the file.
        assertEquals(0, ClipAlignment.headMs(measuredMs = 12_400, clipMs = 10_000))
    }

    @Test
    fun `head is zero when the segment could not be measured`() {
        assertEquals(0, ClipAlignment.headMs(measuredMs = null, clipMs = 10_000))
    }

    @Test
    fun `a small head is still corrected`() {
        // Regression guard: a 100 ms lead-in used to fall under a 120 ms threshold
        // and be kept, shifting the whole clip earlier by that much.
        assertEquals(100, ClipAlignment.headMs(measuredMs = 13_100, clipMs = 10_000))
        assertTrue(ClipAlignment.headMs(measuredMs = 13_100, clipMs = 10_000) > 0)
    }

    @Test
    fun `a file within one frame of the selection counts as matching`() {
        val frame = ClipAlignment.framePeriodMs(24_000, 1001)   // 23.976 fps
        val tolerance = frame.toLong() + 1

        // A video track holds whole frames, so 10.000 s is not representable at
        // 23.976 fps: 239 frames is 9968 ms, 240 frames is 10010 ms.
        assertTrue(ClipAlignment.matchesSelection(10_010, tenSeconds, tolerance))
        assertTrue(ClipAlignment.matchesSelection(9_968, tenSeconds, tolerance))
    }

    @Test
    fun `the old stream-copy overshoot would not count as matching`() {
        val tolerance = ClipAlignment.framePeriodMs(24_000, 1001).toLong() + 1
        // 10136 ms is what `-c copy` produced before the fix: over three frames long.
        assertFalse(ClipAlignment.matchesSelection(10_136, tenSeconds, tolerance))
    }

    @Test
    fun `frame period matches common rates`() {
        assertEquals(41.71, ClipAlignment.framePeriodMs(24_000, 1001), 0.01)
        assertEquals(40.0, ClipAlignment.framePeriodMs(25, 1), 0.001)
    }

    @Test
    fun `a range is clamped to the media length`() {
        val clamped = TrimRange(startMs = -5_000, endMs = 900_000).coerceIn(346_000)
        assertEquals(0, clamped.startMs)
        assertEquals(346_000, clamped.endMs)
    }

    @Test
    fun `an inverted range has no negative duration`() {
        assertEquals(0, TrimRange(startMs = 5_000, endMs = 1_000).durationMs)
    }
}
