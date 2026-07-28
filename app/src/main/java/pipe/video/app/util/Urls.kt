package pipe.video.app.util

private val URL_REGEX = Regex("""https?://\S+""")
private val START_PARAM_REGEX = Regex("""[?&#](?:t|start)=([^&#]+)""")
private val HMS_REGEX = Regex("""(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?""")

/** True for TikTok / Instagram links, which can be photo or carousel "posts". */
fun isPostUrl(url: String): Boolean {
    val u = url.lowercase()
    return "tiktok.com" in u || "instagram.com" in u || "instagr.am" in u
}

/** Extracts the first http(s) URL found in arbitrary shared text. */
fun extractUrl(text: String?): String? {
    if (text.isNullOrBlank()) return null
    return URL_REGEX.find(text)?.value?.trimEnd('.', ',', ')', ']')
}

/**
 * Normalizes user/shared input into a URL safe to hand to yt-dlp, or null.
 *
 * yt-dlp takes the URL as a command-line argument, so anything starting with `-`
 * would be parsed as an option (`--exec …`). Since another app can push arbitrary
 * text at us through the share sheet, only well-formed http(s) URLs get through.
 */
fun sanitizeMediaUrl(input: String?): String? {
    val candidate = input?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    // Accept the raw value only if it *is* a URL; otherwise try to find one inside.
    val url = if (URL_REGEX.matchEntire(candidate) != null) candidate else extractUrl(candidate)
    return url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
}

/**
 * Reads a YouTube-style start offset from a URL (`?t=`, `&t=`, `&start=`) in ms.
 * Accepts plain seconds (`90`, `90s`) or `1h2m3s` notation. Returns 0 if absent.
 */
fun parseStartMs(url: String): Long {
    val raw = START_PARAM_REGEX.find(url)?.groupValues?.get(1)?.trim() ?: return 0
    raw.toLongOrNull()?.let { return it * 1000 }            // pure seconds, e.g. "90"
    val m = HMS_REGEX.matchEntire(raw) ?: return 0          // e.g. "1m30s", "90s"
    val h = m.groupValues[1].toLongOrNull() ?: 0
    val min = m.groupValues[2].toLongOrNull() ?: 0
    val sec = m.groupValues[3].toLongOrNull() ?: 0
    return (h * 3600 + min * 60 + sec) * 1000
}
