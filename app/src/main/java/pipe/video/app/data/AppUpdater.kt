package pipe.video.app.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import pipe.video.app.BuildConfig
import pipe.video.app.R
import pipe.video.app.util.AppVersion
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** A stable GitHub release that carries an installable APK. */
data class AppRelease(
    val tag: String,
    val version: String,
    val notes: String,
    val apkUrl: String,
    val apkSize: Long,
    /** Lower-case hex SHA-256 GitHub computed for the asset, when it published one. */
    val sha256: String?,
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data object UpToDate : AppUpdateState
    data class Available(val release: AppRelease) : AppUpdateState

    /** [fraction] in 0..1, or negative while the size is unknown. */
    data class Downloading(val release: AppRelease, val fraction: Float) : AppUpdateState
    data class ReadyToInstall(val release: AppRelease, val apk: File) : AppUpdateState

    /** [release] is null when the check itself failed, set when its download did. */
    data class Failed(val release: AppRelease?, val message: String) : AppUpdateState
}

/** A download that arrived but must not be installed; [message] is user-facing. */
private class RejectedUpdate(message: String) : IOException(message)

/**
 * Over-the-air updates from the project's GitHub releases.
 *
 * Asks `releases/latest`, which GitHub answers with the newest release that is
 * neither a draft nor a pre-release - so the "nightly" debug build is never
 * offered. A newer tag is downloaded into the cache, checked (SHA-256 published by
 * GitHub, package name, versionCode) and handed to the system installer, which
 * itself refuses an APK not signed with the installed app's key.
 *
 * Process-wide on purpose: a 160 MB download has to outlive the screen that
 * started it, and the settings screen and the prompt show the same state.
 */
@Singleton
class AppUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checkLock = Mutex()

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state = _state.asStateFlow()

    /** Whether the update dialog should be on screen. */
    private val _promptVisible = MutableStateFlow(false)
    val promptVisible = _promptVisible.asStateFlow()

    // Conflated channel, not a SharedFlow: a download that ends while the app is
    // in the background keeps its install request until an activity collects it.
    private val installs = Channel<File>(Channel.CONFLATED)

    /** APKs ready for the system installer; collected by the foreground activity. */
    val installRequests: Flow<File> = installs.receiveAsFlow()

    private var checkedThisProcess = false
    private var dismissedTag: String? = null
    private var downloadJob: Job? = null

    /**
     * Automatic check: once per launch, then again whenever [CHECK_INTERVAL_MS]
     * has passed. Cheap to call often - it returns at once when nothing is due.
     */
    fun checkIfDue() {
        if (!SUPPORTED) return
        scope.launch {
            if (!settingsRepository.settings.first().appUpdateCheck) return@launch
            val elapsed = System.currentTimeMillis() - settingsRepository.appUpdateLastCheck()
            if (checkedThisProcess && elapsed in 0 until CHECK_INTERVAL_MS) return@launch
            runCheck(manual = false)
        }
    }

    /** "Check for updates" from the settings: reports failures and ignores a skip. */
    fun checkNow() {
        if (!SUPPORTED) return
        scope.launch { runCheck(manual = true) }
    }

    private suspend fun runCheck(manual: Boolean): Unit = checkLock.withLock<Unit> {
        // A download in progress, or one waiting for the installer, is the newest
        // thing there is: a check would only throw it away.
        when (_state.value) {
            is AppUpdateState.Checking,
            is AppUpdateState.Downloading,
            is AppUpdateState.ReadyToInstall,
            -> return@withLock
            else -> Unit
        }
        checkedThisProcess = true
        val previous = _state.value
        _state.value = AppUpdateState.Checking
        runCatching { fetchLatest() }
            .onSuccess { release ->
                settingsRepository.setAppUpdateLastCheck(System.currentTimeMillis())
                if (release == null || !AppVersion.isNewer(release.tag, BuildConfig.VERSION_NAME)) {
                    _state.value = AppUpdateState.UpToDate
                    // Whatever an earlier update left behind is installed by now.
                    updatesDir().deleteRecursively()
                    return@withLock
                }
                _state.value = AppUpdateState.Available(release)
                val skipped = settingsRepository.skippedAppVersion() == release.tag
                if (manual || (!skipped && dismissedTag != release.tag)) _promptVisible.value = true
            }
            .onFailure { e ->
                // Offline at launch is not worth a word; a failed manual check is.
                _state.value = if (manual) {
                    AppUpdateState.Failed(null, context.getString(R.string.app_update_error_network))
                } else {
                    previous.takeIf { it is AppUpdateState.Available } ?: AppUpdateState.Idle
                }
                if (e is CancellationException) throw e
            }
    }

    /** Downloads the offered release, then asks the system to install it. */
    fun startDownload() {
        val release = when (val s = _state.value) {
            is AppUpdateState.Available -> s.release
            is AppUpdateState.Failed -> s.release
            else -> null
        } ?: return
        downloadJob = scope.launch {
            _state.value = AppUpdateState.Downloading(release, -1f)
            runCatching {
                downloadApk(release) { _state.value = AppUpdateState.Downloading(release, it) }
            }.onSuccess { apk ->
                _state.value = AppUpdateState.ReadyToInstall(release, apk)
                _promptVisible.value = false
                installs.trySend(apk)
            }.onFailure { e ->
                if (e is CancellationException) {
                    updatesDir().deleteRecursively()
                    _state.value = AppUpdateState.Available(release)
                } else {
                    val message = (e as? RejectedUpdate)?.message
                        ?: context.getString(R.string.app_update_error_network)
                    _state.value = AppUpdateState.Failed(release, message)
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    /** Hands the downloaded APK to the installer again (the user backed out of it). */
    fun requestInstall() {
        val ready = _state.value as? AppUpdateState.ReadyToInstall ?: return
        if (ready.apk.exists()) {
            installs.trySend(ready.apk)
        } else {
            _state.value = AppUpdateState.Available(ready.release)
        }
    }

    fun showPrompt() {
        _promptVisible.value = true
    }

    /**
     * Closes the dialog. "Later" only holds until the next launch; [skipVersion]
     * stops offering this release on its own (a manual check still shows it).
     */
    fun dismissPrompt(skipVersion: Boolean = false) {
        _promptVisible.value = false
        val release = (_state.value as? AppUpdateState.Available)?.release ?: return
        dismissedTag = release.tag
        if (skipVersion) scope.launch { settingsRepository.setSkippedAppVersion(release.tag) }
    }

    /** The intent that opens the system installer on [apk]. */
    fun installIntent(apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun updatesDir() = File(context.cacheDir, UPDATES_DIR)

    private fun fetchLatest(): AppRelease? {
        val conn = open(LATEST_RELEASE_API).apply {
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            // 404: the repository has no stable release at all.
            if (conn.responseCode == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("GitHub answered HTTP ${conn.responseCode}")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            return parseRelease(JSONObject(body))
        } finally {
            conn.disconnect()
        }
    }

    private fun parseRelease(json: JSONObject): AppRelease? {
        if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
        val tag = json.optString("tag_name").takeIf { it.isNotBlank() } ?: return null
        val version = tag.removePrefix("v")
        val assets = json.optJSONArray("assets") ?: return null
        val apks = (0 until assets.length())
            .map { assets.getJSONObject(it) }
            .filter { it.optString("name").endsWith(".apk", ignoreCase = true) }
        // The release script names it pipe.video-<version>.apk; take any APK otherwise.
        val asset = apks.firstOrNull { it.optString("name") == "pipe.video-$version.apk" }
            ?: apks.firstOrNull()
            ?: return null
        val url = asset.optString("browser_download_url")
        if (!url.startsWith("https://")) return null
        return AppRelease(
            tag = tag,
            version = version,
            notes = json.optString("body").trim(),
            apkUrl = url,
            apkSize = asset.optLong("size", -1L),
            sha256 = asset.optString("digest")
                .takeIf { it.startsWith("sha256:") }
                ?.removePrefix("sha256:")
                ?.lowercase(),
        )
    }

    private suspend fun downloadApk(release: AppRelease, onProgress: (Float) -> Unit): File {
        val dir = updatesDir()
        dir.deleteRecursively()
        dir.mkdirs()
        val part = File(dir, "update.apk.part")
        val apk = File(dir, "pipe.video-update.apk")
        val sha = MessageDigest.getInstance("SHA-256")

        // GitHub redirects the asset URL to its CDN; https -> https is followed.
        val conn = open(release.apkUrl)
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Download answered HTTP ${conn.responseCode}")
            }
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.apkSize
            conn.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPercent = -1
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        sha.update(buffer, 0, n)
                        done += n
                        if (total > 0) {
                            val percent = (done * 100 / total).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress((done.toFloat() / total).coerceAtMost(1f))
                            }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }

        val actual = sha.digest().joinToString("") { "%02x".format(it) }
        if (release.sha256 != null && actual != release.sha256) {
            dir.deleteRecursively()
            throw RejectedUpdate(context.getString(R.string.app_update_error_corrupt))
        }
        if (!part.renameTo(apk)) throw IOException("Could not move the downloaded APK")
        verifyArchive(apk)
        return apk
    }

    /** Refuses an APK of another app, or one that would not be an upgrade. */
    private fun verifyArchive(apk: File) {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val archive = pm.getPackageArchiveInfo(apk.path, 0)
        val installed = pm.getPackageInfo(context.packageName, 0)
        val ok = archive != null &&
            archive.packageName == context.packageName &&
            PackageInfoCompat.getLongVersionCode(archive) > PackageInfoCompat.getLongVersionCode(installed)
        if (!ok) {
            apk.delete()
            throw RejectedUpdate(
                context.getString(
                    if (archive == null) R.string.app_update_error_corrupt else R.string.app_update_error_wrong_app,
                ),
            )
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 20_000
        readTimeout = 30_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "pipe.video-android/${BuildConfig.VERSION_NAME}")
    }

    companion object {
        private const val LATEST_RELEASE_API =
            "https://api.github.com/repos/yperrr/pipe.video/releases/latest"
        private const val APK_MIME = "application/vnd.android.package-archive"

        /** Must match the cache-path in res/xml/file_paths.xml. */
        private const val UPDATES_DIR = "updates"

        /** How often a long-running app looks again; also the gap between launches. */
        const val CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000

        /**
         * Debug builds are a different app (pipe.video.app.debug) on the debug key:
         * a release APK could never update them, so they don't look for one.
         */
        val SUPPORTED = !BuildConfig.DEBUG
    }
}
