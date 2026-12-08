package pipe.video.app.tu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pipe.video.app.util.AppVersion

/**
 * The update check offers whatever this comparison calls newer, so a mistake here
 * either hides a release or nags the user to "update" to the version they run.
 */
class AppVersionTest {

    @Test
    fun `parses release tags and version names alike`() {
        assertEquals(listOf(1, 3, 0), AppVersion.parse("v1.3.0"))
        assertEquals(listOf(1, 3, 0), AppVersion.parse("1.3.0"))
        assertEquals(listOf(2, 0), AppVersion.parse(" V2.0 "))
        assertEquals(listOf(1, 4, 0), AppVersion.parse("1.4.0-rc1"))
    }

    @Test
    fun `refuses what is not a version`() {
        assertNull(AppVersion.parse("nightly"))
        assertNull(AppVersion.parse(""))
        assertNull(AppVersion.parse("1..2"))
        assertNull(AppVersion.parse("1.x"))
    }

    @Test
    fun `compares numerically, not as text`() {
        assertTrue(AppVersion.isNewer("v1.10.0", "1.9.0"))
        assertTrue(AppVersion.isNewer("v1.3.1", "1.3.0"))
        assertTrue(AppVersion.isNewer("v2.0.0", "1.99.99"))
        assertFalse(AppVersion.isNewer("v1.9.0", "1.10.0"))
    }

    @Test
    fun `the running version is not an update`() {
        assertFalse(AppVersion.isNewer("v1.3.0", "1.3.0"))
        assertFalse(AppVersion.isNewer("v1.3", "1.3.0"))
        assertFalse(AppVersion.isNewer("v1.2.0", "1.3.0"))
    }

    @Test
    fun `an unparsable tag never counts as newer`() {
        assertFalse(AppVersion.isNewer("nightly", "1.3.0"))
        assertFalse(AppVersion.isNewer("v1.4.0", "dev"))
    }
}
