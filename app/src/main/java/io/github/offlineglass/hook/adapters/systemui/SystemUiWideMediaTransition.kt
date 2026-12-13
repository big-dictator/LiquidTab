package io.github.offlineglass.hook.adapters.systemui

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.TextView
import io.github.offlineglass.config.ControlCenterMediaCardMetrics
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Carries the 4×2 timeline through the native player transition. */
internal object SystemUiWideMediaTransition {
    private const val PLUGIN = "miui.systemui.plugin"

    private class Timeline(source: SystemUiMediaCardProgress, player: ViewGroup, native: View,
        private val compact: SystemUiMediaCardProgress.Frame, private val full: SystemUiMediaCardProgress.Frame) : Drawable() {
        private val track = WeakReference(source)
        private val frame = WeakReference(player)
        private val detail = WeakReference(native)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val radius = source.resources.displayMetrics.density * ControlCenterMediaCardMetrics.PROGRESS_TRACK_DP / 2f
        private var progress = 0f
        private val nativeAlpha = native.transitionAlpha
        private var overlayAlpha = 1f

        init { player.overlay.add(this) }

        fun update(value: Float) {
            progress = value.coerceIn(0f, 1f)
            val handoff = ((progress - .8f) / .2f).coerceIn(0f, 1f)
            val mix = handoff * handoff * (3f - 2f * handoff)
            overlayAlpha = 1f - mix
            detail.get()?.transitionAlpha = nativeAlpha * mix
            frame.get()?.let { setBounds(0, 0, it.width, it.height) }
            invalidateSelf()
        }

        override fun draw(canvas: Canvas) {
            val media = track.get()?.takeIf { it.hasTrack } ?: return
            val color = media.color
            fun mix(from: Float, to: Float) = from + (to - from) * progress
            val left = mix(compact.left, full.left)
            val right = mix(compact.right, full.right)
            if (right <= left) return
            val top = mix(compact.center, full.center) - radius
            val bottom = top + 2 * radius
            val alpha = (overlayAlpha * Color.alpha(color)).roundToInt()
            paint.color = color
            paint.alpha = (alpha * ControlCenterMediaCardMetrics.PROGRESS_REMAINING_ALPHA).roundToInt()
            canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
            val filled = (right - left) * media.playFraction
            val rtl = compact.rtl
            paint.alpha = alpha
            if (filled > 0f) canvas.drawRoundRect(if (rtl) right - filled else left, top,
                if (rtl) right else left + filled, bottom, radius, radius, paint)
            paint.textSize = mix(compact.textSize, full.textSize)
            paint.textAlign = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
            val elapsed = media.elapsedText
            canvas.drawText(elapsed, 0, elapsed.length, mix(compact.elapsedX, full.elapsedX),
                mix(compact.elapsedBaseline, full.elapsedBaseline), paint)
            paint.textAlign = if (rtl) Paint.Align.LEFT else Paint.Align.RIGHT
            val remaining = media.remainingText
            canvas.drawText(remaining, 0, remaining.length, mix(compact.remainingX, full.remainingX),
                mix(compact.remainingBaseline, full.remainingBaseline), paint)
        }

        fun release() {
            detail.get()?.transitionAlpha = nativeAlpha
            frame.get()?.overlay?.remove(this)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Drawable opacity") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private data class Cover(val source: WeakReference<SystemUiMediaCardProgress>, val animator: WeakReference<Any>)
    private data class Transition(val timeline: Timeline?, val cover: WeakReference<View>)

    fun install(animator: Class<*>, from: Field, content: Method, progress: Field, to: Method, itemFrame: Method,
        delegateField: Field, delegate: Class<*>, handles: MutableList<XC_MethodHook.Unhook>) = runCatching {
        val loader = animator.classLoader ?: return@runCatching
        val nativeProgress = SystemUiMemberContract.unique(delegate, "getProgressContainerView", View::class.java)
        val nativeCover = SystemUiMemberContract.unique(delegate, "getCoverView", View::class.java)
        val calculate = SystemUiMemberContract.unique(animator, "calculateViewValues", Void.TYPE)
        val frame = SystemUiMemberContract.unique(animator, "frameCallback", Void.TYPE)
        val complete = SystemUiMemberContract.unique(animator, "onAnimComplete", Void.TYPE)
        val collapsed = animator.getMethod("isCollapsed")
        val expanded = animator.getMethod("isExpanded")
        require(listOf(collapsed, expanded).all { it.returnType == Boolean::class.javaPrimitiveType })
        val utils = loader.loadClass("miui.systemui.util.CommonUtils")
        val instance = utils.getField("INSTANCE").get(null)
        val close = SystemUiMemberContract.unique(utils, "collapseControlCenter", Void.TYPE, Context::class.java)
        val transitions = WeakHashMap<Any, Transition>()
        val covers = WeakHashMap<View, Cover>()
        val clicks = mutableSetOf<Method>()

        fun remove(owner: Any) {
            val state = transitions.remove(owner) ?: return
            state.timeline?.release()
            state.cover.get()?.let(covers::remove)
        }

        fun hookCover(view: View) {
            val method = view.javaClass.getMethod("performClick")
            if (method in clicks || clicks.size >= 4 || method.returnType != Boolean::class.javaPrimitiveType) return
            handles += XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val cover = p.thisObject as? View ?: return
                    val binding = covers[cover] ?: return
                    val owner = binding.animator.get() ?: return
                    val timeline = binding.source.get() ?: return
                    val card = timeline.parent as? View ?: return
                    if (!SystemUiMediaCardCorners.isWide(card) || !cover.isShown || !cover.isClickable ||
                        !SystemUiScope.inControlCenter(cover) || expanded.invoke(owner) != true) return
                    val packageName = timeline.playingPackage() ?: return
                    val context = cover.context
                    if (!raisePlayingTask(context, packageName)) return
                    p.result = true
                    runCatching { close.invoke(instance, context) }
                        .onFailure { SystemUiGlass.diagnostic("wide media close shade: ${it.javaClass.simpleName}") }
                }
            })
            clicks += method
        }

        handles += XposedBridge.hookMethod(calculate, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val owner = p.thisObject
                remove(owner)
                if (p.hasThrowable()) return
                runCatching {
                    val source = from.get(owner) ?: return
                    val card = content.invoke(source) as? ViewGroup ?: return
                    val bar = SystemUiMediaCardCorners.timeline(card) ?: return
                    val player = itemFrame.invoke(to.invoke(owner)) as? ViewGroup ?: return
                    if (card.rootView !== player.rootView || !player.isAttachedToWindow) return
                    val native = delegateField.get(owner) ?: return
                    val cover = (nativeCover.invoke(native) as? View)?.takeIf { named(it, "cover") && inside(it, player) }
                    if (cover != null) {
                        hookCover(cover)
                        covers[cover] = Cover(WeakReference(bar), WeakReference(owner))
                    }
                    val container = (nativeProgress.invoke(native) as? ViewGroup)?.takeIf {
                        named(it, "container_progress") && inside(it, player)
                    }
                    val timeline = if (container != null && bar.hasTrack && container.visibility == View.VISIBLE) {
                        val seek = child(container, "media_progress_bar") as? SeekBar
                        val elapsed = child(container, "media_elapsed_time") as? TextView
                        val remaining = child(container, "media_total_time") as? TextView
                        val start = bar.timelineFrame(card)
                        val end = if (seek != null && elapsed != null && remaining != null) {
                            SystemUiMediaCardProgress.frame(player, seek, elapsed, remaining)
                        } else null
                        if (start != null && end != null) Timeline(bar, player, container, start, end) else null
                    } else null
                    if (cover != null || timeline != null) transitions[owner] = Transition(timeline, WeakReference(cover))
                }.onFailure { SystemUiGlass.diagnostic("wide media timeline binding: ${it.javaClass.simpleName}") }
            }
        })
        handles += XposedBridge.hookMethod(frame, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable()) return
                val value = progress.getFloat(p.thisObject)
                if (value.isFinite()) transitions[p.thisObject]?.timeline?.update(value)
            }
        })
        handles += XposedBridge.hookMethod(complete, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val owner = p.thisObject
                if (collapsed.invoke(owner) == true || p.hasThrowable()) remove(owner)
                else transitions[owner]?.let {
                    it.timeline?.release()
                    transitions[owner] = it.copy(timeline = null)
                }
            }
        })
    }.onFailure { SystemUiGlass.diagnostic("wide media transition contract: ${it.message}") }

    private fun named(view: View, name: String) =
        view.id != View.NO_ID && view.id == view.resources.getIdentifier(name, "id", PLUGIN)

    private fun child(view: View, name: String): View? =
        view.resources.getIdentifier(name, "id", PLUGIN).takeIf { it != 0 }?.let(view::findViewById)

    private fun inside(child: View, root: View): Boolean {
        var parent = child.parent
        repeat(10) {
            if (parent === root) return true
            parent = parent?.parent ?: return false
        }
        return false
    }

    @Suppress("DEPRECATION")
    private fun raisePlayingTask(context: Context, packageName: String): Boolean = runCatching {
        if (context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true) return false
        val tasks = context.getSystemService(ActivityManager::class.java) ?: return false
        val active = tasks.getRunningTasks(16).firstOrNull {
            it.id >= 0 && (it.topActivity?.packageName == packageName || it.baseActivity?.packageName == packageName)
        }?.id
        val task = active ?: tasks.getRecentTasks(32, ActivityManager.RECENT_IGNORE_UNAVAILABLE).firstOrNull {
            it.id >= 0 && (it.topActivity?.packageName == packageName || it.baseIntent.component?.packageName == packageName)
        }?.id ?: return false
        tasks.moveTaskToFront(task, 0)
        true
    }.onFailure { SystemUiGlass.diagnostic("wide media reuse playback task: ${it.javaClass.simpleName}") }.getOrDefault(false)
}
