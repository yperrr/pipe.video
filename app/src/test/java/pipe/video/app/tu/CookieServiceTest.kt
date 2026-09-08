package pipe.video.app.tu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pipe.video.app.data.CookieService

/**
 * The login WebView is the one place the app renders a third party's page, so the
 * host allowlist is a security control, not a convenience. These pin it.
 */
class CookieServiceTest {

    @Test
    fun `each service allows its own sign-in domains`() {
        assertTrue(CookieService.INSTAGRAM.allows("https", "www.instagram.com"))
        // Instagram's login bounces through Meta.
        assertTrue(CookieService.INSTAGRAM.allows("https", "m.facebook.com"))
        assertTrue(CookieService.YOUTUBE.allows("https", "accounts.google.com"))
        assertTrue(CookieService.YOUTUBE.allows("https", "www.youtube.com"))
    }

    @Test
    fun `plain http is refused even on an allowed host`() {
        // Session cookies must never be exposed to an unencrypted hop.
        assertFalse(CookieService.YOUTUBE.allows("http", "accounts.google.com"))
        assertFalse(CookieService.INSTAGRAM.allows("http", "www.instagram.com"))
    }

    @Test
    fun `an unrelated host is refused`() {
        assertFalse(CookieService.YOUTUBE.allows("https", "example.com"))
        assertFalse(CookieService.INSTAGRAM.allows("https", "example.com"))
    }

    @Test
    fun `a lookalike domain does not pass the suffix check`() {
        // "notgoogle.com" ends with "google.com" as a *string*; only a dot-separated
        // suffix is a real subdomain, and the check must not confuse the two.
        assertFalse(CookieService.YOUTUBE.allows("https", "notgoogle.com"))
        assertFalse(CookieService.YOUTUBE.allows("https", "evil-youtube.com"))
        assertFalse(CookieService.INSTAGRAM.allows("https", "fakeinstagram.com"))
    }

    @Test
    fun `services do not accept each other's domains`() {
        assertFalse(CookieService.YOUTUBE.allows("https", "www.instagram.com"))
        assertFalse(CookieService.INSTAGRAM.allows("https", "accounts.google.com"))
    }

    @Test
    fun `each service writes to its own file and cookie domain`() {
        val files = CookieService.entries.map { it.fileName }
        assertEquals("file names must not collide", files.size, files.toSet().size)
        assertTrue(CookieService.entries.all { it.cookieDomain.startsWith(".") })
        assertTrue(CookieService.entries.all { it.sessionMarkers.isNotEmpty() })
    }
}
