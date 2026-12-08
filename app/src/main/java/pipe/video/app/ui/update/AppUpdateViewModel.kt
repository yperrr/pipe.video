package pipe.video.app.ui.update

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import pipe.video.app.data.AppUpdater
import javax.inject.Inject

/** Thin UI handle on the process-wide [AppUpdater]; every screen sees the same state. */
@HiltViewModel
class AppUpdateViewModel @Inject constructor(
    private val updater: AppUpdater,
) : ViewModel() {
    val state = updater.state
    val promptVisible = updater.promptVisible
    val supported = AppUpdater.SUPPORTED

    fun checkNow() = updater.checkNow()
    fun startDownload() = updater.startDownload()
    fun cancelDownload() = updater.cancelDownload()
    fun requestInstall() = updater.requestInstall()
    fun showPrompt() = updater.showPrompt()
    fun dismissPrompt(skipVersion: Boolean = false) = updater.dismissPrompt(skipVersion)
}
