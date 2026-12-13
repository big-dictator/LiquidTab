@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package io.github.offlineglass.hook.adapters.xhs

import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial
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
    private val current = mutableFloatStateOf(native)
    private val independentTint = mutableFloatStateOf(-1f)
    private val appOpacity = mutableFloatStateOf(1f)
    private val absoluteFill = mutableFloatStateOf(-1f)
    val transparency: Float get() {
        val base = independentTint.floatValue.takeIf { it >= 0f } ?: current.floatValue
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
        commit(config.glasmioTransparency)
    }
    private val main = Handler(Looper.getMainLooper())
    private var saved: Float? = null
    private var lastFrame = 0L
    private var registered = false
    private var previewing = false
    private val restore = Runnable {
        previewing = false
        current.floatValue = saved ?: native
    }

    // One process-wide value. Detached rows and background activities must never
    // publish their own delayed copy while another scene is visible.
    fun commit(percent: Float) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { commit(percent) }
            return
        }
        saved = percent
        if (!previewing) current.floatValue = percent
    }

    fun listen(context: Context) {
        if (registered) return
        val app = context.applicationContext
        if (saved == null) HookConfigReader.cachedSnapshot(app.packageName)?.let { commit(it.glasmioTransparency) }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val time = intent.getLongExtra(ConfigContract.KEY_PREVIEW_TIME, 0L)
                val value = intent.getFloatExtra(ConfigContract.KEY_GLASMIO_TRANSPARENCY, Float.NaN)
                if (time <= lastFrame || SystemClock.elapsedRealtimeNanos() - time !in 0L..1_500_000_000L ||
                    value !in 0f..100f) return
                lastFrame = time
                previewing = true
                current.floatValue = value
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

    // Beyond the stock detent fade both the dark roll-off and the regular
    // darken/lighten/normal fills. Keep optical sampling, lens and rim intact.
    @JvmStatic fun backing(original: Float): Float {
        if (absoluteFill.floatValue >= 0f) return 0f
        val percent = transparency
        return if (percent <= native) original else original * ((100f - percent) / (100f - native))
    }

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
        // Even a zero-alpha fill still lifts black to .4 on the light face.
        // Approach the identity matrix, then bypass that color stage entirely.
        val weight = backing(1f)
        return recipe.copy(
            nativeFace = recipe.nativeFace && weight > 0f,
            black = recipe.black * weight,
            white = 1f + (recipe.white - 1f) * weight,
            saturation = 1f + (recipe.saturation - 1f) * weight,
            faceFill = face.copy(alpha = face.alpha * weight),
        )
    }
}
