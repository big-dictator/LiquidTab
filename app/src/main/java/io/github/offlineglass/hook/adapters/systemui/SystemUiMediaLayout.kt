package io.github.offlineglass.hook.adapters.systemui

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.util.WeakHashMap
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/** Edit the notification player's normal ConstraintSets where Xiaomi loads them. */
internal object SystemUiMediaLayout {
    private var api: Contract? = null
    private val controllers = WeakHashMap<Any, Boolean>()
    private val headers = WeakHashMap<Any, WeakReference<SystemUiMediaHeaderEdges>>()

    private class Contract(controller: Class<*>, loader: ClassLoader) {
        val load = controller.getMethod("loadLayout")
        val context = controller.getField("context")
        val holder = controller.getField("mediaViewHolder")
        val player = holder.type.getField("player")
        val albumView = holder.type.getField("albumView")
        val normal = controller.getField("normalLayout")
        val normalAlbum = controller.getField("normalAlbumLayout")
        private val set = normal.type
        private val int = Integer.TYPE
        private val constraint = set.getMethod("getConstraint", int)
        private val layout = constraint.returnType.getField("layout")
        val tiny = Class.forName("com.miui.utils.configs.MiuiConfigs", false, loader)
            .getMethod("isFlipTinyScreen", Context::class.java)
        val applyParams = set.getMethod("applyToLayoutParams", int,
            Class.forName("androidx.constraintlayout.widget.ConstraintLayout\$LayoutParams", false, loader))

        init {
            require(normalAlbum.type == set && load.returnType == Void.TYPE)
        }

        private fun layoutFor(set: Any, id: Int): Any =
            layout.get(requireNotNull(constraint.invoke(set, id)) { "Missing media constraint $id" })

        fun enabled(owner: Any): Boolean {
            if (SystemUiGlass.config?.enabled != true) return false
            val view = holder.get(owner)?.let { player.get(it) as? View }
            return view == null || SystemUiScope.mode(view) != SystemUiScope.Mode.KEYGUARD
        }

        fun arrange(owner: Any) {
            val ctx = context.get(owner) as Context
            val card = normal.get(owner)
            val art = normalAlbum.get(owner)
            fun id(name: String) = ctx.resources.getIdentifier(name, "id", ctx.packageName).also { require(it != 0) }
            val albumId = id("album_art")
            val titleId = id("header_title")
            val firstId = id("action0")
            val stripId = id("actions")
            val album = layoutFor(card, albumId)
            val image = layoutFor(art, id("album_art_image"))
            val title = layoutFor(card, titleId)
            val output = layoutFor(card, id("media_seamless"))
            val progress = layoutFor(card, id("media_progress_bar"))
            val background = layoutFor(card, id("media_bg"))
            val buttons = (0..4).map { layoutFor(card, id("action$it")) }
            val first = buttons.first()
            val last = buttons.last()
            val cls = layout.type
            val w = cls.getField("mWidth")
            val h = cls.getField("mHeight")
            val topToBottom = cls.getField("topToBottom")
            val topMargin = cls.getField("topMargin")
            val leftToLeft = cls.getField("leftToLeft")
            val rightToRight = cls.getField("rightToRight")
            val startMargin = cls.getField("startMargin")
            val leftMargin = cls.getField("leftMargin")
            val rightMargin = cls.getField("rightMargin")
            val weight = cls.getField("horizontalWeight")
            val maxWidth = cls.getField("widthMax")
            val side = h.getInt(album)
            val gap = topMargin.getInt(first)
            val buttonHeight = h.getInt(first)
            val topAnchor = cls.getField("topToTop")
            val endMargin = cls.getField("endMargin")
            val inset = topMargin.getInt(album)
            val bottomAnchor = cls.getField("bottomToBottom")
            require(topAnchor.getInt(background) == 0 && bottomAnchor.getInt(background) == 0 &&
                bottomAnchor.getInt(progress) == 0 && h.getInt(progress) > 0)
            require(inset >= 0 && listOf(album, title, output).all { topAnchor.getInt(it) == 0 } &&
                cls.getField("endToEnd").getInt(output) == 0 && topToBottom.getInt(progress) == firstId)
            require(side > 0 && side == w.getInt(album) && gap >= 0 && buttonHeight > 0 &&
                cls.getField("startToEnd").getInt(title) == albumId && topToBottom.getInt(first) == albumId &&
                leftToLeft.getInt(first) == stripId && rightToRight.getInt(last) == stripId &&
                buttons.all { w.getInt(it) > 0 && h.getInt(it) == buttonHeight })

            // Leave touch space below the artwork. The drawn action icons
            // align to the cover independently of these larger hit targets.
            val originalCoverSide = side + buttonHeight * 2 / 3
            val rowBottom = originalCoverSide + buttonHeight / 4
            val additionalButtonGap = (ctx.resources.displayMetrics.density * 0.75f).roundToInt()
            val extraStart = additionalButtonGap * (buttons.size - 1)
            val extraTop = 2 * extraStart
            val coverSide = originalCoverSide - extraTop
            require(coverSide > 0)
            // Let the footer and its original drag target measure the player.
            // Its top margin is the ROM's compact gap below the action targets.
            val bottomMargin = cls.getField("bottomMargin")
            val nativeHeight = inset + side + gap + buttonHeight + topMargin.getInt(progress) +
                h.getInt(progress) + bottomMargin.getInt(progress)
            // The original fixed backdrop is vertically centered inside that wrap height.
            // Preserve its top edge relative to the unchanged cover and title.
            topMargin.setInt(background, (nativeHeight - h.getInt(background) + 1).coerceAtLeast(0) / 2)
            h.setInt(background, 0)
            bottomMargin.setInt(progress, inset)
            topMargin.setInt(title, inset)
            topMargin.setInt(output, inset)
            endMargin.setInt(output, inset)
            startMargin.setInt(album, startMargin.getInt(album) + extraStart)
            topMargin.setInt(album, inset + extraTop)
            w.setInt(album, coverSide)
            h.setInt(album, coverSide)
            w.setInt(image, coverSide)
            h.setInt(image, coverSide)
            topToBottom.setInt(first, -1)
            topAnchor.setInt(first, 0)
            topMargin.setInt(first, inset + rowBottom - buttonHeight)
            val rtl = ctx.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val leading = if (rtl) last else first
            val trailing = if (rtl) first else last
            (if (rtl) rightToRight else leftToLeft).setInt(leading, titleId)
            (if (rtl) rightMargin else leftMargin).setInt(leading, 0)
            startMargin.setInt(leading, 0)
            // Initial end margin until the native time labels have been measured.
            endMargin.setInt(trailing, inset)
            // Use the recovered width between the five buttons. Wider image
            // slots could scale the glyphs up and reduce the gap below the title.
            for (index in listOf(1, 3)) {
                val button = buttons[index]
                leftMargin.setInt(button, leftMargin.getInt(button) + additionalButtonGap)
                rightMargin.setInt(button, rightMargin.getInt(button) + additionalButtonGap)
            }
            for (button in buttons) {
                if (button === trailing) continue
                maxWidth.setInt(button, w.getInt(button))
                w.setInt(button, 0)
                weight.setFloat(button, 1f)
            }
        }

        fun refreshVisible(owner: Any) {
            val media = holder.get(owner) ?: return
            val ctx = context.get(owner) as Context
            if (tiny.invoke(null, ctx) == true) return
            fun apply(set: Any, group: ViewGroup, names: List<String>) {
                for (name in names) {
                    val id = ctx.resources.getIdentifier(name, "id", ctx.packageName)
                    val child = group.findViewById<View>(id) ?: continue
                    if (child.parent !== group) continue
                    val lp = child.layoutParams
                    applyParams.invoke(set, id, lp)
                    child.layoutParams = lp
                }
            }
            apply(normal.get(owner), player.get(media) as ViewGroup,
                listOf("media_bg", "album_art", "header_title", "media_seamless", "action0", "action1", "action2", "action3", "action4", "media_progress_bar"))
            apply(normalAlbum.get(owner), albumView.get(media) as ViewGroup, listOf("album_art_image"))
        }
    }

    fun install(loader: ClassLoader) = runCatching {
        val type = Class.forName("com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaNotificationControllerImpl", false, loader)
        val contract = Contract(type, loader)
        XposedBridge.hookMethod(contract.load, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable()) return
                val owner = p.thisObject
                val active = contract.enabled(owner)
                controllers[owner] = active
                headers.remove(owner)?.get()?.detach()
                if (active) runCatching {
                    contract.arrange(owner)
                    val media = contract.holder.get(owner) ?: return@runCatching
                    val root = contract.player.get(media) as ViewGroup
                    if (contract.tiny.invoke(null, root.context) != true) {
                        SystemUiMediaHeaderEdges.attach(root)?.let { headers[owner] = WeakReference(it) }
                    }
                }
                    .onFailure { SystemUiGlass.diagnostic("notification media constraints: ${it.message}") }
            }
        })
        api = contract
        // Native binding, animation completion and timeout restoration all
        // replace the drawable here. Only the registered media actions respond.
        XposedBridge.hookMethod(ImageView::class.java.getMethod("setImageDrawable", Drawable::class.java),
            object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val action = p.thisObject as? ImageButton ?: return
                    if (!p.hasThrowable() && Looper.myLooper() === Looper.getMainLooper()) {
                        SystemUiMediaHeaderEdges.drawableChanged(action)
                    }
                }
            })
        val viewController = Class.forName("com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaViewControllerImpl", false, loader)
        val boundHolder = viewController.getField("holder")
        require(boundHolder.type == contract.holder.type)
        XposedBridge.hookMethod(viewController.getMethod("onFullAodStateChanged", Boolean::class.javaPrimitiveType),
            object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.hasThrowable() || p.args[0] != false) return
                    val media = boundHolder.get(p.thisObject) ?: return
                    val root = contract.player.get(media)
                    headers.values.firstNotNullOfOrNull { it.get()?.takeIf { h -> h.root === root } }?.restoreWrapHeight()
                }
            })
        val header = Class.forName("com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaHeaderView", false, loader)
        XposedBridge.hookMethod(header.getMethod("getMinHeight", Boolean::class.javaPrimitiveType), object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable()) return
                val media = headers.values.firstNotNullOfOrNull { it.get()?.takeIf { h -> h.root.parent === p.thisObject } } ?: return
                val height = media.root.measuredHeight
                if (height > 0 && media.footerVisible) p.result = minOf(p.result as Int, height)
            }
        })
        XposedBridge.hookMethod(viewController.getMethod("setInfoText"), object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable()) return
                val media = boundHolder.get(p.thisObject) ?: return
                val root = contract.player.get(media)
                headers.values.asSequence().mapNotNull { it.get() }.firstOrNull { it.root === root }?.alignTitle()
            }
        })
        // A route can replace an icon with one of the same size, without a layout pass.
        val transfer = Class.forName("com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaTransferManagerImpl", false, loader)
        val updateIcon = transfer.getMethod("updateChip", ImageView::class.java)
        XposedBridge.hookMethod(updateIcon, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (p.hasThrowable()) return
                headers.values.asSequence().mapNotNull { it.get() }.firstOrNull { it.icon === p.args[0] }?.alignButton()
            }
        })
    }.onFailure { SystemUiGlass.diagnostic("notification media layout: ${it.message}") }

    fun refresh() {
        val contract = api ?: return
        if (Looper.myLooper() !== Looper.getMainLooper()) return
        for ((owner, active) in controllers.toMap()) {
            if (active == contract.enabled(owner)) continue
            runCatching {
                contract.load.invoke(owner)
                contract.refreshVisible(owner)
            }.onFailure { SystemUiGlass.diagnostic("notification media layout refresh: ${it.message}") }
        }
    }

}

