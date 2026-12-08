package pipe.video.app.util

/**
 * Release versions as the release script writes them: "1.3.0", tagged "v1.3.0".
 *
 * Only the numeric dotted part takes part in the comparison; anything after a
 * "-" or "+" (a suffix nobody publishes today) is ignored rather than refused,
 * so an unexpected tag can never make an older build look newer.
 */
object AppVersion {

    /** The numeric parts of [raw] ("v1.3.0" -> [1, 3, 0]), or null when it is not a version. */
    fun parse(raw: String): List<Int>? {
        val core = raw.trim()
            .removePrefix("v").removePrefix("V")
            .substringBefore('-').substringBefore('+')
        if (core.isEmpty()) return null
        val parts = core.split('.')
        if (parts.any { it.isEmpty() || !it.all(Char::isDigit) }) return null
        return parts.map { it.toIntOrNull() ?: return null }
    }

    /**
     * True when [candidate] is strictly newer than [current]. Missing trailing
     * parts count as 0 ("1.3" == "1.3.0"); anything unparsable is never newer -
     * notably the "nightly" tag.
     */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parse(candidate) ?: return false
        val b = parse(current) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
