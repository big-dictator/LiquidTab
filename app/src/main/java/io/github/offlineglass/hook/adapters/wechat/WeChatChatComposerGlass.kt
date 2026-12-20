package io.github.offlineglass.hook.adapters.wechat

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.glassHostWidthPx
import io.github.offlineglass.hook.globalGlassBottomGapPx
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** Skin the native composer and let WeChat continue to own text input, panels and IME motion. */
internal object WeChatChatComposerGlass {
    private const val PACKAGE = "com.tencent.mm"
    private const val FOOTER = "com.tencent.mm.pluginsdk.ui.chat.ChatFooter"
    private const val CHAT_SCROLL = "com.tencent.mm.pluginsdk.ui.chat.ChattingScrollLayout"
    private const val CHAT_CONTENT = "com.tencent.mm.pluginsdk.ui.chat.ChattingContent"
    private const val CHAT_LAYOUT = "com.tencent.mm.pluginsdk.ui.chat.ChattingUILayout"
    private const val MESSAGE_LIST = "com.tencent.mm.ui.chatting.view.MMChattingListView"
    private const val SPEECH_BACKDROP_HOST = "com.tencent.mm.ui.widget.RoundedCornerFrameLayout"
    private val observed = WeakHashMap<View, java.lang.ref.WeakReference<Composer>>()
    private var liveType: Class<*>? = null
    private var bindFooter: ((FrameLayout) -> Unit)? = null

    fun bindExisting(view: View) {
        if (view !is FrameLayout || observed.containsKey(view) || !WeChatChatInsets.hasType(view, FOOTER)) return
        if (liveType !== view.javaClass) {
            bindFooter = resolveFooter(view.javaClass)
            liveType = view.javaClass
        }
        bindFooter?.invoke(view)
    }

    private val masked = WeakHashMap<View, NativeBackground>()
    private val mainHandler = Handler(Looper.getMainLooper())

    private class NativeBackground(var drawable: Drawable?)

    // Keep layout padding and intrinsic dimensions from the original drawable.
    private class UnpaintedBackground(drawable: Drawable) : DrawableWrapper(drawable) {
        override fun draw(canvas: Canvas) = Unit
        @Suppress("DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSPARENT
    }

    fun maskBackground(view: View) {
        if (masked.containsKey(view)) return
        val background = view.background
        masked[view] = NativeBackground(background)
        if (background != null) view.background = UnpaintedBackground(background)
    }

    fun refreshBackgroundMask(view: View) {
        val background = view.background
        if (background is UnpaintedBackground) return
        if (background == null && masked.containsKey(view) && masked[view]?.drawable == null) return
        masked.remove(view)
        maskBackground(view)
    }

    fun nativeBackground(view: View): Drawable? = masked[view]?.drawable ?: view.background

    fun restoreBackground(view: View) {
        val native = masked.remove(view) ?: return
        if (view.background is UnpaintedBackground) view.background = native.drawable
    }

    private fun resolveFooter(type: Class<out FrameLayout>): (FrameLayout) -> Unit {
        val editor = type.getMethod("getToSendEt")
        val voice = type.getMethod("getVoiceRcdBtn")
        val panel = type.getMethod("getPanel")
        val panelType = type.getMethod("getPanelType")
        val quoteHeight = runCatching { type.getMethod("getQuoteHeight") }.getOrNull()
            ?.takeIf { it.returnType == Int::class.javaPrimitiveType }
        val appPanel = runCatching { type.getMethod("getAppPanel") }.getOrNull()
        val speech = runCatching { type.getMethod("getV2TBtnLayout") }.getOrNull()
        check(View::class.java.isAssignableFrom(voice.returnType) &&
            View::class.java.isAssignableFrom(panel.returnType) && panelType.returnType == Int::class.javaPrimitiveType)
        return { footer ->
            val observer = Composer(footer, editor, voice, panel, panelType, speech, appPanel, quoteHeight)
            observed[footer] = java.lang.ref.WeakReference(observer)
            footer.addOnAttachStateChangeListener(observer)
            footer.addOnLayoutChangeListener(observer)
            if (footer.isAttachedToWindow) observer.onViewAttachedToWindow(footer)
        }
    }

    fun install(loader: ClassLoader) {
        val type = WeChatUiHooks.findClass(FOOTER, loader).asSubclass(FrameLayout::class.java)
        val observe = resolveFooter(type)
        val dispatch = runCatching { type.getDeclaredMethod("dispatchTouchEvent", android.view.MotionEvent::class.java) }.getOrNull()
        if (dispatch != null && dispatch.returnType == Boolean::class.javaPrimitiveType) {
            WeChatUiHooks.hookMethod(dispatch, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val owner = observed[param.thisObject as? View ?: return]?.get() ?: return
                    if (owner.menuTouch(param.args[0] as? android.view.MotionEvent ?: return)) param.setResult(true)
                }
            })
        } else android.util.Log.w("LiquidTabWeChat", "Chat footer touch contract unavailable")
        WeChatUiHooks.hookAllMethods(View::class.java, "setBackgroundDrawable", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val state = masked[param.thisObject] ?: return
                val drawable = param.args[0] as? Drawable
                if (drawable is UnpaintedBackground) return
                state.drawable = drawable
                param.args[0] = drawable?.let(::UnpaintedBackground)
            }
        })
        WeChatUiHooks.hookAllConstructors(type, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val footer = param.thisObject as? FrameLayout ?: return
                if (!observed.containsKey(footer)) observe(footer)
            }
        })
    }

    private class Binding(
        val editor: View,
        val voice: View,
        val center: View,
        val row: LinearLayout,
        val panel: View,
        val scene: View,
        val feed: Feed?,
        val controls: ComposerControls,
        val surfaces: List<View>,
    ) {
        var attachment: WeChatChatAttachmentCard? = null
        var compactHeight = 0
        val parent = row.parent as ViewGroup
        val originalParams = LinearLayout.LayoutParams(row.layoutParams as LinearLayout.LayoutParams)
        val header = feed?.let { WeChatChatConversationHeader(scene) }

        fun valid(footer: View): Boolean = row.parent === parent && descendant(row, footer) &&
            descendant(editor, center) && descendant(voice, center) && descendant(panel, footer) &&
            scene.isAttachedToWindow && feed?.hasViewport() != false && controls.valid(row)
    }

    private class Composer(
        private val footer: FrameLayout,
        private val editor: Method,
        private val voice: Method,
        private val panel: Method,
        private val panelType: Method,
        private val speech: Method?,
        private val appPanel: Method?,
        private val quoteHeightGetter: Method?,
    ) : View.OnAttachStateChangeListener, View.OnLayoutChangeListener, ViewTreeObserver.OnPreDrawListener {
        private var observer: ViewTreeObserver? = null
        private var activity: Activity? = null
        private var binding: Binding? = null
        private var layer: WeChatConversationGlassPanel? = null
        private var imeGate: WeChatComposerIme? = null
        private var config: GlassConfig? = null
        private var nextConfig = 0L
        private var nextDiscovery = 0L
        private var nextAttachmentDiscovery = 0L
        private var movedBy = 0
        private var appliedWidth: Int? = null
        private var originalFooterClip: Boolean? = null
        private var originalParentClip: Boolean? = null
        private val rowBounds = Rect()
        private val centerBounds = Rect()
        private val rootLocation = IntArray(2)
        private val footerLocation = IntArray(2)
        private val visibleWindow = Rect()
        private var windowBottom = 0
        private var windowHeight = 0
        private var windowTop = Int.MIN_VALUE
        private var windowInsets: WindowInsets? = null

        override fun onViewAttachedToWindow(v: View) {
            activity = WeChatChatInsets.activityOf(footer)
            observer = footer.viewTreeObserver.also { it.addOnPreDrawListener(this) }
        }

        override fun onViewDetachedFromWindow(v: View) {
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer = null
            activity = null
            // release() removes glass children and restores window chrome.
            // Run it after Android finishes detaching the native hierarchy.
            mainHandler.post { if (!footer.isAttachedToWindow) release() }
        }

        override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
            // The parent just laid the footer out at its native position.
            movedBy = 0
        }

        override fun onPreDraw(): Boolean {
            // A closing activity can still draw an exit frame. Keep its glass
            // in place and let the posted detach cleanup release the binding.
            if (activity?.let { it.isFinishing || it.isDestroyed } == true) return true
            val now = SystemClock.uptimeMillis()
            if (now >= nextConfig) {
                config = HookConfigReader.cachedSnapshot(PACKAGE) ?: config
                nextConfig = now + 1_000L
            }
            val settings = config
            if (settings?.enabled != true) {
                release()
                return true
            }
            if (!footer.isShown) {
                menu.dismiss()
                binding?.attachment?.hide()
                layer?.visibility = View.INVISIBLE
                moveFooter(0)
                binding?.header?.release()
                binding?.feed?.setGestureEdge(false)
                binding?.feed?.update(0)
                binding?.feed?.wallpaper?.restoreNative()
                return true
            }
            val active = binding?.takeIf { it.valid(footer) } ?: run {
                if (now < nextDiscovery) return true
                nextDiscovery = now + 300L
                release()
                discover()?.also { binding = it } ?: return true
            }
            if (!settings.wechatRebuildMenu || !active.row.isShown || active.controls.sending) menu.dismiss()
            else menu.validate(active.controls.plus)
            if (!active.row.isShown || active.row.height <= 0 || active.center.height <= 0) {
                active.attachment?.hide()
                layer?.visibility = View.INVISIBLE
                moveFooter(0)
                active.header?.release()
                active.feed?.setGestureEdge(false)
                active.feed?.update(0)
                active.feed?.wallpaper?.restoreNative()
                return true
            }
            val root = footer.rootView
            val density = footer.resources.displayMetrics.density
            if (root.width <= 0 || active.parent.width <= 0) return true
            val width = glassHostWidthPx(root, 5, settings, density).coerceAtMost(active.parent.width)
            val margin = (active.parent.width - width) / 2
            val lp = active.row.layoutParams as? LinearLayout.LayoutParams ?: return true
            if (lp.width != width || lp.marginStart != margin || lp.marginEnd != margin) {
                lp.width = width
                lp.marginStart = margin
                lp.marginEnd = margin
                active.row.layoutParams = lp
                appliedWidth = width
                return true
            }
            if (active.row.width != width) return true
            if (active.attachment?.bound == false) {
                active.attachment?.clear()
                active.attachment = null
                nextAttachmentDiscovery = 0L
            }
            if (active.attachment == null && active.panel.isShown && now >= nextAttachmentDiscovery) {
                nextAttachmentDiscovery = now + 300L
                active.attachment = WeChatChatAttachmentCard.bind(active.panel, appPanel?.invoke(footer) as? View)
            }
            rowBounds.set(0, 0, active.row.width, active.row.height)
            centerBounds.set(0, 0, active.center.width, active.center.height)
            footer.offsetDescendantRectToMyCoords(active.row, rowBounds)
            footer.offsetDescendantRectToMyCoords(active.center, centerBounds)
            val height = rowBounds.height()
            val y = centerBounds.centerY() - height / 2
            // ChatFooter gives the voice button and editor the same native
            // minimum. Use it plus the row's outer spacing even when opening
            // a chat whose saved draft is already taller than one line.
            val singleLineInput = (active.voice as? TextView)?.minHeight?.takeIf { it > 0 }
            // Never learn the single-line inset from a paste traversal. Row and
            // editor can be measured at different stages of the native resize.
            if ((active.editor as? TextView)?.lineCount == 1 && active.editor.isShown &&
                singleLineInput != null && centerBounds.height() <= singleLineInput && height > 0) {
                active.compactHeight = height
            }
            val singleLineRow = if (active.compactHeight > 0) active.compactHeight else if (singleLineInput != null) {
                singleLineInput + (height - centerBounds.height()).coerceAtLeast(0)
            } else (48f * density).toInt()
            val cornerRadius = minOf(singleLineRow, width, height) / 2f
            val cornerPercent = 100f * cornerRadius / minOf(width, height)
            val attachment = active.attachment
            val visibleAttachment = attachment?.takeIf { it.visible }
            val resting = visibleAttachment == null && usesRestingPosition(root, height)
            val quoteHeight = if (visibleAttachment == null) {
                (runCatching { quoteHeightGetter?.invoke(footer) as? Int }.getOrNull() ?: 0).coerceAtLeast(0)
            } else 0
            val insets = root.rootWindowInsets
            val ime = WindowInsets.Type.ime()
            val imeVisible = insets != null && (insets.isVisible(ime) || insets.getInsets(ime).bottom > 0)
            val systemButtons = insets?.getInsetsIgnoringVisibility(WindowInsets.Type.tappableElement())?.bottom ?: 0
            // The classic spacing preference only changes the control gap.
            // Actual system buttons and the IME own their respective areas.
            val gestureEdgeEnabled = systemButtons == 0
            val attachmentAtGestureEdge = visibleAttachment != null && !imeVisible && gestureEdgeEnabled
            active.feed?.setGestureEdge(gestureEdgeEnabled)
            if (visibleAttachment == null) attachment?.hide()
            val offset = if (resting || visibleAttachment != null || quoteHeight > 0) {
                val bottom = screenBottom(root, insets)
                val room = offsetToRestingPosition(root, y + height, bottom, insets, settings)
                if (visibleAttachment != null) {
                    val shift = visibleAttachment.update(
                        footer, y + height, width, (root.width - width) / 2,
                        bottom, movedBy, cornerRadius, settings.cornerSmoothing,
                    )
                    // AppPanel is still visible while it fades out. WeChat can
                    // already be moving the footer down during those frames.
                    minOf(shift, room)
                } else {
                    // Don't chase an offscreen native layout during a window transition.
                    val restingShift = if (resting && abs(room) <= height) room else 0
                    // The native quote sits below the glass row. Reserve its space as
                    // the footer approaches the bottom, even while the IME is closing.
                    if (quoteHeight > 0) minOf(restingShift, room - quoteHeight) else restingShift
                }
            } else 0
            moveFooter(offset)
            val material = layer ?: mount(active, settings, height, density, cornerPercent)
            material.visibility = View.VISIBLE
            material.update(settings, rowBounds.left, y, width, height, cornerPercent)
            val typing = active.editor.isShown && imeVisible
            val gate = if (settings.glassmioEnabled) {
                imeGate ?: WeChatComposerIme(material).also { imeGate = it }
            } else {
                imeGate?.dispose()
                imeGate = null
                null
            }
            val expanded = active.controls.sending || height > singleLineRow + density || quoteHeight > 0
            val moving = gate?.moving(imeVisible, insets?.getInsets(ime)?.bottom ?: 0) == true
            material.updateComposerShape(settings.glassmioEnabled, typing || expanded,
                cornerRadius, continuousInput = true, hold = moving,
                opening = if (active.editor.isShown && !expanded) gate?.openingProgress ?: -1f else -1f)
            active.controls.alignSmile(active.row, material.composerSeparation)
            val menuGlass = visibleAttachment?.updateGlass(footer, active.scene, settings, cornerRadius) == true
            material.updateCompanionShadow(attachment?.shadowBounds, cornerRadius,
                settings.cornerSmoothing, if (menuGlass) 0f else attachment?.shadowOpacity ?: 0f)
            active.controls.align(footer, rowBounds.left, y, rowBounds.right, y + height, cornerRadius)
            val scroll = footer.parent as? View
            val nativeSceneTop = active.feed?.nativeTop() ?: active.scene.top
            val topExtension = active.header?.update(settings, width, nativeSceneTop) ?: 0
            val extension = if (scroll != null && active.scene.parent === scroll) {
                // ChattingScrollLayout translates the footer for panels and the IME.
                // Compare drawn edges in its coordinate space before measuring the scene.
                val viewportBottom = nativeSceneTop + active.scene.translationY + active.scene.measuredHeight
                val glassBottom = footer.y + y + height
                val cardBottom = if (menuGlass) {
                    footer.y + visibleAttachment.shadowBounds.bottom
                } else glassBottom
                // A moving panel must not extend the sampling area past the chat window.
                val scrollBottom = scroll.height.toFloat()
                val sampleBottom = if (resting || attachmentAtGestureEdge) scrollBottom
                    else minOf(cardBottom, scrollBottom)
                val maxExtension = if (menuGlass || attachmentAtGestureEdge) scroll.height else height * 3
                (sampleBottom - viewportBottom).roundToInt().coerceIn(0, maxExtension)
            } else 0
            val restingFooter = if (resting && !imeVisible) footer else null
            active.feed?.update(extension, topExtension, imeVisible, restingFooter, y,
                reachBottom = !imeVisible && gestureEdgeEnabled && (resting || attachmentAtGestureEdge))
            active.feed?.wallpaper?.let { wallpaper ->
                wallpaper.update(resting, imeVisible, if (imeVisible) screenBottom(root, insets) else 0)
            }
            return true
        }

        private fun usesRestingPosition(root: View, height: Int): Boolean {
            // The native footer already animates with the IME and app panels.
            if ((panelType.invoke(footer) as? Int ?: 0) != 0) return false
            if (Build.VERSION.SDK_INT >= 30) return root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) != true
            root.getLocationOnScreen(rootLocation)
            root.getWindowVisibleDisplayFrame(visibleWindow)
            return rootLocation[1] + root.height - visibleWindow.bottom <= height
        }

        private fun offsetToRestingPosition(
            root: View, localBottom: Int, screenBottom: Int, insets: WindowInsets?, settings: GlassConfig,
        ): Int {
            footer.getLocationOnScreen(footerLocation)
            val referenceGap = globalGlassBottomGapPx(root)
            val systemButtons = if (Build.VERSION.SDK_INT >= 30) {
                insets?.getInsets(WindowInsets.Type.tappableElement())?.bottom ?: 0
            } else 0
            val gap = maxOf(referenceGap * if (settings.classicNavigation) 2 else 1, systemButtons)
            val nativeBottom = footerLocation[1] - movedBy + localBottom
            return screenBottom - gap - nativeBottom
        }

        private fun screenBottom(root: View, insets: WindowInsets?): Int {
            root.getLocationOnScreen(rootLocation)
            val rootBottom = rootLocation[1] + root.height
            if (Build.VERSION.SDK_INT < 30) return rootBottom
            if (windowHeight != root.height || windowTop != rootLocation[1] || windowInsets !== insets) {
                windowHeight = root.height
                windowTop = rootLocation[1]
                windowInsets = insets
                // Window metrics include the navigation area even on devices
                // whose native decor layout already stops above that area.
                val metrics = footer.context.getSystemService(WindowManager::class.java)?.currentWindowMetrics
                windowBottom = metrics?.bounds?.bottom?.coerceAtLeast(rootBottom) ?: rootBottom
            }
            return windowBottom
        }

        private fun moveFooter(offset: Int) {
            if (movedBy == offset) return
            footer.offsetTopAndBottom(offset - movedBy)
            movedBy = offset
        }

        private fun mount(active: Binding, settings: GlassConfig, height: Int, density: Float, cornerPercent: Float): WeChatConversationGlassPanel {
            active.surfaces.forEach(WeChatChatComposerGlass::maskBackground)
            originalFooterClip = footer.clipChildren
            footer.clipChildren = false
            val footerParent = footer.parent as ViewGroup
            originalParentClip = footerParent.clipChildren
            footerParent.clipChildren = false
            return WeChatConversationGlassPanel(
                footer.context, active.scene, settings, height / density, cornerPercent,
                companionShadowEnabled = appPanel != null,
            ).also {
                layer = it
                footer.addView(it, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }

        private val menu = WeChatAttachmentList()
        fun menuTouch(event: android.view.MotionEvent): Boolean {
            val active = binding ?: return false
            val settings = config ?: return false
            if (!settings.enabled || !settings.wechatRebuildMenu || active.controls.sending) return false
            return menu.touch(event, active.controls.plus, active.scene, settings) {
                val panel = appPanel?.invoke(footer) as? View ?: return@touch null
                WeChatChatAttachmentCard.bind(active.panel, panel)?.listPager()
            }
        }

        private fun release() {
            menu.dismiss()
            val active = binding ?: return
            moveFooter(0)
            active.header?.release()
            active.feed?.setGestureEdge(false)
            active.feed?.update(0)
            active.feed?.wallpaper?.restoreNative()
            active.controls.restore()
            active.attachment?.clear()
            imeGate?.dispose()
            imeGate = null
            layer?.let(footer::removeView)
            layer = null
            originalFooterClip?.let { if (!footer.clipChildren) footer.clipChildren = it }
            (active.scene.parent as? ViewGroup)?.let { parent ->
                originalParentClip?.let { if (!parent.clipChildren) parent.clipChildren = it }
            }
            originalFooterClip = null
            originalParentClip = null
            active.surfaces.forEach(WeChatChatComposerGlass::restoreBackground)
            if (appliedWidth != null && active.row.layoutParams?.width == appliedWidth) {
                active.row.layoutParams = active.originalParams
            }
            appliedWidth = null
            binding = null
        }

        private fun discover(): Binding? {
            val scroll = footer.parent as? ViewGroup ?: return null
            if (scroll.javaClass.name != CHAT_SCROLL) return null
            val scene = (0 until scroll.childCount).map(scroll::getChildAt).singleOrNull { it.javaClass.name == CHAT_CONTENT }
                ?: return null
            val editorView = editor.invoke(footer) as? View ?: return null
            val voiceView = voice.invoke(footer) as? View ?: return null
            val bottomPanel = panel.invoke(footer) as? View ?: return null
            if (!descendant(bottomPanel, footer)) return null
            val row = generateSequence(editorView.parent as? View) { it.parent as? View }
                .takeWhile { it !== footer }.take(14).filterIsInstance<LinearLayout>().firstOrNull { candidate ->
                    val center = branch(editorView, candidate) ?: return@firstOrNull false
                    candidate.orientation == LinearLayout.HORIZONTAL && candidate.layoutParams is LinearLayout.LayoutParams &&
                        descendant(voiceView, center) && candidate.childCount in 3..8 &&
                        (0 until candidate.childCount).map(candidate::getChildAt).count { it !== center && containsAction(it) } >= 2
                } ?: return null
            val center = branch(editorView, row) ?: return null
            if (descendant(bottomPanel, row)) return null
            // Only the verified backgrounds on the composer and its hosts.
            // The emoji/add panels and the action artwork remain native.
            val surfaces = LinkedHashSet<View>()
            surfaces += generateSequence(editorView) { it.parent as? View }.takeWhile { it !== footer }
            surfaces += voiceView
            surfaces += footer
            val speechButton = speech?.invoke(footer) as? ViewGroup
            if (speechButton != null && descendant(speechButton, center)) {
                val rounded = (0 until speechButton.childCount).map(speechButton::getChildAt)
                    .filterIsInstance<ViewGroup>().singleOrNull { it.javaClass.name == SPEECH_BACKDROP_HOST }
                val backdrop = rounded?.let { host ->
                    (0 until host.childCount).map(host::getChildAt).singleOrNull {
                        it.javaClass == View::class.java && !it.isClickable && it.background != null
                    }
                }
                backdrop?.let(surfaces::add)
            }
            return Binding(editorView, voiceView, center, row, bottomPanel, scene, Feed.bind(scene),
                ComposerControls.bind(row, center), surfaces.toList()).also {
                it.attachment = WeChatChatAttachmentCard.bind(bottomPanel, appPanel?.invoke(footer) as? View)
            }
        }
    }

    private class ComposerControls(expand: View?, sendButton: Button?, smileSlot: View?) {
        private val smile = smileSlot?.let(::PositionedControl)
        fun alignSmile(row: ViewGroup, separation: Float) {
            val slot = smile ?: return
            if (separation <= 0f || !slot.view.isShown || slot.view.parent !== row) {
                slot.restore()
                return
            }
            val center = row.width - (1.5f + io.github.offlineglass.hook.glasmio.GlasmioContactRow.GAP_RATIO) * row.height
            val x = slot.view.left + (center - slot.view.width * .5f - slot.view.left) * separation
            slot.move(row, nativeBounds, x, slot.view.top.toFloat())
        }
        private val expand = expand?.let(::PositionedControl)
        val plus = (sendButton?.parent as? RelativeLayout)?.let { slot ->
            (0 until slot.childCount).map(slot::getChildAt).filterIsInstance<ImageButton>()
                .singleOrNull { it.hasOnClickListeners() }
        }
        private val send = sendButton?.let(::PositionedControl)
        val sending get() = send?.view?.isShown == true
        private val nativeBounds = Rect()
        private var sendBackground: SendBackground? = null

        fun valid(row: View): Boolean = expand?.let { descendant(it.view, row) } != false &&
            smile?.let { it.view.parent === row } != false &&
            plus?.let { it.parent === send?.view?.parent && descendant(it, row) } != false &&
            send?.let { descendant(it.view, row) } != false

        fun align(footer: ViewGroup, left: Int, top: Int, right: Int, bottom: Int, radius: Float) {
            expand?.let { control ->
                val button = control.view
                if (button.isShown && button.width > 0 && button.height > 0) {
                    control.move(footer, nativeBounds, left + radius - button.width / 2f,
                        top + radius - button.height / 2f)
                }
            }
            send?.let { control ->
                val button = control.view
                if (button.isShown && button.width > 0 && button.height > 0) {
                    val innerRadius = minOf(radius, minOf(button.width, button.height) / 2f)
                    val inset = radius - innerRadius
                    control.move(footer, nativeBounds, right - inset - button.width, bottom - inset - button.height)
                    val background = sendBackground?.takeIf { button.background === it }
                        ?: SendBackground(button.background).also { rounded ->
                            sendBackground = rounded
                            button.background = rounded
                        }
                    background.setRadius(innerRadius)
                }
            }
        }

        fun restore() {
            smile?.restore()
            expand?.restore()
            send?.let { control ->
                control.restore()
                sendBackground?.let { if (control.view.background === it) control.view.background = it.original }
            }
            sendBackground = null
        }

        companion object {
            fun bind(row: LinearLayout, center: View): ComposerControls {
                val centerIndex = row.indexOfChild(center)
                // The expand affordance is the only clickable square holding a
                // single accessible image beside the voice-toggle branch.
                val expand = (0 until centerIndex).asSequence().mapNotNull { row.getChildAt(it) as? RelativeLayout }
                    .flatMap { side -> (0 until side.childCount).asSequence().map(side::getChildAt) }
                    .filterIsInstance<FrameLayout>().filter { frame ->
                        val params = frame.layoutParams as? RelativeLayout.LayoutParams ?: return@filter false
                        val icon = frame.getChildAt(0) as? ImageView ?: return@filter false
                        frame.childCount == 1 && frame.hasOnClickListeners() && !icon.contentDescription.isNullOrEmpty() &&
                            params.width > 0 && params.width == params.height && params.getRule(RelativeLayout.ALIGN_PARENT_TOP) != 0
                    }.toList().singleOrNull()
                // WeChat switches between the attachment icon and the text
                // Send button in the same native container.
                val send = (centerIndex + 1 until row.childCount).asSequence().map(row::getChildAt)
                    .filterIsInstance<LinearLayout>()
                    .flatMap { side -> (0 until side.childCount).asSequence().map(side::getChildAt) }
                    .filterIsInstance<RelativeLayout>()
                    .mapNotNull { slot ->
                        val children = (0 until slot.childCount).map(slot::getChildAt)
                        if (children.none { it is ImageButton && it.hasOnClickListeners() }) return@mapNotNull null
                        children.filterIsInstance<Button>()
                            .singleOrNull { it.hasOnClickListeners() && !it.text.isNullOrEmpty() }
                    }.toList().singleOrNull()
                // Move the entire emoji slot so its child is never clipped by
                // the slot bounds and its touch target travels with the glyph.
                val smile = (centerIndex + 1 until row.childCount).asSequence().map(row::getChildAt)
                    .filterIsInstance<RelativeLayout>().singleOrNull { slot ->
                        (0 until slot.childCount).map(slot::getChildAt)
                            .singleOrNull { it is ImageButton && it.hasOnClickListeners() } != null &&
                            (0 until slot.childCount).none { slot.getChildAt(it) is Button }
                    }
                return ComposerControls(expand, send, smile)
            }
        }
    }

    private class PositionedControl(val view: View) {
        private var nativeX = view.translationX
        private var nativeY = view.translationY
        private var appliedX = nativeX
        private var appliedY = nativeY

        fun move(owner: ViewGroup, bounds: Rect, x: Float, y: Float) {
            if (view.translationX != appliedX) nativeX = view.translationX
            if (view.translationY != appliedY) nativeY = view.translationY
            bounds.set(0, 0, view.width, view.height)
            owner.offsetDescendantRectToMyCoords(view, bounds)
            appliedX = x - bounds.left
            appliedY = y - bounds.top
            if (view.translationX != appliedX) view.translationX = appliedX
            if (view.translationY != appliedY) view.translationY = appliedY
        }

        fun restore() {
            if (view.translationX == appliedX) view.translationX = nativeX
            if (view.translationY == appliedY) view.translationY = nativeY
        }
    }

    private class SendBackground(val original: Drawable?) : DrawableWrapper(original) {
        private val fill = GradientDrawable().apply {
            color = ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_pressed), intArrayOf()),
                intArrayOf(0x6607C160, 0xFF05A653.toInt(), 0xFF07C160.toInt()),
            )
        }

        fun setRadius(radius: Float) {
            if (fill.cornerRadius == radius) return
            fill.cornerRadius = radius
            invalidateSelf()
        }

        override fun draw(canvas: Canvas) {
            fill.bounds = bounds
            fill.state = state
            fill.draw(canvas)
        }

        override fun isStateful(): Boolean = true

        override fun onStateChange(state: IntArray): Boolean {
            super.onStateChange(state)
            invalidateSelf()
            return true
        }

        @Suppress("DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private class Feed(
        private val scene: FrameLayout,
        private val chat: View,
        private val drawingParents: List<ViewGroup>,
        private val messageRange: WeChatMessageDrawRange?,
        val wallpaper: WeChatChatWallpaper?,
        private val wallpaperBounds: DrawBounds?,
    ) {
        private val openedClips = ArrayList<ViewGroup>()
        private var drawingOutside = false
        private val tail = TailClearance.bind(drawingParents.first())
        private val drawEdge = WeChatChatDrawEdge(scene, drawingParents.first())

        fun hasViewport(): Boolean = drawingParents.first().isAttachedToWindow

        fun setGestureEdge(active: Boolean) = WeChatChatInsets.setGestureFeed(chat, active)

        fun nativeTop(): Int {
            val scroll = scene.parent as? ViewGroup
            val params = scene.layoutParams as? LinearLayout.LayoutParams
            if (scroll?.getChildAt(0) === scene && params != null) return scroll.paddingTop + params.topMargin
            return scene.top
        }

        fun update(extension: Int, topExtension: Int = 0, imeVisible: Boolean = false,
                   restingFooter: View? = null, glassTop: Int = 0, reachBottom: Boolean = false) {
            tail?.update(restingFooter, glassTop)
            drawEdge.update(extension, reachBottom)
            messageRange?.update(drawEdge.messages, topExtension)
            // Native IME scrolling reads the recycler's raw height as well as
            // child coordinates. Let already laid-out rows draw past the edge.
            val overflow = topExtension > 0 || drawEdge.messages > 0 || drawEdge.wallpaper > 0
            if (drawingOutside != overflow) {
                drawingOutside = overflow
                if (overflow) {
                    for (parent in drawingParents) if (parent.clipChildren) {
                        openedClips.add(parent)
                        parent.clipChildren = false
                    }
                } else {
                    for (parent in openedClips) parent.clipChildren = true
                    openedClips.clear()
                }
            }
            if (!imeVisible) wallpaperBounds?.update(topExtension, drawEdge.wallpaper)
        }

        companion object {
            fun bind(scene: View): Feed? {
                val frame = scene as? FrameLayout ?: return null
                val lp = scene.layoutParams as? LinearLayout.LayoutParams ?: return null
                if (lp.height != 0 || lp.weight <= 0f) return null
                val pending = ArrayDeque<View>()
                pending += scene
                var list: View? = null
                var visited = 0
                while (pending.isNotEmpty() && visited++ < 96) {
                    val child = pending.removeFirst()
                    if (child.javaClass.name == MESSAGE_LIST) {
                        if (list != null) return null
                        list = child
                    } else if (child is ViewGroup) {
                        for (i in 0 until child.childCount) pending += child.getChildAt(i)
                    }
                }
                val owner = list ?: return null
                val viewport = runCatching { owner.javaClass.getMethod("getListView").invoke(owner) as? ViewGroup }
                    .getOrNull() ?: return null
                if (!descendant(viewport, owner)) return null
                val parents = generateSequence(viewport) { it.parent as? ViewGroup }
                    .takeWhile { it !== frame }.toList() + frame
                val chat = generateSequence(scene.parent as? View) { it.parent as? View }
                    .take(12).firstOrNull { it.javaClass.name == CHAT_LAYOUT } ?: return null
                val wallpaper = WeChatChatWallpaper.bind(scene)
                return Feed(frame, chat, parents, WeChatMessageDrawRange.bind(viewport),
                    wallpaper, DrawBounds.bind(wallpaper?.host))
            }
        }
    }

    /** Account for the floating composer's overlap only within the final stretch of messages. */
    private class TailClearance(
        private val viewport: ViewGroup,
        private val getCount: Method,
        private val getManager: Method,
        private val getPosition: Method,
    ) {
        private val location = IntArray(2)
        private var lift = 0
        private var lastTranslation = 0f

        fun update(footer: View?, glassTop: Int) {
            val current = viewport.translationY
            // A native writer may have replaced our transform since the previous draw.
            val ownedLift = if (current == lastTranslation) lift else 0
            val last = viewport.getChildAt(viewport.childCount - 1)
            val nextLift = if (footer == null || last == null) 0 else {
                footer.getLocationInWindow(location)
                val glassY = location[1] + glassTop
                viewport.getLocationInWindow(location)
                val overlap = location[1] + ownedLift + viewport.height - glassY
                if (overlap <= 0 || !isTail(last)) 0 else {
                    // Native bottom padding is the gap WeChat normally leaves below a bubble.
                    val fromEnd = last.bottom - (viewport.height - viewport.paddingBottom)
                    (overlap - abs(fromEnd)).coerceAtLeast(0)
                }
            }
            val target = current + (ownedLift - nextLift)
            if (current != target) viewport.translationY = target
            lift = nextLift
            lastTranslation = target
        }

        private fun isTail(child: View): Boolean {
            val count = getCount.invoke(viewport) as Int
            val manager = getManager.invoke(viewport) ?: return false
            return count > 0 && getPosition.invoke(manager, child) == count - 1
        }

        companion object {
            fun bind(viewport: ViewGroup): TailClearance? = runCatching {
                val manager = viewport.javaClass.getMethod("getLayoutManager")
                val count = viewport.javaClass.getMethod("getCount")
                val position = manager.returnType.getMethod("getPosition", View::class.java)
                check(count.returnType == Int::class.javaPrimitiveType && position.returnType == count.returnType)
                TailClearance(viewport, count, manager, position)
            }.getOrNull()
        }
    }

    private class DrawBounds(private val view: View, params: FrameLayout.LayoutParams) {
        private var nativeTop = params.topMargin
        private var nativeBottom = params.bottomMargin
        private var appliedTop = params.topMargin
        private var appliedBottom = params.bottomMargin

        fun update(top: Int, bottom: Int) {
            val params = view.layoutParams as? FrameLayout.LayoutParams ?: return
            if (params.topMargin != appliedTop) nativeTop = params.topMargin
            if (params.bottomMargin != appliedBottom) nativeBottom = params.bottomMargin
            val targetTop = nativeTop - top
            val targetBottom = nativeBottom - bottom
            appliedTop = targetTop
            appliedBottom = targetBottom
            if (params.topMargin == targetTop && params.bottomMargin == targetBottom) return
            params.topMargin = targetTop
            params.bottomMargin = targetBottom
            view.layoutParams = params
        }

        companion object {
            fun bind(view: View?): DrawBounds? {
                val params = view?.layoutParams as? FrameLayout.LayoutParams ?: return null
                if (params.height != ViewGroup.LayoutParams.MATCH_PARENT) return null
                val gravity = params.gravity and Gravity.VERTICAL_GRAVITY_MASK
                if (params.gravity != -1 && gravity != Gravity.NO_GRAVITY && gravity != Gravity.TOP) return null
                return DrawBounds(view, params)
            }
        }
    }

    private fun descendant(view: View, ancestor: View): Boolean = view === ancestor || branch(view, ancestor) != null

    private fun branch(view: View, ancestor: View): View? {
        var node = view
        repeat(16) {
            val parent = node.parent as? View ?: return null
            if (parent === ancestor) return node
            node = parent
        }
        return null
    }

    private fun containsAction(view: View): Boolean {
        val pending = ArrayDeque<View>()
        pending += view
        repeat(24) {
            val candidate = pending.removeFirstOrNull() ?: return false
            if (candidate is ImageButton && candidate.hasOnClickListeners()) return true
            if (candidate is ViewGroup) for (index in 0 until candidate.childCount) pending += candidate.getChildAt(index)
        }
        return false
    }
}
