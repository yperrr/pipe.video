package pipe.video.app.tu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pipe.video.app.data.InfoJsonCache

/**
 * Replaying a stale or foreign extraction would download the wrong video or hit
 * expired URLs, so what the cache hands back has to be exactly the one asked for.
 */
class InfoJsonCacheTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private var now = 1_000_000L

    private fun cache() = InfoJsonCache(tmp.root, ttlMs = 60_000, clock = { now })

    @Test
    fun `returns what was stored for the same url`() {
        val cache = cache()
        cache.store("https://youtu.be/a", """{"id":"a"}""")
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
    fun `keeps only the latest video`() {
        val cache = cache()
        cache.store("https://youtu.be/a", "{}")
        cache.store("https://youtu.be/b", "{}")
        assertNull(cache.fresh("https://youtu.be/a"))
        assertNotNull(cache.fresh("https://youtu.be/b"))
    }

    @Test
    fun `expires after its ttl`() {
        val cache = cache()
        cache.store("https://youtu.be/a", "{}")
        now = tmp.root.listFiles()!!.single().lastModified() + 60_001
        assertNull(cache.fresh("https://youtu.be/a"))
    }

    @Test
    fun `forget drops the entry`() {
        val cache = cache()
        cache.store("https://youtu.be/a", "{}")
        cache.forget("https://youtu.be/a")
        assertNull(cache.fresh("https://youtu.be/a"))
    }
}
