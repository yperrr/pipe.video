package pipe.video.app.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import pipe.video.app.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pipe.video.app.data.CookiesStore
import pipe.video.app.data.Settings
import pipe.video.app.data.SettingsRepository
import pipe.video.app.data.UpdateChannel
import pipe.video.app.data.YtDlpRepository
import pipe.video.app.domain.OutputFormat
import javax.inject.Inject

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Running : UpdateState
    data class Result(val message: String) : UpdateState
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val ytDlp: YtDlpRepository,
    private val cookies: CookiesStore,
) : ViewModel() {

    val settings = settingsRepository.settings.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), Settings(),
    )

    private val _updateState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val updateState = _updateState.asStateFlow()

    private val _instagramConnected = MutableStateFlow(cookies.isConnected)
    val instagramConnected = _instagramConnected.asStateFlow()

    fun refreshInstagram() { _instagramConnected.value = cookies.isConnected }

    fun disconnectInstagram() {
        cookies.clear()
        _instagramConnected.value = false
    }

    fun setDefaultFormat(format: OutputFormat) {
        viewModelScope.launch { settingsRepository.setDefaultFormat(format) }
    }

    fun setDeleteAfterShare(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDeleteAfterShare(enabled) }
    }

    fun setAutoCrop(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoCrop(enabled) }
    }

    fun setScrollTitle(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setScrollTitle(enabled) }
    }

    fun setYoutubeClients(clients: String) {
        viewModelScope.launch { settingsRepository.setYoutubeClients(clients) }
    }

    fun setNightlyChannel(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setUpdateChannel(
                if (enabled) UpdateChannel.NIGHTLY else UpdateChannel.STABLE,
            )
        }
    }

    fun updateBinary() {
        _updateState.value = UpdateState.Running
        viewModelScope.launch {
            val message = runCatching { ytDlp.updateBinary() }
                .getOrElse { it.message ?: context.getString(R.string.error_update_failed) }
            _updateState.value = UpdateState.Result(message)
        }
    }
}
