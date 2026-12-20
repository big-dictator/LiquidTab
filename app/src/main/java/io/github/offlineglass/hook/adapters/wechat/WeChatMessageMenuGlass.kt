package io.github.offlineglass.hook.adapters.wechat

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.addOutline
import io.github.offlineglass.hook.glasmio.GlasmioMenuMotion
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.NinePatchDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupWindow
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.setBottomBarSquircle
import io.github.offlineglass.rendering.PanelPointer
import java.util.WeakHashMap

/** Replace the fill of WeChat's message and conversation action popups in their native windows. */
internal object WeChatMessageMenuGlass {
    private const val PACKAGE = "com.tencent.mm"
    private const val MESSAGE_LIST = "com.tencent.mm.ui.chatting.view.MMChattingListView"
    private const val CHAT_SCENE = "com.tencent.mm.pluginsdk.ui.chat.ChattingContent"
    private const val CHAT_SCROLL = "com.tencent.mm.pluginsdk.ui.chat.ChattingScrollLayout"
    private const val MIUIX_SMOOTHING = 0.5f
    private const val SHADOW_SURFACE_ELEVATION_DP = 18f
    private val mainHandler = Handler(Looper.getMainLooper())
    private val messageHosts = WeakHashMap<Activity, MessageMenuHost>()

    fun install() {
        val integer = Int::class.javaPrimitiveType
        val show = PopupWindow::class.java.getMethod("showAtLocation", View::class.java, integer, integer, integer)
        WeChatUiHooks.hookMethod(show, object : XC_MethodHook() {
            private val pending = mutableMapOf<MethodHookParam, PopupBinding>()

            override fun beforeHookedMethod(param: MethodHookParam) {
                val popup = param.thisObject as? PopupWindow ?: return
                if (popup.isShowing) return
                val anchor = param.args[0] as? View ?: return
                val binding = bindMessage(popup, anchor) ?: bindConversation(popup, anchor) ?: return
                pending[param] = binding
                // PopupWindow converts elevation to drawing surface insets before
                // adding the window. The content frame and hit area keep their size.
                popup.elevation = maxOf(binding.popupElevation,
                    SHADOW_SURFACE_ELEVATION_DP * anchor.resources.displayMetrics.density)
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                val binding = pending.remove(param) ?: return
                val popup = param.thisObject as PopupWindow
                popup.elevation = binding.popupElevation
                binding.frame.elevation = binding.frameElevation
                if (param.hasThrowable() || !popup.isShowing || popup.contentView !== binding.frame) return
                val decor = binding.frame.parent as? FrameLayout ?: return
                if (decor.rootView !== decor) return
                val messageHost = binding.messageHost
                if (messageHost != null && !messageHost.canShow(binding.scene, Rect())) {
                    // Let WeChat's dismiss listener run, even for a late show
                    // made after the Activity stopped or the chat moved away.
                    decor.alpha = 0f
                    dismissMessageWindow(popup, binding.frame, decor)
                    return
                }
                val backgroundOwner = binding.windowBackground?.let { native ->
                    if (binding.frame.background !== native || binding.body.parent !== binding.frame) return
                    binding.frame
                }
                if (decor.childCount != 1) return
                PopupGlass(popup, decor, binding, backgroundOwner).attach()
            }
        })
    }

    private class PopupBinding(
        val frame: View,
        val body: ViewGroup,
        val pointer: ImageView?,
        val scene: View,
        val nativeColor: Int,
        val config: GlassConfig,
        val popupElevation: Float,
        val frameElevation: Float,
        val windowBackground: NinePatchDrawable? = null,
        val messageHost: MessageMenuHost? = null,
    )

    private fun bindMessage(popup: PopupWindow, anchor: View): PopupBinding? {
        if (popup.width != ViewGroup.LayoutParams.WRAP_CONTENT ||
            popup.height != ViewGroup.LayoutParams.WRAP_CONTENT) return null
        val scene = messageScene(anchor) ?: return null
        val frame = popup.contentView as? FrameLayout ?: return null
        if (frame.childCount != 1 || popup.background != null) return null
        val wrapper = frame.getChildAt(0) as? LinearLayout ?: return null
        if (wrapper.orientation != LinearLayout.VERTICAL || wrapper.childCount != 3) return null
        val topPointer = wrapper.getChildAt(0) as? ImageView ?: return null
        val body = wrapper.getChildAt(1) as? LinearLayout ?: return null
        val bottomPointer = wrapper.getChildAt(2) as? ImageView ?: return null
        if (topPointer.drawable == null || bottomPointer.drawable == null || !isActionGrid(body)) return null
        val pointer = listOf(topPointer, bottomPointer).singleOrNull { it.visibility == View.VISIBLE } ?: return null
        val fill = (body.background?.current as? GradientDrawable)?.color ?: return null
        val nativeColor = fill.getColorForState(body.drawableState, fill.defaultColor)
        if (Color.alpha(nativeColor) == 0) return null
        val config = HookConfigReader.cachedSnapshot(PACKAGE)?.takeIf { it.enabled } ?: return null
        val activity = WeChatChatInsets.activityOf(scene) ?: return null
        if (activity.window.peekDecorView() !== scene.rootView) return null
        val host = messageHosts.getOrPut(activity) {
            MessageMenuHost().also(activity::registerActivityLifecycleCallbacks)
        }
        return PopupBinding(frame, body, pointer, scene, nativeColor, config,
            popup.elevation, frame.elevation, messageHost = host)
    }

    private fun bindConversation(popup: PopupWindow, anchor: View): PopupBinding? {
        val frame = popup.contentView as? FrameLayout ?: return null
        if (frame.childCount != 1) return null
        val list = frame.getChildAt(0) as? ListView ?: return null
        val native = popup.background as? NinePatchDrawable ?: return null
        if (frame.background !== native) return null
        if (!popup.isFocusable || list.onItemClickListener == null || list.adapter?.count !in 1..12) return null
        if (WeChatChatInsets.activityOf(anchor)?.javaClass?.name != "com.tencent.mm.ui.LauncherUI") return null
        val scene = generateSequence(anchor.parent as? View) { it.parent as? View }.take(24)
            .firstOrNull(WeChatLauncherPages::isConversationList) ?: return null
        val config = HookConfigReader.cachedSnapshot(PACKAGE)?.takeIf { it.enabled } ?: return null
        val color = popupFill(native, list) ?: return null
        return PopupBinding(frame, list, null, scene, color, config, popup.elevation, frame.elevation, native)
    }

    private fun popupFill(native: NinePatchDrawable, list: ListView): Int? {
        val patch = native.constantState?.newDrawable(list.resources) ?: return null
        val padding = Rect()
        if (!patch.getPadding(padding) || minOf(padding.left, padding.top, padding.right, padding.bottom) <= 0) return null
        // The native nine-patch bakes the shadow into its outer slices. Read
        // just the flat, opaque center from a clone and let glass draw the shadow.
        val side = maxOf(padding.left + padding.right, padding.top + padding.bottom, 48) * 3
        patch.setBounds(0, 0, side, side)
        val sample = Bitmap.createBitmap(3, 3, Bitmap.Config.ARGB_8888)
        return try {
            val start = -(side / 2 - 1).toFloat()
            val canvas = Canvas(sample)
            canvas.translate(start, start)
            patch.draw(canvas)
            val color = sample.getPixel(1, 1)
            color.takeIf { Color.alpha(it) == 255 && (0..2).all { y -> (0..2).all { x -> sample.getPixel(x, y) == it } } }
        } finally {
            sample.recycle()
        }
    }

    private fun messageScene(anchor: View): View? {
        var insideMessages = false
        for (view in generateSequence(anchor) { it.parent as? View }.take(24)) {
            if (view.javaClass.name == MESSAGE_LIST) insideMessages = true
            if (insideMessages && view.javaClass.name == CHAT_SCENE &&
                view.parent?.javaClass?.name == CHAT_SCROLL) return view
        }
        return null
    }

    private fun isActionGrid(body: LinearLayout): Boolean {
        if (body.orientation != LinearLayout.VERTICAL || body.childCount != 5) return false
        val rows = listOf(0, 2, 4).map { body.getChildAt(it) as? LinearLayout ?: return false }
        if (rows.any { it.orientation != LinearLayout.HORIZONTAL } ||
            body.getChildAt(1).javaClass != View::class.java || body.getChildAt(3).javaClass != View::class.java) return false
        return rows.filter { it.visibility == View.VISIBLE }.let { visible ->
            visible.isNotEmpty() && visible.all { row ->
                row.childCount in 1..5 && (0 until row.childCount).all { row.getChildAt(it).hasOnClickListeners() }
            }
        }
    }

    private class MessageMenuHost : Application.ActivityLifecycleCallbacks {
        var activeMenu: PopupGlass? = null
        private var started = true

        fun canShow(scene: View, viewport: Rect): Boolean =
            started && scene.isAttachedToWindow && scene.windowVisibility == View.VISIBLE &&
                scene.isShown && (!scene.isLaidOut || scene.getGlobalVisibleRect(viewport))

        override fun onActivityPreStarted(activity: Activity) {
            started = true
        }

        override fun onActivityPreStopped(activity: Activity) {
            // A non-focusable popup can survive Activity stop and redraw when
            // the task resumes. Stop its native window while we still own it.
            started = false
            activeMenu?.closeMessageMenu()
        }

        override fun onActivityPreDestroyed(activity: Activity) = onActivityPreStopped(activity)

        override fun onActivityDestroyed(activity: Activity) {
            activity.unregisterActivityLifecycleCallbacks(this)
            if (messageHosts[activity] === this) messageHosts.remove(activity)
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    }

    private fun dismissMessageWindow(popup: PopupWindow, frame: View, decor: View) {
        mainHandler.post {
            // A native popup can reuse its content in a different window.
            if (!popup.isShowing || popup.contentView !== frame || frame.parent !== decor) return@post
            runCatching { popup.dismiss() }.onFailure {
                XposedBridge.log("[OfflineGlass][WeChat] stale message menu dismiss failed: $it")
            }
            if (popup.isShowing && frame.parent === decor) {
                XposedBridge.log("[OfflineGlass][WeChat] stale message menu is still showing after dismiss")
            }
        }
    }

    private class PopupGlass(
        private val popup: PopupWindow,
        private val decor: FrameLayout,
        binding: PopupBinding,
        private val backgroundOwner: View? = null,
    ) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private val frame = binding.frame
        private val body = binding.body
        private val pointer = binding.pointer
        private val scene = binding.scene
        private val messageHost = binding.messageHost
        private var config = appearance(binding.config)
        private var checkedAt = SystemClock.uptimeMillis()
        private val glass = WeChatConversationGlassPanel(decor.context, scene, config, 44f, 50f,
            nativeSurfaceColor = binding.nativeColor, fixedBlurDp = WeChatMenuMaterial.BLUR_DP, darkHighlightColor = WeChatMenuMaterial.DARK_HIGHLIGHT)
        private var observer: ViewTreeObserver? = null
        private var sourceObserver: ViewTreeObserver? = null
        private val sourceBounds = Rect()
        private var released = false
        private val sourcePreDraw = ViewTreeObserver.OnPreDrawListener {
            if (messageHost?.canShow(scene, sourceBounds) == false) closeMessageMenu()
            true
        }
        private val bounds = Rect()
        private val pointerBounds = Rect()
        private val outlineBounds = RectF()
        private val outline = Path()
        private val materialContour = Path()
        private val pointerContour = Path()
        private val pointsUp = (pointer?.parent as? ViewGroup)?.indexOfChild(pointer) == 0
        private val nativeOutline = body.outlineProvider
        private val nativeClip = body.clipToOutline
        private val pointerAlpha = pointer?.alpha
        private val nativeWindowOutline = backgroundOwner?.outlineProvider
        private val decorClipsChildren = decor.clipChildren
        private val decorClipsPadding = decor.clipToPadding
        private val roundedBody = object : ViewOutlineProvider() {
            override fun getOutline(view: View, result: Outline) = result.setPath(outline)
        }
        private var radius = 0f
        private var tipX = Float.NaN
        private var tipDepth = 0
        private var pointerWidth = 0
        private var styled = false
        private var inkDarkSurface: Boolean? = null
        private var originalLayer = View.LAYER_TYPE_NONE

        // The glass is a sibling. Tint only the transparent action grid/list, including
        // custom-drawn glyphs and recycled rows, without modifying native drawables.
        private fun updateInk(darkSurface: Boolean?) {
            if (inkDarkSurface == darkSurface) return
            if (darkSurface == null) {
                body.setLayerType(originalLayer, null)
                if (originalLayer == View.LAYER_TYPE_HARDWARE) body.setLayerPaint(null)
            } else {
                if (inkDarkSurface == null) originalLayer = body.layerType
                val paint = android.graphics.Paint().apply {
                    colorFilter = android.graphics.PorterDuffColorFilter(
                        if (darkSurface) 0xfffafafa.toInt() else 0xff171717.toInt(),
                        android.graphics.PorterDuff.Mode.SRC_IN
                    )
                }
                if (body.layerType == View.LAYER_TYPE_HARDWARE) body.setLayerPaint(paint)
                else body.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
            }
            inkDarkSurface = darkSurface
        }
        private var continuous = false
        private var entrance: android.animation.ValueAnimator? = null
        private var restoreTransform: (() -> Unit)? = null

        // Animate the popup content and the separate glass sibling in one coordinate
        // space. Keep native layout and dismissal ownership in PopupWindow.
        private fun enterMenu() {
            val sx = decor.scaleX
            val sy = decor.scaleY
            val opacity = decor.alpha
            val explicit = decor.isPivotSet
            val px = decor.pivotX
            val py = decor.pivotY
            decor.pivotX = if (pointer != null) pointerBounds.exactCenterX() else bounds.exactCenterX()
            decor.pivotY = if (pointer == null) bounds.exactCenterY()
                else if (pointsUp) pointerBounds.top.toFloat() else pointerBounds.bottom.toFloat()
            restoreTransform = {
                decor.scaleX = sx; decor.scaleY = sy
                if (explicit) { decor.pivotX = px; decor.pivotY = py } else decor.resetPivot()
                if (!released || decor.alpha != 0f) decor.alpha = opacity
            }
            fun progress(t: Float) {
                decor.scaleX = sx * (.08f + .92f * t)
                decor.scaleY = sy * (.08f + .92f * t)
                decor.alpha = opacity * t.coerceIn(0f, 1f)
                glass.invalidate()
            }
            progress(0f)
            entrance = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = GlasmioMenuMotion.durationMs
                interpolator = GlasmioMenuMotion
                addUpdateListener { progress(it.animatedValue as Float) }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) = finishEntrance()
                })
                start()
            }
        }

        private fun finishEntrance() {
            entrance?.run { removeAllListeners(); removeAllUpdateListeners(); cancel() }
            entrance = null
            restoreTransform?.invoke()
            restoreTransform = null
        }

        fun attach() {
            decor.clipChildren = false
            decor.clipToPadding = false
            decor.addView(glass, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            decor.addOnAttachStateChangeListener(this)
            if (decor.isAttachedToWindow) onViewAttachedToWindow(decor)
            messageHost?.let { host ->
                scene.addOnAttachStateChangeListener(this)
                sourceObserver = scene.viewTreeObserver.also { it.addOnPreDrawListener(sourcePreDraw) }
                val previous = host.activeMenu
                host.activeMenu = this
                previous?.closeMessageMenu()
            }
        }

        override fun onPreDraw(): Boolean {
            if (released) return true
            // The popup can draw without scheduling another source-window frame.
            if (messageHost?.canShow(scene, sourceBounds) == false) {
                closeMessageMenu()
                return true
            }
            val now = SystemClock.uptimeMillis()
            if (now - checkedAt >= 1_000L) {
                checkedAt = now
                HookConfigReader.cachedSnapshot(PACKAGE)?.let { config = appearance(it) }
            }
            if (!config.enabled || !scene.isAttachedToWindow || !body.isShown || body.width <= 0 || body.height <= 0) {
                restoreNative()
                glass.visibility = View.INVISIBLE
                return true
            }
            bounds.set(0, 0, body.width, body.height)
            decor.offsetDescendantRectToMyCoords(body, bounds)
            if (pointer != null) {
                pointerBounds.set(0, 0, pointer.width, pointer.height)
                decor.offsetDescendantRectToMyCoords(pointer, pointerBounds)
            }
            val shortSide = minOf(bounds.width(), bounds.height())
            val nextRadius = WeChatChatConversationHeader.buttonSidePx(body.resources.displayMetrics.density, shortSide) / 2f
            val nextTipX = pointerBounds.exactCenterX() - bounds.left
            val depth = if (pointsUp) bounds.top - pointerBounds.top else pointerBounds.bottom - bounds.bottom
            val nextDepth = if (pointer == null) 0 else depth.coerceIn(0, pointerBounds.height())
            val morph = GlasmioMenuMotion.enabled(config)
            if (continuous != morph || outlineBounds.width() != body.width.toFloat() || outlineBounds.height() != body.height.toFloat() ||
                radius != nextRadius || tipX != nextTipX || tipDepth != nextDepth || pointerWidth != pointerBounds.width()) {
                radius = nextRadius
                tipX = nextTipX
                tipDepth = nextDepth
                pointerWidth = pointerBounds.width()
                outlineBounds.set(0f, 0f, body.width.toFloat(), body.height.toFloat())
                continuous = morph
                if (continuous) {
                    val density = androidx.compose.ui.unit.Density(body.resources.displayMetrics.density)
                    val shape = com.kyant.capsule.ContinuousRoundedRectangle(with(density) { radius.toDp() })
                    val result = shape.createOutline(
                        androidx.compose.ui.geometry.Size(outlineBounds.width(), outlineBounds.height()),
                        androidx.compose.ui.unit.LayoutDirection.Ltr, density)
                    val path = androidx.compose.ui.graphics.Path().apply { addOutline(result) }
                    outline.set(path.asAndroidPath())
                } else outline.setBottomBarSquircle(outlineBounds, radius, MIUIX_SMOOTHING)
                body.invalidateOutline()
                updateMaterialContour()
            }
            if (!styled) {
                WeChatChatComposerGlass.maskBackground(backgroundOwner ?: body)
                backgroundOwner?.outlineProvider = null
                body.outlineProvider = roundedBody
                body.clipToOutline = true
                pointer?.alpha = 0f
                styled = true
                if (morph) enterMenu()
            }
            glass.visibility = View.VISIBLE
            val height = bounds.height() + tipDepth
            val top = bounds.top - if (pointsUp) tipDepth else 0
            glass.update(config, bounds.left, top, bounds.width(), height, 100f * radius / minOf(bounds.width(), height))
            updateInk(if (morph) glass.isDarkGlass() else null)
            return true
        }

        private fun updateMaterialContour() {
            if (pointer == null) {
                glass.setPanelContour(outline, null, WeChatMenuMaterial.REFRACTION_DEPTH)
                return
            }
            val width = outlineBounds.width()
            val bodyTop = if (pointsUp) tipDepth.toFloat() else 0f
            materialContour.set(outline)
            materialContour.offset(0f, bodyTop)
            val flatStart = minOf(radius * (1f + 0.2f * MIUIX_SMOOTHING), width / 2f)
            val halfBase = minOf(pointerWidth / 2f, width / 2f - flatStart)
            val center = tipX.coerceIn(flatStart + halfBase, maxOf(flatStart + halfBase, width - flatStart - halfBase))
            val geometry = PanelPointer(center - halfBase, center, center + halfBase,
                if (pointsUp) -tipDepth.toFloat() else tipDepth.toFloat())
            geometry.appendTo(materialContour, pointerContour, if (pointsUp) bodyTop else outlineBounds.height())
            glass.setPanelContour(materialContour, geometry, WeChatMenuMaterial.REFRACTION_DEPTH)
        }

        private fun restoreNative() {
            if (!styled) return
            updateInk(null)
            finishEntrance()
            WeChatChatComposerGlass.restoreBackground(backgroundOwner ?: body)
            if (backgroundOwner?.outlineProvider == null) backgroundOwner?.outlineProvider = nativeWindowOutline
            if (body.outlineProvider === roundedBody) body.outlineProvider = nativeOutline
            body.clipToOutline = nativeClip
            if (pointer != null && pointer.alpha == 0f && pointerAlpha != null) pointer.alpha = pointerAlpha
            styled = false
        }

        override fun onViewAttachedToWindow(v: View) {
            if (v !== decor) return
            observer = v.viewTreeObserver.also { it.addOnPreDrawListener(this) }
        }

        override fun onViewDetachedFromWindow(v: View) {
            if (v === scene) closeMessageMenu() else release()
        }

        fun closeMessageMenu() {
            if (released) return
            // Suppress the whole stale window, including its native icons and
            // any exit animation, before the source window draws another page.
            decor.alpha = 0f
            release()
            dismissMessageWindow(popup, frame, decor)
        }

        private fun release() {
            if (released) return
            released = true
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer = null
            sourceObserver?.takeIf { it.isAlive }?.removeOnPreDrawListener(sourcePreDraw)
            sourceObserver = null
            messageHost?.let { host ->
                scene.removeOnAttachStateChangeListener(this)
                if (host.activeMenu === this) host.activeMenu = null
            }
            decor.removeOnAttachStateChangeListener(this)
            restoreNative()
            // A native dismiss may currently be dispatching this decor's detach.
            mainHandler.post {
                decor.removeView(glass)
                decor.clipChildren = decorClipsChildren
                decor.clipToPadding = decorClipsPadding
            }
        }

        private fun appearance(settings: GlassConfig): GlassConfig =
            WeChatMenuMaterial.apply(settings).copy(cornerSmoothing = MIUIX_SMOOTHING)
    }
}
