package io.github.offlineglass.hook.adapters.amap

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.ViewGroup
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.setBottomBarSquircle
import io.github.offlineglass.rendering.BottomBarRefraction
import io.github.offlineglass.rendering.GlassEdgeHighlight
import io.github.offlineglass.rendering.NativeBackdropBlur
import io.github.offlineglass.rendering.NativeGlassEdge
import io.github.offlineglass.rendering.PostureGlass

/** Draw inside the padded container, behind all native search content. */
internal class AmapHomeMaterial(private val owner: ViewGroup) : Drawable() {
    private val container = owner.parent as ViewGroup
    private val shape = Path()
    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ambient = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.TRANSPARENT }
    private val edge = NativeGlassEdge()
    private val node = RenderNode("LiquidTab-Amap-HomeSearch")
    private val lens by lazy { PostureGlass.shader(GlassHostLayout.ROUNDED_RECT_REFRACTION_SHADER) }
    private var host: GlassHostLayout? = null
    private var settings: GlassConfig? = null
    private var dark = false
    private var density = 0f
    private var tint = 0
    private var x = 0f
    private var y = 0f
    private var effectDirty = true
    private var supported = backdrop != null
    private var reported = false
    var radius = 0f
        private set
    var blurPx = 0f
        private set

    fun configure(config: GlassConfig, bar: GlassHostLayout?, resume: Boolean) {
        val resources = owner.resources
        val night = bar?.isDarkGlass() ?: when (config.themeMode) {
            GlassConfig.THEME_DARK -> true
            GlassConfig.THEME_LIGHT -> false
            else -> config.systemDark ||
                resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        val base = bar?.surfaceContainerColor(night) ?: config.surfaceTintColor(night)
        val color = when {
            config.solidBarEnabled -> if (night) Color.rgb(32, 32, 32) else Color.WHITE
            config.glassmioEnabled -> (base and 0xffffff) or
                (((100f - config.glasmioTransparency) * 2.55f).toInt().coerceIn(0, 255) shl 24)
            else -> base
        }
        val scale = resources.displayMetrics.density
        val w = owner.width.toFloat()
        val h = owner.height.toFloat()
        val r = minOf(w, h) * config.cornerRadiusPercent.coerceIn(0f, 50f) / 100f
        val geometry = rect.width() != w || rect.height() != h || r != radius ||
            settings?.cornerSmoothing != config.cornerSmoothing
        if (!resume && !geometry && settings === config && host === bar && night == dark &&
            x == owner.x && y == owner.y && density == scale && tint == color) return
        if (geometry) {
            rect.set(0f, 0f, w, h)
            radius = r
            shape.setBottomBarSquircle(rect, r, config.cornerSmoothing)
        }
        x = owner.x
        y = owner.y
        host = bar
        dark = night
        density = scale
        tint = color
        settings = config
        blurPx = if (config.solidBarEnabled) 0f else scale * config.blurRadius
        effectDirty = true
        ambient.setShadowLayer(scale * 6f, 0f, 0f, if (night) 0x32ffffff else 0x38000000)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val config = settings ?: return
        if (rect.isEmpty) return
        val save = canvas.save()
        try {
            canvas.translate(x, y)
            val liquid = config.liquidGlassEnabled && !config.solidBarEnabled
            val motion = liquid && config.postureEffectsEnabled && container.hasWindowFocus()
            PostureGlass.track(container, motion)
            if (canvas.isHardwareAccelerated) {
                val shadow = canvas.save()
                canvas.clipOutPath(shape)
                PostureGlass.shadow(canvas, container, rect, 10f * density) {
                    canvas.drawPath(shape, ambient)
                }
                canvas.restoreToCount(shadow)
            }
            canvas.clipPath(shape)
            if (canvas.isHardwareAccelerated && supported && (liquid || blurPx > 0f)) {
                runCatching { drawBackdrop(canvas, config, liquid, motion) }.onFailure {
                    supported = false
                    Log.w(AmapHomeSearch.TAG, "Window backdrop effect rejected", it)
                }
            }
            paint.color = tint
            canvas.drawRect(rect, paint)
            if (config.outlineEnabled) {
                val bar = host
                if (bar != null && !config.glassmioEnabled && liquid) {
                    bar.drawAccessoryPanelHighlight(canvas, rect, radius, shape)
                } else {
                    edge.draw(canvas, shape, density, dark,
                        GlassEdgeHighlight.panelLightAlpha(dark, if (dark) config.darkBarHighlightStrength else 1f),
                        parentClips = true)
                }
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }

    // Filter the current HWUI backdrop at its actual traversal position. In particular,
    // no clear punch, replay of the map branch or re-recording of a scrolling feed.
    private fun drawBackdrop(canvas: Canvas, config: GlassConfig, liquid: Boolean, motion: Boolean) {
        val w = rect.width()
        val h = rect.height()
        if (effectDirty || !node.hasDisplayList()) {
            node.setPosition(0, 0, w.toInt(), h.toInt())
            if (!node.hasDisplayList()) {
                node.beginRecording()
                node.endRecording()
            }
            if (liquid) {
                lens.setFloatUniform("size", w, h)
                lens.setFloatUniform("safeSampleBounds", .5f, .5f, w - .5f, h - .5f)
                lens.setFloatUniform("cornerRadii", radius, radius, radius, radius)
                lens.setFloatUniform("refractionHeight", BottomBarRefraction.depthPx(24f * density, h, density))
                lens.setFloatUniform("refractionAmount", -24f * density * PostureGlass.REFRACTION_SCALE * config.refractionScale)
                lens.setFloatUniform("refractionReduction", 1f - config.refractionScale)
            }
        }
        if (liquid) PostureGlass.sync(lens, container, motion, config.liquidViscosity,
            config.flowHorizontalStrength, config.flowVerticalStrength)
        val changed = liquid && PostureGlass.effectChanged(lens)
        if (effectDirty || changed) {
            val blur = NativeBackdropBlur.effect(blurPx)
            val effect = if (liquid) RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(lens, "content"), blur) else blur
            checkNotNull(backdrop).invoke(node, effect)
            effectDirty = false
        }
        canvas.drawRenderNode(node)
        if (!reported) {
            reported = true
            Log.i(AmapHomeSearch.TAG, "Window backdrop active ${w}x$h liquid=$liquid blur=$blurPx tint=${Color.alpha(tint)}")
        }
    }

    fun pause() = PostureGlass.track(container, false)
    fun release() {
        settings = null
        host = null
        node.discardDisplayList()
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Drawable opacity") override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        private val backdrop by lazy {
            runCatching {
                RenderNode::class.java.getDeclaredMethod("setBackdropRenderEffect", RenderEffect::class.java).apply {
                    require(returnType == Boolean::class.javaPrimitiveType)
                    isAccessible = true
                }
            }.onFailure { Log.w(AmapHomeSearch.TAG, "No HWUI backdrop filter", it) }.getOrNull()
        }
    }
}
