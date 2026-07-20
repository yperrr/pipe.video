package pipe.video.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single-job progress bus shared between the [ProcessingService] producer and
 * the UI consumer. The app processes one clip at a time.
 */
@Singleton
class JobBus @Inject constructor() {
    val state = MutableStateFlow<DownloadState?>(null)

    fun reset() {
        state.value = null
    }
}
