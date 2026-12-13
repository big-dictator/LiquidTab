package io.github.offlineglass.hook.adapters.systemui

import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

/** The Control Center owns the main-panel transition and window lifetime. */
internal class SystemUiStackRoute(loader: ClassLoader, window: Class<*>) {
    private val router = loader.loadClass("miui.systemui.controlcenter.panel.SecondaryPanelRouter")
    private val panel = loader.loadClass("miui.systemui.controlcenter.panel.SecondaryPanelRouter\$SecondaryPanel")
    private val mainPanel = loader.loadClass("miui.systemui.controlcenter.panel.main.MainPanelAnimController")
    private val type = loader.loadClass("miui.systemui.controlcenter.PanelType")
    private val media = checkNotNull(type.getField("MEDIA_SECONDARY_PANEL").takeIf {
        it.type == type && Modifier.isStatic(it.modifiers)
    }?.get(null))
    private val routerFor = SystemUiMemberContract.unique(window, "getSecondaryPanelRouter", router)
        .apply { isAccessible = true }
    private val mainPanelField = router.declaredFields.single { it.type == mainPanel }.apply { isAccessible = true }
    private val route = SystemUiMemberContract.unique(router, "routeTo", Void.TYPE, panel, Any::class.java,
        Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
    private val routeToMain = router.getMethod("routeToMain").also { require(it.returnType == Void.TYPE) }
    private val mainIdle = router.getMethod("getInMainPanelIdle").also { require(it.returnType == Boolean::class.javaPrimitiveType) }
    private val show = panel.methods.single {
        it.name == "startShow" && it.returnType == Void.TYPE && it.parameterCount == 1
    }
    private val completion = show.parameterTypes.single().getMethod("invoke")

    init {
        require(panel.isInterface && panel.isAssignableFrom(mainPanel))
        val hide = panel.getMethod("startHide", show.parameterTypes.single())
        require(hide.returnType == Void.TYPE)
        require(panel.getMethod("getType").returnType == type)
        require(panel.getMethod("prepareShow", Any::class.java).returnType == Boolean::class.javaPrimitiveType)
        require(panel.getMethod("onKeyEvent", KeyEvent::class.java).returnType == Boolean::class.javaObjectType)
        val callbacks = setOf("cancelPrepare", "forceToHide", "forceToShow", "getType", "isAnimating",
            "needCollapseOnOrientationChanged", "onCollapsed", "onHidden", "onKeyEvent", "onMainPanelHidden",
            "onShown", "prepareHide", "prepareShow", "startHide", "startShow")
        require(panel.methods.all { it.name in callbacks }) { "Unsupported secondary-panel lifecycle" }
    }

    interface Page {
        fun prepare(panel: Any): Boolean
        fun cancelPrepare()
        fun animate(show: Boolean, complete: () -> Unit)
        fun finish(next: Any? = null)
        fun shown()
        fun isAnimating(): Boolean
        fun back(event: KeyEvent): Boolean?
    }

    fun owner(root: FrameLayout): Any = checkNotNull(routerFor.invoke(root))

    private val mainContainer by lazy {
        mainPanel.declaredFields.single { it.type == android.widget.LinearLayout::class.java }.apply { isAccessible = true }
    }
    private val mainHeader by lazy { mainPanel.getMethod("getView") }

    fun visibleMainContent(root: FrameLayout): List<View> {
        val owner = owner(root)
        if (mainIdle.invoke(owner) != true) return emptyList()
        val controller = mainPanelField.get(owner)
        return listOf(mainContainer.get(controller) as View, mainHeader.invoke(controller) as View)
            .distinct().filter { it !== root && it.isAttachedToWindow && it.rootView === root.rootView }
    }

    fun enter(owner: Any, page: Page) {
        if (mainIdle.invoke(owner) != true) {
            page.finish()
            return
        }
        val target = Proxy.newProxyInstance(panel.classLoader, arrayOf(panel)) { self, method, args ->
            when (method.name) {
                "getType" -> media
                "prepareShow" -> page.prepare(self)
                "startShow", "startHide" -> page.animate(method == show) { completion.invoke(args!![0]) }
                "isAnimating" -> page.isAnimating()
                "onShown" -> page.shown()
                "cancelPrepare" -> page.cancelPrepare()
                "onHidden" -> page.finish(args?.firstOrNull())
                "forceToHide", "onCollapsed" -> page.finish()
                "prepareHide", "forceToShow", "onMainPanelHidden" -> null
                "needCollapseOnOrientationChanged" -> true
                "onKeyEvent" -> (args?.firstOrNull() as? KeyEvent)?.let(page::back)
                "equals" -> self === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(self)
                "toString" -> "LiquidTab stack secondary panel"
                else -> null
            }
        }
        route.invoke(owner, target, null, true, false)
    }

    fun back(owner: Any) { routeToMain.invoke(owner) }

    fun backToStack(owner: Any, target: Any) {
        require(panel.isInstance(target))
        route.invoke(owner, target, null, true, false)
    }

    fun restore(owner: Any) { route.invoke(owner, mainPanelField.get(owner), null, false, true) }

}

/** Reuses the same Folme springs as RotationItemViewHolder and the media detail animator. */
internal class SystemUiStackMotion(loader: ClassLoader) {
    private val folme = loader.loadClass("miuix.animation.Folme")
    private val style = loader.loadClass("miuix.animation.FolmeStyle")
    private val useAt = folme.getMethod("useAt", Array<View>::class.java)
    private val state = useAt.returnType.getMethod("state").also { require(style.isAssignableFrom(it.returnType)) }
    private val to = style.getMethod("to", Array<Any>::class.java)
    private val clean = folme.getMethod("clean", View::class.java)
    private val config = loader.loadClass("miuix.animation.base.AnimConfig")
    private val ease = loader.loadClass("miuix.animation.utils.EaseManager\$EaseStyle")
    private val setEase = config.getMethod("setEase", ease)
    private val setSpecial = config.getMethod("setSpecial", loader.loadClass("miuix.animation.property.FloatProperty"),
        ease, FloatArray::class.java)
    private val nativeSpring = loader.loadClass("miuix.animation.utils.EaseManager")
        .getMethod("getStyle", Int::class.javaPrimitiveType, FloatArray::class.java)
    private val transitions = loader.loadClass("miui.systemui.animation.FolmeUtilsExtKt")
    private val property = loader.loadClass("miuix.animation.property.ViewProperty")
    private fun prop(name: String) = checkNotNull(property.getField(name).get(null))
    private val rx = prop("ROTATION_X")
    private val ry = prop("ROTATION_Y")
    private val x = prop("TRANSLATION_X")
    private val y = prop("TRANSLATION_Y")
    private val sx = prop("SCALE_X")
    private val sy = prop("SCALE_Y")
    private val alpha = prop("ALPHA")

    private fun pressConfig(damping: Float, response: Float): Any =
        config.getConstructor().newInstance().also {
            setEase.invoke(it, nativeSpring.invoke(null, -2, floatArrayOf(damping, response)))
        }

    private val down = pressConfig(.95f, .35f)
    private val up = pressConfig(.95f, .4f)
    private val trigger = pressConfig(.9f, .3f)
    private val expand = detailConfig("EXPAND")
    private val collapse = detailConfig("COLLAPSE")

    private fun detailConfig(direction: String): Any {
        val position = transitions.getMethod("getEASE_${direction}_POSITION_LAYERED").invoke(null)
        val size = transitions.getMethod("getEASE_${direction}_SIZE_LAYERED").invoke(null)
        val color = transitions.getMethod("getEASE_${direction}_COLOR_LAYERED").invoke(null)
        return config.getConstructor().newInstance().also {
            setSpecial.invoke(it, x, position, floatArrayOf())
            setSpecial.invoke(it, y, position, floatArrayOf())
            setSpecial.invoke(it, sx, size, floatArrayOf())
            setSpecial.invoke(it, sy, size, floatArrayOf())
            setSpecial.invoke(it, alpha, color, floatArrayOf())
        }
    }

    private fun animate(view: View, vararg args: Any) {
        val folmeTarget = useAt.invoke(null, arrayOf(view) as Any)
        to.invoke(state.invoke(folmeTarget), args as Any)
    }

    fun press(view: View, rotationX: Float, rotationY: Float) = animate(view, rx, rotationX, ry, rotationY, down)
    fun release(view: View, opening: Boolean) = animate(view, rx, 0f, ry, 0f, if (opening) trigger else up)
    fun clean(view: View) { clean.invoke(null, view) }

    data class Pose(val x: Float, val y: Float, val sx: Float, val sy: Float, val alpha: Float) {
        fun apply(view: View) {
            view.translationX = x
            view.translationY = y
            view.scaleX = sx
            view.scaleY = sy
            view.alpha = alpha
        }

        fun reached(view: View): Boolean =
            kotlin.math.abs(view.translationX - x) < .5f && kotlin.math.abs(view.translationY - y) < .5f &&
                kotlin.math.abs(view.scaleX - sx) < .002f && kotlin.math.abs(view.scaleY - sy) < .002f &&
                kotlin.math.abs(view.alpha - alpha) < .003f
    }

    fun detail(view: View, pose: Pose, opening: Boolean) =
        animate(view, x, pose.x, y, pose.y, sx, pose.sx, sy, pose.sy, alpha, pose.alpha, if (opening) expand else collapse)
}
