package io.github.offlineglass.hook.adapters.qishui

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/** The native delegate reserves the bottom row's height on the above-bar page container. */
internal class QishuiPageViewport {
    private var row: ViewGroup? = null
    private var parent: FrameLayout? = null
    private var viewport: FrameLayout? = null
    private var ownedParams: FrameLayout.LayoutParams? = null
    private var nativeMargin = 0

    fun update(source: ViewGroup?, extend: Boolean) {
        val container = source?.parent as? FrameLayout
        if (row !== source || parent !== container || (viewport != null && viewport?.parent !== container)) {
            restore()
            row = source
            parent = container
            viewport = if (source != null && container != null) findViewport(source, container) else null
        }
        if (source == null || !extend) {
            restore()
            return
        }
        val content = viewport ?: return
        val params = content.layoutParams as? FrameLayout.LayoutParams ?: return
        if (params.height != ViewGroup.LayoutParams.MATCH_PARENT || source.height <= 0 ||
            params.bottomMargin != source.height) return

        nativeMargin = params.bottomMargin
        ownedParams = params
        params.bottomMargin = 0
        content.layoutParams = params
    }

    private fun findViewport(source: ViewGroup, parent: FrameLayout): FrameLayout? {
        val id = source.resources.getIdentifier(
            "navigation_container_above_bottom_bar", "id", source.context.packageName,
        )
        if (id == 0) return null
        var found: FrameLayout? = null
        for (index in 0 until parent.childCount) {
            val child: View = parent.getChildAt(index)
            if (child.id != id) continue
            if (found != null || child !is FrameLayout) return null
            found = child
        }
        return found
    }

    private fun restore() {
        val params = ownedParams ?: return
        val content = viewport
        if (content?.layoutParams === params && params.bottomMargin == 0) {
            params.bottomMargin = nativeMargin
            content.layoutParams = params
        }
        ownedParams = null
    }
}
