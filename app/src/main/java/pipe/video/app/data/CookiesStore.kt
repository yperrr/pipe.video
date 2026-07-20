package pipe.video.app.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores Instagram session cookies as a Netscape cookies.txt file that yt-dlp can
 * consume via `--cookies`, to download posts that require being logged in.
 */
@Singleton
class CookiesStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val cookiesFile: File
        get() = File(context.filesDir, "instagram_cookies.txt")

    val isConnected: Boolean
        get() = cookiesFile.exists() && cookiesFile.length() > 0

    /** Converts a `name=value; …` cookie string (from the WebView) to cookies.txt. */
    fun saveFromCookieString(cookies: String?): Boolean {
        if (cookies.isNullOrBlank() || "sessionid" !in cookies) return false
        val expiry = System.currentTimeMillis() / 1000 + 60L * 60 * 24 * 365
        val body = buildString {
            append("# Netscape HTTP Cookie File\n")
            cookies.split(";").forEach { pair ->
                val idx = pair.indexOf('=')
                if (idx > 0) {
                    val name = pair.substring(0, idx).trim()
                    val value = pair.substring(idx + 1).trim()
                    append(".instagram.com\tTRUE\t/\tTRUE\t$expiry\t$name\t$value\n")
                }
            }
        }
        cookiesFile.writeText(body)
        return true
    }

    fun clear() {
        cookiesFile.delete()
    }
}
