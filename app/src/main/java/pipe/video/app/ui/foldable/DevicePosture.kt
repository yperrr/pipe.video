package pipe.video.app.ui.foldable

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.IntRect
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.map

/**
 * High-level folding posture used to drive adaptive layouts on devices like the
 * Galaxy Z Fold 5.
 */
sealed interface DevicePosture {
    /** Flat: regular phone screen, cover screen, or fully unfolded. */
    data object Flat : DevicePosture

    /** Half-opened with a horizontal hinge — "laptop"/tabletop posture. */
    data class Tabletop(val hingeBounds: IntRect) : DevicePosture

    /** Half-opened with a vertical hinge — "book" posture. */
    data class Book(val hingeBounds: IntRect) : DevicePosture
}

/** Observes the window layout and maps the folding feature to a [DevicePosture]. */
@Composable
fun rememberDevicePosture(activity: Activity): State<DevicePosture> {
    val flow = remember(activity) {
        WindowInfoTracker.getOrCreate(activity)
            .windowLayoutInfo(activity)
            .map { layoutInfo ->
                val fold = layoutInfo.displayFeatures
                    .filterIsInstance<FoldingFeature>()
                    .firstOrNull()
                when {
                    fold == null || fold.state != FoldingFeature.State.HALF_OPENED ->
                        DevicePosture.Flat
                    fold.orientation == FoldingFeature.Orientation.HORIZONTAL ->
                        DevicePosture.Tabletop(fold.bounds.toIntRect())
                    else ->
                        DevicePosture.Book(fold.bounds.toIntRect())
                }
            }
    }
    return flow.collectAsState(initial = DevicePosture.Flat)
}

private fun android.graphics.Rect.toIntRect() = IntRect(left, top, right, bottom)
