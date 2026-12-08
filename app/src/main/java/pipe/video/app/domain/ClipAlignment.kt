package pipe.video.app.domain

import kotlin.math.ceil
import kotlin.math.floor

/**
 * The arithmetic that keeps three things the same length: the selection shown in
 * the editor, the clip handed to the result screen, and the file on disk.
 *
 * It lives apart from [pipe.video.app.data.YtDlpRepository] so it can be tested
 * without yt-dlp, ffmpeg or a device — the rest of that pipeline cannot.
 */
/**
 * A cut expressed in the source video's own timeline (µs): the video frames
 * starting in `[videoFromUs, videoToUs)` and the sound in `[audioFromUs, audioToUs)`.
 */
data class CutWindows(
    val videoFromUs: Long,
    val videoToUs: Long,
    val audioFromUs: Long,
    val audioToUs: Long,
)

object ClipAlignment {

    /**
     * Tail padding requested beyond the selection.
     *
     * yt-dlp can end a section a fragment early, which would truncate the clip.
     * Asking for a few extra seconds and cutting them off locally is cheaper than
     * discovering the shortfall after the fact.
     */
    const val END_PAD_MS = 3_000L

    /** End timestamp to request from yt-dlp for a selection ending at [endMs]. */
    fun sectionEndMs(endMs: Long, padMs: Long = END_PAD_MS): Long = endMs + padMs

    /**
     * Where the cut starts inside the downloaded segment: always the beginning.
     *
     * This used to be inferred as `measured - (clip + padding)`, on the theory that
     * any excess length was lead-in. That is one equation for two unknowns: an
     * overlong *tail* — yt-dlp ending on the keyframe after the requested point —
     * reads as an overlong *head*, and the clip is then cut that much late. A
     * mis-placed clip is worse than a slightly padded one, and the shift was
     * systematic rather than occasional.
     *
     * The section is a stream copy whose MP4 edit list discards the lead-in from
     * the preceding keyframe, so the segment already *presents* from where it was
     * asked to. Nothing has to be dropped by hand, and nothing is guessed.
     */
    const val CUT_START_MS = 0L

    /**
     * Length to cut, which is the selection's own length and nothing else.
     *
     * The measured segment never influences it: a cut derived from measurement
     * would drift away from the duration the editor displayed.
     */
    fun cutDurationMs(range: TrimRange): Long = range.durationMs

    /**
     * Whether a produced file matches the selection.
     *
     * [toleranceMs] exists because a video track holds a whole number of frames:
     * at 23.976 fps no encoder can land on exactly 10.000 s, so the honest target
     * is "within one frame", not "equal".
     */
    fun matchesSelection(producedMs: Long, range: TrimRange, toleranceMs: Long): Boolean =
        kotlin.math.abs(producedMs - range.durationMs) <= toleranceMs

    /**
     * Where the editor parks the player to show the clip's last frame.
     *
     * The file keeps every frame that starts before the cut end; a player seeked
     * to a position shows the first frame starting *at or after* it - the frame
     * after the clip's last one, whenever the end falls inside a frame. Seeking
     * one frame period earlier lands on the clip's last frame instead. The result
     * is rounded up to the millisecond, the player's resolution; [cutEndUs] then
     * places the file's end on the same frame, so neither side has to guess.
     *
     * [frameRate] is the preview's; without one the end is used as is.
     */
    fun lastFrameSeekMs(endMs: Long, frameRate: Float): Long {
        if (!(frameRate > 0f)) return endMs
        return ceil(endMs - 1000.0 / frameRate).toLong().coerceAtLeast(0)
    }

    /**
     * The instant, in µs, the file is cut at so that its last frame is exactly the
     * one the editor shows at [lastFrameSeekMs]: that frame starts in
     * `[seek, seek + period)`, so cutting at `seek + period` keeps it and drops the
     * next one. It is within a millisecond of [endMs].
     */
    fun cutEndUs(endMs: Long, frameRate: Float): Long {
        if (!(frameRate > 0f)) return endMs * 1000
        // Rounded down: a frame starting exactly on the seek position must not
        // let its successor, one full period later, slip in.
        return lastFrameSeekMs(endMs, frameRate) * 1000 + floor(1_000_000.0 / frameRate).toLong()
    }

    /**
     * What to cut, in the source's timeline, so the clip holds exactly the frames
     * the editor showed at its bounds - [startFrameUs] through [endFrameUs], as the
     * preview reported them - and the sound of the typed selection.
     *
     * The preview stream's clock sits a few milliseconds off the download's
     * (measured 2-5 ms on YouTube): enough for a cut by timecode to land one frame
     * away from what was on screen about a third of the time at 60 fps. So the
     * video window is half a period of the *downloaded* stream ([fileFrameRate])
     * either side of the shown frames: whatever the offset, up to half a period,
     * it takes those frames and no neighbour. It also holds when the preview ran
     * at a lower rate than the download, YouTube's lower rates being subsets of
     * the full one.
     *
     * Without the shown frames, or the file's rate, it falls back to times: the
     * typed start, and the end placed by [cutEndUs].
     */
    fun cutWindows(
        range: TrimRange,
        startFrameUs: Long,
        endFrameUs: Long,
        fileFrameRate: Float,
        previewFrameRate: Float,
    ): CutWindows {
        val audioFrom = range.startMs * 1000
        val audioTo = range.endMs * 1000
        // -1 means "not recorded"; 0 is a real timestamp (the first frame).
        if (fileFrameRate > 0f && startFrameUs >= 0 && endFrameUs >= startFrameUs) {
            val halfUs = (500_000.0 / fileFrameRate).toLong()
            return CutWindows(startFrameUs - halfUs, endFrameUs + halfUs, audioFrom, audioTo)
        }
        return CutWindows(audioFrom, cutEndUs(range.endMs, previewFrameRate), audioFrom, audioTo)
    }

    /** Frame period in ms for a rational frame rate, e.g. 24000/1001 for 23.976 fps. */
    fun framePeriodMs(fpsNumerator: Int, fpsDenominator: Int): Double =
        1000.0 * fpsDenominator / fpsNumerator
}
