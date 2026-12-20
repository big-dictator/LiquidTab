package io.github.offlineglass.hook.glasmio

import io.github.offlineglass.config.GlasmioFace
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.adapters.xhs.XhsGlassFace
import io.github.offlineglass.hook.adapters.xhs.XhsSceneDamage

/** Background only. Playback controls, artwork and progress stay owned by the app. */
internal class GlasmioPlayer(private val drawScene: (Canvas) -> Unit) : View.OnAttachStateChangeListener {
    private var owner: ViewGroup? = null
    private var panel: GlasmioPanel? = null
    private var lastFace: GlasmioFace? = null
    private val sourcePosition = IntArray(2)
    private val ownerPosition = IntArray(2)
    fun update(target: View, source: View?, config: GlassConfig, dark: Boolean, dockWidth: Int = 0): Boolean {
        if (!config.glassmioEnabled || !config.liquidGlassEnabled || config.solidBarEnabled ||
            target !is ViewGroup || !target.isAttachedToWindow) {
            release()
            return false
        }
        if (target !== owner) {
            release()
            owner = target
            target.addOnAttachStateChangeListener(this)
            panel = GlasmioPanel(target, dark, drawScene)
        }
        val glass = panel ?: return false
        if (lastFace != config.glasmioFace) {
            lastFace = config.glasmioFace
            XhsGlassFace.commit(config.glasmioFace)
        }
        glass.setTheme(dark)
        glass.button(if (dockWidth in 1 until target.width) RectF(0f, 0f, dockWidth.toFloat(), target.height.toFloat()) else null)
        target.getLocationInWindow(ownerPosition)
        source?.getLocationInWindow(sourcePosition)
        val offset = (sourcePosition[0] - ownerPosition[0]) * 65537L + sourcePosition[1] - ownerPosition[1]
        val key = (System.identityHashCode(source).toLong() shl 32) xor offset
        glass.sceneReady(source?.isShown == true, key, source != null && XhsSceneDamage.dirty(source))
        return true
    }
    fun paint(canvas: Canvas): Boolean {
        val glass = panel ?: return false
        if (!canvas.isHardwareAccelerated) return false
        glass.drawMaterial(canvas)
        return true
    }
    override fun onViewAttachedToWindow(v: View) = Unit
    override fun onViewDetachedFromWindow(v: View) = release()
    fun release() {
        owner?.removeOnAttachStateChangeListener(this)
        owner = null
        panel?.dispose()
        panel = null
        lastFace = null
    }
}
