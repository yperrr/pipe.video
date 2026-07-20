package pipe.video.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import pipe.video.app.data.ClipStorage
import pipe.video.app.data.YtDlpRepository
import javax.inject.Inject

/**
 * Application entry point. Warms up the embedded yt-dlp/ffmpeg binaries off the
 * main thread so the first user action is not blocked by the one-time unpack.
 */
@HiltAndroidApp
class PipeApp : Application() {

    @Inject
    lateinit var ytDlpRepository: YtDlpRepository

    @Inject
    lateinit var clipStorage: ClipStorage

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            // Clear any clips left over from a previous session, then warm up.
            runCatching { clipStorage.clearAll() }
            runCatching { ytDlpRepository.ensureInitialized() }
        }
    }
}
