package io.github.offlineglass.hook.adapters.tiktok

import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay

/** One scene per sampler, shared by all panels in the same top band. */
internal class TikTokBackdropScene {
    private var sceneRoot: ViewGroup? = null
    var sceneDirty = true
    var revision = 0L
        private set
    private var sceneCollectedAt = 0L
    private var sceneViews: List<View> = emptyList()
    var candidates: List<View> = emptyList()
        private set
    private val sceneLayoutListener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
        sceneDirty = true
    }
    fun detach() {
        sceneRoot?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(sceneLayoutListener)
        sceneRoot = null
        sceneDirty = true
        sceneViews = emptyList()
        candidates = emptyList()
    }
    /** Keep native page imagery and decoded textures in their actual draw order. */
    fun views(content: ViewGroup, hostIndex: Int, source: View?): List<View> {
        if (sceneRoot !== content) {
            detach()
            sceneRoot = content
            content.viewTreeObserver.addOnGlobalLayoutListener(sceneLayoutListener)
            sceneDirty = true
        }
        // Visibility-only native cover changes need not request layout.
        // Revalidate those at bounded cadence, never walk the tree for
        // every decoded frame. Source changes invalidate immediately.
        if (!sceneDirty && android.os.SystemClock.uptimeMillis()-sceneCollectedAt < 250L) return sceneViews
        val safe = ArrayList<View>()
        val media = ArrayList<View>()
        var visited = 0
        fun collect(view: View, depth: Int): Boolean {
            if (++visited > 8000 || depth > 32) return true
            if (view is io.github.offlineglass.hook.GlassHostLayout || view === source ||
                view is AdapterOwnedOverlay) return true
            // Hidden cached feed/player pages draw nothing. They must not force
            // an otherwise safe inbox/profile subtree into foreground-only
            // leaves, which drops its own opaque background from the GPU scene.
            if (view.visibility != View.VISIBLE || view.alpha <= .001f) return false
            // A SurfaceView's node clears a compositor hole; its pixels come
            // from the independent sampler. Never replay that CLEAR operation.
            if (view is android.view.SurfaceView || view is android.view.TextureView) media += view
            if (view is android.view.SurfaceView) return true
            // TextureView participates in the normal hardware display list.
            // Keeping its branch intact preserves the parent background and
            // sibling cover even before the first decoder frame arrives.
            val start = safe.size
            // Safety is a property of the current visible tree. Never retain a
            // prior page's split decision after its player becomes hidden.
            var split = false
            if (view is ViewGroup) for (i in 0 until view.childCount)
                split = collect(view.getChildAt(i), depth+1) || split
            if (!split) {
                while (safe.size > start) safe.removeAt(safe.lastIndex)
                safe += view
            }
            return split
        }
        for (i in 0 until hostIndex) collect(content.getChildAt(i), 0)
        candidates = media
        sceneViews = safe
        revision++
        sceneDirty = false
        sceneCollectedAt = android.os.SystemClock.uptimeMillis()
        return safe
    }
}
