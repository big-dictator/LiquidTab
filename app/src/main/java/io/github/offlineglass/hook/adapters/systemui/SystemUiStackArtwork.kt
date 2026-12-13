package io.github.offlineglass.hook.adapters.systemui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Animatable
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import io.github.offlineglass.rendering.StaticTileGlyph
import io.github.offlineglass.rendering.StaticTileGlyph.visibleBounds
import java.util.function.Supplier
import android.graphics.Color
import io.github.offlineglass.ui.ControlCenterIcons
import io.github.offlineglass.config.ControlCenterLayout

/** Uses the stock round tile's palette, vector states and glyph sizing without mounting its background. */
internal class SystemUiStackArtwork(loader: ClassLoader, state: Class<*>, private val icon: Class<*>) {
    data class Token(val source: Any?, val status: Int, val activeColor: Int, val spec: String?, val restricted: Boolean)
    data class Glyph(val drawable: Drawable, val ratio: Float, val visibleBounds: RectF?, val animate: Boolean)

    private val sourceField = state.getField("icon").also { require(it.type == icon) }
    private val supplierField = state.getField("iconSupplier").also { require(it.type == Supplier::class.java) }
    private val colorField = state.getField("activeBgColor").also { require(it.type == Int::class.javaPrimitiveType) }
    private val specField = state.getField("spec").also { require(it.type == String::class.java) }
    private val restrictedField = state.getField("disabledByPolicy").also { require(it.type == Boolean::class.javaPrimitiveType) }
    private val getDrawable = icon.getMethod("getDrawable", Context::class.java).also { require(it.returnType == Drawable::class.java) }
    private val getInvisibleDrawable = icon.getMethod("getInvisibleDrawable", Context::class.java)
        .also { require(it.returnType == Drawable::class.java) }

    private class NativePalette(loader: ClassLoader, state: Class<*>) {
        private val type = loader.loadClass("miui.systemui.controlcenter.qs.tileview.QSTileItemIconView")
        val constructor = type.getConstructor(Context::class.java, Context::class.java)
        val tint = type.getDeclaredMethod("drawableTint", state, Drawable::class.java).apply {
            require(returnType == Void.TYPE)
            isAccessible = true
        }
        val size = type.getDeclaredMethod("getProperIconSize", Drawable::class.java).apply {
            require(returnType == Int::class.javaPrimitiveType)
            isAccessible = true
        }
        val shouldAnimate = type.getDeclaredMethod("shouldAnimate", Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            String::class.java, String::class.java, Boolean::class.javaObjectType).apply {
            require(returnType == Boolean::class.javaPrimitiveType)
            isAccessible = true
        }
        val disabled = loader.loadClass("miui.systemui.controlcenter.utils.ControlCenterUtils")
            .getMethod("getDisableTileToggleAnim", Context::class.java).also { require(it.returnType == Boolean::class.javaPrimitiveType) }
        val forceOnUi = loader.loadClass("miui.systemui.util.AnimatedVectorDrawableUtils")
            .getMethod("forceAnimationOnUI", AnimatedVectorDrawable::class.java).also { require(it.returnType == Void.TYPE) }
    }

    private val native = runCatching { NativePalette(loader, state) }
        .onFailure { SystemUiGlass.diagnostic("stack native glyph contract: ${it.message}") }.getOrNull()

    fun token(state: Any, status: Int): Token {
        val source = runCatching { (supplierField.get(state) as? Supplier<*>)?.get() }.getOrNull() ?: sourceField.get(state)
        return Token(source?.takeIf(icon::isInstance), status, colorField.getInt(state), specField.get(state) as? String,
            restrictedField.getBoolean(state))
    }

    // Let the plugin resolve the spec/theme/state palette without tinting the animated icon.
    private class TintProbe : android.graphics.drawable.ColorDrawable() {
        var value = Color.WHITE
        override fun setTint(tintColor: Int) { value = tintColor }
    }

    inner class Presenter(private val context: Context, private val systemUi: Context) {
        private val probe = TintProbe()
        // One settled frame per member, scoped to this card and configuration.
        // The two ImageViews must own separate drawables but can share their pixels.
        private val frames = HashMap<String, Pair<Token, Glyph>>()
        private val icons by lazy(LazyThreadSafetyMode.NONE) { ControlCenterIcons(systemUi) }
        private fun dimension(name: String): Int? {
            val id = context.resources.getIdentifier(name, "dimen", "miui.systemui.plugin")
            return if (id != 0) context.resources.getDimensionPixelSize(id).takeIf { it > 0 } else null
        }
        private val nativeDiameter = dimension("qs_tile_item_icon_size")
        private val vectorSize = dimension("qs_tile_item_icon_inner_size")
        private val bitmapSize = dimension("qs_tile_item_icon_bitmap_size")
        private val renderer by lazy(LazyThreadSafetyMode.NONE) {
            runCatching { native?.constructor?.newInstance(context, systemUi) }
                .onFailure { SystemUiGlass.diagnostic("stack native glyph palette: ${it.cause?.javaClass?.simpleName ?: it.javaClass.simpleName}") }
                .getOrNull()
        }

        private fun load(token: Token, method: java.lang.reflect.Method): Drawable? {
            val source = token.source ?: return null
            return sequenceOf(systemUi, context).distinct().firstNotNullOfOrNull { themed ->
                runCatching {
                    val original = method.invoke(source, themed) as? Drawable ?: return@runCatching null
                    original.constantState?.newDrawable(themed.resources, themed.theme)?.mutate()
                        ?.also {
                            it.state = original.state
                            it.level = original.level
                            it.alpha = 255
                        } ?: rasterCopy(original)
                }.getOrNull()
            }
        }

        fun activeColor(key: String, state: Any): Int {
            if (ControlCenterLayout.isNetworkCard(key)) {
                val name = if (key == "card:cell") "qs_miui_cellular_icon_enabled_color" else "qs_icon_enabled_color"
                val id = context.resources.getIdentifier(name, "color", "miui.systemui.plugin")
                if (id != 0) return context.getColor(id)
            }
            probe.value = 0xff3383f5.toInt()
            renderer?.let { native?.tint?.invoke(it, state, probe) }
            return probe.value
        }

        fun glyph(key: String, token: Token, previous: Token?, visible: Boolean): Glyph? {
            if (previous == null) frames[key]?.let { (saved, glyph) ->
                if (saved == token) {
                    val pixels = (glyph.drawable as BitmapDrawable).bitmap
                    return glyph.copy(drawable = BitmapDrawable(context.resources, pixels))
                }
            }
            val palette = renderer
            val contract = native
            val network = ControlCenterLayout.isNetworkCard(key)
            fun networkArt() = icons.cardIcon(key, token.status == 2, settleAnimation = false)?.drawable
            fun ratio(drawable: Drawable): Float {
                val stockSize = runCatching { contract?.size?.invoke(palette, drawable) as? Int }.getOrNull()
                    ?: when (drawable) {
                        is AnimatedVectorDrawable -> nativeDiameter
                        is BitmapDrawable -> bitmapSize
                        else -> vectorSize
                    }
                return if (stockSize != null && nativeDiameter != null) (stockSize.toFloat() / nativeDiameter).coerceIn(0f, 1f)
                    else .5f
            }
            val animate = visible && previous != null && runCatching {
                if (contract != null && palette != null) {
                    contract.disabled.invoke(null, systemUi) != true &&
                        contract.shouldAnimate.invoke(palette, token.status, token.activeColor, previous.status,
                            previous.activeColor, previous.spec, token.spec, true) == true
                } else token.status != previous.status && token.status != 0
            }.getOrDefault(false)
            fun stillFrame(art: Drawable, settle: Boolean = true): Glyph? {
                art.setTint(Color.WHITE)
                if (settle && art is AnimatedVectorDrawable) runCatching {
                    runCatching { contract?.forceOnUi?.invoke(null, art) }
                    StaticTileGlyph.finish(art)
                }
                val frame = runCatching { raster(art, 128) }.getOrNull() ?: return null
                val bounds = visibleBounds(frame)
                if (bounds != null) return Glyph(BitmapDrawable(context.resources, frame), ratio(art), bounds, false)
                frame.recycle()
                return null
            }
            // Use the state provider with the same themed context as the real QS icon.
            // A resource lookup is only a fallback for missing or empty frames.
            val live = load(token, getDrawable)
            val themed = live?.let { stillFrame(it) } ?: load(token, getInvisibleDrawable)?.let { stillFrame(it) }
            val cardStill = if (network && themed == null) networkArt()?.let { stillFrame(it) } else null
            val cardFirstFrame = if (network && themed == null && cardStill == null)
                networkArt()?.let { stillFrame(it, settle = false) } else null
            val still = themed ?: cardStill ?: cardFirstFrame ?: run {
                val fallback = icons.forControl(key) ?: return null
                val art = fallback.drawable.constantState?.newDrawable()?.mutate() ?: rasterCopy(fallback.drawable)
                stillFrame(art)?.copy(ratio = icons.stackGlyphRatio(fallback)) ?: return null
            }
            if (frames[key]?.first != token) {
                frames[key] = token to still
                SystemUiControlOrder.reportStackIcon(context, key, (still.drawable as BitmapDrawable).bitmap, still.ratio)
            }
            if (!animate || cardFirstFrame != null || (themed != null && live !is AnimatedVectorDrawable)) return still
            val animated = (if (cardStill != null) networkArt() else load(token, getDrawable)) as? AnimatedVectorDrawable
                ?: return still
            animated.setTint(Color.WHITE)
            runCatching { contract?.forceOnUi?.invoke(null, animated) }
            return Glyph(animated, ratio(animated), still.visibleBounds, true)
        }

        private fun rasterCopy(source: Drawable): Drawable =
            BitmapDrawable(context.resources, raster(source, 64))
    }

    companion object {
        fun verifyNetworkGlyphs(context: Context): Int {
            val icons = ControlCenterIcons(context)
            var cases = 0
            for (key in listOf("card:wifi", "card:cell")) for (active in listOf(false, true)) {
                val initial = checkNotNull(icons.cardIcon(key, active, settleAnimation = false))
                val settled = checkNotNull(icons.cardIcon(key, active))
                fun visible(art: Drawable): Boolean {
                    val image = raster(art, 96)
                    return try { visibleBounds(image) != null } finally { image.recycle() }
                }
                check(visible(settled.drawable) || visible(initial.drawable)) { "Missing network glyph: $key active=$active" }
                cases++
            }
            return cases
        }

        private fun raster(drawable: Drawable, size: Int): Bitmap {
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val saved = Rect(drawable.bounds)
            try {
                drawable.setBounds(0, 0, size, size)
                drawable.draw(Canvas(bitmap))
            } finally {
                drawable.bounds = saved
            }
            return bitmap
        }

    }
}
