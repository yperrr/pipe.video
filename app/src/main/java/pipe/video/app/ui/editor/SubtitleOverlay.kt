package pipe.video.app.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import pipe.video.app.util.SubtitleRenderer

/**
 * Live subtitle placement layer over the preview: drag vertically to move the
 * caption, pinch to resize. Rendering goes through [SubtitleRenderer], the same
 * code that draws the final PNG — true WYSIWYG.
 */
@Composable
fun SubtitleOverlay(
    text: String,
    yFraction: Float,
    sizeFraction: Float,
    onAdjust: (deltaYFraction: Float, zoom: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                onAdjust(pan.y / size.height.toFloat(), zoom)
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            SubtitleRenderer.drawCaption(
                canvas = drawContext.canvas.nativeCanvas,
                width = size.width,
                height = size.height,
                text = text,
                yFraction = yFraction,
                sizeFraction = sizeFraction,
            )
        }
    }
}
