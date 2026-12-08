package pipe.video.app.ta

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import pipe.video.app.data.FFmpegRunner
import pipe.video.app.domain.ClipAlignment
import pipe.video.app.domain.TrimRange
import java.io.File
import kotlin.math.abs

/**
 * Assembly tests: these run the real bundled ffmpeg on a device.
 *
 * The unit tests next door prove the arithmetic; only these prove that the ffmpeg
 * commands built from it actually produce a file of the requested length. The bug
 * they exist for was invisible to arithmetic — the numbers were right and the
 * stream copy ignored them.
 */
@RunWith(AndroidJUnit4::class)
class CutExactnessAssemblyTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var runner: FFmpegRunner
    private lateinit var workDir: File

    /** One frame at 24000/1001 fps: the finest cut a video track can express. */
    private val frameMs = ClipAlignment.framePeriodMs(24_000, 1001).toLong() + 1

    /** The selection used throughout: 2:20.000 -> 2:30.000, as measured on device. */
    private val selection = TrimRange(startMs = 140_000, endMs = 150_000)

    @Before
    fun setUp() {
        FfmpegFixture.install(context)
        assumeTrue("ffmpeg binary not unpacked", FfmpegFixture.isAvailable(context))
        runner = FFmpegRunner(context)
        assumeTrue("FFmpegRunner sees no binary", runner.isAvailable)
        workDir = File(context.cacheDir, "ta").apply { deleteRecursively(); mkdirs() }
    }

    private fun source(durationMs: Long): File =
        FfmpegFixture.makeSource(context, File(workDir, "src_$durationMs.mp4"), durationMs)

    @Test
    fun fixtureItselfHasTheLengthItClaims() {
        // If the synthesised input were wrong, every assertion below would be too.
        val src = source(13_010)
        val measured = FfmpegFixture.durationMs(context, src)
        assertNotNull("fixture unreadable", measured)
        assertTrue("fixture was ${measured}ms", abs(measured!! - 13_010) <= frameMs)
    }

    @Test
    fun trimExactProducesTheSelectedLength() {
        val src = source(ClipAlignment.sectionEndMs(selection.durationMs))   // 13000 ms

        val out = runner.trimExact(src, ClipAlignment.cutDurationMs(selection) * 1000)
        assertNotNull("trimExact produced nothing", out)

        val measured = FfmpegFixture.durationMs(context, out!!)!!
        assertTrue(
            "expected ${selection.durationMs}ms +/- ${frameMs}ms, got ${measured}ms",
            ClipAlignment.matchesSelection(measured, selection, frameMs),
        )
    }

    @Test
    fun anOverlongSegmentDoesNotShiftTheClip() {
        // The regression this exists for: when yt-dlp returned more than the
        // selection plus padding, the excess was read as lead-in and skipped, so
        // the clip started that much late. Length alone cannot catch it — the clip
        // was the right length, just of the wrong moment. Compare the pictures.
        val overlongMs = ClipAlignment.sectionEndMs(selection.durationMs) + 400
        // 400 ms of black at the front: exactly the excess the old code would have
        // mistaken for lead-in and skipped.
        val src = FfmpegFixture.makeMarkedSource(
            context, File(workDir, "marked.mp4"), leadMs = 400, totalMs = overlongMs,
        )

        val out = runner.trimExact(src, ClipAlignment.cutDurationMs(selection) * 1000)
        assertNotNull("trimExact produced nothing", out)

        val luma = FfmpegFixture.firstFrameLuma(context, out!!)
        assertNotNull("could not read the clip's first frame", luma)
        assertTrue(
            "the clip starts on a bright frame (luma ${luma}), so it skipped the " +
                "black lead-in and begins later than the selection",
            luma!! < 40,
        )
    }

    @Test
    fun trimExactKeepsAudioAndVideoTheSameLength() {
        val src = source(ClipAlignment.sectionEndMs(selection.durationMs))
        val out = runner.trimExact(src, ClipAlignment.cutDurationMs(selection) * 1000)!!

        // Read from the MP4 header rather than ffmpeg's summary: the container
        // duration hides a divergence between the tracks, and that divergence is
        // exactly what the stream copy used to introduce (~104 ms on device).
        val d = Mp4Reader.read(out)
        assertNotNull("could not read MP4 header", d)
        assertNotNull("no video track", d!!.videoMs)
        assertNotNull("no audio track", d.audioMs)
        assertTrue(
            "video=${d.videoMs}ms audio=${d.audioMs}ms differ by ${d.trackSpreadMs}ms",
            d.trackSpreadMs <= frameMs * 2,
        )
    }

    @Test
    fun reEncodingIsNeverLessAccurateThanAStreamCopy() {
        // Why the pipeline pays for a re-encode. Asserting that `-c copy` is
        // *always* wrong would be asserting a property of the input: on a short-GOP
        // file it lands fine, on the real long-GOP download it overshot by 136 ms
        // and split the tracks. What must hold for any input is the comparison.
        val want = ClipAlignment.cutDurationMs(selection)

        val copied = FfmpegFixture.streamCopyTrim(
            context, source(ClipAlignment.sectionEndMs(want)), want,
        )
        val copyOff = abs(FfmpegFixture.durationMs(context, copied)!! - want)

        val exact = runner.trimExact(source(ClipAlignment.sectionEndMs(want)), want * 1000)
        assertNotNull("trimExact produced nothing", exact)
        val exactOff = abs(FfmpegFixture.durationMs(context, exact!!)!! - want)

        assertTrue("copy was off ${copyOff}ms, re-encode ${exactOff}ms", exactOff <= copyOff)
        assertTrue("re-encode was off ${exactOff}ms", exactOff <= frameMs)
    }

    @Test
    fun aSealedClipLastsExactlyTheSelection() {
        // 10.237 s is not a whole number of frames at 23.976 fps: unsealed, the
        // last frame keeps its full period and the file runs up to 41 ms long.
        val want = 10_237L
        val src = source(ClipAlignment.sectionEndMs(want))
        val cut = runner.trimExact(src, want * 1000)
        assertNotNull("trimExact produced nothing", cut)

        val sealed = runner.sealDuration(cut!!, want * 1000)
        assertNotNull("sealDuration produced nothing", sealed)

        val d = Mp4Reader.read(sealed!!)
        assertNotNull("could not read MP4 header", d)
        assertTrue("container lasts ${d!!.containerMs}ms, wanted ${want}ms", abs(d.containerMs - want) <= 1)
        assertTrue("video track lasts ${d.videoMs}ms, wanted ${want}ms", abs(d.videoMs!! - want) <= 1)
    }

    @Test
    fun sealingDoesNotMoveTheFirstFrame() {
        // The clamp rewrites packet timing; with B-frames in the stream it once
        // shifted the picture by a frame. A black lead-in cannot see a one-frame
        // shift, so compare the frames themselves: sealing is a stream copy, and
        // every frame must come out identical, at the same timestamp.
        val want = ClipAlignment.cutDurationMs(selection)
        val cut = runner.trimExact(source(ClipAlignment.sectionEndMs(want)), want * 1000)
        assertNotNull("trimExact produced nothing", cut)
        val before = File(workDir, "before_seal.mp4").also { cut!!.copyTo(it, overwrite = true) }

        val sealed = runner.sealDuration(cut!!, want * 1000)
        assertNotNull("sealDuration produced nothing", sealed)

        val expected = videoFrameHashes(before)
        val actual = videoFrameHashes(sealed!!)
        assertTrue("could not hash the frames", expected.size > 10)
        assertEquals("frame count changed", expected.size, actual.size)
        // pts and picture hash of every frame but the last, whose duration is
        // the one thing sealing is meant to change.
        assertEquals(expected.dropLast(1), actual.dropLast(1))
    }

    /** "pts,hash" of each video frame, from ffmpeg's framemd5 muxer. */
    private fun videoFrameHashes(file: File): List<String> =
        FfmpegFixture.run(context, "-v", "error", "-i", file.absolutePath, "-map", "0:v", "-f", "framemd5", "-")
            .lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line -> line.split(",").map(String::trim).let { "${it[2]},${it[5]}" } }

    @Test
    fun croppingPreservesTheCutLength() {
        // The crop pass runs after the cut and sets no -t of its own, so it must
        // hand back exactly what it was given.
        val src = source(ClipAlignment.sectionEndMs(selection.durationMs))
        val cut = runner.trimExact(src, ClipAlignment.cutDurationMs(selection) * 1000)!!
        val before = FfmpegFixture.durationMs(context, cut)!!

        val cropped = runner.applyCropFilter(cut, "crop=320:180:0:0")
        assertNotNull("crop produced nothing", cropped)

        val after = FfmpegFixture.durationMs(context, cropped!!)!!
        assertTrue("crop changed length: ${before}ms -> ${after}ms", abs(after - before) <= frameMs)
    }

    @Test
    fun videoSizeIsReadBackFromTheCroppedFile() {
        // GIF captions were once rendered against the metadata resolution rather
        // than the real one, which put them off-frame.
        val src = source(2_000)
        val cropped = runner.applyCropFilter(src, "crop=320:180:0:0")!!
        val size = runner.videoSizeOf(cropped)
        assertNotNull("no size reported", size)
        assertTrue("expected 320x180, got $size", size == 320 to 180)
    }

    @Test
    fun durationOfAgreesWithAnIndependentReading() {
        // FFmpegRunner.durationOf feeds the head inference, so a wrong reading
        // there would silently mis-place every cut.
        val src = source(5_000)
        val mine = FfmpegFixture.durationMs(context, src)!!
        val theirs = runner.durationOf(src)
        assertNotNull(theirs)
        assertTrue("independent=${mine}ms runner=${theirs}ms", abs(theirs!! - mine) <= 10)
    }
}
