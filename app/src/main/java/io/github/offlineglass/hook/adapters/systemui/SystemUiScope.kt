package io.github.offlineglass.hook.adapters.systemui

import android.os.Looper
import android.view.View
import android.view.WindowManager
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.util.WeakHashMap

/** A window can contain the lockscreen, a heads-up row, or an expanded shade. */
internal object SystemUiScope {
    private const val ISLAND_WINDOW = "DynamicIslandWindow"
    // Match Xiaomi's ScreenshotDrawableHelper layer filter.
    const val ISLAND_CAPTURE_EXCLUSION = "$ISLAND_WINDOW#"

    fun isIslandWindow(view: View): Boolean =
        (view.rootView.layoutParams as? WindowManager.LayoutParams)?.title?.toString() == ISLAND_WINDOW

    enum class Mode { WAIT, SHADE, KEYGUARD, OVERLAY, POPUP, LOCKSCREEN_NOTIFICATION;
        val usesShadeSettings get() = this == SHADE || this == OVERLAY || this == POPUP || this == LOCKSCREEN_NOTIFICATION
        val capturesNotificationBackdrop get() = this == OVERLAY || this == LOCKSCREEN_NOTIFICATION
    }
    private class Native(owner: Any, val state: Field, val expanded: Field) { val owner = WeakReference(owner) }
    private class Ownership(view: View, val window: Mode?, val controlCenter: Boolean, mainPanel: View?) {
        val mainPanel = WeakReference(mainPanel)
        val parent = WeakReference(view.parent)
        val root = WeakReference(view.rootView)
    }
    private val ownership = WeakHashMap<View, Ownership>()
    private var native: Native? = null
    private var ambiguous = false
    private var controlCenter: Class<*>? = null

    fun invalidateOwnership() { ownership.clear() }
    fun forget(view: View) { ownership.remove(view) }
    private fun owner(view: View): Ownership = ownership[view]?.takeIf { it.parent.get() === view.parent && it.root.get() === view.rootView }
            ?: run {
                var node: View? = view
                var center = false
                var mainPanel: View? = null
                repeat(32) { node?.let { current ->
                    if (controlCenter?.isInstance(current) == true) center = true
                    if (mainPanel == null && SystemUiSampling.isMainPanel(current)) mainPanel = current
                    node = current.parent as? View
                } }
                Ownership(view, SystemUiWindowBlur.scope(view), center, mainPanel).also { ownership[view] = it }
            }

    fun mainPanel(view: View): View? = owner(view).takeIf { it.controlCenter && it.window == null }?.mainPanel?.get()
    // MainPanelAnimController fades the RecyclerView's container to zero while
    // routing to a secondary panel. isShown() only checks visibility flags.
    // In lite-material mode the same container can stay at 0.5: keep it live.
    fun hiddenMainPanel(view: View): Boolean {
        val panel = mainPanel(view) ?: return false
        return panel.alpha <= 0f || (panel.parent as? View)?.alpha == 0f
    }
    fun inControlCenter(view: View): Boolean = owner(view).controlCenter

    fun mode(view: View): Mode {
        val known = owner(view)
        known.window?.let { return it }
        if (known.controlCenter) return Mode.SHADE
        val binding = native ?: return Mode.WAIT
        val owner = binding.owner.get() ?: return Mode.WAIT
        return classify(binding.state.getInt(owner), binding.expanded.getBoolean(owner))
    }
    private fun classify(state: Int, expanded: Boolean): Mode = when (state) {
        1 -> Mode.KEYGUARD // KEYGUARD is distinct from SHADE_LOCKED (2).
        2 -> Mode.SHADE
        0 -> if (expanded) Mode.SHADE else Mode.OVERLAY
        else -> Mode.WAIT
    }
    fun install(loader: ClassLoader) = runCatching {
        val type = Class.forName("com.android.systemui.statusbar.StatusBarStateControllerImpl", false, loader)
        SystemUiMemberContract.unique(type, "getState", Int::class.javaPrimitiveType)
        SystemUiMemberContract.unique(type, "isExpanded", Boolean::class.javaPrimitiveType)
        // Verified getter bodies expose precisely these native semantic fields.
        val state = type.getDeclaredField("mState").apply { require(this.type == Int::class.javaPrimitiveType); isAccessible = true }
        val expanded = type.getDeclaredField("mIsExpanded").apply { require(this.type == Boolean::class.javaPrimitiveType); isAccessible = true }
        controlCenter = Class.forName("com.miui.systemui.controlcenter.container.ControlCenterContainer", false, loader)
            .also { require(View::class.java.isAssignableFrom(it)) }
        XposedBridge.hookAllConstructors(type, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val old = native?.owner?.get()
                if (old != null && old !== p.thisObject) {
                    ambiguous = true; native = null
                    SystemUiGlass.diagnostic("ambiguous native status-bar state owners")
                } else if (!ambiguous) native = Native(p.thisObject, state, expanded)
            }
        })
        val changed = SystemUiMemberContract.unique(type, "setState", Boolean::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
        XposedBridge.hookMethod(changed, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    // SystemUiMediaLayout.refresh() // Archived media-card layout experiment.
                    SystemUiLockscreen.refresh()
                    SystemUiGlass.nativeAnimationFrame()
                }
            }
        })
        SystemUiGlass.diagnostic("native lockscreen/shade scope contract installed")
    }.onFailure { SystemUiGlass.diagnostic("native scene scope: ${it.javaClass.simpleName}: ${it.message}") }

    fun verify(): Int {
        check(classify(1, false) == Mode.KEYGUARD && classify(1, true) == Mode.KEYGUARD)
        check(classify(2, false) == Mode.SHADE && classify(2, true) == Mode.SHADE)
        check(classify(0, false) == Mode.OVERLAY && classify(0, true) == Mode.SHADE)
        check(classify(9, true) == Mode.WAIT)
        return 7
    }
}
