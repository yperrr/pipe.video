package pipe.video.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import pipe.video.app.domain.OutputFormat
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "pipe_settings")

/**
 * yt-dlp clients to ask YouTube with, as an `--extractor-args player_client` list.
 *
 * YouTube keeps restricting which of its internal clients hand out playable stream
 * URLs, so the set that works changes over time; whichever list is hardcoded today
 * will be wrong eventually. Keeping it editable means a broken extraction can be
 * fixed from the Settings screen instead of waiting for a new release.
 *
 * Empty means "pass nothing" and let yt-dlp choose.
 */
const val DEFAULT_YOUTUBE_CLIENTS = "default,tv,android_vr"

/** yt-dlp release channel. YouTube fixes reach nightly well before stable. */
enum class UpdateChannel { STABLE, NIGHTLY }

data class Settings(
    val defaultFormat: OutputFormat = OutputFormat.VIDEO_MAX,
    val deleteAfterShare: Boolean = false,
    val autoCrop: Boolean = false,
    val scrollTitle: Boolean = false,
    val youtubeClients: String = DEFAULT_YOUTUBE_CLIENTS,
    val updateChannel: UpdateChannel = UpdateChannel.STABLE,
    /** Look for a new pipe.video release at launch and periodically. */
    val appUpdateCheck: Boolean = true,
)

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val keyFormat = stringPreferencesKey("default_format")
    private val keyDelete = booleanPreferencesKey("delete_after_share")
    private val keyCrop = booleanPreferencesKey("auto_crop")
    private val keyScrollTitle = booleanPreferencesKey("scroll_title")
    private val keyYoutubeClients = stringPreferencesKey("youtube_clients")
    private val keyUpdateChannel = stringPreferencesKey("update_channel")
    private val keyAppUpdateCheck = booleanPreferencesKey("app_update_check")
    private val keyAppUpdateLastCheck = longPreferencesKey("app_update_last_check")
    private val keyAppUpdateSkipped = stringPreferencesKey("app_update_skipped")

    val settings: Flow<Settings> = context.dataStore.data.map { prefs ->
        Settings(
            defaultFormat = prefs[keyFormat]?.let { runCatching { OutputFormat.valueOf(it) }.getOrNull() }
                ?: OutputFormat.VIDEO_MAX,
            deleteAfterShare = prefs[keyDelete] ?: false,
            autoCrop = prefs[keyCrop] ?: false,
            scrollTitle = prefs[keyScrollTitle] ?: false,
            youtubeClients = prefs[keyYoutubeClients] ?: DEFAULT_YOUTUBE_CLIENTS,
            updateChannel = prefs[keyUpdateChannel]
                ?.let { runCatching { UpdateChannel.valueOf(it) }.getOrNull() }
                ?: UpdateChannel.STABLE,
            appUpdateCheck = prefs[keyAppUpdateCheck] ?: true,
        )
    }

    suspend fun setDefaultFormat(format: OutputFormat) {
        context.dataStore.edit { it[keyFormat] = format.name }
    }

    suspend fun setDeleteAfterShare(enabled: Boolean) {
        context.dataStore.edit { it[keyDelete] = enabled }
    }

    suspend fun setAutoCrop(enabled: Boolean) {
        context.dataStore.edit { it[keyCrop] = enabled }
    }

    suspend fun setScrollTitle(enabled: Boolean) {
        context.dataStore.edit { it[keyScrollTitle] = enabled }
    }

    suspend fun setYoutubeClients(clients: String) {
        context.dataStore.edit { it[keyYoutubeClients] = clients.trim() }
    }

    suspend fun setUpdateChannel(channel: UpdateChannel) {
        context.dataStore.edit { it[keyUpdateChannel] = channel.name }
    }

    suspend fun setAppUpdateCheck(enabled: Boolean) {
        context.dataStore.edit { it[keyAppUpdateCheck] = enabled }
    }

    /** When the last automatic release check ran (epoch ms), 0 if never. */
    suspend fun appUpdateLastCheck(): Long = context.dataStore.data.first()[keyAppUpdateLastCheck] ?: 0L

    suspend fun setAppUpdateLastCheck(epochMs: Long) {
        context.dataStore.edit { it[keyAppUpdateLastCheck] = epochMs }
    }

    /** The release tag the user chose to skip: it is not offered again on its own. */
    suspend fun skippedAppVersion(): String? = context.dataStore.data.first()[keyAppUpdateSkipped]

    suspend fun setSkippedAppVersion(tag: String) {
        context.dataStore.edit { it[keyAppUpdateSkipped] = tag }
    }
}
