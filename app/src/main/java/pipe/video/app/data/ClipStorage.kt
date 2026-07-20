package pipe.video.app.data

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the app-specific "clips" directory where produced extracts are written
 * and from which they are shared via FileProvider.
 */
@Singleton
class ClipStorage @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val clipsDir: File
        get() = File(context.getExternalFilesDir(null), "clips").apply { mkdirs() }

    /** A unique base name (without extension) for a new clip. */
    fun newBaseName(): String = "clip_${System.currentTimeMillis()}"

    /**
     * yt-dlp appends the real extension, so after a download we locate the file
     * whose name starts with [baseName].
     */
    fun findProduced(baseName: String): File? =
        clipsDir.listFiles()?.firstOrNull { it.nameWithoutExtension == baseName }

    fun delete(path: String): Boolean = File(path).let { it.exists() && it.delete() }

    /** Removes every produced clip — called on cold start to clear leftovers. */
    fun clearAll() {
        clipsDir.listFiles()?.forEach { it.delete() }
    }

    /**
     * Copies a picked image/video [uri] into a local temp file (ffmpeg can't read
     * content:// URIs). The extension is derived from the MIME type. Returns null
     * on failure.
     */
    fun importToTemp(uri: Uri): File? {
        val resolver = context.contentResolver
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(resolver.getType(uri)) ?: "bin"
        val dest = File(clipsDir, "mixinput_${System.currentTimeMillis()}.$ext")
        return runCatching {
            resolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { input.copyTo(it) }
            } ?: return null
            dest
        }.getOrNull()
    }

    // Files flagged for "delete after share". We can't delete on share (the target
    // app may still be reading the file); instead we delete when the user returns
    // to pipe.video, by which point the share has completed.
    private val pendingDeletions = Collections.synchronizedSet(mutableSetOf<String>())

    fun schedulePendingDelete(path: String) {
        pendingDeletions.add(path)
    }

    fun flushPendingDeletes() {
        synchronized(pendingDeletions) {
            pendingDeletions.forEach { runCatching { File(it).delete() } }
            pendingDeletions.clear()
        }
    }
}
