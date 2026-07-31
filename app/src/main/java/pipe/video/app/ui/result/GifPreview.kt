// android.graphics.Movie is deprecated, but it is the only GIF API that can seek
// to an arbitrary timestamp — AnimatedImageDrawable only plays start-to-finish,
// which would rule out the ±10 frame controls below.
@file:Suppress("DEPRECATION")

package pipe.video.app.ui.result

import android.graphics.Movie
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.io.File
import kotlin.math.min

/** Our GIFs are encoded at 12 fps → one frame ≈ 83 ms, ten frames ≈ 833 ms. */
private const val TEN_FRAMES_MS = 833
private const val TICK_MS = 33

/**
 * GIF preview with playback controls (play/pause, ±10 frames, double-tap seek).
 * Uses [Movie], which allows seeking to an arbitrary timestamp — something the
 * modern animated-drawable APIs don't expose.
 */
@Composable
fun GifPreview(path: String, modifier: Modifier = Modifier) {
    val movie = remember(path) { runCatching { Movie.decodeFile(path) }.getOrNull() }
    val duration = movie?.duration() ?: 0
    if (movie == null || duration <= 0) {
        // Single-frame or undecodable GIF: static preview.
        AsyncImage(
            model = File(path),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier,
        )
        return
    }

    var playing by remember { mutableStateOf(true) }
    var positionMs by remember { mutableIntStateOf(0) }

    LaunchedEffect(playing) {
        while (isActive && playing) {
            positionMs = (positionMs + TICK_MS) % duration
            delay(TICK_MS.toLong())
        }
    }
    val skip: (Int) -> Unit = { delta ->
        positionMs = ((positionMs + delta) % duration + duration) % duration
    }

    Column(modifier) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(duration) {
                    detectTapGestures(
                        onTap = { playing = !playing },
                        onDoubleTap = { pos ->
                            skip(if (pos.x > size.width / 2f) TEN_FRAMES_MS else -TEN_FRAMES_MS)
                        },
                    )
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                movie.setTime(positionMs)
                val scale = min(size.width / movie.width(), size.height / movie.height())
                val dx = (size.width - movie.width() * scale) / 2f
                val dy = (size.height - movie.height() * scale) / 2f
                with(drawContext.canvas.nativeCanvas) {
                    save()
                    translate(dx, dy)
                    scale(scale, scale)
                    movie.draw(this, 0f, 0f)
                    restore()
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { skip(-TEN_FRAMES_MS) }) {
                Icon(Icons.Filled.FastRewind, contentDescription = "-10 images")
            }
            IconButton(onClick = { playing = !playing }) {
                Icon(
                    if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = null,
                )
            }
            IconButton(onClick = { skip(TEN_FRAMES_MS) }) {
                Icon(Icons.Filled.FastForward, contentDescription = "+10 images")
            }
            Text(
                text = "${positionMs / 1000f}s".replace(",", "."),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}
