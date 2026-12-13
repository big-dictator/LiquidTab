package io.github.offlineglass.hook.adapters.facebook

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.glassHostBottomMarginPx
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.navigation.FeedCollapsePage

internal class FacebookNavigationState(private val host: GlassHostLayout) : AppNavigationState {
    private var tabs: FacebookTabs? = null
    private var chrome: NativeChrome? = null
    private var artwork: FacebookArtwork? = null
    private val opticalCutout = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.DST_OUT }
    private val feedInsets = FacebookFeedInsets()
    private var video: FacebookVideoBackdrop? = null
    private var recordedVideo: Bitmap? = null
    private var reportedInput = false
    private var reportedOutput = false
    private var nextProbe = 0L
    private var lastSelected = -1
    private val pages = List(6) { FeedCollapsePage(it) }
    private var lastInsets: WindowInsets? = null
    private var lastContentBottom = -1
    private var lastRootHeight = -1
    private var lastMargin = Int.MIN_VALUE

    override fun onHostFrame(host: View) {
        val content = host.parent as? FrameLayout ?: return
        val params = host.layoutParams as? FrameLayout.LayoutParams ?: return
        val insets = content.rootWindowInsets ?: return
        if (tabs == null || content.height <= 0 || insets.isVisible(WindowInsets.Type.ime())) return
        val bottom = content.bottom - content.paddingBottom
        val rootHeight = content.rootView.height
        if (insets == lastInsets && bottom == lastContentBottom && rootHeight == lastRootHeight &&
            params.bottomMargin == lastMargin) return
        lastInsets = insets
        lastContentBottom = bottom
        lastRootHeight = rootHeight
        // Re-evaluate after the first inset dispatch or replacement of the
        // content frame. Use the host's live slider and animation progress.
        lastMargin = glassHostBottomMarginPx(content, this.host.config) +
            this.host.bottomBarMarginIncrease(content)
        if (params.bottomMargin != lastMargin) {
            params.bottomMargin = lastMargin
            host.layoutParams = params
        }
    }

    private fun bind(source: ViewGroup?): FacebookTabs? {
        tabs?.let {
            if (it.current(source)) return it
            release()
        }
        if (source == null || !source.isAttachedToWindow || !host.config.enabled) return null
        val now = SystemClock.uptimeMillis()
        if (now < nextProbe) return null
        nextProbe = now + 200L
        val verified = FacebookTabs.resolve(source) ?: return null
        tabs = verified
        artwork = FacebookArtwork.resolve(verified.cells)
        nextProbe = 0L
        return verified
    }

    override fun suppressNativeChrome(source: ViewGroup?) {
        if (!host.config.enabled) {
            release()
            return
        }
        val current = bind(source) ?: return
        val owner = chrome ?: NativeChrome(current).also { chrome = it }
        owner.suppress()
        val selected = current.selected()
        if (selected != lastSelected || !host.isShown || host.alpha <= .001f ||
            !host.hasWindowFocus() || host.config.solidBarEnabled) video?.pause()
        if (selected == 0 && current.mainPageVisible()) feedInsets.update(current)
        else feedInsets.clear()
        if (selected == null) return
        if (lastSelected != selected) {
            lastSelected = selected
            host.invalidate()
        }
    }

    override fun suppressRedrawnSource() = false
    override fun setNativeBarTouchable(view: View?, touchable: Boolean) = true
    override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int) = bind(source)?.selected()

    override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean {
        val current = bind(source) ?: return false
        val cell = current.cells.getOrNull(index) ?: return false
        return current.mainPageVisible() && cell.isEnabled && cell.performClick()
    }

    override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?): Boolean {
        val current = bind(host.navigationSource) ?: return false
        return current.mainPageVisible() && (host.config.feedScrollCollapse || current.nativeBarVisible())
    }

    override fun feedCollapsePage(host: GlassHostLayout): FeedCollapsePage? {
        val current = bind(host.navigationSource) ?: return null
        if (!current.mainPageVisible()) return null
        return pages.getOrNull(current.selected() ?: return null)
    }

    override fun feedCollapseGestureScene(): View? = tabs?.pager

    override fun requestVideoBackdrop(host: View, pageAllowed: Boolean) {
        val current = tabs
        if (!reportedInput && io.github.offlineglass.BuildConfig.DEBUG) {
            android.util.Log.d("LiquidTabFacebook", "Glass input page=$pageAllowed bound=${current != null} focus=${host.hasWindowFocus()}")
            reportedInput = true
        }
        if (!pageAllowed || current == null || this.host.config.solidBarEnabled || !host.hasWindowFocus() ||
            !host.isShown || host.alpha <= .001f || !current.mainPageVisible()) {
            video?.pause()
            return
        }
        val sampler = video ?: FacebookVideoBackdrop(this.host).also { video = it }
        sampler.request(current.pager)
    }

    override fun videoBackdrop() = video?.frame

    // The outer display list references the live page node, but records a decoder
    // bitmap by value. Refresh on each replacement and once when the video leaves.
    override fun outerBackdropNeedsRecord(
        backdrop: Bitmap?, width: Int, height: Int, hasDisplayList: Boolean,
    ): Boolean? = if (recordedVideo !== videoBackdrop()?.bitmap) true else null

    override fun onOuterBackdropRecorded(backdrop: Bitmap?, width: Int, height: Int) {
        recordedVideo = videoBackdrop()?.bitmap
    }

    override fun logDiagnostic(message: String) {
        if (!reportedOutput && io.github.offlineglass.BuildConfig.DEBUG && message.startsWith("optical draw")) {
            android.util.Log.d("LiquidTabFacebook", message)
            reportedOutput = true
        }
    }
    override fun onHostFocusLost() { video?.pause() }

    override fun drawForeground(
        canvas: Canvas, frame: AdapterNavigationFrame, selectionPath: Path, drawSource: () -> Unit,
    ): Boolean {
        val mix = frame.navigationOpticalMix
        if (mix <= 0f || selectionPath.isEmpty) return false
        // The shared lens already contains this fraction of the artwork. Remove
        // exactly that amount from the foreground to avoid doubling the badge.
        val save = canvas.saveLayer(0f, 0f, frame.width.toFloat(), frame.height.toFloat(), null)
        try {
            drawSource()
            opticalCutout.alpha = (255f * mix + .5f).toInt().coerceIn(0, 255)
            canvas.drawPath(selectionPath, opticalCutout)
        } finally {
            canvas.restoreToCount(save)
        }
        return true
    }

    override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) {
        val current = tabs ?: return
        if (!current.current(host.navigationSource)) return
        // Each native leaf draws its own icon, avatar and notification badge. The row
        // separately paints a full-width background and indicator, so never draw it.
        val slot = frame.artworkSlotWidth
        val centerY = frame.height / 2f
        frame.enabledIndices.forEachIndexed { visual, index ->
            val cell = current.cells.getOrNull(index) ?: return@forEachIndexed
            val centerX = 4f * frame.density + (visual + .5f) * slot
            frame.drawFeedArtwork(canvas, visual, index, centerX) {
                val scale = minOf(frame.height.toFloat() / cell.height, slot / cell.width) *
                    frame.extraScale * frame.iconScale
                val save = canvas.save()
                try {
                    canvas.translate(centerX, centerY)
                    canvas.scale(scale, scale)
                    if (artwork?.draw(canvas, cell, index == current.cells.lastIndex, frame) != true) {
                        canvas.translate(-cell.width / 2f, -cell.height / 2f)
                        cell.draw(canvas)
                    }
                } finally {
                    canvas.restoreToCount(save)
                }
            }
        }
    }

    private fun release() {
        lastInsets = null
        video?.close()
        video = null
        recordedVideo = null
        feedInsets.clear()
        chrome?.restore()
        chrome = null
        artwork = null
        tabs = null
        lastSelected = -1
        nextProbe = 0L
    }

    override fun onHostDetached() = release()
    override fun dispose() = release()
}

private class NativeChrome(private val tabs: FacebookTabs) {
    private val originalClip = tabs.shell.clipBounds
    private val clip = Rect()
    private val hidden = Rect()
    private val clickable = tabs.cells.map { it.isClickable }
    private val longClickable = tabs.cells.map { it.isLongClickable }

    fun suppress() {
        // Leave the native animation's visibility, alpha and translation available
        // as signals. The shell also owns the divider and the backing surface.
        if (!tabs.shell.getClipBounds(clip) || !clip.isEmpty) tabs.shell.clipBounds = hidden
        for (cell in tabs.cells) {
            if (cell.isClickable) cell.isClickable = false
            if (cell.isLongClickable) cell.isLongClickable = false
        }
    }

    fun restore() {
        if (tabs.shell.getClipBounds(clip) && clip.isEmpty) tabs.shell.clipBounds = originalClip
        tabs.cells.forEachIndexed { i, cell ->
            if (!cell.isClickable) cell.isClickable = clickable[i]
            if (!cell.isLongClickable) cell.isLongClickable = longClickable[i]
        }
    }
}
