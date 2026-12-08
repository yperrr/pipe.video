package pipe.video.app.tu

import pipe.video.app.util.TimeCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Timecodes are the one place the user types a number that must survive intact all
 * the way to ffmpeg, so parsing and formatting have to round-trip exactly.
 */
class TimeCodeTest {

    @Test
    fun `parses the format the trim fields display`() {
        assertEquals(140_000L, TimeCode.parse("2:20.000"))
        assertEquals(150_000L, TimeCode.parse("2:30.000"))
    }

    @Test
    fun `parses bare seconds, minutes and hours`() {
        assertEquals(7_000L, TimeCode.parse("7"))
        assertEquals(83_000L, TimeCode.parse("1:23"))
        assertEquals(3_723_000L, TimeCode.parse("1:02:03"))
    }

    @Test
    fun `keeps milliseconds`() {
        assertEquals(1_234L, TimeCode.parse("1.234"))
        assertEquals(3_723_456L, TimeCode.parse("1:02:03.456"))
    }

    @Test
    fun `every hundredth of a second survives parsing`() {
        // Parsing through a Double turned 2.01 into 2009 ms, and about one
        // hundredth in a hundred the same way.
        for (cs in 0L until 60_000L) {
            val text = String.format(java.util.Locale.US, "%d:%02d.%02d", cs / 6000, cs / 100 % 60, cs % 100)
            assertEquals(text, cs * 10, TimeCode.parse(text))
        }
    }

    @Test
    fun `accepts a decimal comma`() {
        assertEquals(2_010L, TimeCode.parse("0:02,01"))
        assertEquals(62_290L, TimeCode.parse("1:02,29"))
    }

    @Test
    fun `ignores surrounding spaces`() {
        assertEquals(83_000L, TimeCode.parse("  1:23  "))
    }

    @Test
    fun `rejects nonsense instead of guessing`() {
        assertNull(TimeCode.parse(""))
        assertNull(TimeCode.parse("abc"))
        assertNull(TimeCode.parse("1:2:3:4"))
    }

    @Test
    fun `never returns a negative position`() {
        assertEquals(0L, TimeCode.parse("-5"))
    }

    @Test
    fun `formats without a leading hour when there is none`() {
        assertEquals("2:20.000", TimeCode.format(140_000))
        assertEquals("1:02:03.456", TimeCode.format(3_723_456))
    }

    @Test
    fun `format and parse round-trip`() {
        for (ms in listOf(0L, 1L, 999L, 10_000L, 140_000L, 3_723_456L)) {
            assertEquals(ms, TimeCode.parse(TimeCode.format(ms)))
        }
    }

    @Test
    fun `short form drops the milliseconds`() {
        assertEquals("2:20", TimeCode.formatShort(140_000))
    }

    @Test
    fun `yt-dlp sections get three decimals of seconds`() {
        // `--download-sections` is where a rounding slip becomes a wrong cut.
        assertEquals("140.000", TimeCode.toSeconds(140_000))
        assertEquals("153.000", TimeCode.toSeconds(153_000))
        assertEquals("12.500", TimeCode.toSeconds(12_500))
    }
}
