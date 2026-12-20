@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package io.github.offlineglass.hook.adapters.xhs.glasmio

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import io.github.neoruaa.glasmio.glass.InteractiveHighlight
import io.github.neoruaa.glasmio.ui.NavigationTabMotion
import kotlinx.coroutines.CoroutineScope

/** A bottom tab owns the pointer that pressed it, including vertical excursions.
 * Keep Glasmio's motion and spring model, without the scroll-parent handoff
 * used by its general-purpose horizontal controls. */
internal class GlasmioTabGesture(
    animationScope: CoroutineScope,
    density: Float,
    initialCenterPx: Float,
    initialWidthPx: Float,
    heightPx: Float,
    private val dragCoordinateSpace: () -> LayoutCoordinates?,
    private val onDragStarted: NavigationTabMotion.(Offset) -> Unit,
    private val onDragStopped: NavigationTabMotion.(Offset, Boolean) -> Unit,
    private val onDragCancelled: NavigationTabMotion.() -> Unit,
    private val onDrag: NavigationTabMotion.(Offset, Offset) -> Unit,
) {
    val motion = NavigationTabMotion(animationScope, false, density, initialCenterPx, initialWidthPx,
        heightPx, dragCoordinateSpace, onDragStarted, onDragStopped, onDragCancelled, onDrag)
    var isDragging = false
        private set
    private var input: LayoutCoordinates? = null

    private fun local(point: Offset): Offset {
        val from = input
        val to = dragCoordinateSpace()
        return if (from?.isAttached == true && to?.isAttached == true)
            to.localPositionOf(from, point) else point
    }

    fun modifier(highlight: InteractiveHighlight) = Modifier
        .onGloballyPositioned { input = it }
        .pointerInput(this, highlight) {
            awaitEachGesture {
                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                val origin = local(down.position)
                val slop = viewConfiguration.touchSlop
                var moved = false
                down.consume()
                isDragging = true
                try {
                    highlight.startPress(down.position)
                    motion.press()
                    motion.onDragStarted(origin)
                    while (true) {
                        val changes = awaitPointerEvent(PointerEventPass.Initial).changes
                        val pointer = changes.firstOrNull { it.id == down.id } ?: break
                        if (pointer.isConsumed) break // includes synthetic up on system cancellation
                        val point = local(pointer.position)
                        val delta = point - origin
                        if (!moved && (changes.size > 1 || delta.getDistance() >= slop)) moved = true
                        pointer.consume()
                        if (!pointer.pressed) {
                            isDragging = false
                            motion.onDragStopped(point, !moved &&
                                pointer.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis)
                            break
                        }
                        if (moved && pointer.position.x != pointer.previousPosition.x)
                            motion.onDrag(point, delta)
                    }
                } finally {
                    highlight.endPress()
                    if (isDragging) {
                        isDragging = false
                        motion.onDragCancelled()
                    }
                    // A fold can detach the gesture surface mid-press. Release
                    // through the same spring without committing a cancelled tap.
                    motion.release()
                }
            }
        }
}
