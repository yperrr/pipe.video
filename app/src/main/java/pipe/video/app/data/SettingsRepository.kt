package pipe.video.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import pipe.video.app.domain.OutputFormat
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "pipe_settings")

data class Settings(
    val defaultFormat: OutputFormat = OutputFormat.VIDEO_MAX,
    val deleteAfterShare: Boolean = false,
    val autoCrop: Boolean = false,
    val scrollTitle: Boolean = false,
)

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val keyFormat = stringPreferencesKey("default_format")
    private val keyDelete = booleanPreferencesKey("delete_after_share")
    private val keyCrop = booleanPreferencesKey("auto_crop")
    private val keyScrollTitle = booleanPreferencesKey("scroll_title")

    val settings: Flow<Settings> = context.dataStore.data.map { prefs ->
        Settings(
            defaultFormat = prefs[keyFormat]?.let { runCatching { OutputFormat.valueOf(it) }.getOrNull() }
                ?: OutputFormat.VIDEO_MAX,
            deleteAfterShare = prefs[keyDelete] ?: false,
            autoCrop = prefs[keyCrop] ?: false,
            scrollTitle = prefs[keyScrollTitle] ?: false,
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
}
