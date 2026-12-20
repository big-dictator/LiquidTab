@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package io.github.offlineglass.hook.adapters.xhs

import io.github.neoruaa.glasmio.glass.GlassDiffusionFillWeights
import io.github.neoruaa.glasmio.glass.NavigationGlassGeometryProfile
import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial
import io.github.offlineglass.config.GlasmioFace
import androidx.compose.runtime.mutableStateOf
import io.github.neoruaa.glasmio.glass.NavigationMaterialRecipe

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.hook.HookConfigReader
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.Color
import io.github.offlineglass.config.GlassConfig

internal object XhsGlassFace {
    private const val native = GlassConfig.DEFAULT_GLASMIO_TRANSPARENCY
    // A missing override leaves Glasmio components used by other themes untouched.
    private val current = mutableStateOf<GlasmioFace?>(null)
    val face: GlasmioFace? get() = current.value
    private val independentTint = mutableFloatStateOf(-1f)
    private val appOpacity = mutableFloatStateOf(1f)
    private val absoluteFill = mutableFloatStateOf(-1f)
    val transparency: Float get() {
        val base = independentTint.floatValue.takeIf { it >= 0f } ?: face?.transparency ?: native
        val scale = appOpacity.floatValue
        return if (scale == 1f) base else 100f - (100f - base) * scale
    }

    // One canonical config per host process. Preview broadcasts change only the
    // global value, never an explicitly chosen independent bar tint.
    fun commitBar(config: GlassConfig, independent: Boolean, navigation: Boolean, absoluteOpacity: Float? = null) {
        if (independent) absoluteFill.floatValue = absoluteOpacity?.coerceIn(0f, 1f) ?: -1f
        // Only the primary bar publishes the per-app control. A player or
        // auxiliary panel may carry a derived config and must not reset it.
        if (navigation) appOpacity.floatValue = config.spotifyBarOpacity.coerceIn(0f, 1f)
        if (independent) independentTint.floatValue =
            if (config.hasShortVideoTint) config.shortVideoBarTransparency else -1f
        commit(config.activeGlasmioFace)
    }
    private val main = Handler(Looper.getMainLooper())
    private var saved: GlasmioFace? = null
    private var lastFrame = 0L
    private var registered = false
    private var previewing = false
    private val restore = Runnable {
        previewing = false
        current.value = saved
    }

    // One process-wide value. Detached rows and background activities must never
    // publish their own delayed copy while another scene is visible.
    fun commit(value: GlasmioFace?) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { commit(value) }
            return
        }
        if (value == null && previewing) {
            main.removeCallbacks(restore)
            previewing = false
        }
        saved = value
        if (!previewing) current.value = value
    }

    fun listen(context: Context) {
        if (registered) return
        val app = context.applicationContext
        if (saved == null) HookConfigReader.cachedSnapshot(app.packageName)?.let { commit(it.activeGlasmioFace) }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val time = intent.getLongExtra(ConfigContract.KEY_PREVIEW_TIME, 0L)
                val previous = face ?: return
                val value = GlasmioFace(
                    intent.getFloatExtra(ConfigContract.KEY_GLASMIO_TRANSPARENCY, Float.NaN),
                    intent.getFloatExtra(ConfigContract.KEY_GLASMIO_DIFFUSION_FILL, previous.diffusionFill),
                    intent.getFloatExtra(ConfigContract.KEY_GLASMIO_BLEND_WEIGHT, previous.blendWeight),
                    intent.getFloatExtra(ConfigContract.KEY_GLASMIO_DARK_ROLL_OFF, previous.darkRollOff),
                    intent.getFloatExtra(ConfigContract.KEY_GLASMIO_BLUR_RADIUS, previous.blurRadius),
                )
                if (time <= lastFrame || SystemClock.elapsedRealtimeNanos() - time !in 0L..1_500_000_000L ||
                    value.transparency !in 0f..100f || value.diffusionFill !in 0f..GlassConfig.MAX_GLASMIO_DIFFUSION_FILL ||
                    value.blendWeight !in 0f..100f || value.darkRollOff !in 0f..100f ||
                    value.blurRadius !in 0f..GlassConfig.MAX_GLASMIO_BLUR_RADIUS) return
                lastFrame = time
                previewing = true
                current.value = value
                main.removeCallbacks(restore)
                main.postDelayed(restore, 1500L)
            }
        }
        runCatching {
            app.registerReceiver(receiver, IntentFilter(ConfigContract.ACTION_GLASMIO_PREVIEW),
                ConfigContract.CONFIG_SYNC_PERMISSION, main, Context.RECEIVER_EXPORTED)
            registered = true
        }.onFailure { android.util.Log.w("LiquidTabXhs", "Glass preview unavailable", it) }
    }

    // Scale the resolved weights, never the shared fillOpacity input. This
    // preserves native transition progress and the light/dark interpolation.
    @JvmStatic fun adjustWeights(original: GlassDiffusionFillWeights): GlassDiffusionFillWeights {
        if (absoluteFill.floatValue >= 0f) return GlassDiffusionFillWeights(0f, 0f, 0f)
        val state = face ?: return original
        val mix = state.blendWeight / 100f
        val fog = state.diffusionFill / 100f
        if (mix == 1f && fog == 1f) return original
        // Extra strength is equivalent to repeated SRC_OVER layers, collapsed
        // into one alpha. A linear multiplier above 1 would extrapolate colors.
        val a = original.normal
        val normal = when {
            fog <= 1f -> a * fog
            fog <= 2f -> a + (1f - a) * a * (fog - 1f)
            else -> 1f - (1f - a) * (1f - a) * (1f - a * (fog - 2f))
        }
        return GlassDiffusionFillWeights(original.darken * mix, original.lighten * mix, normal.coerceIn(0f, 1f))
    }

    @JvmStatic fun blurProfile(
        original: NavigationGlassGeometryProfile,
        clear: Boolean,
        requested: Float,
    ): NavigationGlassGeometryProfile {
        if (clear || (requested >= 0f && (face?.blurRadius ?: 0f) <= 0f)) return original
        // The stock size ramp zeros both blur weights on controls <= 64 dp.
        // Use the selected radius at the centre, taper to the native half-radius
        // rim, and leave displacement, capture scale and outline unchanged.
        return original.copy(mainBlurAlpha0 = 1f, mainBlurAlpha1 = .5f)
    }

    // A private Compose snapshot lets the debug probe use the real filter
    // without ever publishing its synthetic values to a visible surface.
    internal fun <T> probeFace(value: GlasmioFace, block: () -> T): T {
        check(io.github.offlineglass.BuildConfig.DEBUG)
        val snapshot = androidx.compose.runtime.snapshots.Snapshot.takeMutableSnapshot()
        return try {
            snapshot.enter { current.value = value; block() }
        } finally {
            snapshot.dispose()
        }
    }

    @JvmStatic fun mainRadius(original: Float, density: Float, clear: Boolean, requested: Float): Float =
        if (!clear && requested < 0f) -requested else mainRadius(original, density, clear)

    @JvmStatic fun mainRadius(original: Float, density: Float, clear: Boolean): Float {
        val active = face ?: return original
        return if (clear) original else active.blurRadius * density
    }

    @JvmStatic fun fillRadius(original: Float, density: Float, clear: Boolean): Float {
        val active = face ?: return original
        if (clear) return original
        if (absoluteFill.floatValue >= 0f || (active.diffusionFill == 0f && active.blendWeight == 0f)) return 0f
        // Regular glass normally samples the fill at 5 dp * 1.6. Preserve
        // that sample even with zero main blur, without another render pass.
        return maxOf(original, 8f * density)
    }

    @JvmStatic fun darkRollOff(original: Float): Float =
        if (absoluteFill.floatValue >= 0f) 0f else original * ((face?.darkRollOff ?: 100f) / 100f)

    @JvmStatic fun adjust(
        recipe: NavigationMaterialRecipe,
        material: NavigationGlassMaterial?,
    ): NavigationMaterialRecipe {
        val percent = transparency
        if (material == NavigationGlassMaterial.Clear) return recipe
        val opacity = absoluteFill.floatValue
        if (opacity >= 0f) {
            // Keep the optical pass, replacing the stock backing and color lift.
            val tint = if (recipe.faceFill.alpha > 0f) recipe.faceFill
                else if (recipe.darkFraction >= .5f) Color(0xFF202020) else Color.White
            return recipe.copy(nativeFace = false, black = 0f, white = 1f,
                saturation = 1f, faceFill = tint.copy(alpha = opacity))
        }
        if (percent == native) return recipe
        val face = recipe.faceFill
        if (percent < native) {
            val tint = if (recipe.darkFraction == 1f && face.alpha == 0f) Color(0xFF202020) else face
            val alpha = 1f - (1f - face.alpha) * percent / native
            return recipe.copy(faceFill = tint.copy(alpha = alpha.coerceIn(0f, 1f)))
        }
        // Fade the base tint to neutral. The native face must stay enabled
        // even at 100% transparency because it also applies dark roll-off.
        val weight = (100f - percent) / (100f - native)
        return recipe.copy(
            black = recipe.black * weight,
            white = 1f + (recipe.white - 1f) * weight,
            saturation = 1f + (recipe.saturation - 1f) * weight,
            faceFill = face.copy(alpha = face.alpha * weight),
        )
    }
}
