package io.github.offlineglass.hook.adapters.bilibili_in

import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import io.github.offlineglass.hook.adapters.bilibili.BilibiliCommentGlass
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.Properties
import java.util.WeakHashMap
import java.lang.ref.WeakReference

/** The discovered host methods are linked once before any of the native chrome is changed. */
internal class BilibiliInCommentAbi(private val roles: Properties, private val loader: ClassLoader) : BilibiliCommentGlass.HostAbi {
    private fun type(descriptor: String): Class<*> = when (descriptor) {
        "V" -> Void.TYPE
        "F" -> java.lang.Float.TYPE
        "I" -> Integer.TYPE
        "J" -> java.lang.Long.TYPE
        "Z" -> java.lang.Boolean.TYPE
        else -> Class.forName(descriptor.removePrefix("L").removeSuffix(";").replace('/', '.'), false, loader)
    }

    private fun parts(role: String) = requireNotNull(roles.getProperty(role)).split('|')

    private fun method(role: String): Method {
        val (owner, name, result, args) = parts(role)
        val parameters = args.split(',').filter(String::isNotEmpty).map(::type).toTypedArray()
        return type(owner).getDeclaredMethod(name, *parameters).apply {
            check(returnType == type(result))
            isAccessible = true
        }
    }

    private fun constructor(role: String) = parts(role).let { (owner, name, result, args) ->
        check(name == "<init>" && result == "V")
        type(owner).getDeclaredConstructor(*args.split(',').filter(String::isNotEmpty).map(::type).toTypedArray())
            .apply { isAccessible = true }
    }

    private fun field(role: String) = parts(role).let { (owner, name, value) ->
        type(owner).getDeclaredField(name).apply {
            check(type == type(value))
            isAccessible = true
        }
    }

    val input = method("input")
    val color = method("color")
    val background = method("background")
    val size = method("size")
    val minHeight = method("minHeight")
    val rowPadding = method("rowPadding")
    val list = method("list")
    val lazyColumn = method("lazyColumn")
    val bottomPadding = method("bottomPadding")

    fun viewportLayout(): Method {
        require(roles.containsKey("viewportLayout")) { roles.getProperty("viewportFailure", "Missing comment viewport layout") }
        return method("viewportLayout").also {
            check(android.widget.FrameLayout::class.java.isAssignableFrom(it.declaringClass))
        }
    }
    fun viewportInsetCallers() = listOfNotNull(method("viewportMeasure"),
        if (roles.containsKey("viewportInsetsReader")) method("viewportInsetsReader") else null)

    fun compositionInvalidator(): (View) -> Unit {
        require(roles.containsKey("invalidateComposition")) {
            roles.getProperty("recompositionFailure", "Missing existing composition invalidation")
        }
        val wrapper = field("wrappedComposition")
        val composition = field("composition")
        val invalidate = method("invalidateComposition")
        return { view ->
            if (view.isAttachedToWindow && wrapper.declaringClass.isInstance(view)) {
                wrapper.get(view)?.let(composition::get)?.let { invalidate.invoke(it) }
            }
        }
    }

    private val consume = method("consume")
    private val localView = requireNotNull(field("localView").get(null))
    private val then = method("then")
    override val modifier = then.declaringClass
    override val empty = requireNotNull(field("emptyModifier").get(null))
    private val sizeElement = constructor("sizeElement")
    private val wrapHeight = method("wrapHeight")

    private val drawElement = method("drawElement")
    private val positionElement = method("positionElement")
    private val drawContent = method("drawContent")
    private val drawContext = method("drawContext")
    private val drawSize = method("drawSize")
    private val getCanvas = method("getCanvas")
    private val setCanvas = method("setCanvas")
    private val nativeCanvas = field("nativeCanvas")
    private val canvasWrapper = nativeCanvas.declaringClass.getDeclaredConstructor().apply { isAccessible = true }
    private val toRoot = method("toRoot")
    private val coordinatesSize = method("coordinatesSize")
    private val state = constructor("newState")
    private val policy = requireNotNull(field("policy").get(null))
    private val combined = constructor("combined")
    private val fold = modifier.methods.single { it.returnType == Any::class.java &&
        it.parameterTypes.size == 2 && it.parameterTypes[0] == Any::class.java }
    private val all = modifier.methods.single { it.returnType == java.lang.Boolean.TYPE && it.parameterTypes.size == 1 }
    private val foldCall = fold.parameterTypes[1].getMethod("invoke", Any::class.java, Any::class.java)
    private val predicateCall = all.parameterTypes[0].getMethod("invoke", Any::class.java)
    private val bottom = wrapHeight.parameterTypes[1].let { alignment ->
        val align = alignment.methods.single { it.returnType == Integer.TYPE &&
            it.parameterTypes.contentEquals(arrayOf(Integer.TYPE, Integer.TYPE)) }
        Proxy.newProxyInstance(loader, arrayOf(alignment)) { self, method, args ->
            if (method == align) (args!![1] as Int) - (args[0] as Int) else objectMethod(self, method, args)
        }
    }
    private val floating = requireNotNull(wrapHeight.invoke(null,
        then.invoke(empty, sizeElement.newInstance(Float.NaN, 0f, Float.NaN, 0f, false)), bottom, true))

    private val elements = WeakHashMap<(Any) -> Unit, WeakReference<Any>>()

    init {
        check(drawElement.declaringClass.isInterface && positionElement.declaringClass.isInterface &&
            modifier.isAssignableFrom(drawElement.declaringClass) &&
            modifier.isAssignableFrom(positionElement.declaringClass) && modifier.isInstance(floating))
        check(list.returnType == Any::class.java && Modifier.isStatic(input.modifiers) &&
            Modifier.isStatic(background.modifiers) && Modifier.isStatic(lazyColumn.modifiers))
        // The fallback ABI must preserve both a usable modifier and native state.
        check(decorate(empty, {}, {}) !== empty)
        newState()
    }

    override fun view(composer: Any?): View? = if (consume.declaringClass.isInstance(composer))
        consume.invoke(composer, localView) as? View else null

    override fun pad(base: Any, start: Float, top: Float, end: Float, bottom: Float): Any =
        requireNotNull(rowPadding.invoke(null, base, start, top, end, bottom, 0))

    override fun floatInput(base: Any): Any = requireNotNull(then.invoke(floating, base))

    override fun decorate(base: Any, draw: (Any) -> Unit, position: (Any) -> Unit): Any {
        val element = elements[draw]?.get() ?: Proxy.newProxyInstance(loader, arrayOf(drawElement.declaringClass, positionElement.declaringClass)) { self, method, args ->
            when {
                method == drawElement -> draw(requireNotNull(args?.firstOrNull()))
                method == positionElement -> position(requireNotNull(args?.firstOrNull()))
                method.matches(fold) -> foldCall.invoke(args!![1], args[0], self)
                method.matches(all) -> predicateCall.invoke(args!![0], self)
                method.matches(then) -> if (args!![0] === empty) self else combined.newInstance(self, args[0])
                else -> objectMethod(self, method, args)
            }
        }.also { elements[draw] = WeakReference(it) }
        return requireNotNull(then.invoke(base, element))
    }

    private val location = IntArray(2)
    override fun updateBounds(coordinates: Any, view: View, bounds: RectF) {
        val packed = toRoot.invoke(coordinates, 0L) as Long
        val size = coordinatesSize.invoke(coordinates) as Long
        view.getLocationOnScreen(location)
        val x = Float.fromBits((packed shr 32).toInt()) + location[0]
        val y = Float.fromBits(packed.toInt()) + location[1]
        if (x.isFinite() && y.isFinite()) bounds.set(x, y, x + (size shr 32).toInt(), y + size.toInt())
        else bounds.setEmpty()
    }

    override fun newState(): Any = state.newInstance(0L, policy)
    override fun drawContent(scope: Any) { drawContent.invoke(scope) }
    override fun context(scope: Any): Any = requireNotNull(drawContext.invoke(scope))
    override fun size(context: Any): Long = drawSize.invoke(context) as Long
    override fun canvas(context: Any): Any = requireNotNull(getCanvas.invoke(context))
    override fun setCanvas(context: Any, canvas: Any) { setCanvas.invoke(context, canvas) }
    override fun unwrapCanvas(canvas: Any): Canvas = nativeCanvas.get(canvas) as Canvas
    override fun wrapCanvas(canvas: Canvas): Any = canvasWrapper.newInstance().also { nativeCanvas.set(it, canvas) }

    private fun Method.matches(contract: Method): Boolean =
        name == contract.name && parameterTypes.contentEquals(contract.parameterTypes)

    private fun objectMethod(self: Any, method: Method, args: Array<out Any?>?): Any? = when (method.name) {
        "equals" -> self === args?.firstOrNull()
        "hashCode" -> System.identityHashCode(self)
        "toString" -> "LiquidTabCommentModifier"
        else -> error("Unsupported comment modifier method: ${method.name}")
    }
}
