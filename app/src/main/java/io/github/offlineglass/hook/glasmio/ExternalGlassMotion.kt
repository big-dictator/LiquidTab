package io.github.offlineglass.hook.glasmio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Rect

internal typealias ExternalMotionListener = (
    left: Float, top: Float, right: Float, bottom: Float,
    lensLeft: Float, lensTop: Float, lensRight: Float, lensBottom: Float,
    weight: Float, contact: Float, pressProgress: Float, lensHeight: Float,
) -> Unit

/** UI thread only. Both rectangles are in physical pixels relative to the
 * untransformed panel. The measured lens height in pixels precedes flex scaling. */
internal object ExternalGlassMotion {
    private var sink by mutableStateOf<ExternalMotionListener?>(null, referentialEqualityPolicy())
    private var lastPanel: Rect? = null
    private var lastLens = Rect.Zero
    private var lastWeight = 0f
    private var lastContact = 0f
    private var lastPress = 0f
    private var lastHeight = 0f

    var listener: ExternalMotionListener?
        get() = sink
        set(value) {
            if (value === sink) return
            lastPanel = null
            sink = value
        }

    fun publish(panel: Rect, lens: Rect, weight: Float, contact: Float, pressProgress: Float, lensHeight: Float) {
        val callback = sink ?: return
        if (panel == lastPanel && lens == lastLens && weight == lastWeight && contact == lastContact &&
            pressProgress == lastPress && lensHeight == lastHeight) return
        lastPanel = panel
        lastLens = lens
        lastWeight = weight
        lastContact = contact
        lastPress = pressProgress
        lastHeight = lensHeight
        // The consumer can read unrelated appearance or window state. Those
        // reads must not invalidate the motion observer or retain its owner.
        Snapshot.withoutReadObservation {
            callback(panel.left, panel.top, panel.right, panel.bottom,
                lens.left, lens.top, lens.right, lens.bottom, weight, contact, pressProgress, lensHeight)
        }
    }
}
