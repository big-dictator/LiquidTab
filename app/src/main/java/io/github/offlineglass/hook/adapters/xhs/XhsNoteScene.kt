package io.github.offlineglass.hook.adapters.xhs

import android.graphics.Matrix
import android.graphics.RenderNode
import android.view.View
import android.view.ViewGroup
import java.util.IdentityHashMap

/** Chromium's Vulkan functor must run only in the window's native pass. Even an
 * already recorded ancestor can acquire a WebView when article content arrives.
 * All note lenses retain these replaceable display lists, never that ancestor. */
internal class XhsNoteScene(private val root: ViewGroup) {
    private class Input {
        val node = RenderNode("LiquidTab-XhsNoteInput").apply { setClipToBounds(false) }
        var split = false
        var pending = true
    }

    private val inputs = IdentityHashMap<View, Input>()
    private val graph = XhsBackdropScene(root, emptySet(), noteWindow = true) {
        for (input in inputs.values) input.pending = true
    }
    private val inverse = Matrix()
    private val transform = Matrix()

    fun sync() {
        if (inputs.isEmpty()) return
        val iterator = inputs.entries.iterator()
        while (iterator.hasNext()) {
            val (view, input) = iterator.next()
            if (!view.isAttachedToWindow || view.rootView !== root) {
                input.node.discardDisplayList()
                iterator.remove()
            } else if (input.pending || input.split && view.isDirty) {
                record(view, input)
            }
        }
    }

    fun source(view: View): RenderNode? {
        if (!view.isAttachedToWindow || view.rootView !== root) return null
        val input = inputs.getOrPut(view) { Input() }
        if (input.pending || !input.node.hasDisplayList()) record(view, input)
        return input.node.takeIf { it.hasDisplayList() }
    }

    private fun record(view: View, input: Input) {
        input.pending = false
        val layers = graph.views(view)
        val whole = layers.singleOrNull() === view
        input.split = !whole
        val parent = view.parent as? ViewGroup
        val node = input.node
        if (parent == null || layers.isEmpty()) {
            node.discardDisplayList()
            return
        }
        // Keep the coordinate space of the original child display list.
        node.setPosition(0, 0, parent.width, parent.height)
        val canvas = node.beginRecording()
        try {
            if (!whole) {
                inverse.reset()
                parent.transformMatrixToGlobal(inverse)
                inverse.preTranslate(-parent.scrollX.toFloat(), -parent.scrollY.toFloat())
                if (!inverse.invert(inverse)) return
                canvas.concat(inverse)
            }
            for (layer in layers) {
                val retained = XhsNoteCapsule.renderNode(layer)
                if (retained == null || !retained.hasDisplayList()) {
                    input.pending = true
                    continue
                }
                if (whole) {
                    canvas.drawRenderNode(retained)
                    continue
                }
                val owner = layer.parent as? ViewGroup ?: continue
                transform.reset()
                owner.transformMatrixToGlobal(transform)
                val save = canvas.save()
                canvas.concat(transform)
                if (owner.clipChildren) canvas.clipRect(0, 0, owner.width, owner.height)
                canvas.translate(-owner.scrollX.toFloat(), -owner.scrollY.toFloat())
                canvas.drawRenderNode(retained)
                canvas.restoreToCount(save)
            }
        } finally {
            node.endRecording()
        }
    }

    fun release() {
        graph.release()
        for (input in inputs.values) input.node.discardDisplayList()
        inputs.clear()
    }
}
