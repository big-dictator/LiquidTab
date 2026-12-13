package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Move the output icon with the native media frame, including layouts without a detail icon. */
internal object SystemUiMediaReturn {
    private class OutputIcon(source: ImageView) : Drawable() {
        private val node = RenderNode("LiquidTab-MediaReturnIcon")
        init {
            node.setPosition(0, 0, source.width, source.height)
            setBounds(0, 0, source.width, source.height)
            val canvas = node.beginRecording()
            try {
                val radius = minOf(source.width, source.height) * .5f
                canvas.drawCircle(source.width * .5f, source.height * .5f, radius,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1affffff })
                source.draw(canvas)
            } finally { node.endRecording() }
        }
        override fun draw(canvas: Canvas) {
            // Record the reference even when the icon starts fully transparent.
            if (canvas.isHardwareAccelerated) canvas.drawRenderNode(node)
        }
        fun position(left: Float, top: Float, opacity: Float) {
            node.translationX = left
            node.translationY = top
            node.alpha = opacity
        }
        override fun setAlpha(alpha: Int) {
            node.alpha = alpha / 255f
        }
        fun release() = node.discardDisplayList()
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("Drawable opacity") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private class Return(source: ImageView, frame: ViewGroup, background: View, detail: View?) {
        private val compactIcon = WeakReference(source)
        private val player = WeakReference(frame)
        private val plate = WeakReference(background)
        private val detailIcon = WeakReference(detail)
        private val frameLocation = IntArray(2)
        private val iconLocation = IntArray(2)
        private val translationX = detail?.translationX ?: 0f
        private val translationY = detail?.translationY ?: 0f
        private var detailEnd = Float.NaN
        private var detailTop = Float.NaN
        private val overlay = if (detail == null) OutputIcon(source) else null

        init {
            overlay?.let { it.alpha = 0; frame.overlay.add(it) }
        }

        fun update(progress: Float) {
            val frame = player.get() ?: return
            val source = compactIcon.get() ?: return
            val card = source.parent as? View ?: return
            val width = source.width
            val height = source.height
            if (!frame.isAttachedToWindow || !source.isAttachedToWindow || width <= 0 || height <= 0) return
            val fraction = progress.coerceIn(0f, 1f)
            val rtl = card.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val fromEnd = if (rtl) source.x else card.width - source.x - width
            val fromTop = source.y
            val detail = detailIcon.get()
            if (detail != null) {
                frame.getLocationInWindow(frameLocation)
                detail.getLocationInWindow(iconLocation)
                if (!detailEnd.isFinite()) {
                    val x = iconLocation[0] - frameLocation[0] + (detail.width - width) * .5f
                    detailEnd = if (rtl) x else frame.width - x - width
                    detailTop = iconLocation[1] - frameLocation[1] + (detail.height - height) * .5f
                }
            } else {
                val background = plate.get() ?: return
                val radius = SystemUiGlass.radius(background).coerceIn(0f, minOf(frame.width, frame.height) * .5f)
                detailEnd = (radius - width * .5f).coerceAtLeast(0f)
                detailTop = (radius - height * .5f).coerceAtLeast(0f)
            }
            val end = fromEnd + (detailEnd - fromEnd) * fraction
            val top = fromTop + (detailTop - fromTop) * fraction
            val left = if (rtl) end else frame.width - end - width
            if (detail != null) {
                detail.translationX += frameLocation[0] + left + (width - detail.width) * .5f - iconLocation[0]
                detail.translationY += frameLocation[1] + top + (height - detail.height) * .5f - iconLocation[1]
            } else if (overlay != null) {
                val appear = ((1f - fraction) / .65f).coerceAtMost(1f)
                overlay.position(left, top, source.alpha * appear * appear * (3f - 2f * appear))
            }
        }

        fun release() {
            overlay?.let { player.get()?.overlay?.remove(it); it.release() }
            detailIcon.get()?.let { it.translationX = translationX; it.translationY = translationY }
        }
    }

    fun install(animator: Class<*>, fromType: Class<*>, from: Field, content: Method, progress: Field,
        handles: MutableList<XC_MethodHook.Unhook>) = runCatching {
        val loader = animator.classLoader ?: return@runCatching
        val toType = loader.loadClass("miui.systemui.controlcenter.panel.secondary.MediaToView")
        val controller = loader.loadClass("miui.systemui.controlcenter.panel.secondary.media.MediaPanelController")
        val delegate = loader.loadClass("miui.systemui.controlcenter.panel.secondary.media.MediaPanelDelegate")
        require(toType.isAssignableFrom(controller))
        val to = SystemUiMemberContract.unique(animator, "getToView", controller).apply { isAccessible = true }
        val frame = SystemUiMemberContract.unique(toType, "getItemFrame", ViewGroup::class.java)
        val background = toType.getMethod("getContentBg").apply { require(returnType == View::class.java) }
        val fromIcon = SystemUiMemberContract.unique(fromType, "getDeviceIconView", View::class.java)
        val toIcon = SystemUiMemberContract.unique(delegate, "getDeviceIconView", View::class.java)
        val contentDelegate = animator.declaredFields.single { it.type == delegate }.apply { isAccessible = true }
        val collapsing = animator.getMethod("isCollapsing").apply { require(returnType == Boolean::class.javaPrimitiveType) }
        val closingShade = animator.getMethod("isMainPanelCollapsing").apply { require(returnType == Boolean::class.javaPrimitiveType) }
        val frameCallback = SystemUiMemberContract.unique(animator, "frameCallback", Void.TYPE)
        val complete = SystemUiMemberContract.unique(animator, "onAnimComplete", Void.TYPE)
        val calculate = SystemUiMemberContract.unique(animator, "calculateViewValues", Void.TYPE)
        SystemUiWideMediaTransition.install(animator, from, content, progress, to, frame, contentDelegate, delegate, handles)
        val returns = WeakHashMap<Any, Return?>()

        fun bind(owner: Any): Return? {
            val source = from.get(owner) ?: return null
            val card = content.invoke(source) as? ViewGroup ?: return null
            val icon = fromIcon.invoke(source) as? ImageView ?: return null
            if (icon.parent !== card || icon.visibility != View.VISIBLE || icon.drawable == null ||
                icon.width <= 0 || icon.height <= 0) return null
            val target = to.invoke(owner)
            val player = frame.invoke(target) as? ViewGroup ?: return null
            val plate = background.invoke(target) as? View ?: return null
            if (plate.parent !== player || !SystemUiGlass.drawsSecondaryPanel(plate) || card.rootView !== player.rootView) return null
            val detail = toIcon.invoke(contentDelegate.get(owner)) as? View
            if (detail != null) {
                var parent = detail.parent
                repeat(8) { if (parent !== player) parent = parent?.parent }
                if (parent !== player || detail === icon) return null
            }
            return Return(icon, player, plate, detail)
        }
        handles += XposedBridge.hookMethod(calculate, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) { returns.remove(p.thisObject)?.release() }
        })
        handles += XposedBridge.hookMethod(frameCallback, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val owner = p.thisObject
                val config = SystemUiGlass.config
                if (p.hasThrowable() || config?.enabled != true || !config.usesShadeLiquidGlass ||
                    collapsing.invoke(owner) != true || closingShade.invoke(owner) == true) {
                    returns.remove(owner)?.release()
                    return
                }
                if (!returns.containsKey(owner)) {
                    returns[owner] = runCatching { bind(owner) }
                        .onFailure { SystemUiGlass.diagnostic("media output return: ${it.message}") }.getOrNull()
                }
                val size = progress.getFloat(owner)
                if (size.isFinite()) returns[owner]?.update(size)
            }
        })
        handles += XposedBridge.hookMethod(complete, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) { returns.remove(p.thisObject)?.release() }
        })
    }.onFailure { SystemUiGlass.diagnostic("media output animation contract: ${it.message}") }
}
