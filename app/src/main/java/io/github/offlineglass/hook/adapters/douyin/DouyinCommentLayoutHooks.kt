package io.github.offlineglass.hook.adapters.douyin

import android.app.Activity
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import io.github.offlineglass.hook.GlassInstaller
import io.github.offlineglass.hook.HookConfigReader
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** Native compound comment layout; no resource IDs or numeric version bindings. */
internal object DouyinCommentLayoutHooks {
    private const val WIDGETS = "com.ss.android.ugc.aweme.comment.widget."
    private var installed = false
    private val sheets = WeakHashMap<View, WeakHashMap<ViewGroup, Unit>>()
    private val visibleBounds = Rect()
    private val homeRoots = WeakHashMap<View, Boolean>()
    private val observedSheets = WeakHashMap<ViewGroup, Boolean>()
    private val attachWatched = WeakHashMap<ViewGroup, Unit>()
    private val layoutGenerations = WeakHashMap<ViewGroup, Int>()
    fun layoutGeneration(sheet: ViewGroup): Int = layoutGenerations[sheet] ?: 0

    fun markHome(root: View) {
        homeRoots[root] = true
    }

    private fun registerSheet(sheet: ViewGroup) {
        val root = sheet.rootView
        sheets.getOrPut(root) { WeakHashMap() }[sheet] = Unit
        if (observedSheets.put(sheet, true) == true) return
        val observer = sheet.viewTreeObserver
        var previousFit: Boolean? = null
        val listener = ViewTreeObserver.OnPreDrawListener {
            if (HookConfigReader.startupSnapshot(sheet.context.packageName)?.enabled == true) {
                DouyinDetailCommentGlass.activity(sheet.context)?.let { activity ->
                    if (homeRoots[root] != true && activity.javaClass.name !in targetSpec.activityHints) return@let
                    val visible = visibleSheet(root)
                    val config = HookConfigReader.read(sheet.context, sheet.context.packageName)
                    DouyinHomeCommentGlass.update(activity, root, visible, config)
                    if (config.enabled) {
                        val fit = requiresNativeNavigationFit(root)
                        if (previousFit != fit) GlassInstaller.setNavigationBarImmersion(activity, !fit)
                        updateNavigationAppearance(activity, root)
                        previousFit = fit
                    }
                }
            }
            true
        }
        observer.addOnPreDrawListener(listener)
        sheet.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) {
                if (observer.isAlive) observer.removeOnPreDrawListener(listener)
                sheet.removeOnAttachStateChangeListener(this)
                observedSheets.remove(sheet)
                sheets[root]?.let { candidates ->
                    candidates.remove(sheet)
                    if (candidates.isEmpty()) sheets.remove(root)
                }
            }
        })
    }

    fun visibleSheet(root: View): ViewGroup? {
        var match: ViewGroup? = null
        for (sheet in sheets[root]?.keys ?: return null) {
            if (!sheet.isAttachedToWindow || !sheet.isShown || sheet.alpha <= .01f ||
                sheet.rootView !== root || !sheet.getGlobalVisibleRect(visibleBounds) ||
                visibleBounds.width() < root.width / 2
            ) continue
            // The native pager can leave a prepared sheet attached beside the
            // foreground sheet. Never bind a second visible composer by chance.
            if (match != null) return null
            match = sheet
        }
        return match
    }

    fun requiresNativeNavigationFit(root: View): Boolean =
        visibleSheet(root)?.let { !DouyinHomeCommentGlass.edgeToEdge(root, it) } == true

    private data class NavigationAppearance(val color: Int, val darkIcons: Boolean)
    private data class NavigationOwnership(val original: NavigationAppearance, val applied: NavigationAppearance)
    private val navigationAppearance = WeakHashMap<Activity, NavigationOwnership>()

    fun updateNavigationAppearance(activity: Activity, root: View) {
        val window = activity.window
        val controller = window.insetsController ?: return
        val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        val current = NavigationAppearance(window.navigationBarColor, controller.systemBarsAppearance and light != 0)
        val owned = navigationAppearance[activity]
        val sheet = visibleSheet(root)
        val color = sheet?.let(::panelColor)
        if (color == null) {
            if (owned != null) {
                navigationAppearance.remove(activity)
                if (current.color == owned.applied.color) window.navigationBarColor = owned.original.color
                if (current.darkIcons == owned.applied.darkIcons) {
                    controller.setSystemBarsAppearance(if (owned.original.darkIcons) light else 0, light)
                }
            }
            return
        }

        val desired = NavigationAppearance(
            if (sheet != null && DouyinHomeCommentGlass.edgeToEdge(root, sheet)) Color.TRANSPARENT else color,
            Color.luminance(color) > 0.179f,
        )
        if (current == desired) return
        navigationAppearance[activity] = NavigationOwnership(owned?.original ?: current, desired)
        if (current.color != desired.color) window.navigationBarColor = desired.color
        if (current.darkIcons != desired.darkIcons) {
            controller.setSystemBarsAppearance(if (desired.darkIcons) light else 0, light)
        }
    }

    fun panelColor(sheet: ViewGroup): Int? {
        // The native sheet has a separate full-width FrameLayout below its scrim.
        var panel: FrameLayout? = null
        for (index in 0 until sheet.childCount) {
            val child = sheet.getChildAt(index) as? FrameLayout ?: continue
            if (!child.isShown || child.width != sheet.width || child.bottom != sheet.height || child.height <= 0) continue
            if (panel != null) return null
            panel = child
        }
        val surface = panel ?: return null
        return opaqueBackground(surface) ?: (surface.getChildAt(0) as? LinearLayout)?.let(::opaqueBackground)
    }

    private fun opaqueBackground(view: View): Int? {
        val color = view.backgroundTintList?.getColorForState(view.drawableState, Color.TRANSPARENT)
            ?: when (val background = view.background) {
                is ColorDrawable -> background.color
                is GradientDrawable -> background.color?.getColorForState(view.drawableState, Color.TRANSPARENT)
                else -> null
            }
        return color?.takeIf { Color.alpha(it) == 255 }
    }

    fun install(loader: ClassLoader) {
        if (installed) return
        runCatching {
            val rootType = Class.forName(WIDGETS + "CommentNestedLayout", false, loader)
            require(ViewGroup::class.java.isAssignableFrom(rootType))
            XposedBridge.hookAllConstructors(rootType, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val sheet = p.thisObject as? ViewGroup ?: return
                    if (attachWatched.put(sheet, Unit) != null) return
                    sheet.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(view: View) = registerSheet(sheet)
                        override fun onViewDetachedFromWindow(view: View) = Unit
                    })
                }
            })
            val signature = arrayOf(Boolean::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!)
            var type: Class<*>? = rootType
            var entry: java.lang.reflect.Method? = null
            while (type != null && entry == null) {
                entry = runCatching { type!!.getDeclaredMethod("onLayout", *signature) }
                    .getOrNull()?.takeUnless { Modifier.isAbstract(it.modifiers) }
                type = type.superclass
            }
            val callback = object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val root = p.thisObject as? ViewGroup ?: return
                    if (rootType.isInstance(root) && root.isAttachedToWindow && root.isShown) {
                        registerSheet(root)
                        layoutGenerations[root] = layoutGeneration(root) + 1
                        if (HookConfigReader.startupSnapshot(root.context.packageName)?.enabled == true) {
                            DouyinPoiCommentHeader.onNativeLayout(root)
                        }
                    }
                }
            }
            XposedBridge::class.java.getMethod("hookMethod", java.lang.reflect.Member::class.java, XC_MethodHook::class.java)
                .invoke(null, requireNotNull(entry), callback)
            // CommentListPageFragment owns this native sheet. Its keyboard is
            // a separate fragment that reads the window's navigation/IME insets.
            val measure = rootType.getDeclaredMethod("onMeasure", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            XposedBridge.hookMethod(measure, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val sheet = p.thisObject as? ViewGroup ?: return
                    if (!sheet.isAttachedToWindow || !sheet.isShown) return
                    registerSheet(sheet)
                }
            })
            installed = true
        }.onFailure { XposedBridge.log("[LiquidTab] comment layout binding unavailable: $it") }
    }

    private fun isWidget(view: View, simpleName: String): Boolean {
        var type: Class<*>? = view.javaClass
        while (type != null) {
            if (type.name == WIDGETS + simpleName) return true
            type = type.superclass
        }
        return false
    }

    fun isSheet(view: View): Boolean = isWidget(view, "CommentNestedLayout")

    fun owns(view: View): Boolean {
        var node: View? = view
        while (node != null) {
            if (isSheet(node)) return true
            node = node.parent as? View
        }
        return false
    }
}
