package io.github.offlineglass.hook.adapters.securitycenter

import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RenderEffect
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import io.github.offlineglass.hook.adapters.personalassistant.AssistantDesktopWidgetEffect
import io.github.offlineglass.hook.adapters.personalassistant.AssistantDragBackdrop

/**
 * PassBlur draws the imported window on the stock host. ViewGroup draws transient
 * index zero after that background and before its children, without inserting a
 * child into the dock's layout, hit testing, accessibility or adapter indices.
 */
internal class SidebarGlasmio(
    private val host: ViewGroup,
    private val spec: AssistantDesktopWidgetEffect.Spec,
    private val onFailure: (Exception) -> Unit,
) : ViewTreeObserver.OnPreDrawListener {
    private val lens = View(host.context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val outline = Outline()
    private val bounds = Rect()
    private var optics: AssistantDragBackdrop? = null
    private var installed: RenderEffect? = null
    private var closed = false
    val ready get() = installed != null

    fun attach() {
        check(spec.glasmio && host.isAttachedToWindow)
        // Resolve the complete lifecycle before changing the host.
        remove
        backdrop
        add.invoke(host, lens, 0)
        check(lens.parent === host)
        host.viewTreeObserver.addOnPreDrawListener(this)
        sync()
    }

    override fun onPreDraw(): Boolean {
        if (!closed) try { sync() } catch (error: Exception) { onFailure(error) }
        return true
    }

    private fun sync() {
        if (host.width <= 0 || host.height <= 0 || host.alpha <= 0f || !host.isShown ||
            host.windowVisibility != View.VISIBLE || lens.parent !== host) return
        outline.setEmpty()
        host.outlineProvider?.getOutline(host, outline)
        if (!outline.getRect(bounds) || bounds.isEmpty || outline.radius < 0f || !outline.radius.isFinite()) {
            if (installed != null) {
                backdrop.invoke(lens, null)
                installed = null
            }
            return
        }
        val left = host.scrollX
        val top = host.scrollY
        if (lens.left != left || lens.top != top || lens.width != host.width || lens.height != host.height) {
            lens.layout(left, top, left + host.width, top + host.height)
        }
        var effect = optics
        val old = effect?.shape
        if (old == null || old.left != bounds.left || old.top != bounds.top ||
            old.right != bounds.right || old.bottom != bounds.bottom || old.radius != outline.radius) {
            val shape = AssistantDesktopWidgetEffect.Geometry(bounds.left, bounds.top, bounds.right,
                bounds.bottom, outline.radius, 0f)
            if (effect == null) {
                effect = AssistantDragBackdrop(lens, spec, shape, panel = true)
                optics = effect
            } else effect.resize(shape)
        }
        val rotation = if (preRotated) host.rootSurfaceControl?.bufferTransformHint ?: 0 else 0
        val next = checkNotNull(effect.resolve(lens, bufferTransform = rotation)) { "Missing panel shader" }
        if (installed !== next) {
            backdrop.invoke(lens, next)
            installed = next
        }
    }

    fun close() {
        if (closed) return
        closed = true
        host.viewTreeObserver.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
        if (lens.parent === host) remove.invoke(host, lens)
        optics?.release()
        installed = null
    }

    companion object {
        private val add by lazy { ViewGroup::class.java.getDeclaredMethod("addTransientView",
            View::class.java, Integer.TYPE).also { check(it.returnType == Void.TYPE) } }
        private val remove by lazy { ViewGroup::class.java.getDeclaredMethod("removeTransientView",
            View::class.java).also { check(it.returnType == Void.TYPE) } }
        private val backdrop by lazy { View::class.java.getMethod("setBackdropRenderEffect",
            RenderEffect::class.java).also { check(it.returnType == Void.TYPE) } }
        private val preRotated by lazy {
            runCatching {
                val properties = Class.forName("android.os.SystemProperties")
                val vulkan = properties.getMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
                    .invoke(null, "ro.hwui.use_vulkan", false) == true
                properties.getMethod("get", String::class.java, String::class.java)
                    .invoke(null, "debug.hwui.renderer", if (vulkan) "skiavk" else "skiagl") == "skiavk"
            }.getOrDefault(false)
        }
    }
}
