package pipe.video.app.tu

import pipe.video.app.R
import pipe.video.app.data.youtubeFailureHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * yt-dlp's own wording is the only signal available for these failures, and it is
 * matched by substring — so the substrings are load-bearing. Anything unrecognised
 * must fall through untouched: flattening it into a generic message would throw
 * away the only clue a real diagnosis has.
 */
class YoutubeFailureHintTest {

    @Test
    fun `an empty format list is explained, not echoed`() {
        assertEquals(
            R.string.error_yt_no_format,
            youtubeFailureHint("ERROR: [youtube] f9UT6zrtUX8: Requested format is not available"),
        )
    }

    @Test
    fun `a bot check is explained`() {
        assertEquals(
            R.string.error_yt_bot_check,
            youtubeFailureHint("ERROR: Sign in to confirm you are not a bot"),
        )
    }

    @Test
    fun `matching ignores case`() {
        assertEquals(
            R.string.error_yt_no_format,
            youtubeFailureHint("requested format IS NOT AVAILABLE"),
        )
    }

    @Test
    fun `unrelated failures keep their own text`() {
        assertNull(youtubeFailureHint("ERROR: unable to download video data: HTTP Error 404"))
        assertNull(youtubeFailureHint("ERROR: Video unavailable. This video is private"))
        assertNull(youtubeFailureHint(""))
    }

    @Test
    fun `a missing message is not a hint`() {
        assertNull(youtubeFailureHint(null))
    }

    @Test
    fun `age restriction is not reported as a bot check`() {
        // Measured on device: every player_client returns this for an age-gated
        // video. Conflating it with the bot check told people to change clients,
        // which cannot possibly help.
        val raw = "ERROR: [youtube] JXINMzoN7Ac: Sign in to confirm your age. " +
            "This video may be inappropriate for some users."
        assertEquals(R.string.error_yt_age_restricted, youtubeFailureHint(raw))
    }

    @Test
    fun `the shorter age wording is recognised too`() {
        // Clients differ: some omit the "inappropriate for some users" half.
        val raw = "ERROR: [youtube] JXINMzoN7Ac: Sign in to confirm your age. " +
            "Use --cookies-from-browser or --cookies for the authentication."
        assertEquals(R.string.error_yt_age_restricted, youtubeFailureHint(raw))
    }

    @Test
    fun `a real bot check still maps to the bot check message`() {
        val raw = "ERROR: [youtube] abc: Sign in to confirm you're not a bot. " +
            "Use --cookies-from-browser or --cookies for the authentication."
        assertEquals(R.string.error_yt_bot_check, youtubeFailureHint(raw))
    }
}
