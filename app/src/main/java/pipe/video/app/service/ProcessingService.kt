package pipe.video.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import pipe.video.app.R
import pipe.video.app.data.DownloadState
import pipe.video.app.data.FFmpegRunner
import pipe.video.app.data.JobBus
import pipe.video.app.data.YtDlpRepository
import pipe.video.app.domain.OutputFormat
import pipe.video.app.domain.TrimRange
import javax.inject.Inject

/**
 * Foreground service that produces a clip so a long download/transcode survives
 * the app being backgrounded. Progress is published on [JobBus].
 */
@AndroidEntryPoint
class ProcessingService : Service() {

    @Inject lateinit var ytDlp: YtDlpRepository
    @Inject lateinit var jobBus: JobBus

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val sourceUrl = intent?.getStringExtra(EXTRA_URL)
        val startMs = intent?.getLongExtra(EXTRA_START, 0) ?: 0
        val endMs = intent?.getLongExtra(EXTRA_END, 0) ?: 0
        val format = intent?.getStringExtra(EXTRA_FORMAT)
            ?.let { runCatching { OutputFormat.valueOf(it) }.getOrNull() }
            ?: OutputFormat.VIDEO_MAX
        val autoCrop = intent?.getBooleanExtra(EXTRA_CROP, false) ?: false
        val mixInput = intent?.getStringExtra(EXTRA_MIX)
        val isMusic = intent?.getBooleanExtra(EXTRA_MUSIC, false) ?: false
        val isPost = intent?.getBooleanExtra(EXTRA_POST, false) ?: false
        val cropFilter = intent?.getStringExtra(EXTRA_CROP_FILTER)
        val gifCaptions = intent?.getStringArrayListExtra(EXTRA_GIF_CAPTIONS)
            ?.mapNotNull { entry ->
                val parts = entry.split("|", limit = 3)
                if (parts.size == 3) {
                    FFmpegRunner.TimedCaption(parts[2], parts[0].toLong(), parts[1].toLong())
                } else {
                    null
                }
            }
            .orEmpty()

        if (sourceUrl.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIF_ID, buildNotification())

        job = scope.launch {
            val flow = if (isPost) {
                ytDlp.downloadPost(sourceUrl)
            } else {
                ytDlp.process(
                    sourceUrl, TrimRange(startMs, endMs), format,
                    autoCrop, mixInput, isMusic, cropFilter, gifCaptions,
                    intent?.getFloatExtra(EXTRA_FPS, 0f) ?: 0f,
                    intent?.getLongExtra(EXTRA_START_FRAME, -1L) ?: -1L,
                    intent?.getLongExtra(EXTRA_END_FRAME, -1L) ?: -1L,
                )
            }
            flow.collect { state ->
                jobBus.state.value = state
                if (state is DownloadState.Done || state is DownloadState.DonePost ||
                    state is DownloadState.Failed
                ) {
                    stopForegroundCompat()
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(): Notification {
        ensureChannel()
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_processing))
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.notif_channel_name),
                        NotificationManager.IMPORTANCE_LOW,
                    ),
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            stopForeground(true)
        }
    }

    override fun onDestroy() {
        job?.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "processing"
        private const val NOTIF_ID = 42
        private const val EXTRA_URL = "url"
        private const val EXTRA_START = "start"
        private const val EXTRA_END = "end"
        private const val EXTRA_FORMAT = "format"
        private const val EXTRA_CROP = "crop"
        private const val EXTRA_MIX = "mix_input"
        private const val EXTRA_MUSIC = "music"
        private const val EXTRA_POST = "post"
        private const val EXTRA_CROP_FILTER = "crop_filter"
        private const val EXTRA_GIF_CAPTIONS = "gif_captions"
        private const val EXTRA_FPS = "preview_fps"
        private const val EXTRA_START_FRAME = "start_frame_us"
        private const val EXTRA_END_FRAME = "end_frame_us"

        /** Intent to download a whole TikTok/Instagram post (photos/videos). */
        fun postIntent(context: Context, url: String): Intent =
            Intent(context, ProcessingService::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_POST, true)
            }

        fun intent(
            context: Context,
            url: String,
            range: TrimRange,
            format: OutputFormat,
            autoCrop: Boolean,
            mixInputPath: String?,
            isMusic: Boolean,
            cropFilter: String?,
            /** Each entry encoded as `startMs|endMs|path`. */
            gifCaptions: ArrayList<String>,
            previewFrameRate: Float,
            /** Timestamps of the frames the preview showed at the bounds, -1 if unknown. */
            startFrameUs: Long,
            endFrameUs: Long,
        ): Intent = Intent(context, ProcessingService::class.java).apply {
            putExtra(EXTRA_URL, url)
            putExtra(EXTRA_START, range.startMs)
            putExtra(EXTRA_END, range.endMs)
            putExtra(EXTRA_FORMAT, format.name)
            putExtra(EXTRA_CROP, autoCrop)
            putExtra(EXTRA_MIX, mixInputPath)
            putExtra(EXTRA_MUSIC, isMusic)
            putExtra(EXTRA_CROP_FILTER, cropFilter)
            putStringArrayListExtra(EXTRA_GIF_CAPTIONS, gifCaptions)
            putExtra(EXTRA_FPS, previewFrameRate)
            putExtra(EXTRA_START_FRAME, startFrameUs)
            putExtra(EXTRA_END_FRAME, endFrameUs)
        }
    }
}
