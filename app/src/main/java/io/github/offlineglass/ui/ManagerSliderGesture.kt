package io.github.offlineglass.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** Manager-only ownership: observes down/up without stealing the slider's events. */
internal class ManagerSliderGesture {
    private var owners by mutableIntStateOf(0)
    val active get() = owners > 0
    fun acquire() { owners++ }
    fun release() { owners = (owners - 1).coerceAtLeast(0) }
}

internal val LocalManagerSliderGesture = staticCompositionLocalOf<ManagerSliderGesture?> { null }

internal fun verifyManagerSliderGesture() {
    val owner = ManagerSliderGesture()
    check(!owner.active)
    owner.acquire(); owner.acquire()
    check(owner.active)
    owner.release()
    check(owner.active) // nested card + thumb observers must not release early
    owner.release()
    check(!owner.active)
    owner.release()
    check(!owner.active)
}

@Composable
internal fun Modifier.managerSliderGesture(): Modifier {
    val owner = LocalManagerSliderGesture.current ?: return this
    return pointerInput(owner) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            owner.acquire()
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
            } finally {
                owner.release()
            }
        }
    }
}

// Same callback ABI as Glasmio 0.1.6. Keep its native lens, value mapping and
// release animation, but a down on the slider owns both axes until up/cancel.
internal suspend fun AwaitPointerEventScope.awaitHorizontalControlGesture(
    down: PointerInputChange,
    allowPointerHandoff: Boolean = true,
    onTap: ((PointerInputChange) -> Unit)? = null,
    onDrag: ((PointerInputChange, Offset, Offset) -> Unit)? = null,
    onDragEnd: (PointerInputChange, Offset) -> Unit = { _, _ -> },
) {
    down.consume()
    var id = down.id
    var shift = Offset.Zero
    var dragged = false
    while (true) {
        val event = awaitPointerEvent()
        val finger = event.changes.firstOrNull { it.id == id } ?: return
        val position = finger.position + shift
        val dx = finger.position.x - finger.previousPosition.x
        finger.consume()
        if (dx != 0f && (dragged || kotlin.math.abs(position.x - down.position.x) >= viewConfiguration.touchSlop)) {
            dragged = true
            onDrag?.invoke(finger, position, Offset(dx, 0f))
        }
        if (finger.pressed) continue
        val next = event.changes.firstOrNull { allowPointerHandoff && it.pressed && !it.isConsumed }
        if (next == null) {
            if (dragged) onDragEnd(finger, position) else onTap?.invoke(finger)
            return
        }
        id = next.id
        shift = position - next.position
    }
}
