package pipe.video.app.data

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import pipe.video.app.BuildConfig
import pipe.video.app.domain.CutWindows
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs the ffmpeg binary bundled by youtubedl-android (shipped as
 * `<nativeLibraryDir>/libffmpeg.so`, with its shared libs unpacked under
 * `…/packages/ffmpeg/usr/lib`). Used for the auto-crop pass, which yt-dlp can't
 * do on its own.
 */
@Singleton
class FFmpegRunner @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val ffmpegBin: File
        get() = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")

    private val ldLibraryPath: String
        get() {
            val packages = File(context.noBackupFilesDir, "youtubedl-android/packages")
            return listOf(
                File(packages, "ffmpeg/usr/lib"),
                File(packages, "python/usr/lib"),
                File(context.applicationInfo.nativeLibraryDir),
            ).joinToString(":") { it.absolutePath }
        }

    val isAvailable: Boolean get() = ffmpegBin.exists()

    /**
     * Runs ffmpeg with [args]; returns combined stdout+stderr (ffmpeg logs to
     * stderr). When [durationMs] > 0, encoding progress parsed from `time=` lines
     * is reported through [onProgress] as a 0..1 fraction.
     */
    private fun run(
        vararg args: String,
        durationMs: Long = 0,
        onProgress: ((Float) -> Unit)? = null,
        /** False only for `ffmpeg -i <file>` probes, which always exit 1. */
        requireSuccess: Boolean = true,
    ): String {
        val command = mutableListOf(ffmpegBin.absolutePath).apply { addAll(args) }
        val process = ProcessBuilder(command)
            .redirectErrorStream(true)
            .apply { environment()["LD_LIBRARY_PATH"] = ldLibraryPath }
            .start()
        val output = StringBuilder()
        process.inputStream.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                output.append(line).append('\n')
                if (onProgress != null && durationMs > 0) {
                    TIME_REGEX.find(line)?.let { m ->
                        val (hh, mm, ss) = m.destructured
                        val ms = ((hh.toLong() * 3600 + mm.toLong() * 60) * 1000 +
                            (ss.toDouble() * 1000).toLong())
                        onProgress((ms.toFloat() / durationMs).coerceIn(0f, 1f))
                    }
                }
            }
        }
        val exit = process.waitFor()
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "ffmpeg exit=$exit args=${args.joinToString(" ")}")
        } else if (exit != 0) {
            Log.w(TAG, "ffmpeg exited with $exit")
        }
        // A non-zero exit means the output, even a non-empty one, is partial:
        // callers must not take it, nor delete their input in its favour.
        if (requireSuccess && exit != 0) throw FfmpegFailedException(exit, output.takeLast(500).toString())
        return output.toString()
    }

    /**
     * Detects solid-color borders and re-encodes [input] cropped, into a new file.
     * Returns the cropped file, or null when there is nothing to crop / it failed
     * (in which case the original is left untouched).
     */
    fun autoCrop(input: File, durationMs: Long = 0, onProgress: ((Float) -> Unit)? = null): File? {
        Log.i(TAG, "autoCrop: start input=${input.name} ffmpegExists=$isAvailable bin=${ffmpegBin.absolutePath}")
        if (!isAvailable) {
            Log.e(TAG, "autoCrop: ffmpeg binary missing at ${ffmpegBin.absolutePath}")
            return null
        }

        val detectLog = runCatching {
            run("-hide_banner", "-i", input.absolutePath, "-vf", "cropdetect=24:16:0", "-frames:v", "240", "-f", "null", "-")
        }.getOrElse {
            Log.e(TAG, "cropdetect failed", it)
            return null
        }

        val crop = CROP_REGEX.findAll(detectLog).lastOrNull()?.groupValues?.get(1)
        Log.i(TAG, "autoCrop: detected crop=$crop. detect log tail: ${detectLog.takeLast(400)}")
        if (crop == null) return null
        // crop = W:H:X:Y — only worth re-encoding if a border was actually trimmed.
        val parts = crop.split(":").mapNotNull { it.toIntOrNull() }
        if (parts.size != 4 || (parts[2] == 0 && parts[3] == 0)) {
            Log.i(TAG, "autoCrop: no borders detected ($crop)")
            return null
        }

        return applyCropFilter(input, "crop=$crop", durationMs, onProgress)
    }

    /**
     * Re-encodes [input] applying an ffmpeg video filter [vf] (e.g. a manual
     * `crop=…` expression). Returns the new file (original deleted) or null.
     */
    fun applyCropFilter(
        input: File,
        vf: String,
        durationMs: Long = 0,
        onProgress: ((Float) -> Unit)? = null,
    ): File? {
        if (!isAvailable) return null
        val output = File(input.parentFile, input.nameWithoutExtension + "_c.mp4")
        val encodeLog = runCatching {
            run(
                "-hide_banner", "-y", "-i", input.absolutePath,
                "-vf", vf,
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "20",
                // No B-frames: see trimExact.
                "-bf", "0",
                "-pix_fmt", "yuv420p",
                "-c:a", "copy",
                output.absolutePath,
                durationMs = durationMs,
                onProgress = onProgress,
            )
        }.getOrElse {
            Log.e(TAG, "crop encode failed", it)
            output.delete()
            return null
        }
        if (!output.exists() || output.length() == 0L) {
            Log.e(TAG, "crop produced no file ($vf). ffmpeg log tail: ${encodeLog.takeLast(500)}")
            output.delete()
            return null
        }
        input.delete()
        Log.i(TAG, "crop applied ($vf) -> ${output.name} (${output.length()} bytes)")
        return output
    }

    /**
     * Muxes [audio] (an mp3) onto [visual] (a still image or a video), producing
     * an mp4. A still image is looped for the audio's duration; a video keeps its
     * frames and gets the mp3 as its audio track. Returns the mp4, or null on failure.
     */
    fun mix(
        visual: File,
        audio: File,
        durationMs: Long = 0,
        onProgress: ((Float) -> Unit)? = null,
    ): File? {
        Log.i(TAG, "mix: visual=${visual.name} audio=${audio.name} ffmpegExists=$isAvailable")
        if (!isAvailable || !visual.exists() || !audio.exists()) return null

        val isImage = visual.extension.lowercase() in IMAGE_EXTENSIONS
        val output = File(audio.parentFile, audio.nameWithoutExtension + "_mix.mp4")
        val args = if (isImage) {
            arrayOf(
                "-hide_banner", "-y",
                "-loop", "1", "-framerate", "30", "-i", visual.absolutePath,
                "-i", audio.absolutePath,
                // libx264 + yuv420p require even dimensions: round width/height down.
                "-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2,format=yuv420p",
                // No B-frames: sealDuration trims this file's last frame.
                "-c:v", "libx264", "-tune", "stillimage", "-r", "30", "-bf", "0",
                "-c:a", "aac", "-b:a", "192k",
                "-shortest", "-movflags", "+faststart", output.absolutePath,
            )
        } else {
            arrayOf(
                "-hide_banner", "-y",
                "-i", visual.absolutePath,
                "-i", audio.absolutePath,
                "-map", "0:v:0", "-map", "1:a:0",
                // Re-encoded rather than copied: the picked video may hold
                // B-frames, and sealDuration needs a stream without them to trim
                // the last frame to the selection.
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-bf", "0",
                "-pix_fmt", "yuv420p",
                "-c:a", "aac", "-b:a", "192k",
                "-shortest", "-movflags", "+faststart", output.absolutePath,
            )
        }
        val log = runCatching {
            run(*args, durationMs = durationMs, onProgress = onProgress)
        }.getOrElse {
            Log.e(TAG, "mix failed", it)
            output.delete()
            return null
        }
        if (!output.exists() || output.length() == 0L) {
            Log.e(TAG, "mix produced no file. ffmpeg log tail: ${log.takeLast(500)}")
            output.delete()
            return null
        }
        Log.i(TAG, "mix done -> ${output.name} (${output.length()} bytes)")
        return output
    }

    /** Reads the container duration of [input] in ms (parsed from ffmpeg -i). */
    fun durationOf(input: File): Long? {
        if (!isAvailable) return null
        val log = runCatching { run("-hide_banner", "-i", input.absolutePath, requireSuccess = false) }.getOrElse { return null }
        val m = DURATION_REGEX.find(log) ?: return null
        val (hh, mm, ss) = m.destructured
        return (hh.toLong() * 3600 + mm.toLong() * 60) * 1000 + Math.round(ss.toDouble() * 1000)
    }

    /** Reads the video stream dimensions of [input] (parsed from ffmpeg -i). */
    fun videoSizeOf(input: File): Pair<Int, Int>? {
        if (!isAvailable) return null
        val log = runCatching { run("-hide_banner", "-i", input.absolutePath, requireSuccess = false) }.getOrElse { return null }
        val m = VIDEO_SIZE_REGEX.find(log) ?: return null
        return m.groupValues[1].toInt() to m.groupValues[2].toInt()
    }

    /**
     * Frame-accurate trim: keeps the first [durationUs] of [input].
     * Re-encodes (the clip is short, so this is cheap) — used when yt-dlp delivered
     * extra lead-in before the requested start, which would shift subtitles.
     */
    fun trimExact(input: File, durationUs: Long, fromUs: Long = 0): File? {
        if (!isAvailable || durationUs <= 0) return null
        val isAudio = input.extension.lowercase() == "mp3"
        val output = File(input.parentFile, input.nameWithoutExtension + "_t." + input.extension)
        val args = mutableListOf(
            "-hide_banner", "-y",
            // Input-side seek: with a re-encode it is exact, not keyframe-bound.
            *(if (fromUs > 0) arrayOf("-ss", secUs(fromUs)) else emptyArray()),
            "-i", input.absolutePath, "-t", secUs(durationUs),
        )
        if (isAudio) {
            args += listOf("-c:a", "libmp3lame", "-q:a", "2")
        } else {
            args += listOf(
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "20",
                // No B-frames, so presentation order is decode order and the
                // stream starts at zero without an edit-list shift: that is what
                // lets [sealDuration] clamp the last frame by its PTS alone. With
                // B-frames the same clamp shifted the first frame by one.
                "-bf", "0",
                "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "192k",
                "-movflags", "+faststart",
            )
        }
        args += output.absolutePath
        val log = runCatching { run(*args.toTypedArray()) }.getOrElse {
            Log.e(TAG, "trimExact failed", it)
            output.delete()
            return null
        }
        if (!output.exists() || output.length() == 0L) {
            Log.e(TAG, "trimExact produced no file. log tail: ${log.takeLast(300)}")
            output.delete()
            return null
        }
        input.delete()
        Log.i(TAG, "trimExact dur=${durationUs}us -> ${output.name}")
        return output
    }

    /**
     * Makes the video track end exactly at [durationUs], so the file lasts what
     * the selection says to the millisecond rather than to the next frame.
     *
     * A cut keeps every frame that *starts* before the end, and each keeps its
     * full period: at 30 fps a 10.240 s selection came out as 10.267 s, because
     * the last frame ran on past the end bound. Audio was already exact, so only
     * that frame's display time needs trimming. This is a stream copy that
     * shortens the duration of the frame overlapping the end - nothing is
     * re-encoded and no picture changes. The MP4 muxer honours the last packet's
     * duration only when remuxing, which is why this cannot ride on the encode.
     *
     * Expects a stream without B-frames (as [trimExact] and [applyCropFilter]
     * produce). Returns the sealed file (original deleted), or null on failure,
     * in which case [input] is left as it was.
     */
    fun sealDuration(input: File, durationUs: Long): File? {
        if (!isAvailable || durationUs <= 0) return null
        val output = File(input.parentFile, input.nameWithoutExtension + "_s.mp4")
        val log = runCatching {
            run(
                "-hide_banner", "-y", "-i", input.absolutePath,
                "-map", "0", "-c", "copy",
                "-bsf:v", sealExpression(durationUs),
                "-movflags", "+faststart",
                output.absolutePath,
            )
        }.getOrElse {
            Log.e(TAG, "sealDuration failed", it)
            output.delete()
            return null
        }
        if (!output.exists() || output.length() == 0L) {
            Log.e(TAG, "sealDuration produced no file. log tail: ${log.takeLast(300)}")
            output.delete()
            return null
        }
        input.delete()
        Log.i(TAG, "sealDuration dur=${durationUs}us -> ${output.name}")
        return output
    }

    /**
     * Cuts [input] - a section downloaded with its source timestamps kept
     * (`-copyts`) - to [w], which is in that same timeline. See
     * [pipe.video.app.domain.ClipAlignment.cutWindows]. The first frame keeps its
     * true distance from the start of the sound, so picture and sound stay in
     * sync. Encodes like [trimExact] (no B-frames, ready for [sealDuration]).
     */
    fun cutWindows(input: File, w: CutWindows): File? {
        if (!isAvailable || w.videoToUs <= w.videoFromUs || w.audioToUs <= w.audioFromUs) return null
        val output = File(input.parentFile, input.nameWithoutExtension + "_w.mp4")
        val start = secUs(w.audioFromUs)
        // A video-only source (some sites serve no sound) has no [0:a] to cut.
        val withAudio = hasAudio(input)
        val graph = "[0:v]trim=start=${secUs(w.videoFromUs)}:end=${secUs(w.videoToUs)}," +
            "setpts='PTS-STARTPTS+max(0,STARTPTS-$start/TB)'[v]" +
            if (withAudio) ";[0:a]atrim=start=$start:end=${secUs(w.audioToUs)},asetpts=PTS-STARTPTS[a]" else ""
        val log = runCatching {
            run(
                "-hide_banner", "-y", "-copyts", "-i", input.absolutePath,
                "-filter_complex", graph, "-map", "[v]",
                *(if (withAudio) arrayOf("-map", "[a]", "-c:a", "aac", "-b:a", "192k") else emptyArray()),
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-bf", "0",
                "-pix_fmt", "yuv420p",
                "-movflags", "+faststart",
                output.absolutePath,
            )
        }.getOrElse {
            Log.e(TAG, "cutWindows failed", it)
            output.delete()
            return null
        }
        if (!output.exists() || output.length() == 0L) {
            Log.e(TAG, "cutWindows produced no file. log tail: ${log.takeLast(300)}")
            output.delete()
            return null
        }
        input.delete()
        Log.i(TAG, "cutWindows $w -> ${output.name}")
        return output
    }

    /** Whether [input] has an audio stream (from ffmpeg -i). */
    fun hasAudio(input: File): Boolean {
        if (!isAvailable) return false
        val log = runCatching {
            run("-hide_banner", "-i", input.absolutePath, requireSuccess = false)
        }.getOrElse { return false }
        return AUDIO_STREAM_REGEX.containsMatchIn(log)
    }

    /** Frame rate of [input]'s video stream (from ffmpeg -i), or null. */
    fun frameRateOf(input: File): Float? {
        if (!isAvailable) return null
        val log = runCatching { run("-hide_banner", "-i", input.absolutePath, requireSuccess = false) }.getOrElse { return null }
        return FPS_REGEX.find(log)?.groupValues?.get(1)?.toFloatOrNull()
    }

    /** A caption PNG shown from [startMs] to [endMs] (relative to clip start). */
    data class TimedCaption(val path: String, val startMs: Long, val endMs: Long)

    /**
     * Converts [input] (mp4) to an animated GIF (12 fps, ≤480px wide, palette for
     * decent colors). Each [captions] PNG (same size as the video frame) is
     * overlaid only during its own time window — synced subtitles.
     */
    fun toGif(
        input: File,
        captions: List<TimedCaption>,
        durationMs: Long = 0,
        onProgress: ((Float) -> Unit)? = null,
    ): File? {
        if (!isAvailable) return null
        val output = File(input.parentFile, input.nameWithoutExtension + ".gif")
        val gifChain = "fps=12,scale='min(480,iw)':-2:flags=lanczos," +
            "split[s0][s1];[s0]palettegen[p];[s1][p]paletteuse"
        val args = mutableListOf("-hide_banner", "-y", "-i", input.absolutePath)
        captions.forEach { args += listOf("-i", it.path) }
        // The caption PNGs are rendered at the source's metadata resolution, but
        // the downloaded stream may differ (e.g. GIF caps at 480p): scale each
        // caption to the measured frame size so the text keeps the exact relative
        // position set on the preview. (Plain `scale` — scale2ref stalls on
        // single-frame inputs with FFmpeg 7's framesync.)
        val frame = if (captions.isEmpty()) null else videoSizeOf(input)
        val filter = buildString {
            var cur = "[0:v]"
            captions.forEachIndexed { i, c ->
                val idx = i + 1
                val capIn = if (frame != null) {
                    append("[$idx:v]scale=${frame.first}:${frame.second}[c$idx];")
                    "[c$idx]"
                } else {
                    "[$idx:v]"
                }
                append(
                    "$cur${capIn}overlay=0:0:" +
                        "enable='between(t,${sec(c.startMs)},${sec(c.endMs)})'[v$idx];",
                )
                cur = "[v$idx]"
            }
            append("$cur$gifChain")
        }
        args += listOf("-filter_complex", filter, output.absolutePath)
        val log = runCatching {
            run(*args.toTypedArray(), durationMs = durationMs, onProgress = onProgress)
        }.getOrElse {
            Log.e(TAG, "toGif failed", it)
            output.delete()
            return null
        }
        if (!output.exists() || output.length() == 0L) {
            Log.e(TAG, "toGif produced no file. ffmpeg log tail: ${log.takeLast(500)}")
            output.delete()
            return null
        }
        input.delete()
        Log.i(TAG, "toGif done -> ${output.name} (${output.length()} bytes)")
        return output
    }

    private fun sec(ms: Long) = String.format(java.util.Locale.US, "%.3f", ms / 1000.0)

    private fun secUs(us: Long) = String.format(java.util.Locale.US, "%.6f", us / 1_000_000.0)

    companion object {
        /**
         * The `setts` filter that shortens whichever packet runs past [durationUs]
         * so it stops exactly there (never below one tick), leaving the others.
         */
        fun sealExpression(durationUs: Long): String {
            val end = String.format(java.util.Locale.US, "%.6f", durationUs / 1_000_000.0)
            // A packet without a duration (some encoders leave the last one unset)
            // is clamped too: only the last packet's duration reaches the file, the
            // muxer derives the others from the next timestamp.
            return "setts=duration='max(1,if(gt(DURATION,0),min(DURATION,$end/TB-PTS),$end/TB-PTS))'"
        }

        private const val TAG = "FFmpegRunner"
        private val CROP_REGEX = Regex("""crop=(\d+:\d+:\d+:\d+)""")
        private val TIME_REGEX = Regex("""time=(\d+):(\d+):(\d+(?:\.\d+)?)""")
        private val DURATION_REGEX = Regex("""Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)""")
        private val AUDIO_STREAM_REGEX = Regex("""Stream #\d+:\d+.*?: Audio:""")
        private val FPS_REGEX = Regex("""Video:.*?,\s*(\d+(?:\.\d+)?) fps""")
        private val VIDEO_SIZE_REGEX = Regex("""Video:.*?\s(\d{2,5})x(\d{2,5})""")
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "bmp", "heic", "heif", "gif")
    }
}

/** ffmpeg ran but exited with [exitCode]; [logTail] is the end of its output. */
class FfmpegFailedException(val exitCode: Int, logTail: String) :
    RuntimeException("ffmpeg exited with $exitCode: $logTail")
