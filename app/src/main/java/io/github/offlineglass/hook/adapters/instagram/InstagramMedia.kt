package io.github.offlineglass.hook.adapters.instagram

import android.os.SystemClock
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.DecoderBandBackdrop

internal class InstagramMedia {
    private var sampler: DecoderBandBackdrop? = null
    private var bar: ViewGroup? = null
    private var pager: ViewGroup? = null
    private var tab: View? = null
    private var feed = false
    private var hadFrame = false
    private var nextScan = 0L
    private var decoder: SurfaceView? = null
    private var texture: TextureView? = null
    private val controls = InstagramReelsControls()
    private var page: ViewGroup? = null
    var reels = false
        private set
    val frame get() = sampler?.frame
    val dynamic get() = texture?.isShown == true || frame != null

    private fun View.name() = if (id == View.NO_ID) null else
        runCatching { resources.getResourceEntryName(id) }.getOrNull()

    private fun ViewGroup.namedChild(name: String): View? =
        (0 until childCount).map(::getChildAt).singleOrNull { it.name() == name }

    fun update(host: View, source: ViewGroup?) {
        val glass = host as? GlassHostLayout ?: return
        if (source == null || !source.isAttachedToWindow) {
            if (bar != null) { close(); invalidateScene(glass) }
            return
        }
        val selected = (0 until source.childCount).singleOrNull { source.getChildAt(it).isSelected }
            ?.let(source::getChildAt)
        if (source !== bar || tab !== selected || pager?.isAttachedToWindow == false) {
            val handoff = bar != null
            close()
            if (handoff) invalidateScene(glass)
            tab = selected
            bar = source
            reels = selected?.name() == "clips_tab"
            feed = selected?.name() == "feed_tab"
        }
        if ((!feed && !reels) || selected == null || !host.isShown || !host.hasWindowFocus()) {
            controls.clear()
            pause()
            return
        }
        val now = SystemClock.uptimeMillis()
        if (now >= nextScan || page?.isAttachedToWindow == false || decoder?.isAttachedToWindow == false) {
            val wrapper = source.parent as? ViewGroup ?: return
            pager = wrapper.namedChild("swipeable_tab_view_pager") as? ViewGroup
            nextScan = now + if (reels) 220L else 450L
            discover(wrapper)
        }
        if (hadFrame && frame == null) invalidateScene(glass)
        hadFrame = frame != null
        if (reels) controls.update(host, source.parent as? ViewGroup)
    }

    private fun invalidateScene(host: GlassHostLayout) {
        hadFrame = false
        host.invalidateOpticalSceneForAdapter()
        host.invalidateOpticalBackdropForAdapter()
        host.adapterScheduleBackdropRefresh(80L)
        host.adapterScheduleBackdropRefresh(320L)
    }

    private fun discover(wrapper: ViewGroup) {
        val root = pager
        val stack = ArrayDeque<View>()
        if (root != null) stack.add(root)
        val pages = mutableListOf<ViewGroup>()
        val surfaces = mutableListOf<SurfaceView>()
        var live: TextureView? = null
        var visited = 0
        val rect = android.graphics.Rect()
        while (stack.isNotEmpty() && ++visited <= 900) {
            val v = stack.removeLast()
            if (v.visibility != View.VISIBLE || v.alpha <= .01f) continue
            if ((v is SurfaceView || v is TextureView || v.width >= wrapper.width / 2) &&
                !v.getGlobalVisibleRect(rect)) continue
            if (reels && v is ViewGroup && v.name() == "clips_media_component" && v.getGlobalVisibleRect(rect) &&
                rect.height() > v.height / 2) (v.parent as? ViewGroup)?.let(pages::add)
            if (v is SurfaceView || v is TextureView) {
                var parent = v.parent as? View
                for (depth in 0..6) {
                    val container = parent ?: break
                    val owner = container.name()
                    if (owner == "clips_video_container" && !reels) break
                    if (if (reels) owner == "clips_video_container" else owner in videoOwners) {
                        if (v is SurfaceView) surfaces.add(v)
                        if (v is TextureView) live = v
                        break
                    }
                    parent = container.parent as? View
                }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) {
                val child = v.getChildAt(i)
                if (child is ViewGroup || child is SurfaceView || child is TextureView) stack.add(child)
            }
        }
        val complete = stack.isEmpty()
        val next = pages.singleOrNull()?.takeIf { complete }
        val video = surfaces.singleOrNull { surface ->
            if (next == null) feed && surface.inFeedList() && surface.getGlobalVisibleRect(rect) &&
                rect.bottom > wrapper.height / 2 else surface.inside(next)
        }?.takeIf { complete }
        if (video !== decoder) sampler?.pause()
        decoder = video
        texture = live.takeIf { complete }
        if (!complete || pages.size > 1) {
            android.util.Log.i("LiquidTabInstagram", "Media discovery incomplete or ambiguous: pages=${pages.size}, visits=$visited")
        }
        page = next
    }

    private fun View.inFeedList(): Boolean {
        var node = parent as? View
        repeat(16) {
            val ancestor = node ?: return false
            if (ancestor.id == android.R.id.list && (ancestor.parent as? View)?.name() == "refreshable_container") return true
            node = ancestor.parent as? View
        }
        return false
    }

    private fun View.inside(root: View): Boolean {
        var node: View? = this
        repeat(16) {
            if (node === root) return true
            node = node?.parent as? View
        }
        return false
    }

    fun request(view: View, allowed: Boolean) {
        val host = view as? GlassHostLayout ?: return
        val owner = if (reels) page else pager
        if (!allowed || owner == null || decoder == null || !host.hasWindowFocus() ||
            !host.config.backdropCapture || host.config.solidBarEnabled || host.alpha <= .01f) {
            pause()
            return
        }
        val capture = sampler ?: DecoderBandBackdrop(host, "LiquidTabInstagram",
            accept = { it === decoder }).also { sampler = it }
        capture.request(owner)
    }

    fun pause() { sampler?.pause() }

    fun close() {
        controls.clear()
        sampler?.close()
        sampler = null
        page = null
        pager = null
        decoder = null
        texture = null
        tab = null
        bar = null
        nextScan = 0L
        reels = false
        feed = false
    }

    private companion object {
        val videoOwners = setOf("video_container", "media_group")
    }
}
