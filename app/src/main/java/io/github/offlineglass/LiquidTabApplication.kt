package io.github.offlineglass

import android.app.Application
import io.github.offlineglass.config.ModernSettingsBridge

class LiquidTabApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ModernSettingsBridge.initialize(this)
        io.github.offlineglass.config.LocalSettings.applyFormalDefaultsOnce(this)
        io.github.offlineglass.hook.adapters.apple_music.RetiredAppleMusicIconOverlay.schedule(this)
        io.github.offlineglass.hook.adapters.mi_home.HomeRootController.ensureStarted(this)
    }
}
