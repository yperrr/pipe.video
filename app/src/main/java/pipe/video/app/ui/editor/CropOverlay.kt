package pipe.video.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import pipe.video.app.domain.CropRect
import kotlin.math.sqrt

private const val MIN_FRACTION = 0.08f
private const val HANDLE_DP = 30f

private enum class Corner { TL, TR, BL, BR }

/**
 * Draggable/resizable crop rectangle. When [lockedRatio] is null the four corners
 * resize freely; when set (a target W:H) only the two diagonal corners show and
 * resizing preserves that ratio. Gestures live on a single stationary layer to
 * avoid feedback; edits are local and committed on drag end.
 */
@Composable
fun CropOverlay(
    crop: CropRect,
    lockedRatio: Float?,
    onCropChange: (CropRect) -> Unit,
    modifier: Modifier = Modifier,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var rect by remember { mutableStateOf(crop) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(crop) { if (!dragging) rect = crop }

    // Reshape to the locked ratio (centered) whenever it changes.
    LaunchedEffect(lockedRatio, size) {
        if (lockedRatio != null && size.width > 0 && size.height > 0) {
            rect = fitRatio(rect, lockedRatio, size.width.toFloat(), size.height.toFloat())
            onCropChange(rect)
        }
    }

    val density = LocalDensity.current
    val handlePx = with(density) { HANDLE_DP.dp.toPx() }
    val corners = if (lockedRatio == null) {
        listOf(Corner.TL, Corner.TR, Corner.BL, Corner.BR)
    } else {
        listOf(Corner.TL, Corner.BR)
    }

    Box(modifier.onSizeChanged { size = it }) {
        if (size.width == 0 || size.height == 0) return@Box
        val w = size.width.toFloat()
        val h = size.height.toFloat()

        fun cornerX(c: Corner) = (if (c == Corner.TL || c == Corner.BL) rect.left else rect.right) * w
        fun cornerY(c: Corner) = (if (c == Corner.TL || c == Corner.TR) rect.top else rect.bottom) * h

        // --- Visuals (non-interactive) ---
        Box(
            Modifier
                .offset { IntOffset((rect.left * w).toInt(), (rect.top * h).toInt()) }
                .size(
                    with(density) { ((rect.right - rect.left) * w).toDp() },
                    with(density) { ((rect.bottom - rect.top) * h).toDp() },
                )
                .border(2.dp, Color.White),
        )
        corners.forEach { c ->
            val half = handlePx / 2f
            Box(
                Modifier
                    .offset { IntOffset((cornerX(c) - half).toInt(), (cornerY(c) - half).toInt()) }
                    .size(with(density) { handlePx.toDp() })
                    .background(Color.White, CircleShape),
            )
        }

        // --- Single stationary gesture layer ---
        Box(
            Modifier
                .matchParentSize()
                .pointerInput(size, lockedRatio) {
                    var active: Corner? = null
                    var moving = false
                    detectDragGestures(
                        onDragStart = { pos ->
                            active = corners.firstOrNull {
                                dist(pos.x - cornerX(it), pos.y - cornerY(it)) <= handlePx
                            }
                            moving = active == null &&
                                pos.x in (rect.left * w)..(rect.right * w) &&
                                pos.y in (rect.top * h)..(rect.bottom * h)
                            dragging = active != null || moving
                        },
                        onDragEnd = { dragging = false; onCropChange(rect) },
                        onDragCancel = { dragging = false; onCropChange(rect) },
                    ) { _, drag ->
                        val dx = drag.x / w
                        val dy = drag.y / h
                        rect = when {
                            moving -> {
                                val cw = rect.right - rect.left
                                val ch = rect.bottom - rect.top
                                val nl = (rect.left + dx).coerceIn(0f, 1f - cw)
                                val nt = (rect.top + dy).coerceIn(0f, 1f - ch)
                                CropRect(nl, nt, nl + cw, nt + ch)
                            }
                            active != null && lockedRatio == null -> freeResize(rect, active!!, dx, dy)
                            active != null -> lockedResize(rect, active!!, drag.x, w, h, lockedRatio!!)
                            else -> rect
                        }
                    }
                },
        )
    }
}

private fun freeResize(r: CropRect, c: Corner, dx: Float, dy: Float): CropRect = when (c) {
    Corner.TL -> r.copy(
        left = (r.left + dx).coerceIn(0f, r.right - MIN_FRACTION),
        top = (r.top + dy).coerceIn(0f, r.bottom - MIN_FRACTION),
    )
    Corner.TR -> r.copy(
        right = (r.right + dx).coerceIn(r.left + MIN_FRACTION, 1f),
        top = (r.top + dy).coerceIn(0f, r.bottom - MIN_FRACTION),
    )
    Corner.BL -> r.copy(
        left = (r.left + dx).coerceIn(0f, r.right - MIN_FRACTION),
        bottom = (r.bottom + dy).coerceIn(r.top + MIN_FRACTION, 1f),
    )
    Corner.BR -> r.copy(
        right = (r.right + dx).coerceIn(r.left + MIN_FRACTION, 1f),
        bottom = (r.bottom + dy).coerceIn(r.top + MIN_FRACTION, 1f),
    )
}

/** Diagonal resize keeping pixel ratio [ratio] (= W:H). Anchors the opposite corner. */
private fun lockedResize(r: CropRect, c: Corner, dragXpx: Float, w: Float, h: Float, ratio: Float): CropRect {
    val minW = MIN_FRACTION * w
    return when (c) {
        Corner.BR, Corner.TR -> {
            val leftPx = r.left * w
            val topPx = r.top * h
            var pxW = (r.right * w - leftPx + dragXpx).coerceIn(minW, w - leftPx)
            var pxH = pxW / ratio
            if (topPx + pxH > h) { pxH = h - topPx; pxW = pxH * ratio }
            CropRect(r.left, r.top, (leftPx + pxW) / w, (topPx + pxH) / h)
        }
        Corner.TL, Corner.BL -> {
            val rightPx = r.right * w
            val bottomPx = r.bottom * h
            var pxW = (rightPx - (r.left * w + dragXpx)).coerceIn(minW, rightPx)
            var pxH = pxW / ratio
            if (bottomPx - pxH < 0f) { pxH = bottomPx; pxW = pxH * ratio }
            CropRect((rightPx - pxW) / w, (bottomPx - pxH) / h, r.right, r.bottom)
        }
    }
}

private fun dist(dx: Float, dy: Float) = sqrt(dx * dx + dy * dy)

/** Largest rect of pixel ratio [ratio] (=W:H) fitting the frame, centered on [r]. */
private fun fitRatio(r: CropRect, ratio: Float, w: Float, h: Float): CropRect {
    var pxW = ((r.right - r.left) * w).coerceAtLeast(MIN_FRACTION * w)
    var pxH = pxW / ratio
    if (pxH > h) { pxH = h; pxW = h * ratio }
    if (pxW > w) { pxW = w; pxH = w / ratio }
    val cx = ((r.left + r.right) / 2f) * w
    val cy = ((r.top + r.bottom) / 2f) * h
    val l = (cx - pxW / 2f).coerceIn(0f, w - pxW)
    val t = (cy - pxH / 2f).coerceIn(0f, h - pxH)
    return CropRect(l / w, t / h, (l + pxW) / w, (t + pxH) / h)
}
