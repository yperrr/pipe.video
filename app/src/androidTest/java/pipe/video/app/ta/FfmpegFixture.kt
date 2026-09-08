package pipe.video.app.ta

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import java.io.File

/**
 * Drives the ffmpeg binary bundled by youtubedl-android, the way
 * [pipe.video.app.data.FFmpegRunner] does, so assembly tests can build their own
 * inputs instead of depending on a network download.
 *
 * The library only exposes `init`, so the invocation is repeated here rather than
 * widening the production API for tests.
 */
object FfmpegFixture {

    /** Unpacks the binary and its shared libraries. Safe to call repeatedly. */
    fun install(context: Context) = FFmpeg.getInstance().init(context)

    fun binary(context: Context): File =
        File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")

    fun isAvailable(context: Context): Boolean = binary(context).exists()

    private fun ldLibraryPath(context: Context): String {
        val packages = File(context.noBackupFilesDir, "youtubedl-android/packages")
        return listOf(
            File(packages, "ffmpeg/usr/lib"),
            File(packages, "python/usr/lib"),
            File(context.applicationInfo.nativeLibraryDir),
        ).joinToString(":") { it.absolutePath }
    }

    /** Runs ffmpeg, returning its combined output (it logs to stderr). */
    fun run(context: Context, vararg args: String): String {
        val process = ProcessBuilder(listOf(binary(context).absolutePath) + args)
            .redirectErrorStream(true)
            .apply { environment()["LD_LIBRARY_PATH"] = ldLibraryPath(context) }
            .start()
        val output = process.inputStream.bufferedReader().readText()
        process.waitFor()
        return output
    }

    /**
     * Synthesises a clip standing in for what yt-dlp hands over: H.264 + AAC at
     * 24000/1001 fps, the rate that makes a round 10.000 s unrepresentable.
     *
     * [durationMs] mirrors the real segment — the selection plus the tail padding,
     * plus whatever lead-in the keyframe search added.
     */
    fun makeSource(context: Context, dest: File, durationMs: Long): File {
        val seconds = String.format(java.util.Locale.US, "%.3f", durationMs / 1000.0)
        run(
            context,
            "-hide_banner", "-y",
            "-f", "lavfi", "-i", "testsrc2=size=640x360:rate=24000/1001",
            "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=44100",
            "-t", seconds,
            "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-b:a", "128k",
            dest.absolutePath,
        )
        return dest
    }

    /**
     * Cuts by stream copy — the approach the pipeline deliberately does not use.
     *
     * It lives here rather than in production so nothing ships for a test's sake,
     * while the comparison that justifies paying for a re-encode stays runnable.
     */
    fun streamCopyTrim(context: Context, input: File, durationMs: Long): File {
        val output = File(input.parentFile, input.nameWithoutExtension + "_copy.mp4")
        val seconds = String.format(java.util.Locale.US, "%.3f", durationMs / 1000.0)
        run(
            context, "-hide_banner", "-y", "-i", input.absolutePath,
            "-t", seconds, "-c", "copy", output.absolutePath,
        )
        return output
    }

    /**
     * Mean luma of the first decoded frame, 0-255.
     *
     * Frame checksums cannot answer "does the clip start here": the cut re-encodes,
     * so identical content yields different pixels. Brightness survives that, which
     * is why [makeMarkedSource] puts a black run at the front — a clip that starts
     * late is bright, and no amount of codec noise changes that.
     */
    fun firstFrameLuma(context: Context, file: File): Int? {
        val log = run(
            context, "-hide_banner", "-i", file.absolutePath,
            "-vf", "showinfo", "-frames:v", "1", "-f", "null", "-",
        )
        val hit = Regex("""mean:\[\s*(\d+)""").find(log)?.groupValues?.get(1)?.toInt()
        if (hit == null) {
            android.util.Log.w("FfmpegFixture", "no mean in showinfo; tail=" + log.takeLast(600))
        }
        return hit
    }

    /**
     * A source whose opening [leadMs] is pure black, the rest a test pattern.
     *
     * Gives the first frame a position the test can read back: only a clip that
     * begins at the segment's start is dark.
     */
    fun makeMarkedSource(context: Context, dest: File, leadMs: Long, totalMs: Long): File {
        fun sec(ms: Long) = String.format(java.util.Locale.US, "%.3f", ms / 1000.0)
        run(
            context,
            "-hide_banner", "-y",
            "-f", "lavfi", "-i", "color=c=black:s=640x360:r=24000/1001:d=${sec(leadMs)}",
            "-f", "lavfi", "-i",
            "testsrc2=s=640x360:r=24000/1001:d=${sec(totalMs - leadMs)}",
            "-filter_complex", "[0:v][1:v]concat=n=2:v=1:a=0[v]",
            "-map", "[v]",
            "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
            dest.absolutePath,
        )
        return dest
    }

    /**
     * Duration in ms read from the container, via ffmpeg's own report.
     *
     * Deliberately not [pipe.video.app.data.FFmpegRunner.durationOf]: a test that
     * measured with the code under test could not catch that code being wrong.
     * ffmpeg prints centiseconds, so this is exact only to 10 ms.
     */
    fun durationMs(context: Context, file: File): Long? {
        val log = run(context, "-hide_banner", "-i", file.absolutePath)
        val m = Regex("""Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)""").find(log) ?: return null
        val (hh, mm, ss) = m.destructured
        return (hh.toLong() * 3600 + mm.toLong() * 60) * 1000 + (ss.toDouble() * 1000).toLong()
    }
}
