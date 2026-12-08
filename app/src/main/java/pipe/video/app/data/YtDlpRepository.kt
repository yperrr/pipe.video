package pipe.video.app.data

import android.content.Context
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.mapper.VideoInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import pipe.video.app.BuildConfig
import pipe.video.app.R
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pipe.video.app.domain.ClipAlignment
import pipe.video.app.domain.ClipResult
import pipe.video.app.domain.MediaInfo
import pipe.video.app.domain.OutputFormat
import pipe.video.app.domain.PostItem
import pipe.video.app.domain.SubtitleCue
import pipe.video.app.domain.TrimRange
import pipe.video.app.util.TimeCode
import java.io.File
import kotlin.math.abs
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Which phase of the pipeline a job is currently in. */
enum class JobStage { DOWNLOADING, CONVERTING, CROPPING, MIXING }

private fun String.isYoutube(): Boolean =
    contains("youtube.com", ignoreCase = true) || contains("youtu.be", ignoreCase = true)

/**
 * Turns a raw yt-dlp failure into something the user can act on.
 *
 * The two YouTube failures worth explaining both come from the same place —
 * YouTube withholding playable streams from the client yt-dlp asked as — but they
 * read like unrelated internal errors, and neither hints that the fix lives in
 * Settings. Anything else is passed through untouched rather than flattened into a
 * useless generic message.
 */
fun youtubeFailureHint(raw: String?): Int? = when {
    raw == null -> null
    // Every selector here ends in a bare `best`, so this really means the format
    // list came back empty - not that some requested quality was missing.
    raw.contains("Requested format is not available", ignoreCase = true) ->
        R.string.error_yt_no_format
    // Both age gate and bot check open with "Sign in to confirm", and they used to
    // be conflated here - which sent people changing player clients over a video no
    // client can reach. Age first, since it is the more specific match.
    raw.contains("confirm your age", ignoreCase = true) ||
        raw.contains("inappropriate for some users", ignoreCase = true) ||
        raw.contains("age-restricted", ignoreCase = true) ->
        R.string.error_yt_age_restricted
    raw.contains("not a bot", ignoreCase = true) ||
        raw.contains("Sign in to confirm", ignoreCase = true) ->
        R.string.error_yt_bot_check
    else -> null
}

/** Progress of a clip download/processing job. */
sealed interface DownloadState {
    /** [fraction] in 0..1, or negative when the phase has no measurable progress. */
    data class Progress(
        val fraction: Float,
        val etaSeconds: Long,
        val line: String,
        val stage: JobStage = JobStage.DOWNLOADING,
    ) : DownloadState
    data class Done(val result: ClipResult) : DownloadState
    data class DonePost(val items: List<PostItem>) : DownloadState
    data class Failed(val message: String) : DownloadState
}

/**
 * Thin wrapper around the embedded yt-dlp + ffmpeg binaries (youtubedl-android).
 * All heavy calls run on [Dispatchers.IO].
 */
@Singleton
class YtDlpRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clipStorage: ClipStorage,
    private val ffmpeg: FFmpegRunner,
    private val cookies: CookiesStore,
    private val settings: SettingsRepository,
) {
    /**
     * Tells YouTube which of its internal clients to answer as.
     *
     * YouTube increasingly serves the default web client formats it never hands a
     * stream URL for; yt-dlp drops those, and an empty format list surfaces as
     * "Requested format is not available" even though the selectors here all end in
     * a bare `best`. Naming clients that still return URLs is the documented way
     * around it. Only sent to YouTube — other extractors reject the option.
     */
    private suspend fun YoutubeDLRequest.applyYoutubeArgs(url: String) {
        if (!url.isYoutube()) return
        val clients = settings.settings.first().youtubeClients.trim()
        if (clients.isNotEmpty()) {
            addOption("--extractor-args", "youtube:player_client=$clients")
        }
    }
    /** An actionable hint when there is one, else yt-dlp's own text, else [fallback]. */
    private fun failureMessage(raw: String?, fallback: Int): String =
        youtubeFailureHint(raw)?.let { context.getString(it) }
            ?: raw
            ?: context.getString(fallback)

    /**
     * Attaches the Instagram cookies when signed in. Cookies live encrypted at
     * rest, so this materializes a temp plaintext file: the returned file MUST be
     * passed to [CookiesStore.shred] once the yt-dlp process has finished.
     */
    private fun YoutubeDLRequest.applyCookies(): File? {
        val temp = cookies.materializeTempCookieFile() ?: return null
        addOption("--cookies", temp.absolutePath)
        return temp
    }
    private val infoCache = InfoJsonCache(File(context.cacheDir, "info"))

    private val initMutex = Mutex()
    @Volatile private var initialized = false

    suspend fun ensureInitialized() {
        if (initialized) return
        initMutex.withLock {
            if (initialized) return
            withContext(Dispatchers.IO) {
                YoutubeDL.getInstance().init(context)
                FFmpeg.getInstance().init(context)
            }
            initialized = true
        }
    }

    /**
     * Updates the bundled yt-dlp binary to the latest stable release, returning a
     * human-readable outcome (the library reports a raw enum).
     */
    suspend fun updateBinary(): String = withContext(Dispatchers.IO) {
        ensureInitialized()
        val channel = when (settings.settings.first().updateChannel) {
            UpdateChannel.NIGHTLY -> YoutubeDL.UpdateChannel._NIGHTLY
            UpdateChannel.STABLE -> YoutubeDL.UpdateChannel._STABLE
        }
        val status = YoutubeDL.getInstance().updateYoutubeDL(context, channel)
        context.getString(
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> R.string.update_done
                else -> R.string.update_up_to_date
            },
        )
    }

    /** Resolves title/duration/thumbnail and a progressive preview URL. */
    suspend fun fetchInfo(url: String): MediaInfo = withContext(Dispatchers.IO) {
        ensureInitialized()
        val request = YoutubeDLRequest(url).apply {
            // Force a single progressive file (audio+video together) so info.url is
            // a directly streamable URL. Separate DASH streams would leave url null.
            addOption(
                "-f",
                "best[acodec!=none][vcodec!=none][protocol^=http]/" +
                    "best[acodec!=none][vcodec!=none]/18/best",
            )
            addOption("--no-playlist")
        }
        request.applyYoutubeArgs(url)
        val cookieFile = request.applyCookies()
        // What getInfo() does, minus throwing the JSON away: it is kept so the
        // export can skip a second full extraction (see infoCache).
        request.addOption("--dump-json")
        val json = try {
            YoutubeDL.getInstance().execute(request).out
        } finally {
            cookies.shred(cookieFile)
        }
        val info: VideoInfo = try {
            YoutubeDL.getInstance().objectMapper.readValue(json, VideoInfo::class.java)
        } catch (e: Exception) {
            throw YoutubeDLException("Unable to parse video information", e)
        } ?: throw YoutubeDLException("Failed to fetch video information")
        if (!infoCache.store(url, json)) Log.w(TAG, "fetchInfo: could not cache the extraction")
        val isMusic = url.contains("music.youtube.com", ignoreCase = true) ||
            info.categories?.any { it.equals("Music", ignoreCase = true) } == true
        // Auto-generated "art tracks" (still image + audio) are uploaded by
        // "<Artist> - Topic" channels — real music videos come from artist channels.
        val isArtTrack = isMusic &&
            info.uploader?.trim()?.endsWith("- Topic", ignoreCase = true) == true
        MediaInfo(
            sourceUrl = url,
            title = info.title ?: context.getString(R.string.untitled),
            uploader = info.uploader,
            durationMs = ((info.duration.takeIf { it > 0 } ?: 0) * 1000L),
            thumbnailUrl = info.thumbnail,
            previewUrl = info.url,
            // The `-f` selector above pins a progressive format, which carries no
            // manifest of its own, so the master playlist has to be picked out of
            // the full format list.
            previewManifestUrl = info.manifestUrl
                ?: info.formats?.firstNotNullOfOrNull { it.manifestUrl },
            previewHeaders = info.httpHeaders,
            isMusic = isMusic,
            isArtTrack = isArtTrack,
            width = info.width,
            height = info.height,
        )
    }

    /**
     * Downloads and cuts [range] of [sourceUrl] into [format], writing the
     * result into the clips dir. Emits progress and a final [DownloadState].
     */
    fun process(
        sourceUrl: String,
        range: TrimRange,
        format: OutputFormat,
        autoCrop: Boolean,
        mixInputPath: String?,
        isMusic: Boolean,
        cropFilter: String?,
        gifCaptions: List<FFmpegRunner.TimedCaption>,
        /** The editor preview's frame rate, to end on the frame it showed (0 = unknown). */
        previewFrameRate: Float = 0f,
        /** Timestamps of the frames the preview showed at the bounds (-1 = unknown). */
        startFrameUs: Long = -1,
        endFrameUs: Long = -1,
    ): Flow<DownloadState> = callbackFlow {
        ensureInitialized()
        val baseName = clipStorage.newBaseName()
        val outputTemplate = "${clipStorage.clipsDir.absolutePath}/$baseName.%(ext)s"
        val processId = UUID.randomUUID().toString()
        // Video exports cut on the frames the editor showed, picked by their place
        // in the source timeline: the section keeps its source timestamps for that.
        val keepSourceTime = format.isVideo

        fun buildRequest(reuseInfo: File?) = YoutubeDLRequest(sourceUrl).apply {
            addOption("--no-playlist")
            addOption("--no-mtime")
            addOption("-o", outputTemplate)
            // Parallelize fragment downloads to speed up reaching the cut point.
            addOption("--concurrent-fragments", "4")
            // Download ONLY the fragments overlapping the window (never the whole
            // video), as a stream copy. No --force-keyframes-at-cuts: it made
            // yt-dlp re-encode the whole section with libx264's default (slow)
            // preset, only for trimExact to re-encode it again right after - half
            // the export time on a phone, for nothing. A copied section starts on
            // the keyframe before the start; the single exact encode below cuts
            // from the right frame and audio sample either way (by source time
            // for video, see cutWindows; past the edit-list lead-in for audio).
            // yt-dlp can also shorten the TAIL by a fragment, so we ask for +3s of
            // padding at the end.
            addOption(
                "--download-sections",
                "*${TimeCode.toSeconds(range.startMs)}-${TimeCode.toSeconds(ClipAlignment.sectionEndMs(range.endMs))}",
            )
            applyFormatOptions(format, embedTags = isMusic)
            // Copied packets keep the source's own timestamps, keyframe lead-in
            // included, so cutWindows can pick frames by their true time.
            if (keepSourceTime) addOption("--downloader-args", "ffmpeg_o:-copyts")
            // The editor already ran a full extraction for this URL; replaying it
            // saves a second one (several seconds of player-JS solving on a phone).
            reuseInfo?.let { addOption("--load-info-json", it.absolutePath) }
        }
        val cachedInfo = infoCache.fresh(sourceUrl)
        var request = buildRequest(cachedInfo)
        request.applyYoutubeArgs(sourceUrl)
        val cookieFile = request.applyCookies()

        val startedAt = System.currentTimeMillis()
        Log.i(TAG, "process start: format=$format range=${range.startMs}-${range.endMs}ms")
        // Commands and yt-dlp output carry signed media URLs (and their tokens),
        // so keep them out of release logs.
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "yt-dlp cmd: ${request.buildCommand().joinToString(" ")}")
        }

        try {
            val onProgress: (Float, Long, String) -> Unit = { progress, etaSeconds, line ->
                if (BuildConfig.DEBUG) Log.d(TAG, "[yt-dlp] p=$progress eta=$etaSeconds | $line")
                // yt-dlp reports download % (negative when unknown). Post-processing
                // lines ([Merger]/[ExtractAudio]/ffmpeg…) mean we're converting.
                val converting = POSTPROCESS_MARKERS.any { line.contains(it, ignoreCase = true) }
                val stage = if (converting) JobStage.CONVERTING else JobStage.DOWNLOADING
                val fraction = if (converting || progress < 0f) -1f else (progress / 100f).coerceIn(0f, 1f)
                trySend(DownloadState.Progress(fraction, etaSeconds, line, stage))
            }
            try {
                YoutubeDL.getInstance().execute(request, processId, onProgress)
            } catch (e: YoutubeDLException) {
                // Replayed stream URLs can expire or be refused; extract afresh once
                // rather than failing an export that would otherwise succeed.
                if (cachedInfo == null) throw e
                // yt-dlp's diagnostics can carry signed media URLs: no throwable
                // in release logs.
                if (BuildConfig.DEBUG) {
                    Log.w(TAG, "process: replayed info failed, extracting again", e)
                } else {
                    Log.w(TAG, "process: replayed info failed, extracting again")
                }
                infoCache.forget(sourceUrl)
                clipStorage.clipsDir.listFiles()
                    ?.filter { it.name.startsWith(baseName) }
                    ?.forEach { it.delete() }
                request = buildRequest(reuseInfo = null)
                request.applyYoutubeArgs(sourceUrl)
                cookieFile?.let { request.addOption("--cookies", it.absolutePath) }
                // Keep this fresh extraction for the next export of the video.
                request.addOption("--write-info-json")
                YoutubeDL.getInstance().execute(request, processId, onProgress)
                val written = File(clipStorage.clipsDir, "$baseName.info.json")
                runCatching { if (written.isFile) infoCache.store(sourceUrl, written.readText()) }
                written.delete()
            }
            val elapsed = System.currentTimeMillis() - startedAt
            val produced = clipStorage.findProduced(baseName)
            if (produced == null || !produced.exists()) {
                Log.e(TAG, "process: no output file after ${elapsed}ms")
                trySend(DownloadState.Failed(context.getString(R.string.error_no_output)))
            } else {
                Log.i(TAG, "process done in ${elapsed}ms: ${produced.name} (${produced.length()} bytes)")
                // Align the clip exactly on the requested window. The segment
                // already starts on the requested instant (see CUT_START_MS) and
                // carries +3s of tail padding: cut it to the selection's length so
                // preview, result AND subtitle cue windows share one timeline.
                val clipMs = ClipAlignment.cutDurationMs(range)
                val measuredMs = ffmpeg.durationOf(produced)
                // Length only. Where to start is not in question: see CUT_START_MS.
                Log.i(
                    TAG,
                    "align: measured=${measuredMs}ms expected=" +
                        "${clipMs + ClipAlignment.END_PAD_MS}ms cut=${clipMs}ms",
                )
                // Always re-encode this cut, even with nothing to drop at the head.
                // A stream copy can only end on a packet boundary, so it overshoots
                // the requested duration and leaves the audio and video tracks
                // different lengths - the clip then no longer matches the window the
                // preview showed. Re-encoding is the only way `-t` lands exactly.
                val windows = ClipAlignment.cutWindows(
                    range, startFrameUs, endFrameUs,
                    fileFrameRate = if (keepSourceTime) ffmpeg.frameRateOf(produced) ?: 0f else 0f,
                    previewFrameRate = previewFrameRate,
                )
                Log.i(TAG, "cut: $windows")
                // No fallback to the downloaded segment: it carries the padding and
                // the keyframe lead-in, so handing it over as the clip would be a
                // silent wrong result. Better to say the export failed.
                val exact: File? = if (keepSourceTime) {
                    ffmpeg.cutWindows(produced, windows)
                } else {
                    ffmpeg.trimExact(produced, range.durationMs * 1000)
                }
                if (exact == null) {
                    produced.delete()
                    trySend(DownloadState.Failed(context.getString(R.string.error_processing_failed)))
                }
                // Post-processing: mix onto a picked visual, or auto-crop borders.
                // Our ffmpeg passes report real progress (parsed from `time=`).
                val cropped: File? = when {
                    exact == null -> null
                    format.isMix -> when {
                        mixInputPath == null -> {
                            trySend(DownloadState.Failed(context.getString(R.string.error_no_mix_input)))
                            null
                        }
                        else -> {
                            trySend(DownloadState.Progress(-1f, 0, "", JobStage.MIXING))
                            ffmpeg.mix(File(mixInputPath), exact, clipMs) { f ->
                                trySend(DownloadState.Progress(f, 0, "", JobStage.MIXING))
                            }?.also { exact.delete() }
                                ?: run {
                                    trySend(DownloadState.Failed(context.getString(R.string.error_mix_failed)))
                                    null
                                }
                        }
                    }
                    cropFilter != null && format.isVideo -> {
                        trySend(DownloadState.Progress(-1f, 0, "", JobStage.CROPPING))
                        ffmpeg.applyCropFilter(exact, cropFilter, clipMs) { f ->
                            trySend(DownloadState.Progress(f, 0, "", JobStage.CROPPING))
                        } ?: exact
                    }
                    autoCrop && format.isVideo -> {
                        trySend(DownloadState.Progress(-1f, 0, "", JobStage.CROPPING))
                        ffmpeg.autoCrop(exact, clipMs) { f ->
                            trySend(DownloadState.Progress(f, 0, "", JobStage.CROPPING))
                        } ?: exact
                    }
                    else -> exact
                }
                // Last step for an MP4: clamp the frame that overlaps the end bound,
                // so the file lasts exactly the selection instead of up to a frame
                // more. Must come after any re-encode (crop), which would restore
                // that frame's full period. GIF timing is set by its own fps. A mix
                // is an MP4 too, and -shortest alone leaves its last frame long.
                val sealed: File? = when {
                    cropped == null -> null
                    (format.isVideo && !format.isGif) || format.isMix ->
                        ffmpeg.sealDuration(cropped, windows.audioToUs - windows.audioFromUs) ?: run {
                            cropped.delete()
                            trySend(DownloadState.Failed(context.getString(R.string.error_processing_failed)))
                            null
                        }
                    else -> cropped
                }
                // GIF: convert the (possibly cropped) clip, with optional meme caption.
                val finalFile: File? = when {
                    sealed == null -> null
                    format.isGif -> {
                        trySend(DownloadState.Progress(-1f, 0, "", JobStage.CONVERTING))
                        val gif = ffmpeg.toGif(sealed, gifCaptions, clipMs) { f ->
                            trySend(DownloadState.Progress(f, 0, "", JobStage.CONVERTING))
                        }
                        gifCaptions.forEach { File(it.path).delete() }
                        gif ?: run {
                            trySend(DownloadState.Failed(context.getString(R.string.error_gif_failed)))
                            null
                        }
                    }
                    else -> sealed
                }
                if (finalFile != null) {
                    trySend(
                        DownloadState.Done(
                            ClipResult(
                                filePath = finalFile.absolutePath,
                                format = format,
                                sizeBytes = finalFile.length(),
                            ),
                        ),
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "process failed after ${System.currentTimeMillis() - startedAt}ms", e)
            trySend(DownloadState.Failed(failureMessage(e.message, R.string.error_processing_failed)))
        } finally {
            cookies.shred(cookieFile)
        }
        close()
        awaitClose { runCatching { YoutubeDL.getInstance().destroyProcessById(processId) } }
    }.flowOn(Dispatchers.IO)

    /**
     * Downloads every media item of a TikTok/Instagram post (photos and/or videos)
     * and returns them classified for the share carousel.
     */
    fun downloadPost(url: String): Flow<DownloadState> = callbackFlow {
        ensureInitialized()
        val base = "post_${System.currentTimeMillis()}"
        val outputTemplate = "${clipStorage.clipsDir.absolutePath}/${base}_%(autonumber)03d.%(ext)s"
        val processId = UUID.randomUUID().toString()
        val request = YoutubeDLRequest(url).apply {
            addOption("--yes-playlist")
            addOption("--no-mtime")
            addOption("--autonumber-start", "1")
            addOption("-o", outputTemplate)
        }
        request.applyYoutubeArgs(url)
        val cookieFile = request.applyCookies()
        Log.i(TAG, "downloadPost start")
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "yt-dlp cmd: ${request.buildCommand().joinToString(" ")}")
        }
        try {
            YoutubeDL.getInstance().execute(request, processId) { progress, eta, line ->
                if (BuildConfig.DEBUG) Log.d(TAG, "[yt-dlp] $line")
                trySend(DownloadState.Progress((progress / 100f).coerceIn(0f, 1f), eta, line))
            }
            val items = clipStorage.clipsDir.listFiles()
                ?.filter { it.name.startsWith("${base}_") }
                ?.sortedBy { it.name }
                ?.map { PostItem(it.absolutePath, isImageFile(it.extension)) }
                .orEmpty()
            Log.i(TAG, "downloadPost produced ${items.size} items")
            if (items.isEmpty()) {
                trySend(DownloadState.Failed(context.getString(R.string.error_post_empty)))
            } else {
                trySend(DownloadState.DonePost(items))
            }
        } catch (e: Exception) {
            Log.e(TAG, "downloadPost failed", e)
            trySend(DownloadState.Failed(failureMessage(e.message, R.string.error_post_failed)))
        } finally {
            cookies.shred(cookieFile)
        }
        close()
        awaitClose { runCatching { YoutubeDL.getInstance().destroyProcessById(processId) } }
    }.flowOn(Dispatchers.IO)

    private fun isImageFile(ext: String): Boolean =
        ext.lowercase() in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp")

    /**
     * Downloads the video's subtitles (manual or auto-generated, fr/en) and returns
     * the cues overlapping [range], rebased to the clip start, or null when none.
     */
    suspend fun fetchSubtitleCues(url: String, range: TrimRange): List<SubtitleCue>? = withContext(Dispatchers.IO) {
        ensureInitialized()
        val dir = File(context.cacheDir, "subs").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        fun findSubFile(): File? = dir.listFiles()
            ?.filter { it.extension.lowercase() in setOf("vtt", "srt") }
            ?.minByOrNull { if (it.name.contains(".fr")) 0 else 1 } // prefer French

        suspend fun fetch(reuseInfo: File?) {
            val request = YoutubeDLRequest(url).apply {
                addOption("--skip-download")
                addOption("--write-subs")
                addOption("--write-auto-subs")
                addOption("--sub-langs", "fr.*,en.*")
                addOption("--sub-format", "vtt/srt/best")
                addOption("--no-playlist")
                addOption("-o", "${dir.absolutePath}/subs.%(ext)s")
                // Subtitle track URLs are in the editor's extraction too.
                reuseInfo?.let { addOption("--load-info-json", it.absolutePath) }
            }
            request.applyYoutubeArgs(url)
            val cookieFile = request.applyCookies()
            try {
                runCatching { YoutubeDL.getInstance().execute(request) }
                    .onFailure { Log.e(TAG, "subtitle fetch failed (${it.javaClass.simpleName})") }
            } finally {
                cookies.shred(cookieFile)
            }
        }

        val cached = infoCache.fresh(url)
        fetch(cached)
        // A replay can be refused (expired URLs) where a fresh extraction works.
        if (findSubFile() == null && cached != null) fetch(reuseInfo = null)
        val subFile = findSubFile() ?: return@withContext null
        Log.i(TAG, "subtitles file: ${subFile.name} (${subFile.length()} bytes)")
        parseSubtitlesInRange(subFile.readText(), range)
    }

    /** Extracts cues overlapping [range] from VTT/SRT, rebased to the clip start. */
    private fun parseSubtitlesInRange(content: String, range: TrimRange): List<SubtitleCue>? {
        val cueRegex = Regex(
            """(\d{1,2}):(\d{2}):(\d{2})[.,](\d{3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[.,](\d{3})""",
        )
        val cues = mutableListOf<SubtitleCue>()
        val blocks = content.split(Regex("\r?\n\r?\n"))
        for (block in blocks) {
            val lines = block.lines()
            val cueLineIdx = lines.indexOfFirst { cueRegex.containsMatchIn(it) }
            if (cueLineIdx == -1) continue
            val m = cueRegex.find(lines[cueLineIdx]) ?: continue
            val g = m.groupValues.drop(1).map { it.toLong() }
            val startMs = (g[0] * 3600 + g[1] * 60 + g[2]) * 1000 + g[3]
            val endMs = (g[4] * 3600 + g[5] * 60 + g[6]) * 1000 + g[7]
            if (endMs < range.startMs || startMs > range.endMs) continue
            val text = lines.drop(cueLineIdx + 1)
                .joinToString(" ")
                .replace(Regex("<[^>]*>"), "") // strip inline styling/karaoke tags
                .replace(Regex("\\s+"), " ")
                .trim()
            if (text.isEmpty()) continue
            val start = (startMs - range.startMs).coerceAtLeast(0)
            val end = (endMs - range.startMs).coerceAtMost(range.durationMs)
            if (end <= start) continue
            // Auto-subs repeat the previous line as text scrolls: keep the newest.
            if (cues.isNotEmpty() && text.contains(cues.last().text)) {
                val prev = cues.removeAt(cues.lastIndex)
                cues.add(SubtitleCue(prev.startMs, end, text))
            } else if (cues.lastOrNull()?.text != text) {
                cues.add(SubtitleCue(start, end, text))
            }
        }
        return cues.ifEmpty { null }
    }

    private fun YoutubeDLRequest.applyFormatOptions(format: OutputFormat, embedTags: Boolean) {
        if (format.needsAudioDownload) {
            // MP3 and Mix both start from the extracted audio track.
            addOption("-x")
            addOption("--audio-format", "mp3")
            addOption("--audio-quality", "0")
            if (format.isAudioOnly && embedTags) {
                // Rich ID3 tags + embedded cover art (only for music tracks).
                addOption("--embed-metadata")
                addOption("--embed-thumbnail")
            }
            return
        }
        // Cap by height (null = highest available); [height<=Q] already falls back
        // to the nearest available quality below Q. Prefer H.264 + AAC for broad
        // compatibility (WhatsApp/iOS reject VP9/AV1 even inside .mp4).
        val cap = format.maxHeight?.let { "[height<=$it]" } ?: ""
        addOption(
            "-f",
            "bv*[vcodec^=avc1]$cap+ba[acodec^=mp4a]/" +
                "b[vcodec^=avc1]$cap/" +
                "bv*$cap+ba/b$cap/b",
        )
        addOption("--merge-output-format", "mp4")
    }

    private companion object {
        const val TAG = "YtDlpRepository"

        /** Tail padding downloaded past the end bound, trimmed off locally after. */

        /** yt-dlp output markers meaning "download finished, now converting". */
        val POSTPROCESS_MARKERS = listOf(
            "[Merger]", "[ExtractAudio]", "[VideoConvertor]", "[VideoRemuxer]",
            "[Fixup", "[Metadata]", "[EmbedThumbnail]", "[SplitChapters]", "ffmpeg",
        )
    }
}
