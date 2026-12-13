package io.github.offlineglass.hook.adapters.systemui

import android.graphics.RenderNode
import android.graphics.BlendMode
import android.graphics.Color
import android.view.View
import java.lang.ref.WeakReference

/** Input only. A new node has no tint, glass token, lighting or foreground.
 * View blur mode 1 reads the window's background provider below the shade controls.
 * The caller filters this input directly in card-local coordinates. */
internal class SystemUiPanelBackdrop private constructor(private val input: RenderNode, private val contract: Contract) {
    private var provider = WeakReference<View>(null)
    private var root = WeakReference<View>(null)
    private var headerProvider = WeakReference<View>(null)
    private var generation = -1L
    fun sourceChanged(owner: View, modal: SystemUiNotificationModal.Source?) =
        if (modal != null) provider.get() !== modal.provider()
        else generation != SystemUiBlur.providerGeneration || headerProvider.get() !== SystemUiGlass.editHeaderBackdrop(owner)

    fun prepare(owner: View, width: Int, height: Int, sharedMediaSource: Boolean, notification: Boolean,
        modal: SystemUiNotificationModal.Source?): RenderNode? {
        // Never borrow the shade provider across windows. Without native
        // PassBlur, drawShade uses its local backdrop effect instead.
        if (modal != null) select(modal.provider())
        else selectShade(owner, sharedMediaSource, notification)
        if (provider.get() == null) return null
        if (!input.hasDisplayList()) {
            resize(width, height)
            val recording = input.beginRecording(width, height)
            try { recording.drawColor(Color.TRANSPARENT) } finally { input.endRecording() }
        }
        return input
    }

    fun resize(width: Int, height: Int) {
        if (input.width != width || input.height != height) input.setPosition(0, 0, width, height)
    }

    private fun select(next: View?) {
        if (next === provider.get()) return
        contract.select.invoke(input, next?.let { contract.viewNode.invoke(it) })
        provider = WeakReference(next)
    }

    private fun selectShade(owner: View, sharedMediaSource: Boolean, notification: Boolean) {
        val window = owner.rootView
        val header = SystemUiGlass.editHeaderBackdrop(owner)
        if (generation != SystemUiBlur.providerGeneration || root.get() !== window || provider.get() == null ||
            headerProvider.get() !== header) {
            // A card that was shown earlier can have retained the combined provider.
            // Resolve the same provider for both media views in this window.
            val next = header ?: SystemUiBlur.panelSource(window,
                if (sharedMediaSource || notification) null else provider.get(), notification)
            select(next)
            if (root.get() !== window) root = WeakReference(window)
            if (headerProvider.get() !== header) headerProvider = WeakReference(header)
            generation = SystemUiBlur.providerGeneration
        }
    }

    fun release() {
        input.discardDisplayList()
        contract.select.invoke(input, null)
        provider.clear()
        root.clear()
        headerProvider.clear()
        generation = -1
    }

    companion object {
        private class Contract {
            private val type = RenderNode::class.java
            val mode = SystemUiMemberContract.unique(type, "setViewBlurMode", Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            val blend = SystemUiMemberContract.unique(type, "addBackgroundBlendColor", Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            val select = SystemUiMemberContract.unique(type, "chooseBackgroundBlurContainer", Boolean::class.javaPrimitiveType, type)
            val viewNode = SystemUiMemberContract.unique(View::class.java, "getRenderNode", type)
        }
        private val api by lazy(LazyThreadSafetyMode.NONE) { runCatching { Contract() }
            .onFailure { SystemUiGlass.diagnostic("panel background input: ${it.message}") }.getOrNull() }

        fun create(): SystemUiPanelBackdrop? {
            val contract = api ?: return null
            val node = RenderNode("LiquidTab-PanelBackdropInput")
            contract.mode.invoke(node, 1)
            // Request the sampled pixels even on builds that elide an empty blend list.
            contract.blend.invoke(node, Color.TRANSPARENT, BlendMode.SRC_OVER.ordinal)
            return SystemUiPanelBackdrop(node, contract)
        }
    }
}
