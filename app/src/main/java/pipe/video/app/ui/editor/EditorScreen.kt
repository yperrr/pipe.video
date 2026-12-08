package pipe.video.app.ui.editor

import androidx.compose.foundation.layout.Arrangement
import android.os.Looper
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import android.util.Log
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.delay
import pipe.video.app.R
import pipe.video.app.domain.ClipAlignment
import pipe.video.app.data.JobStage
import pipe.video.app.domain.CropRect
import pipe.video.app.ui.AppViewModel
import pipe.video.app.ui.ProcessState
import pipe.video.app.ui.foldable.DevicePosture

/** What the preview surface is currently used for. */
private enum class PreviewMode { PLAYER, CROP, SUBTITLE }

private const val TAG = "PipePreview"

/**
 * Maps an ExoPlayer failure to something a user can act on — the raw
 * `ERROR_CODE_*` name means nothing outside a debugger.
 */
private fun playbackErrorMessage(error: PlaybackException): Int = when (error.errorCode) {
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    -> R.string.error_preview_network

    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
    -> R.string.error_preview_refused

    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    -> R.string.error_preview_format

    else -> R.string.error_preview_generic
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalLayoutApi::class,
)
// Media3's UnstableApi uses androidx's RequiresOptIn, not Kotlin's.
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun EditorScreen(
    appViewModel: AppViewModel,
    windowSizeClass: WindowSizeClass,
    devicePosture: DevicePosture,
    onBack: () -> Unit,
) {
    val info = appViewModel.mediaInfo
    val trimRange by appViewModel.trimRange.collectAsState()
    val format by appViewModel.format.collectAsState()
    val autoCrop by appViewModel.autoCrop.collectAsState()
    val cropRect by appViewModel.cropRect.collectAsState()
    val mixInputPath by appViewModel.mixInputPath.collectAsState()
    // Preview interaction mode: player controls, crop editing, or subtitle placement.
    var previewMode by remember { mutableStateOf(PreviewMode.PLAYER) }
    // Locked crop aspect ratio (W:H); null = free 4-corner resize.
    var cropRatio by remember { mutableStateOf<Float?>(null) }
    val settings by appViewModel.settings.collectAsState()
    val processState by appViewModel.processState.collectAsState()
    val context = LocalContext.current

    val pickMediaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri -> uri?.let { appViewModel.setMixInput(it) } }

    // Build a player whose HTTP source sends the headers yt-dlp requires, so the
    // remote stream is *streamed* for preview (no full download) without 403s.
    //
    // CDN stream URLs are handed out against the client that asked for them, so a
    // request replayed from here with the wrong User-Agent is rejected outright.
    // Keyed on info: built before the metadata lands, the player would keep an
    // empty header set for the rest of the screen's life.
    // Prefer the HLS manifest: YouTube serves it to anyone, while the progressive
    // URL is bound to the client that requested it and answers 403 here.
    val previewSource = info?.previewManifestUrl ?: info?.previewUrl
    val player = remember(previewSource) {
        val headers = info?.previewHeaders.orEmpty()
        Log.i(
            TAG,
            "preview: hls=${info?.previewManifestUrl != null} " +
                "progressive=${info?.previewUrl != null} headers=${headers.keys.sorted()}",
        )
        val httpFactory = DefaultHttpDataSource.Factory().apply {
            if (headers.isNotEmpty()) setDefaultRequestProperties(headers)
            // setDefaultRequestProperties alone is not enough: Media3 writes its own
            // User-Agent last, so it would overwrite the one yt-dlp handed us.
            headers.entries
                .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
                ?.let { setUserAgent(it.value) }
            // googlevideo answers with http -> https redirects, refused by default.
            setAllowCrossProtocolRedirects(true)
        }
        // Preview in H.264, the codec the export downloads, so both show the same
        // encode of each frame; and seek to the exact position, never to a
        // neighbouring keyframe - the frame on screen is what the cut will hold.
        val trackSelector = DefaultTrackSelector(context).apply {
            setParameters(buildUponParameters().setPreferredVideoMimeType(MimeTypes.VIDEO_H264))
        }
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .setTrackSelector(trackSelector)
            .build()
            .apply { setSeekParameters(SeekParameters.EXACT) }
    }
    var playSelectionTrigger by remember { mutableIntStateOf(0) }
    // Shared by the end-of-selection stop and the seek listener below.
    val endHold = remember(player) { EndHold() }
    val previewUnavailable = stringResource(R.string.error_preview_unavailable)
    var previewError by remember(previewSource) {
        mutableStateOf(if (previewSource == null) previewUnavailable else null)
    }

    // Bind the preview stream; release the player when leaving the screen. Keyed on
    // the player so a rebuilt one gets its media item too.
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                // The rate of what is playing now (it changes as quality adapts).
                // Unknown stays unknown: no rate carried over from another stream.
                val fps = (player as? ExoPlayer)?.videoFormat?.frameRate ?: 0f
                endHold.reportedFps = if (fps > 0f) fps else 0f
                appViewModel.setPreviewFrameRate(endHold.frameRate())
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                // Any seek of the user's own re-arms the end stop.
                if (reason == Player.DISCONTINUITY_REASON_SEEK &&
                    newPosition.positionMs != endHold.parkedAtMs
                ) {
                    endHold.passNext = false
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // The user-facing string says "the source refused the request" for
                // anything HTTP; the status code is what actually distinguishes an
                // expired link from a rejected client.
                Log.w(TAG, "preview failed: ${error.errorCodeName}", error)
                previewError = context.getString(playbackErrorMessage(error))
            }
        }
        player.addListener(listener)
        // Playback thread: every frame put on screen. A frame recorded for a bound
        // is the one the user sees there; the export cuts on it.
        val mainHandler = android.os.Handler(Looper.getMainLooper())
        player.setVideoFrameMetadataListener { presentationTimeUs, _, _, _ ->
            endHold.onFrameShown(presentationTimeUs) { isStart, boundMs, ptsUs ->
                mainHandler.post { appViewModel.setBoundFrame(isStart, boundMs, ptsUs) }
            }
        }
        previewSource?.let {
            player.setMediaItem(MediaItem.fromUri(it))
            player.prepare()
            // Start the playhead at the initial start bound (e.g. a ?t= timecode).
            val startMs = appViewModel.trimRange.value.startMs
            endHold.expect(isStart = true, boundMs = startMs, seekMs = startMs)
            player.seekTo(startMs)
        }
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // "Play selection": jump to the start and play. Pausing at the end bound is
    // handled by the monitor below (so re-pressing play can continue past it).
    LaunchedEffect(playSelectionTrigger) {
        if (playSelectionTrigger == 0) return@LaunchedEffect
        endHold.expect(isStart = true, boundMs = trimRange.startMs, seekMs = trimRange.startMs)
        player.seekTo(trimRange.startMs)
        player.play()
    }

    // Auto-pause when playback reaches the end bound. It won't re-pause until the
    // playhead goes back before the end, so pressing play again keeps playing.
    //
    // A player message, not a poll: polling every 100 ms let the preview run up to
    // a tenth of a second past the end, so the selection looked longer on screen
    // than the clip that came out. The player delivers this on its own clock, and
    // a message kept after delivery fires again whenever playback crosses the
    // position anew - which is exactly the re-arm-after-seeking-back rule.
    //
    // Stopping is not the end of it: a paused player shows whichever frame was
    // on screen, possibly the one after the clip's last. So it is then parked on
    // the clip's last frame exactly (see ClipAlignment.lastFrameSeekMs) - the
    // still the user sees is the last image of the file. Parking moves the
    // playhead back before the end, so the next crossing (pressing play again)
    // is let through once.
    DisposableEffect(player, trimRange.endMs) {
        val endMs = trimRange.endMs
        val endMessage = player.createMessage { _, _ ->
            if (endHold.passNext) {
                endHold.passNext = false
                return@createMessage
            }
            player.pause()
            val park = ClipAlignment.lastFrameSeekMs(endMs, endHold.frameRate())
            endHold.parkedAtMs = park
            endHold.passNext = true
            endHold.expect(isStart = false, boundMs = endMs, seekMs = park)
            player.seekTo(park)
        }
            .setLooper(Looper.getMainLooper())
            .setPosition(endMs)
            .setDeleteAfterDelivery(false)
            .send()
        onDispose { endMessage.cancel() }
    }

    // Move the playhead to whichever bound the user just changed, for live feedback.
    var lastRange by remember { mutableStateOf(trimRange) }
    LaunchedEffect(trimRange) {
        when {
            trimRange.startMs != lastRange.startMs -> {
                endHold.expect(isStart = true, boundMs = trimRange.startMs, seekMs = trimRange.startMs)
                player.seekTo(trimRange.startMs)
            }
            // Show the clip's last frame, not the one after it.
            trimRange.endMs != lastRange.endMs -> {
                val park = ClipAlignment.lastFrameSeekMs(trimRange.endMs, endHold.frameRate())
                endHold.expect(isStart = false, boundMs = trimRange.endMs, seekMs = park)
                player.seekTo(park)
            }
        }
        lastRange = trimRange
    }

    // YouTube-style double-tap to seek ±10s, with a transient on-screen indicator.
    var seekTick by remember { mutableIntStateOf(0) }
    var seekForward by remember { mutableStateOf(true) }
    var seekRippleVisible by remember { mutableStateOf(false) }
    LaunchedEffect(seekTick) {
        if (seekTick == 0) return@LaunchedEffect
        seekRippleVisible = true
        delay(450)
        seekRippleVisible = false
    }
    val seekBy: (Long) -> Unit = { delta ->
        val duration = info?.durationMs ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + delta).coerceIn(0L, duration))
        seekForward = delta > 0
        seekTick++
    }

    // Edit modes only apply to video/GIF; force pause so gestures aren't fighting playback.
    LaunchedEffect(format) { if (!format.isVideo) previewMode = PreviewMode.PLAYER }
    LaunchedEffect(previewMode) { if (previewMode != PreviewMode.PLAYER) player.pause() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = info?.title ?: stringResource(R.string.trim_title),
                        maxLines = 1,
                        overflow = if (settings.scrollTitle) TextOverflow.Clip else TextOverflow.Ellipsis,
                        modifier = Modifier
                            .pointerInput(Unit) {
                                detectTapGestures(onLongPress = {
                                    val enabled = !settings.scrollTitle
                                    appViewModel.setScrollTitle(enabled)
                                    Toast.makeText(
                                        context,
                                        if (enabled) R.string.scroll_title_on else R.string.scroll_title_off,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                })
                            }
                            .then(if (settings.scrollTitle) Modifier.basicMarquee() else Modifier),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
        bottomBar = {
            EditorBottomBar(
                processState = processState,
                onCreate = { appViewModel.produceClip() },
            )
        },
    ) { innerPadding ->
        val previewAspect = if (info != null && info.width > 0 && info.height > 0) {
            info.width.toFloat() / info.height.toFloat()
        } else {
            16f / 9f
        }
        val previewBox: @Composable (Modifier) -> Unit = { m ->
            Column(m) {
                Box(Modifier.fillMaxWidth().aspectRatio(previewAspect)) {
                    VideoPreview(
                        player = player,
                        modifier = Modifier.matchParentSize(),
                        alwaysShowController = true,
                        controlsEnabled = previewMode == PreviewMode.PLAYER,
                    )
                    when {
                        previewMode == PreviewMode.CROP && format.isVideo -> {
                            // Manual crop rectangle takes over the preview gestures.
                            CropOverlay(
                                crop = cropRect,
                                lockedRatio = cropRatio,
                                onCropChange = appViewModel::setCropRect,
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                        previewMode == PreviewMode.SUBTITLE && format.isGif -> {
                            val subtitleText by appViewModel.subtitleText.collectAsState()
                            val subtitleY by appViewModel.subtitleY.collectAsState()
                            val subtitleSize by appViewModel.subtitleSize.collectAsState()
                            SubtitleOverlay(
                                text = subtitleText.ifBlank { stringResource(R.string.subtitle_placeholder) },
                                yFraction = subtitleY,
                                sizeFraction = subtitleSize,
                                onAdjust = { dy, zoom ->
                                    appViewModel.setSubtitleY(subtitleY + dy)
                                    appViewModel.setSubtitleSize(subtitleSize * zoom)
                                },
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                        else -> {
                            // Left/right double-tap zones for ±10s seek. Center + bottom
                            // strip stay free for the player's own controls.
                            Row(Modifier.matchParentSize().padding(bottom = 56.dp)) {
                                Box(
                                    Modifier.weight(1f).fillMaxHeight().pointerInput(Unit) {
                                        detectTapGestures(onDoubleTap = { seekBy(-10_000) })
                                    },
                                )
                                Spacer(Modifier.weight(1f))
                                Box(
                                    Modifier.weight(1f).fillMaxHeight().pointerInput(Unit) {
                                        detectTapGestures(onDoubleTap = { seekBy(10_000) })
                                    },
                                )
                            }
                            SeekFeedbackOverlay(visible = seekRippleVisible, forward = seekForward)
                        }
                    }
                    // Top-right mode toggles (video/GIF only).
                    if (format.isVideo) {
                        Column(
                            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FilledTonalIconButton(onClick = {
                                previewMode = if (previewMode == PreviewMode.CROP) {
                                    PreviewMode.PLAYER
                                } else {
                                    PreviewMode.CROP
                                }
                            }) {
                                Icon(
                                    imageVector = if (previewMode == PreviewMode.CROP) {
                                        Icons.Filled.PlayArrow
                                    } else {
                                        Icons.Filled.Crop
                                    },
                                    contentDescription = stringResource(R.string.toggle_crop),
                                )
                            }
                            if (format.isGif) {
                                FilledTonalIconButton(onClick = {
                                    previewMode = if (previewMode == PreviewMode.SUBTITLE) {
                                        PreviewMode.PLAYER
                                    } else {
                                        PreviewMode.SUBTITLE
                                    }
                                }) {
                                    Icon(
                                        imageVector = if (previewMode == PreviewMode.SUBTITLE) {
                                            Icons.Filled.PlayArrow
                                        } else {
                                            Icons.Filled.ClosedCaption
                                        },
                                        contentDescription = stringResource(R.string.toggle_subtitle),
                                    )
                                }
                            }
                        }
                    }
                }
                previewError?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
        val controlsContent: @Composable ColumnScope.() -> Unit = {
            TrimControls(
                trimRange = trimRange,
                durationMs = info?.durationMs ?: 0,
                onTrimChange = appViewModel::setTrim,
                onPlaySelection = { playSelectionTrigger++ },
                onSetStartToPlayhead = {
                    appViewModel.setTrim(trimRange.copy(startMs = player.currentPosition))
                },
                onSetEndToPlayhead = {
                    appViewModel.setTrim(trimRange.copy(endMs = player.currentPosition))
                },
            )
            FormatPicker(
                selected = format,
                onSelect = appViewModel::setFormat,
                disableVideo = info?.isArtTrack == true,
            )
            if (format.isVideo) {
                Box(Modifier.fillMaxWidth()) {
                    OutlinedCard(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = autoCrop, onCheckedChange = appViewModel::setAutoCrop)
                            Text(stringResource(R.string.auto_crop))
                        }
                        Text(
                            stringResource(R.string.crop_ratio),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val pick: (Float?) -> Unit = {
                                cropRatio = it
                                previewMode = PreviewMode.CROP
                            }
                            RatioButton(stringResource(R.string.crop_ratio_free), null, cropRatio) { pick(null) }
                            RatioButton("1:1", 1f, cropRatio) { pick(1f) }
                            RatioButton("4:3", 4f / 3f, cropRatio) { pick(4f / 3f) }
                            RatioButton("3:4", 3f / 4f, cropRatio) { pick(3f / 4f) }
                            RatioButton("16:9", 16f / 9f, cropRatio) { pick(16f / 9f) }
                            RatioButton("9:16", 9f / 16f, cropRatio) { pick(9f / 16f) }
                            RatioButton("16:10", 16f / 10f, cropRatio) { pick(16f / 10f) }
                            // Galaxy Z Fold 5 screens (less common) at the end.
                            RatioButton(stringResource(R.string.crop_ratio_fold), 2176f / 1812f, cropRatio) { pick(2176f / 1812f) }
                            RatioButton(stringResource(R.string.crop_ratio_cover), 2316f / 904f, cropRatio) { pick(2316f / 904f) }
                        }
                        if (!cropRect.isFullFrame) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.manual_crop_active),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = {
                                    appViewModel.setCropRect(CropRect())
                                    cropRatio = null
                                    previewMode = PreviewMode.PLAYER
                                }) { Text(stringResource(R.string.reset)) }
                            }
                        }
                    }
                    }
                    Text(
                        text = stringResource(R.string.crop_section),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = 12.dp)
                            .background(MaterialTheme.colorScheme.background)
                            .padding(horizontal = 4.dp),
                    )
                }
            }
            if (format.isGif) {
                val subtitleText by appViewModel.subtitleText.collectAsState()
                val subtitleCues by appViewModel.subtitleCues.collectAsState()
                val subsLoading by appViewModel.subsLoading.collectAsState()
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stringResource(R.string.subtitle_section), style = MaterialTheme.typography.titleMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = subsLoading || subtitleCues.isNotEmpty(),
                                enabled = !subsLoading,
                                onCheckedChange = { checked ->
                                    if (checked) appViewModel.syncSubtitles()
                                    else appViewModel.clearSubtitles()
                                },
                            )
                            Text(stringResource(R.string.subtitle_sync))
                            if (subsLoading) {
                                Spacer(Modifier.width(8.dp))
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                        }
                        if (subtitleCues.isNotEmpty()) {
                            Text(
                                stringResource(R.string.subtitle_synced_count, subtitleCues.size),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        OutlinedTextField(
                            value = subtitleText,
                            onValueChange = appViewModel::setSubtitleText,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.subtitle_text)) },
                            minLines = 2,
                        )
                        Text(
                            stringResource(R.string.subtitle_adjust_hint),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            if (format.isMix) {
                OutlinedButton(
                    onClick = {
                        pickMediaLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                        )
                    },
                ) {
                    Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.mix_pick))
                }
                Text(
                    text = mixInputPath?.let { java.io.File(it).name }
                        ?: stringResource(R.string.mix_no_input),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        val twoPane = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Expanded ||
            devicePosture is DevicePosture.Book

        // adjustResize: the scrolling columns shrink above the keyboard so the focused
        // field stays visible; the bottom bar height is already part of innerPadding.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
        ) {
            if (twoPane) {
                Row(Modifier.fillMaxSize()) {
                    Box(
                        Modifier.weight(1f).fillMaxHeight().padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) { previewBox(Modifier.fillMaxWidth()) }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        content = controlsContent,
                    )
                }
            } else {
                // Compact: scroll the whole screen together so nothing is cut off.
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    previewBox(Modifier.fillMaxWidth())
                    controlsContent()
                }
            }
        }
    }
}

@Composable
private fun EditorBottomBar(
    processState: ProcessState,
    onCreate: () -> Unit,
) = Surface(tonalElevation = 3.dp) {
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(16.dp),
    ) {
        when (processState) {
            is ProcessState.Running -> {
                val f = processState.fraction
                val hasPct = f in 0f..1f
                // Determinate whenever the current stage reports a real fraction
                // (yt-dlp download %, or ffmpeg `time=`-based encode progress).
                if (hasPct) {
                    LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(8.dp))
                val label = stringResource(
                    when (processState.stage) {
                        JobStage.DOWNLOADING -> R.string.stage_downloading
                        JobStage.CONVERTING -> R.string.stage_converting
                        JobStage.CROPPING -> R.string.stage_cropping
                        JobStage.MIXING -> R.string.stage_mixing
                    },
                )
                Text(
                    text = if (hasPct) stringResource(R.string.stage_progress, label, (f * 100).toInt()) else "$label…",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            is ProcessState.Error -> {
                Text(
                    processState.message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                CreateButton(loading = false, onClick = onCreate)
            }
            else -> CreateButton(loading = false, onClick = onCreate)
        }
    }
}

@Composable
private fun BoxScope.SeekFeedbackOverlay(visible: Boolean, forward: Boolean) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(if (forward) Alignment.CenterEnd else Alignment.CenterStart),
    ) {
        SeekBadge(forward = forward)
    }
}

@Composable
private fun RatioButton(label: String, ratio: Float?, selected: Float?, onClick: () -> Unit) {
    val isSelected = if (ratio == null) {
        selected == null
    } else {
        selected != null && kotlin.math.abs(selected - ratio) < 0.001f
    }
    val color = if (isSelected) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (isSelected) Modifier.background(MaterialTheme.colorScheme.primaryContainer)
                else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
    ) {
        Canvas(Modifier.size(34.dp)) {
            val maxSide = size.minDimension
            val rw: Float
            val rh: Float
            when {
                ratio == null -> { rw = maxSide * 0.62f; rh = maxSide * 0.62f }
                ratio >= 1f -> { rw = maxSide * 0.9f; rh = rw / ratio }
                else -> { rh = maxSide * 0.9f; rw = rh * ratio }
            }
            val style = if (ratio == null) {
                Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            } else {
                Stroke(2.dp.toPx())
            }
            drawRoundRect(
                color = color,
                topLeft = Offset((size.width - rw) / 2f, (size.height - rh) / 2f),
                size = Size(rw, rh),
                cornerRadius = CornerRadius(3.dp.toPx()),
                style = style,
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun SeekBadge(forward: Boolean) {
    Surface(
        color = Color.Black.copy(alpha = 0.5f),
        shape = CircleShape,
        modifier = Modifier.padding(24.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = if (forward) Icons.Filled.FastForward else Icons.Filled.FastRewind,
                contentDescription = null,
                tint = Color.White,
            )
            Text(stringResource(R.string.seek_seconds, 10), color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun CreateButton(loading: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.height(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.height(0.dp))
        }
        Text(stringResource(R.string.create_clip))
    }
}

/** A seek to a selection bound, waiting for the frame it brings on screen. */
private data class PendingBound(val boundMs: Long, val seekUs: Long)

/** State of the end-of-selection stop and of the bound-frame capture. */
private class EndHold {
    /** Frame rate the player reports for what it plays now, 0 when unknown. */
    @Volatile var reportedFps = 0f

    /** Shortest gap seen between two consecutive frames: the period, measured. */
    private val measuredPeriodUs = AtomicLong(0)
    private val lastFrameUs = AtomicLong(-1)

    private val pendingStart = AtomicReference<PendingBound?>(null)
    private val pendingEnd = AtomicReference<PendingBound?>(null)

    /** The reported rate, else the one measured from the frames, else 0. */
    fun frameRate(): Float {
        if (reportedFps > 0f) return reportedFps
        val period = measuredPeriodUs.get()
        return if (period > 0) 1_000_000f / period else 0f
    }

    /**
     * Records the frame a seek to [seekMs] for a bound will put on screen. Each
     * bound keeps its own pending seek, so overlapping seeks do not mix them up.
     */
    fun expect(isStart: Boolean, boundMs: Long, seekMs: Long) {
        (if (isStart) pendingStart else pendingEnd).set(PendingBound(boundMs, seekMs * 1000))
    }

    /**
     * Called for every frame shown (playback thread). After an exact seek to T the
     * player shows the first frame starting at or after T, and only one frame
     * starts in `[T, T + period)` - so a frame in that window *is* the one the
     * seek shows, whenever it arrives and whatever was on screen before. Nothing
     * here relies on a callback firing once per seek.
     */
    fun onFrameShown(ptsUs: Long, record: (isStart: Boolean, boundMs: Long, ptsUs: Long) -> Unit) {
        val previous = lastFrameUs.getAndSet(ptsUs)
        val gap = ptsUs - previous
        if (previous >= 0 && gap in 1_000..200_000) {
            measuredPeriodUs.updateAndGet { old -> if (old == 0L || gap < old) gap else old }
        }
        val fps = frameRate()
        if (fps <= 0f) return
        val periodUs = (1_000_000.0 / fps).toLong()
        for ((isStart, pending) in listOf(true to pendingStart, false to pendingEnd)) {
            val p = pending.get() ?: continue
            if (ptsUs >= p.seekUs && ptsUs < p.seekUs + periodUs && pending.compareAndSet(p, null)) {
                record(isStart, p.boundMs, ptsUs)
            }
        }
    }

    /** Let the next crossing of the end through: the user pressed play after a stop. */
    var passNext = false

    /** Where the last stop parked the player, to tell that seek from the user's. */
    var parkedAtMs = -1L
}
