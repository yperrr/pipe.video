package pipe.video.app.ui

import android.util.Log
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pipe.video.app.data.ClipStorage
import pipe.video.app.data.DownloadState
import pipe.video.app.data.JobBus
import pipe.video.app.data.JobStage
import pipe.video.app.data.SettingsRepository
import pipe.video.app.data.youtubeFailureHint
import pipe.video.app.data.Settings
import pipe.video.app.data.YtDlpRepository
import pipe.video.app.R
import pipe.video.app.domain.ClipResult
import pipe.video.app.domain.CropRect
import pipe.video.app.domain.MediaInfo
import pipe.video.app.domain.OutputFormat
import pipe.video.app.domain.PostItem
import pipe.video.app.domain.SubtitleCue
import pipe.video.app.domain.TrimRange
import pipe.video.app.service.ProcessingService
import pipe.video.app.util.SubtitleRenderer
import pipe.video.app.util.isPostUrl
import pipe.video.app.util.parseStartMs
import pipe.video.app.util.sanitizeMediaUrl
import java.io.File
import javax.inject.Inject

/** State of the "analyse the link" step. */
sealed interface FetchState {
    data object Idle : FetchState
    data object Loading : FetchState
    data class Error(val message: String) : FetchState
    data class Ready(val info: MediaInfo) : FetchState
}

/** State of the clip production step. */
sealed interface ProcessState {
    data object Idle : ProcessState

    /** [fraction] in 0..1, or negative when this [stage] has no measurable %. */
    data class Running(
        val fraction: Float,
        val eta: Long,
        val stage: JobStage = JobStage.DOWNLOADING,
    ) : ProcessState
    data class Done(val clip: ClipResult) : ProcessState
    data class Error(val message: String) : ProcessState
}

/** One-shot navigation events. */
sealed interface AppEvent {
    data object OpenEditor : AppEvent
    data object OpenResult : AppEvent
    data object OpenCarousel : AppEvent
}

@HiltViewModel
class AppViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ytDlp: YtDlpRepository,
    private val jobBus: JobBus,
    private val clipStorage: ClipStorage,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    /** Flags the produced clip for deletion once the user returns from sharing. */
    fun scheduleDeleteAfterShare(path: String) = clipStorage.schedulePendingDelete(path)

    /** Persists the "scroll long title" preference (toggled by long-pressing the title). */
    fun setScrollTitle(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setScrollTitle(enabled) }
    }

    val settings = settingsRepository.settings.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), Settings(),
    )

    private val _fetchState = MutableStateFlow<FetchState>(FetchState.Idle)
    val fetchState = _fetchState.asStateFlow()

    private val _processState = MutableStateFlow<ProcessState>(ProcessState.Idle)
    val processState = _processState.asStateFlow()

    private val _trimRange = MutableStateFlow(TrimRange(0, 0))
    val trimRange = _trimRange.asStateFlow()

    private val _format = MutableStateFlow(OutputFormat.VIDEO_MAX)
    val format = _format.asStateFlow()

    private val _autoCrop = MutableStateFlow(false)
    val autoCrop = _autoCrop.asStateFlow()

    // Manual crop region (full frame = no crop). Applied when it differs from full.
    private val _cropRect = MutableStateFlow(CropRect())
    val cropRect = _cropRect.asStateFlow()

    fun setCropRect(rect: CropRect) { _cropRect.value = rect }

    // --- Subtitle caption (GIF only) ---
    private val _subtitleText = MutableStateFlow("")
    val subtitleText = _subtitleText.asStateFlow()

    // Timed cues from the video's subtitles; empty = static single caption.
    private val _subtitleCues = MutableStateFlow<List<SubtitleCue>>(emptyList())
    val subtitleCues = _subtitleCues.asStateFlow()

    /** Vertical center of the caption block, as a fraction of the frame height. */
    private val _subtitleY = MutableStateFlow(0.88f)
    val subtitleY = _subtitleY.asStateFlow()

    private val _subtitleSize = MutableStateFlow(0.08f)
    val subtitleSize = _subtitleSize.asStateFlow()

    private val _subsLoading = MutableStateFlow(false)
    val subsLoading = _subsLoading.asStateFlow()

    /** Manual edit switches back to a single static caption (cues dropped). */
    fun setSubtitleText(text: String) {
        _subtitleText.value = text
        _subtitleCues.value = emptyList()
    }

    fun setSubtitleY(fraction: Float) { _subtitleY.value = fraction.coerceIn(0.05f, 0.95f) }
    fun setSubtitleSize(fraction: Float) { _subtitleSize.value = fraction.coerceIn(0.04f, 0.16f) }

    /** Fetches the clip's subtitles as timed cues (shown on their own windows). */
    fun syncSubtitles() {
        val info = mediaInfo ?: return
        _subsLoading.value = true
        viewModelScope.launch {
            val cues = runCatching { ytDlp.fetchSubtitleCues(info.sourceUrl, _trimRange.value) }
                .getOrNull()
            _subtitleCues.value = cues.orEmpty()
            _subtitleText.value = cues.orEmpty().joinToString(" ") { it.text }
            if (cues.isNullOrEmpty()) {
                _processState.value = ProcessState.Error(context.getString(R.string.error_no_subtitles))
            }
            _subsLoading.value = false
        }
    }

    /** Clears both the caption text and the synced cues. */
    fun clearSubtitles() {
        _subtitleText.value = ""
        _subtitleCues.value = emptyList()
    }

    // Local image/video picked for Mix mode (copied to a temp file path).
    private val _mixInputPath = MutableStateFlow<String?>(null)
    val mixInputPath = _mixInputPath.asStateFlow()

    // Items of a downloaded TikTok/Instagram post, shown in the share carousel.
    private val _postItems = MutableStateFlow<List<PostItem>>(emptyList())
    val postItems = _postItems.asStateFlow()

    /** Drops items whose files no longer exist (e.g. deleted after sharing). */
    fun refreshPostItems() {
        _postItems.value = _postItems.value.filter { File(it.filePath).exists() }
    }

    /** On returning to the carousel: perform pending deletions, then prune the list. */
    fun flushDeletionsAndRefresh() {
        clipStorage.flushPendingDeletes()
        refreshPostItems()
    }

    fun setMixInput(uri: Uri) {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) { clipStorage.importToTemp(uri) }
            _mixInputPath.value = file?.absolutePath
        }
    }

    private val _events = MutableSharedFlow<AppEvent>(extraBufferCapacity = 1)
    val events = _events.asSharedFlow()

    val mediaInfo: MediaInfo? get() = (_fetchState.value as? FetchState.Ready)?.info

    fun fetchInfo(url: String) {
        // Only well-formed http(s) URLs reach yt-dlp: it takes the URL as a CLI
        // argument, and shared text is attacker-controllable.
        val clean = sanitizeMediaUrl(url)
        if (clean == null) {
            _fetchState.value = FetchState.Error(context.getString(R.string.error_no_url))
            return
        }
        _fetchState.value = FetchState.Loading
        forgetPreview()
        viewModelScope.launch {
            // Read the *persisted* settings (settings.value can be the stale initial
            // default when nothing is currently subscribing to the flow).
            val current = settingsRepository.settings.first()
            runCatching { ytDlp.fetchInfo(clean) }
                .onSuccess { info ->
                    // A TikTok/Insta link that resolves without a real video duration
                    // is a photo/carousel post → carousel flow instead of the editor.
                    if (isPostUrl(clean) && info.durationMs <= 0L) {
                        startPostDownload(clean)
                        return@onSuccess
                    }
                    _fetchState.value = FetchState.Ready(info)
                    // Honor a timecode in the link (?t=…) as the initial start bound.
                    val startMs = parseStartMs(clean).coerceIn(0, info.durationMs)
                    _trimRange.value = TrimRange(startMs, info.durationMs)
                    // Art tracks (still image + audio) → MP3 only; real music
                    // videos keep the user's default format.
                    _format.value = if (info.isArtTrack) OutputFormat.MP3 else current.defaultFormat
                    _autoCrop.value = current.autoCrop
                    _processState.value = ProcessState.Idle
                    _events.tryEmit(AppEvent.OpenEditor)
                }
                .onFailure { e ->
                    // TikTok/Instagram photo or carousel posts fail single-video
                    // resolution → fall back to the "download whole post" flow.
                    if (isPostUrl(clean)) {
                        startPostDownload(clean)
                    } else {
                        // "Requested format is not available" surfaces here most
                        // often: it is the first request YouTube ever answers.
                        val hint = youtubeFailureHint(e.message)?.let { context.getString(it) }
                        _fetchState.value = FetchState.Error(
                            hint ?: e.message ?: context.getString(R.string.error_generic),
                        )
                    }
                }
        }
    }

    private fun startPostDownload(url: String) {
        _fetchState.value = FetchState.Idle
        _postItems.value = emptyList()
        _processState.value = ProcessState.Running(0f, 0)
        jobBus.reset()
        _events.tryEmit(AppEvent.OpenCarousel)
        ContextCompat.startForegroundService(context, ProcessingService.postIntent(context, url))
    }

    fun setFormat(format: OutputFormat) { _format.value = format }

    /**
     * Frame rate of the stream the editor is previewing (0 while unknown). The
     * export ends on the frame the preview shows as last, which depends on it.
     */
    var previewFrameRate: Float = 0f
        private set

    /** A frame the preview showed at a selection bound: [ptsUs] for bound value [boundMs]. */
    private data class BoundFrame(val boundMs: Long, val ptsUs: Long)

    private var startFrame: BoundFrame? = null
    private var endFrame: BoundFrame? = null

    /**
     * Records the frame the preview put on screen at a selection bound. The export
     * then starts and ends on those very frames - what the editor showed is what
     * the file holds - instead of recomputing them from the timecodes, which the
     * preview stream maps a few milliseconds differently from the download.
     */
    fun setBoundFrame(isStart: Boolean, boundMs: Long, ptsUs: Long) {
        if (ptsUs < 0) return  // 0 is a real timestamp: the very first frame
        val frame = BoundFrame(boundMs, ptsUs)
        Log.i("PipePreview", "shown ${if (isStart) "start" else "end"} frame ${ptsUs}us for bound ${boundMs}ms")
        if (isStart) startFrame = frame else endFrame = frame
    }

    /** The recorded frame for the current bound value, or -1 when there is none. */
    private fun boundFrameUs(frame: BoundFrame?, boundMs: Long): Long =
        frame?.takeIf { it.boundMs == boundMs }?.ptsUs ?: -1L

    /** What the preview recorded belongs to one source: drop it for the next. */
    private fun forgetPreview() {
        startFrame = null
        endFrame = null
        previewFrameRate = 0f
    }

    fun setPreviewFrameRate(fps: Float) {
        if (fps != previewFrameRate) Log.i("PipePreview", "preview frame rate: $fps")
        previewFrameRate = fps
    }

    fun setAutoCrop(enabled: Boolean) { _autoCrop.value = enabled }

    fun setTrim(range: TrimRange) {
        val total = mediaInfo?.durationMs ?: return
        _trimRange.value = range.coerceIn(total)
    }

    fun produceClip() {
        val info = mediaInfo ?: return
        if (_format.value.isMix && _mixInputPath.value == null) {
            _processState.value = ProcessState.Error(context.getString(R.string.error_no_mix_input))
            return
        }
        val range = _trimRange.value
        val format = _format.value
        val crop = _cropRect.value
        val cropFilter = if (format.isVideo) crop.toFilterOrNull() else null
        _processState.value = ProcessState.Running(0f, 0)
        jobBus.reset()
        viewModelScope.launch {
            // Subtitle captions: render one transparent PNG per timed cue (or one
            // static caption) at the *cropped* frame size so overlays map 1:1.
            val captions = if (format.isGif && _subtitleText.value.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    val srcW = if (info.width > 0) info.width else 1280
                    val srcH = if (info.height > 0) info.height else 720
                    val w = (srcW * (crop.right - crop.left)).toInt().coerceAtLeast(64)
                    val h = (srcH * (crop.bottom - crop.top)).toInt().coerceAtLeast(64)
                    val cues = _subtitleCues.value.ifEmpty {
                        listOf(SubtitleCue(0, range.durationMs, _subtitleText.value))
                    }
                    ArrayList(
                        cues.mapIndexedNotNull { i, cue ->
                            SubtitleRenderer.render(
                                width = w,
                                height = h,
                                text = cue.text,
                                yFraction = _subtitleY.value,
                                sizeFraction = _subtitleSize.value,
                                outFile = File(
                                    clipStorage.clipsDir,
                                    "caption_${System.currentTimeMillis()}_$i.png",
                                ),
                            )?.let { "${cue.startMs}|${cue.endMs}|${it.absolutePath}" }
                        },
                    )
                }
            } else {
                arrayListOf()
            }
            ContextCompat.startForegroundService(
                context,
                ProcessingService.intent(
                    context, info.sourceUrl, range, format, _autoCrop.value,
                    _mixInputPath.value, info.isMusic, cropFilter, captions,
                    previewFrameRate,
                    boundFrameUs(startFrame, range.startMs),
                    boundFrameUs(endFrame, range.endMs),
                ),
            )
        }
    }

    init {
        // Mirror the processing job published by the foreground service.
        viewModelScope.launch {
            jobBus.state.collect { state ->
                when (state) {
                    null -> Unit
                    is DownloadState.Progress ->
                        _processState.value =
                            ProcessState.Running(state.fraction, state.etaSeconds, state.stage)
                    is DownloadState.Done -> {
                        if (_processState.value !is ProcessState.Done) {
                            _processState.value = ProcessState.Done(state.result)
                            _events.tryEmit(AppEvent.OpenResult)
                        }
                    }
                    is DownloadState.DonePost -> {
                        _postItems.value = state.items
                        _processState.value = ProcessState.Idle
                    }
                    is DownloadState.Failed ->
                        _processState.value = ProcessState.Error(state.message)
                }
            }
        }
    }

    fun resetFetch() {
        _fetchState.value = FetchState.Idle
    }

    fun reset() {
        forgetPreview()
        _fetchState.value = FetchState.Idle
        _processState.value = ProcessState.Idle
        _trimRange.value = TrimRange(0, 0)
        _mixInputPath.value = null
        _postItems.value = emptyList()
        _cropRect.value = CropRect()
        _subtitleText.value = ""
        _subtitleCues.value = emptyList()
        _subtitleY.value = 0.88f
        _subtitleSize.value = 0.08f
    }
}
