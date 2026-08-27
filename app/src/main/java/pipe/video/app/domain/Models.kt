package pipe.video.app.domain

/** Metadata resolved from a source URL by yt-dlp. */
data class MediaInfo(
    val sourceUrl: String,
    val title: String,
    val uploader: String?,
    val durationMs: Long,
    val thumbnailUrl: String?,
    /** Direct progressive stream URL usable for in-app preview (may be null). */
    val previewUrl: String?,
    /**
     * HLS master playlist, preferred over [previewUrl] when present.
     *
     * YouTube now refuses to serve its progressive streams to a request replayed
     * outside the client that obtained them (HTTP 403), while the HLS manifest it
     * advertises alongside plays fine.
     */
    val previewManifestUrl: String?,
    /** HTTP headers yt-dlp requires to fetch [previewUrl] (e.g. User-Agent). */
    val previewHeaders: Map<String, String>?,
    /** True for YouTube Music / "Music" category content — enables rich ID3 tags. */
    val isMusic: Boolean,
    /** True for auto-generated "art tracks" (still image + audio) — forces MP3. */
    val isArtTrack: Boolean,
    /** Source pixel dimensions (0 if unknown) — used for the manual-crop aspect. */
    val width: Int,
    val height: Int,
)

/**
 * Manual crop region expressed as fractions [0,1] of the frame. Full frame
 * (0,0,1,1) means "no crop".
 */
data class CropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
) {
    val isFullFrame: Boolean
        get() = left <= 0.001f && top <= 0.001f && right >= 0.999f && bottom >= 0.999f

    /** ffmpeg `-vf` crop expression, resolution-independent. Null if full frame. */
    fun toFilterOrNull(): String? {
        if (isFullFrame) return null
        val w = (right - left).coerceIn(0.01f, 1f)
        val h = (bottom - top).coerceIn(0.01f, 1f)
        // Round sizes AND offsets to even pixels (yuv420p chroma alignment).
        return "crop=trunc(iw*$w/2)*2:trunc(ih*$h/2)*2:trunc(iw*$left/2)*2:trunc(ih*$top/2)*2"
    }
}

/**
 * Output format chosen by the user. Video variants carry a max height; yt-dlp
 * picks the highest available format not exceeding it (null = highest available).
 */
enum class OutputFormat(val maxHeight: Int?, val isAudioOnly: Boolean) {
    VIDEO_MAX(null, false),
    VIDEO_1080(1080, false),
    VIDEO_720(720, false),
    VIDEO_480(480, false),
    VIDEO_360(360, false),
    MP3(null, true),

    /** Mix mode: mux the extract's MP3 audio onto a user-picked image/video. */
    MIX(null, false),

    /** Animated GIF (video capped at 480p, converted with a ffmpeg palette). */
    GIF(480, false);

    val isMix: Boolean get() = this == MIX
    val isGif: Boolean get() = this == GIF

    /** Formats that download the video stream (includes GIF, excludes audio/mix). */
    val isVideo: Boolean get() = !isAudioOnly && !isMix

    /** These formats produce/need the extract's audio track. */
    val needsAudioDownload: Boolean get() = isAudioOnly || isMix
}

/** One subtitle cue, times relative to the clip start (already rebased). */
data class SubtitleCue(val startMs: Long, val endMs: Long, val text: String)

/** The selected [startMs, endMs] window of the source, in milliseconds. */
data class TrimRange(val startMs: Long, val endMs: Long) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0)

    fun coerceIn(totalMs: Long): TrimRange {
        val s = startMs.coerceIn(0, totalMs)
        val e = endMs.coerceIn(s, totalMs)
        return TrimRange(s, e)
    }
}

/** A produced clip ready to be shared. */
data class ClipResult(
    val filePath: String,
    val format: OutputFormat,
    val sizeBytes: Long,
)

/** One media item of a TikTok/Instagram post (for the share carousel). */
data class PostItem(
    val filePath: String,
    val isImage: Boolean,
)
