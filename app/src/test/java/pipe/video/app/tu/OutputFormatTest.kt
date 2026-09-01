package pipe.video.app.tu

import pipe.video.app.domain.OutputFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The format flags decide which branch of the pipeline runs. They are cheap to get
 * subtly wrong — GIF once inherited the video branch's quality label, and MIX once
 * counted as audio-only — so pin the combinations rather than each flag alone.
 */
class OutputFormatTest {

    @Test
    fun `video formats download video and not audio alone`() {
        for (f in listOf(
            OutputFormat.VIDEO_MAX, OutputFormat.VIDEO_1080,
            OutputFormat.VIDEO_720, OutputFormat.VIDEO_480, OutputFormat.VIDEO_360,
        )) {
            assertTrue(f.name, f.isVideo)
            assertFalse(f.name, f.isAudioOnly)
            assertFalse(f.name, f.needsAudioDownload)
        }
    }

    @Test
    fun `mp3 is audio only and needs the audio track`() {
        assertTrue(OutputFormat.MP3.isAudioOnly)
        assertTrue(OutputFormat.MP3.needsAudioDownload)
        assertFalse(OutputFormat.MP3.isVideo)
    }

    @Test
    fun `mix needs audio but is not audio-only`() {
        // It muxes the extract's audio onto a picked visual, so it takes the audio
        // download path while still producing a video file.
        assertTrue(OutputFormat.MIX.needsAudioDownload)
        assertFalse(OutputFormat.MIX.isAudioOnly)
        assertFalse(OutputFormat.MIX.isVideo)
        assertTrue(OutputFormat.MIX.isMix)
    }

    @Test
    fun `gif takes the video path`() {
        assertTrue(OutputFormat.GIF.isGif)
        assertTrue(OutputFormat.GIF.isVideo)
        assertFalse(OutputFormat.GIF.needsAudioDownload)
    }

    @Test
    fun `only the capped formats carry a height`() {
        assertEquals(null, OutputFormat.VIDEO_MAX.maxHeight)
        assertEquals(1080, OutputFormat.VIDEO_1080.maxHeight)
        assertEquals(480, OutputFormat.GIF.maxHeight)
        assertEquals(null, OutputFormat.MP3.maxHeight)
    }

    @Test
    fun `each video height appears once so the quality menu has no duplicates`() {
        val heights = OutputFormat.entries.filter { it.isVideo && !it.isGif }.map { it.maxHeight }
        assertEquals(heights.size, heights.toSet().size)
    }
}
