@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package io.github.offlineglass.hook.adapters.apple_music

import android.graphics.Canvas
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.DefaultGlassDiffusion
import io.github.neoruaa.glasmio.glass.NativeGlassCompletion
import io.github.neoruaa.glasmio.glass.NavigationMaterialRecipe
import io.github.neoruaa.glasmio.glass.completeNativeFilteredGlass
import io.github.neoruaa.glasmio.glass.navigationGlassGeometryProfile
import io.github.neoruaa.glasmio.glass.render.BackdropEffectScopeImpl
import io.github.neoruaa.glasmio.glass.render.effects.lens
import io.github.offlineglass.hook.adapters.xhs.XhsGlassFace
import kotlin.math.ceil

/** Apple Music already provides a live Haze source and owns the foreground
 * and gestures. Use Glasmio's filtered-control pipeline without mounting
 * another AndroidComposeView and a material atlas for each native modifier. */
internal class AppleMusicArtistLens(
    val width: Int, val height: Int, val radius: Float, val density: Float,
) {
    private val profile = navigationGlassGeometryProfile(minOf(width, height) / density)
    private val inset = ceil(.53333333f * density + 1f).toInt()
    private val base = IntSize(width + 2 * inset, height + 2 * inset)
    private val shape = ContinuousRoundedRectangle(with(Density(density)) { radius.toDp() })
    private val scope: BackdropEffectScopeImpl = object : BackdropEffectScopeImpl() {
        override val shape get() = this@AppleMusicArtistLens.shape
    }
    private val frost = RenderNode("AppleMusic-Glasmio-frost")
    private val face = RenderNode("AppleMusic-Glasmio-lens")
    private var lastDark = false
    private var lastTint = Float.NaN
    private var lastTransparency = Float.NaN
    private val optics: RenderEffect

    init {
        val scale = profile.captureScale
        val blur = profile.blurRadius * density * scale
        frost.setPosition(0, 0, ceil(base.width * scale).toInt(), ceil(base.height * scale).toInt())
        frost.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP))
        face.setPosition(-inset, -inset, width + inset, height + inset)
        scope.size = Size(width.toFloat(), height.toFloat())
        scope.density = density
        scope.padding = inset.toFloat()
        scope.lens(profile.innerHeight * density, profile.innerAmount * density,
            depthEffect = true, outerRefractionHeight = profile.outerHeight * density,
            outerRefractionAmount = profile.outerAmount * density)
        optics = checkNotNull(scope.renderEffect).asAndroidRenderEffect()
    }

    fun needsMaterial(dark: Boolean, tint: Float) = lastTint != tint || lastDark != dark ||
        lastTransparency != XhsGlassFace.transparency

    fun update(input: RenderNode, dark: Boolean, tint: Float, changed: Boolean) {
        val baseChanged = lastDark != dark
        if (needsMaterial(dark, tint)) {
            val recipe = NavigationMaterialRecipe.resolve(dark, null, glassDiffusion = DefaultGlassDiffusion * tint)
            val material = NativeGlassCompletion(recipe, dark, 0f, outputSize = scope.size,
                outputDensity = density, highlightAlpha = 1f)
            // The raw and filtered regions alias one texture. Keep edge coverage,
            // highlight and the refracted output at the original pixel size.
            val finish = scope.completeNativeFilteredGlass(base, null, dark, null, 1f,
                completion = material, opticalRect = IntRect(0, 0, base.width, base.height), storageSize = base)
            check(scope.nativeMaterialCompleted)
            face.setRenderEffect(RenderEffect.createChainEffect(finish, optics))
            lastDark = dark
            lastTint = tint
            lastTransparency = XhsGlassFace.transparency
        }
        if (changed || baseChanged || !frost.hasDisplayList()) {
            val scene = frost.beginRecording()
            try {
                scene.drawColor(if (dark) 0xff17171a.toInt() else android.graphics.Color.WHITE)
                scene.scale(profile.captureScale, profile.captureScale)
                scene.translate(inset.toFloat(), inset.toFloat())
                scene.drawRenderNode(input)
            } finally { frost.endRecording() }
        }
        if (!face.hasDisplayList()) {
            val output = face.beginRecording()
            try {
                output.scale(1f / profile.captureScale, 1f / profile.captureScale)
                output.drawRenderNode(frost)
            } finally { face.endRecording() }
        }
    }

    fun draw(canvas: Canvas) = canvas.drawRenderNode(face)

    fun release() {
        face.discardDisplayList()
        frost.discardDisplayList()
    }
}
