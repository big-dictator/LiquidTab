package io.github.offlineglass.hook.adapters.telegram

import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.AppNavigationState
import io.github.offlineglass.hook.adapters.NavigationColorSource
import java.util.concurrent.ForkJoinPool
import kotlin.math.abs

internal class TelegramNavigationState(private val host: GlassHostLayout) : AppNavigationState, NavigationColorSource {
    private var active: TelegramChrome? = null
    override val navigationColors get() = active?.palette?.colors

    override fun resolveAutoDarkMode(host: View): Boolean? =
        navigationColors?.let { android.graphics.Color.luminance(it.panel) < .4f }
    private var nextProbe = 0L
    override val glasmioTabLabels get() = lastLabels
    private var lastLabels = emptyList<String>()
    private var waitingFor = -1
    private var previous = -1
    private var deadline = 0L

    private fun bind(source: ViewGroup?): TelegramTabs? {
        if (!host.config.enabled || source == null || !source.isAttachedToWindow) {
            release()
            return null
        }
        active?.let {
            if (it.binding.current(source) && it.palette.current()) return it.binding
            release()
        }
        val now = SystemClock.uptimeMillis()
        if (now < nextProbe) return null
        nextProbe = now + 250L
        val binding = TelegramTabs.resolve(source) ?: return null
        val palette = TelegramPalette.bind(binding.row)
            ?: return TelegramAdapter.failure("missing native panel or selector color contract")
        val chrome = TelegramChrome(binding, palette)
        if (!chrome.refreshPalette()) {
            chrome.restore()
            return null
        }
        active = chrome
        nextProbe = 0L
        publishLabels(binding)
        return binding
    }

    private fun publishLabels(binding: TelegramTabs) {
        // Only verified tab titles, never content descriptions (which include unread counts).
        val labels = binding.tabs.map { it.label.text.toString().trim() }
        if (labels == lastLabels) return
        lastLabels = labels
        val context = host.context.applicationContext
        ForkJoinPool.commonPool().execute {
            runCatching {
                context.contentResolver.call(ConfigContract.URI, ConfigContract.METHOD_REPORT_NAVIGATION,
                    context.packageName, Bundle().apply {
                        putStringArrayList(ConfigContract.KEY_NAVIGATION_LABELS, ArrayList(labels))
                    })
            }
        }
    }

    override fun suppressNativeChrome(source: ViewGroup?) {
        bind(source) ?: return
        val chrome = active ?: return
        val before = chrome.palette.colors
        if (!chrome.refreshPalette()) {
            release()
            nextProbe = SystemClock.uptimeMillis() + 500L
            return
        }
        if (before != chrome.palette.colors) host.invalidate()
        chrome.suppress(host.config.iconOnly || host.config.bottomBarIconOnly)
    }

    override fun suppressRedrawnSource() = false
    override fun setNativeBarTouchable(view: View?, touchable: Boolean) = true
    override fun hostPageAllowsNavigation(host: GlassHostLayout, root: View?) =
        bind(host.navigationSource)?.visible() == true

    override fun resolveSelectedIndex(source: ViewGroup?, slotCount: Int): Int? {
        val actual = bind(source)?.selected() ?: return null
        // A cold page can report the previous position until its pager commits.
        if (waitingFor >= 0 && actual == previous && host.hasWindowFocus() &&
            SystemClock.uptimeMillis() < deadline) return waitingFor
        waitingFor = -1
        return actual
    }

    override fun performTap(host: View, source: ViewGroup?, index: Int, slotCount: Int): Boolean {
        waitingFor = -1
        val binding = bind(source) ?: return false
        val cell = binding.tabs.getOrNull(index)?.cell ?: return false
        if (!binding.visible() || !cell.isEnabled) return false
        val before = binding.selected() ?: return false
        if (!cell.performClick()) return false
        if (before != index && binding.current(source) && binding.selected() == before) {
            previous = before
            waitingFor = index
            deadline = SystemClock.uptimeMillis() + 450L
            host.postInvalidateDelayed(450L)
        }
        return true
    }

    private val slop = ViewConfiguration.get(host.context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var downTime = 0L
    private var held: TelegramTab? = null
    private var handledLongClick = false
    private val longPress = Runnable {
        val tab = held ?: return@Runnable
        held = null
        val binding = active?.binding ?: return@Runnable
        if (!host.hasWindowFocus() || !binding.current(host.navigationSource) || !binding.visible() ||
            tab !in binding.tabs || !tab.cell.isEnabled || !tab.cell.performLongClick()) return@Runnable
        // Cancel the shared slider only after the native long press actually handled it.
        val cancel = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(),
            MotionEvent.ACTION_CANCEL, startX, startY, 0)
        try { host.dispatchTouchEvent(cancel) } finally { cancel.recycle() }
        handledLongClick = true
    }

    private fun cancelHold() {
        host.removeCallbacks(longPress)
        held = null
    }

    override fun interceptNavigationTouch(host: View, event: MotionEvent): Boolean? {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            cancelHold()
            handledLongClick = false
            val binding = bind(this.host.navigationSource) ?: return false
            if (!binding.visible()) return false
            val enabled = binding.tabs.indices.filter { this.host.config.hiddenMask and (1 shl it) == 0 }
            if (enabled.isEmpty()) return false
            val inset = 4f * host.resources.displayMetrics.density
            val width = (host.width - inset * 2).coerceAtLeast(1f)
            val slot = ((event.x - inset) * enabled.size / width).toInt().coerceIn(enabled.indices)
            val tab = binding.tabs[enabled[slot]]
            if (tab.cell.isLongClickable) {
                startX = event.x
                startY = event.y
                downTime = event.downTime
                held = tab
                host.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
        } else if (handledLongClick) {
            return true
        } else if (event.actionMasked != MotionEvent.ACTION_MOVE ||
            abs(event.x - startX) > slop || abs(event.y - startY) > slop) cancelHold()
        return null
    }

    private val artwork = TelegramArtwork()

    override fun drawForeground(
        canvas: Canvas, frame: AdapterNavigationFrame, selectionPath: Path, drawSource: () -> Unit,
    ): Boolean {
        // The host supplies an empty outline if the lens could not submit artwork.
        val mix = frame.navigationOpticalMix
        if (mix <= 0f || selectionPath.isEmpty) {
            drawSource()
            return true
        }
        val saved = canvas.save()
        try {
            canvas.clipOutPath(selectionPath)
            drawSource()
        } finally {
            canvas.restoreToCount(saved)
        }
        if (mix < 1f) {
            val inside = canvas.save()
            try {
                canvas.clipPath(selectionPath)
                canvas.saveLayerAlpha(0f, 0f, frame.width.toFloat(), frame.height.toFloat(),
                    ((1f - mix) * 255f).toInt())
                drawSource()
            } finally {
                canvas.restoreToCount(inside)
            }
        }
        return true
    }

    override fun draw(canvas: Canvas, frame: AdapterNavigationFrame) {
        val binding = active?.binding ?: return
        if (!binding.current(host.navigationSource)) return
        artwork.draw(canvas, frame, binding.tabs)
    }

    private fun release() {
        cancelHold()
        active?.restore()
        active = null
        waitingFor = -1
        nextProbe = 0L
    }

    override fun onHostDetached() = release()
    override fun dispose() = release()
}

private class TelegramChrome(val binding: TelegramTabs, val palette: TelegramPalette) {
    private val clickable = binding.shell.isClickable
    private val originalClip = binding.fade?.clipBounds
    private val empty = Rect()
    private val alpha = binding.tabs.map { it.label.alpha }
    private var hiddenLabels = false
    private var nextColorCheck = 0L
    private var hidRow = false

    fun refreshPalette(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now < nextColorCheck) return true
        nextColorCheck = now + 100L
        if (runCatching { palette.refresh(binding.tabs.first()) }.getOrDefault(false)) return true
        TelegramAdapter.failure("native selector paint unavailable")
        return false
    }

    fun suppress(iconOnly: Boolean) {
        if (binding.row.visibility == View.VISIBLE) {
            // Keep measurements and actions intact. INVISIBLE also excludes native drag hits.
            binding.row.visibility = View.INVISIBLE
            hidRow = true
        }
        if (binding.shell.isClickable) binding.shell.isClickable = false
        binding.fade?.let { if (!it.getClipBounds(empty) || !empty.isEmpty) {
            empty.setEmpty()
            it.clipBounds = empty
        } }
        if (hiddenLabels != iconOnly) {
            binding.tabs.forEachIndexed { i, tab -> tab.label.alpha = if (iconOnly) 0f else alpha[i] }
            hiddenLabels = iconOnly
        }
    }

    fun restore() {
        palette.restore()
        for (i in binding.tabs.indices) {
            val tab = binding.tabs[i]
            // The row setter skips roles that just became GONE.
            if (tab.cell.visibility != View.VISIBLE) runCatching { binding.skipSelector.invoke(tab.cell, false) }
            if (hiddenLabels && tab.label.alpha == 0f) tab.label.alpha = alpha[i]
        }
        if (!binding.shell.isClickable) binding.shell.isClickable = clickable
        if (hidRow && binding.row.visibility == View.INVISIBLE) binding.row.visibility = View.VISIBLE
        binding.fade?.let { if (it.getClipBounds(empty) && empty.isEmpty) it.clipBounds = originalClip }
    }
}
