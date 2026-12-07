package pipe.video.app.data

import java.io.File
import java.security.MessageDigest

/**
 * Keeps the yt-dlp info JSON of the video open in the editor, so the export can
 * hand it back with `--load-info-json` instead of extracting the page again.
 *
 * An extraction is the slow, network-bound half of every yt-dlp call (YouTube's
 * player JS has to be fetched and solved); the editor has always just done one
 * for the same URL. Only the latest video is kept: there is one editor.
 *
 * Stream URLs in the JSON are signed and expire after a few hours, hence [ttlMs];
 * the caller still falls back to a fresh extraction if a replay is refused.
 */
class InfoJsonCache(
    private val dir: File,
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun store(url: String, json: String) {
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }
        fileFor(url).writeText(json)
    }

    /** The cached JSON for [url] if there is one young enough to replay, else null. */
    fun fresh(url: String): File? {
        val file = fileFor(url)
        if (!file.isFile || file.length() == 0L) return null
        return if (clock() - file.lastModified() <= ttlMs) file else null
    }

    fun forget(url: String) {
        fileFor(url).delete()
    }

    private fun fileFor(url: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return File(dir, digest.joinToString("") { "%02x".format(it) } + ".info.json")
    }

    companion object {
        /** Comfortably inside YouTube's ~6 h URL lifetime. */
        const val DEFAULT_TTL_MS = 60L * 60 * 1000
    }
}
