package pipe.video.app.data

import android.net.Uri

/**
 * A site the app can hold a signed-in session for.
 *
 * Each service keeps its own encrypted file, but they all end up merged into the
 * single cookies.txt yt-dlp accepts — see [CookiesStore.materializeTempCookieFile].
 */
enum class CookieService(
    /** Encrypted blob under filesDir. */
    val fileName: String,
    /** Netscape `domain` column; the leading dot means "and subdomains". */
    val cookieDomain: String,
    /** Origin whose cookies the WebView is asked for. */
    val probeUrl: String,
    val loginUrl: String,
    /**
     * Cookie names proving a real session exists. Without one of these the user
     * has merely loaded the page, and saving would produce a useless file that
     * still reads as "signed in".
     */
    val sessionMarkers: List<String>,
    /**
     * Hosts the login WebView may navigate to. It exists only to sign in, so
     * pinning it stops a redirect from turning it into a phishing surface.
     */
    val allowedHosts: Set<String>,
) {
    INSTAGRAM(
        fileName = "instagram_cookies.bin",
        cookieDomain = ".instagram.com",
        probeUrl = "https://www.instagram.com",
        loginUrl = "https://www.instagram.com/accounts/login/",
        sessionMarkers = listOf("sessionid"),
        allowedHosts = setOf("instagram.com", "facebook.com", "meta.com", "cdninstagram.com"),
    ),

    YOUTUBE(
        fileName = "youtube_cookies.bin",
        cookieDomain = ".youtube.com",
        probeUrl = "https://www.youtube.com",
        // Sign in through Google, then land back on YouTube so the session cookies
        // are actually issued for the youtube.com origin yt-dlp will be given.
        loginUrl = "https://accounts.google.com/ServiceLogin" +
            "?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F",
        // SID alone is set for signed-out browsing too; the __Secure-/SAPISID pair
        // is what actually marks an authenticated session.
        sessionMarkers = listOf("__Secure-3PSID", "SAPISID", "__Secure-1PSID"),
        allowedHosts = setOf(
            "google.com", "youtube.com", "googleapis.com", "gstatic.com",
            "googleusercontent.com", "ytimg.com", "google.fr",
        ),
    );

    /**
     * True when this is an HTTPS page the service's login flow may visit.
     *
     * Split from the [Uri] overload so the allowlist — a security control, since
     * this is the one screen rendering a third party's page — can be tested without
     * an Android framework stub.
     */
    fun allows(scheme: String?, host: String?): Boolean {
        if (!scheme.equals("https", ignoreCase = true)) return false
        val h = host?.lowercase() ?: return false
        // Suffix match only on a dot boundary: "notgoogle.com" ends with
        // "google.com" as a string but is a different registrable domain.
        return allowedHosts.any { h == it || h.endsWith(".$it") }
    }

    fun allows(uri: Uri): Boolean = allows(uri.scheme, uri.host)
}
