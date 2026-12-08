package pipe.video.app.tu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pipe.video.app.data.InfoJsonCache
import java.io.File

/**
 * Replaying a stale or foreign extraction would download the wrong video or hit
 * expired URLs, so what the cache hands back has to be exactly the one asked for.
 */
class InfoJsonCacheTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** Added to the real clock: files carry real modification times. */
    private var skewMs = 0L

    private fun cache(dir: File = tmp.root) =
        InfoJsonCache(dir, ttlMs = 60_000, clock = { System.currentTimeMillis() + skewMs })

    @Test
    fun `returns what was stored for the same url`() {
        val cache = cache()
        assertTrue(cache.store("https://youtu.be/a", """{"id":"a"}"""))
        val file = cache.fresh("https://youtu.be/a")
        assertNotNull(file)
        assertEquals("""{"id":"a"}""", file!!.readText())
    }

    @Test
    fun `never answers for another url`() {
        val cache = cache()
        cache.store("https://youtu.be/a", "{}")
        assertNull(cache.fresh("https://youtu.be/b"))
    }

    @Test
    fun `storing one video leaves another live entry alone`() {
        // A replay of the first may be in progress while the second is stored.
        val cache = cache()
        cache.store("https://youtu.be/a", "{}")
        cache.store("https://youtu.be/b", "{}")
        assertNotNull(cache.fresh("https://youtu.be/a"))
        assertNotNull(cache.fresh("https://youtu.be/b"))
    }

    @Test
    fun `replacing an entry leaves no temporary file behind`() {
        val cache = cache()
        cache.store("https://youtu.be/a", """{"v":1}""")
        cache.store("https://youtu.be/a", """{"v":2}""")
        assertEquals("""{"v":2}""", cache.fresh("https://youtu.be/a")!!.readText())
        assertTrue(tmp.root.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `expires after its ttl`() {
        val cache = cache()
        cache.store("https://youtu.be/a", "{}")
        skewMs = 60_001 + 5_000
        assertNull(cache.fresh("https://youtu.be/a"))
    }

    @Test
    fun `an entry from the future is not fresh`() {
        // The clock went back after the write: the age is negative, not young.
        val cache = cache()
        cache.store("https://youtu.be/a", "{}")
        skewMs = -10 * 60_000
        assertNull(cache.fresh("https://youtu.be/a"))
    }

    @Test
    fun `an unwritable cache does not throw`() {
        val blocker = tmp.newFile("not-a-dir")
        assertFalse(cache(File(blocker, "info")).store("https://youtu.be/a", "{}"))
    }

    @Test
    fun `forget drops the entry`() {
        val cache = cache()
        cache.store("https://youtu.be/a", "{}")
        cache.forget("https://youtu.be/a")
        assertNull(cache.fresh("https://youtu.be/a"))
    }
}
