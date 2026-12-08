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
    /**
     * Saves [json] for [url]. Best effort: a cache that cannot be written (full
     * storage) costs a later re-extraction, never the extraction just done, so
     * failures are reported as false rather than thrown.
     *
     * The file is written beside its final name and renamed over it, so a replay
     * reading the previous version never sees a half-written one; entries past
     * their lifetime are dropped, other live ones are left alone.
     */
    @Synchronized
    fun store(url: String, json: String): Boolean = runCatching {
        dir.mkdirs()
        val target = fileFor(url)
        val temp = File(dir, target.name + ".tmp")
        temp.writeText(json)
        if (!temp.renameTo(target)) {
            target.delete()
            check(temp.renameTo(target)) { "could not move ${temp.name} into place" }
        }
        dir.listFiles()
            ?.filter { it != target && !isFresh(it) }
            ?.forEach { it.delete() }
        true
    }.getOrDefault(false)

    /** The cached JSON for [url] if there is one young enough to replay, else null. */
    @Synchronized
    fun fresh(url: String): File? = fileFor(url).takeIf { isFresh(it) }

    @Synchronized
    fun forget(url: String) {
        fileFor(url).delete()
    }

    /**
     * Within its lifetime, and not from the future: a clock moved back after the
     * write would otherwise make an old entry look young forever.
     */
    private fun isFresh(file: File): Boolean {
        if (!file.isFile || file.length() == 0L || file.name.endsWith(".tmp")) return false
        val age = clock() - file.lastModified()
        return age in 0..ttlMs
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
