package pipe.video.app.ta

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Diagnostic probe, NOT part of the suite: it needs the internet and asks YouTube
 * real questions, so it belongs to an investigation rather than to CI.
 *
 * Reports which `player_client` values still hand back a usable stream, so the
 * default in Settings can be chosen from measurement instead of folklore.
 *
 * Run explicitly:
 *   adb shell am instrument -w -e class pipe.video.app.ta.YoutubeClientProbe \
 *     pipe.video.app.debug.test/androidx.test.runner.AndroidJUnitRunner
 */
@RunWith(AndroidJUnit4::class)
class YoutubeClientProbe {

    companion object {
        private const val TAG = "YtProbe"
        private const val URL = "https://youtu.be/JXINMzoN7Ac"

        private val CLIENTS = listOf(
            "",                       // whatever yt-dlp picks on its own
            "default",
            "tv",
            "android_vr",
            "mweb",
            "web_safari",
            "web_embedded",
            "tv_embedded",
            "ios",
            "default,tv,android_vr",  // what the app ships today
        )

        @JvmStatic
        @BeforeClass
        fun setUpClass() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            YoutubeDL.getInstance().init(context)
        }
    }

    @Test
    fun reportWhichClientsStillWork() {
        // Opt-in: a full `am instrument` run must not depend on YouTube being
        // reachable, or on what YouTube decides to allow today.
        assumeTrue(
            "probe skipped; pass -e probe true to run it",
            InstrumentationRegistry.getArguments().getString("probe") == "true",
        )
        val results = CLIENTS.map { clients ->
            val request = YoutubeDLRequest(URL).apply {
                addOption("--no-playlist")
                // Same selector the app uses to resolve a preview.
                addOption(
                    "-f",
                    "best[acodec!=none][vcodec!=none][protocol^=http]/" +
                        "best[acodec!=none][vcodec!=none]/18/best",
                )
                if (clients.isNotEmpty()) {
                    addOption("--extractor-args", "youtube:player_client=$clients")
                }
            }
            val label = clients.ifEmpty { "(none)" }
            val outcome = runCatching { YoutubeDL.getInstance().getInfo(request) }.fold(
                onSuccess = { info ->
                    val hls = info.manifestUrl != null ||
                        info.formats?.any { it.manifestUrl != null } == true
                    "OK    url=${info.url != null} hls=$hls title=${info.title?.take(30)}"
                },
                onFailure = { e ->
                    "FAIL  ${e.message?.lineSequence()?.firstOrNull { it.contains("ERROR") }?.take(140)
                        ?: e.message?.take(140)}"
                },
            )
            Log.i(TAG, "%-24s %s".format(label, outcome))
            label to outcome
        }

        Log.i(TAG, "===== summary =====")
        results.forEach { (label, outcome) -> Log.i(TAG, "%-24s %s".format(label, outcome)) }
    }
}
