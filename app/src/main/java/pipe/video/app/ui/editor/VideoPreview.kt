package pipe.video.app.ui.editor

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/** Renders the given [player] in a Media3 PlayerView. */
@UnstableApi
@Composable
fun VideoPreview(
    player: ExoPlayer,
    modifier: Modifier = Modifier,
    alwaysShowController: Boolean = false,
    controlsEnabled: Boolean = true,
) {
    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                if (alwaysShowController) {
                    // Keep the scrubber visible while the user fine-tunes the cut.
                    controllerShowTimeoutMs = 0
                    controllerHideOnTouch = false
                }
            }
        },
        update = { view ->
            // Disabling the controller lets an overlay (crop box) receive gestures.
            view.useController = controlsEnabled
            if (!controlsEnabled) view.hideController()
        },
    )
}
