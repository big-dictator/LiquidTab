package io.github.offlineglass.hook.adapters.xhs

import android.graphics.RenderNode
import android.os.SystemClock
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** One retained scene for the current player layers. Video buffers stay in TextureView. */
internal class XhsVideoBackdrop {
    val scene = RenderNode("XHS-shared-video-backdrop")
    private var sources = emptyList<View>()
    private val textures = ArrayList<TextureView>()
    private var recordedGeometry = Long.MIN_VALUE
    private val nodes = ArrayList<RenderNode?>()
    private val position = IntArray(2)
    private val origin = IntArray(2)
    private var scanAt = 0L
    private var textureUpdatePending = false
    private val owner = WeakReference(this)

    // Read before native drawing clears these flags. TextureView invalidates
    // itself on frame arrival even when its app listener is absent or replaced.
    fun consumeContentUpdate(): Boolean {
        val pending = textureUpdatePending
        textureUpdatePending = false
        return pending || textures.any { it.isAttachedToWindow && it.isShown && it.isDirty } ||
            sources.any { it.isDirty }
    }

    fun bind(players: List<View>) {
        val now = SystemClock.uptimeMillis()
        if (sources == players && now - scanAt < 500L) return
        if (sources != players) sources = players.toList()
        scanAt = now
        unregisterTextures()
        textures.clear()
        sources.forEach(::findTextures)
        if (frameworkUpdates) for (texture in textures) owners[texture] = owner
    }

    private fun findTextures(view: View) {
        if (view is TextureView) textures.add(view)
        else if (view is ViewGroup) for (index in 0 until view.childCount) findTextures(view.getChildAt(index))
    }

    fun prepare(root: View): Long {
        if (sources.isEmpty() || root.width <= 0 || root.height <= 0) return Long.MIN_VALUE
        root.getLocationInWindow(origin)
        var signature = root.width.toLong() * 31 + root.height
        nodes.clear()
        for (source in sources) {
            val node = if (source.isAttachedToWindow && source.isShown)
                XhsNoteCapsule.renderNode(source)?.takeIf { it.hasDisplayList() } else null
            nodes.add(node)
            source.getLocationInWindow(position)
            signature = signature * 31 + System.identityHashCode(source)
            signature = signature * 31 + System.identityHashCode(node)
            signature = signature * 31 + position[0] - origin[0]
            signature = signature * 31 + position[1] - origin[1]
            signature = signature * 31 + source.width
            signature = signature * 31 + source.height
            signature = signature * 31 + source.x.toRawBits()
            signature = signature * 31 + source.y.toRawBits()
        }
        if (recordedGeometry == signature && scene.hasDisplayList()) return signature
        scene.setPosition(0, 0, root.width, root.height)
        val recording = scene.beginRecording(root.width, root.height)
        try {
            for (index in sources.indices) {
                val node = nodes[index] ?: continue
                val source = sources[index]
                source.getLocationInWindow(position)
                val saved = recording.save()
                recording.translate((position[0] - origin[0]).toFloat(), (position[1] - origin[1]).toFloat())
                recording.clipRect(0, 0, source.width, source.height)
                recording.translate(-source.x, -source.y)
                recording.drawRenderNode(node)
                recording.restoreToCount(saved)
            }
        } finally { scene.endRecording() }
        recordedGeometry = signature
        return signature
    }

    fun release() {
        if (sources.isEmpty() && !scene.hasDisplayList()) return
        sources = emptyList()
        unregisterTextures()
        textures.clear()
        textureUpdatePending = false
        nodes.clear()
        scanAt = 0L
        scene.discardDisplayList()
        recordedGeometry = Long.MIN_VALUE
    }

    private fun unregisterTextures() {
        for (texture in textures) if (owners[texture] === owner) owners.remove(texture)
    }

    companion object {
        private val owners = WeakHashMap<TextureView, WeakReference<XhsVideoBackdrop>>()
        private val frameworkUpdates by lazy {
            runCatching {
                // Framework frame arrival marks the texture layer before traversal.
                // The player is free to replace its SurfaceTextureListener.
                val method = TextureView::class.java.getDeclaredMethod("updateLayer")
                check(method.returnType == Void.TYPE)
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val texture = param.thisObject as? TextureView ?: return
                        val backdrop = owners[texture]?.get() ?: return
                        if (texture.isAttachedToWindow && texture.isShown) backdrop.textureUpdatePending = true
                    }
                })
            }.onFailure { android.util.Log.w("LiquidTabInject", "XHS framework texture signal unavailable", it) }.isSuccess
        }
    }
}
