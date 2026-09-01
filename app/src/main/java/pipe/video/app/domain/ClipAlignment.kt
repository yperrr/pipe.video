package pipe.video.app.domain

/**
 * The arithmetic that keeps three things the same length: the selection shown in
 * the editor, the clip handed to the result screen, and the file on disk.
 *
 * It lives apart from [pipe.video.app.data.YtDlpRepository] so it can be tested
 * without yt-dlp, ffmpeg or a device — the rest of that pipeline cannot.
 */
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
     * Lead-in to drop from the downloaded segment, inferred from its total length.
     *
     * yt-dlp may start a segment at the keyframe *before* the requested point. The
     * excess is whatever the segment has beyond the selection plus the padding.
     *
     * This is an inference from a single measurement, not a reading of the real
     * offset: it silently blames the head for any shortfall in the tail. Hence the
     * clamp at zero, and hence [cutDurationMs] never derives the length from it.
     */
    fun headMs(measuredMs: Long?, clipMs: Long, padMs: Long = END_PAD_MS): Long =
        ((measuredMs ?: 0L) - (clipMs + padMs)).coerceAtLeast(0L)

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

    /** Frame period in ms for a rational frame rate, e.g. 24000/1001 for 23.976 fps. */
    fun framePeriodMs(fpsNumerator: Int, fpsDenominator: Int): Double =
        1000.0 * fpsDenominator / fpsNumerator
}
