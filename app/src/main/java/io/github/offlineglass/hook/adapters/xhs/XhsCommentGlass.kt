package io.github.offlineglass.hook.adapters.xhs

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.EditText
import android.widget.LinearLayout
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.util.WeakHashMap

/** The editor, comment list and navigation inset belong to the dialog window. */
internal object XhsCommentGlass {
    private val sessions = WeakHashMap<Dialog, Session>()

    fun install() {
        XposedBridge.hookAllMethods(Dialog::class.java, "show", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val dialog = param.thisObject as? Dialog ?: return
                val window = dialog.window ?: return
                val owner = dialog.ownerActivity ?: activity(window.context)
                if (owner?.javaClass?.name != "com.xingin.matrix.detail.activity.DetailFeedActivity") return
                sessions.getOrPut(dialog) { Session(window) }.start()
            }
        })
        XposedBridge.hookAllMethods(Dialog::class.java, "dismiss", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                sessions.remove(param.thisObject as? Dialog)?.stop()
            }
        })
    }

    private fun activity(context: Context): Activity? {
        var current = context
        repeat(10) {
            if (current is Activity) return current as Activity
            val base = (current as? ContextWrapper)?.baseContext ?: return null
            if (base === current) return null
            current = base
        }
        return null
    }

    private data class Binding(
        val mirror: ViewGroup, val row: ViewGroup, val plate: View,
        val list: ViewGroup, val viewport: View, val divider: View?,
        val edge: SheetEdge?,
    )

    private data class SheetEdge(
        val insetHost: ViewGroup, val coordinator: ViewGroup, val sheet: ViewGroup, val content: View, val footer: View,
        val navigationCover: View?,
    )

    private data class EdgeOriginal(val padding: Int, val contentPadding: Int, val height: Int,
                                    val footerMargin: Int, val fitted: Boolean)

    private class Session(private val window: android.view.Window) : ViewTreeObserver.OnPreDrawListener {
        private val root = window.decorView
        private val glass = XhsVideoButtons()
        private var binding: Binding? = null
        private var scanAfter = 0L
        private var listening = false
        private val location = IntArray(2)
        private val backgrounds = LinkedHashMap<View, Drawable>()
        private val viewportClip = Rect()
        private var originalViewportClip: Rect? = null
        private var appliedClipWidth = -1
        private var appliedClipHeight = -1
        private var originalHeight: Int? = null
        private var originalPadding = 0
        private var originalListClip = true
        private var unclippedParent: ViewGroup? = null
        private var navigation: Triple<Int, Int, Boolean>? = null
        private var uiFlags: Int? = null
        private var originalEdge: EdgeOriginal? = null

        fun start() {
            if (listening) return
            listening = true
            root.viewTreeObserver.addOnPreDrawListener(this)
        }

        override fun onPreDraw(): Boolean {
            var roles = binding
            if (roles == null || !roles.plate.isAttachedToWindow || !roles.list.isAttachedToWindow) {
                restore()
                val now = android.os.SystemClock.uptimeMillis()
                if (now < scanAfter) return true
                scanAfter = now + 250L
                roles = discover()
                binding = roles
            }
            roles ?: return true
            val insets = root.rootWindowInsets
            if (!glass.isEnabled(root) || insets?.isVisible(WindowInsets.Type.ime()) == true ||
                !roles.plate.isShown || !roles.list.isShown) {
                restore()
                return true
            }

            if (navigation == null) {
                navigation = Triple(window.navigationBarColor, window.navigationBarDividerColor,
                    window.isNavigationBarContrastEnforced)
                uiFlags = root.systemUiVisibility
            }
            if (window.navigationBarColor != Color.TRANSPARENT) window.navigationBarColor = Color.TRANSPARENT
            if (window.navigationBarDividerColor != Color.TRANSPARENT) window.navigationBarDividerColor = Color.TRANSPARENT
            if (window.isNavigationBarContrastEnforced) window.isNavigationBarContrastEnforced = false
            val flags = root.systemUiVisibility or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            if (root.systemUiVisibility != flags) root.systemUiVisibility = flags

            val rowColor = ((roles.row.background ?: backgrounds[roles.row]) as? ColorDrawable)?.color
            clear(roles.row)
            roles.divider?.let(::clear)
            extendSheet(roles.edge, insets)
            extendList(roles)
            glass.updateComment(root, roles.plate, roles.list, rowColor)
            return true
        }

        private fun discover(): Binding? {
            val mirror = XhsTopBinding.find(root) {
                it.javaClass.name == "com.xingin.matrix.comment.widget.CommentMirrorKeyboard"
            } as? ViewGroup ?: return null
            val list = XhsTopBinding.find(root) {
                it.javaClass.name == "com.xingin.comment.consumer.list.CommentListView" &&
                    XhsTopBinding.isRecycler(it)
            } as? ViewGroup ?: return null
            val rows = (0 until mirror.childCount).map(mirror::getChildAt).filterIsInstance<ViewGroup>()
            val row = rows.singleOrNull { candidate ->
                candidate.isShown && XhsTopBinding.find(candidate) { it is EditText && it.isShown } != null
            } ?: return null
            val plates = (0 until row.childCount).map(row::getChildAt)
            val plate = plates.singleOrNull {
                it is LinearLayout && it.childCount == 0 && it.isShown && it.background is GradientDrawable &&
                    it.width > row.width * .6f && it.height > 0
            } ?: return null
            val viewport = list.parent as? ViewGroup ?: return null
            val section = generateSequence(viewport.parent as? View) { it.parent as? View }
                .firstOrNull { it.javaClass.name == "com.xingin.comment.consumer.sections.CommentSectionView" }
                ?: return null
            if (generateSequence(mirror.parent as? View) { it.parent as? View }.none { it === section }) return null
            val divider = (0 until mirror.childCount).map(mirror::getChildAt).singleOrNull {
                it.javaClass == View::class.java && it.height == 1 && it.width == mirror.width && it.top == 0
            }
            val footer = generateSequence(mirror as View) { it.parent as? View }
                .firstOrNull { it.parent === section }
            // Regular and commerce video dialogs use different content classes.
            // Bind the common bottom sheet containing both the list and editor.
            val dialogContent = generateSequence(section) { it.parent as? View }.take(10).singleOrNull {
                it is ViewGroup && it.parent?.parent?.javaClass?.name ==
                    "androidx.coordinatorlayout.widget.CoordinatorLayout"
            }
            val sheet = dialogContent?.parent as? ViewGroup
            val coordinator = sheet?.parent as? ViewGroup
            val insetHost = coordinator?.parent as? ViewGroup
            val edge = if (footer != null && sheet != null && coordinator != null && insetHost != null &&
                coordinator.javaClass.name == "androidx.coordinatorlayout.widget.CoordinatorLayout" &&
                coordinator.layoutParams.height == ViewGroup.LayoutParams.MATCH_PARENT &&
                footer.layoutParams is ViewGroup.MarginLayoutParams) {
                val cover = (0 until sheet.childCount).map(sheet::getChildAt).singleOrNull {
                    it.javaClass == View::class.java && !it.isClickable && it !== dialogContent &&
                        it.width == sheet.width && it.bottom == sheet.height && it.top > 0
                }
                SheetEdge(insetHost, coordinator, sheet, dialogContent, footer, cover)
            } else null
            return Binding(mirror, row, plate, list, viewport, divider, edge)
        }

        private fun extendSheet(edge: SheetEdge?, insets: WindowInsets?) {
            edge ?: return
            // The window already reaches the bottom. Its fitted content wrapper
            // still consumes the navigation inset as padding before measurement.
            val bottom = insets?.getInsets(WindowInsets.Type.navigationBars() or
                WindowInsets.Type.displayCutout())?.bottom ?: return
            val footer = edge.footer.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            val sheet = edge.sheet.layoutParams ?: return
            val host = edge.insetHost
            val content = edge.content
            edge.navigationCover?.let {
                if (it.height == bottom && it.bottom == edge.sheet.height && bottom > 0) clear(it)
            }
            val initial = originalEdge ?: run {
                if (bottom <= 0 || host.height <= 0 || content.height <= 0) return
                val fitted = host.paddingBottom == bottom && host.height - edge.coordinator.bottom == bottom
                if (!fitted && content.paddingBottom != bottom) return
                EdgeOriginal(host.paddingBottom, content.paddingBottom, sheet.height,
                    footer.bottomMargin, fitted).also { originalEdge = it }
            }
            if (initial.fitted && host.paddingBottom == bottom && bottom > 0)
                host.setPadding(host.paddingLeft, host.paddingTop, host.paddingRight, 0)
            // Some layouts consume the same inset in both the coordinator's
            // host and the dialog content. Only the editor needs that clearance.
            if (content.paddingBottom == bottom && bottom > 0)
                content.setPadding(content.paddingLeft, content.paddingTop, content.paddingRight, 0)
            if (initial.fitted && initial.height > 0 && sheet.height != initial.height + bottom) {
                sheet.height = initial.height + bottom
                edge.sheet.layoutParams = sheet
            }
            val clearance = maxOf(initial.footerMargin, bottom)
            if (footer.bottomMargin != clearance) {
                footer.bottomMargin = clearance
                edge.footer.layoutParams = footer
            }
        }

        private fun extendList(roles: Binding) {
            root.getLocationInWindow(location)
            val bottom = location[1] + root.height
            roles.viewport.getLocationInWindow(location)
            val height = bottom - location[1]
            if (height <= 0 || height > root.height) return
            if (originalHeight == null) {
                originalHeight = roles.viewport.layoutParams.height
                originalPadding = roles.list.paddingBottom
                originalListClip = roles.list.clipToPadding
                originalViewportClip = roles.viewport.clipBounds
            }
            val viewport = roles.viewport
            // The list's own clip below still bounds its top under the header.
            // Its wrapper ends above the footer and must not cut off the last rows.
            val wrapper = viewport.parent as? ViewGroup
            if (wrapper != null && wrapper.clipChildren && viewport.top + height > wrapper.height) {
                unclippedParent = wrapper
                wrapper.clipChildren = false
            }
            if (viewport.width != appliedClipWidth || viewport.height != appliedClipHeight) {
                appliedClipWidth = viewport.width
                appliedClipHeight = viewport.height
                // Clip the scrolling layer at its own top, while allowing rows
                // to draw through the bottom scroll padding to the screen edge.
                viewportClip.set(0, 0, viewport.width, viewport.height)
                originalViewportClip?.let { if (!viewportClip.intersect(it)) viewportClip.setEmpty() }
                viewport.clipBounds = viewportClip
            }
            val lp = roles.viewport.layoutParams
            if (lp.height != height) {
                lp.height = height
                roles.viewport.layoutParams = lp
            }
            roles.plate.getLocationInWindow(location)
            val safe = (bottom - location[1]).coerceAtLeast(0)
            if (roles.list.paddingBottom != originalPadding + safe) {
                roles.list.setPadding(roles.list.paddingLeft, roles.list.paddingTop,
                    roles.list.paddingRight, originalPadding + safe)
            }
            if (roles.list.clipToPadding) roles.list.clipToPadding = false
        }

        private fun clear(view: View) {
            val background = view.background ?: return
            backgrounds[view] = background
            view.background = null
        }

        private fun restore() {
            glass.restore()
            backgrounds.forEach { (view, background) -> if (view.background == null) view.background = background }
            backgrounds.clear()
            originalHeight?.let { height ->
                binding?.let { roles ->
                    roles.viewport.layoutParams = roles.viewport.layoutParams.apply { this.height = height }
                    roles.viewport.clipBounds = originalViewportClip
                    val list = roles.list
                    list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, originalPadding)
                    list.clipToPadding = originalListClip
                }
            }
            originalHeight = null
            unclippedParent?.clipChildren = true
            unclippedParent = null
            originalViewportClip = null
            appliedClipWidth = -1
            appliedClipHeight = -1
            originalEdge?.let { original ->
                binding?.edge?.let { edge ->
                    val host = edge.insetHost
                    if (original.fitted && host.paddingBottom == 0) {
                        host.setPadding(host.paddingLeft, host.paddingTop, host.paddingRight, original.padding)
                    }
                    val content = edge.content
                    if (content.paddingBottom == 0 && original.contentPadding > 0)
                        content.setPadding(content.paddingLeft, content.paddingTop, content.paddingRight, original.contentPadding)
                    if (original.fitted && original.height > 0)
                        edge.sheet.layoutParams = edge.sheet.layoutParams.apply { height = original.height }
                    val footer = edge.footer.layoutParams as ViewGroup.MarginLayoutParams
                    footer.bottomMargin = original.footerMargin
                    edge.footer.layoutParams = footer
                }
            }
            originalEdge = null
            navigation?.let { (color, divider, contrast) ->
                window.navigationBarColor = color
                window.navigationBarDividerColor = divider
                window.isNavigationBarContrastEnforced = contrast
            }
            navigation = null
            uiFlags?.let { root.systemUiVisibility = it }
            uiFlags = null
        }

        fun stop() {
            if (root.viewTreeObserver.isAlive) root.viewTreeObserver.removeOnPreDrawListener(this)
            listening = false
            restore()
            binding = null
        }
    }
}
