package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.hook.adapters.AdapterBarLayout
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import io.github.offlineglass.hook.adapters.AdapterNavigationFrame
import io.github.offlineglass.hook.adapters.TargetAdapter

/** Domestic Bilibili's app-owned bottom navigation policy and artwork. */
internal object BilibiliAdapter : TargetAdapter {
    override val key = "bilibili"
    override val glasmioTabLabels get() = targetSpec.entryLabels
    override val staticGlasmioArtwork = true
    override val homeOnlyNavigation: Boolean get() = io.github.offlineglass.BuildConfig.BETA_BUILD
    override fun installHooks(
        lpparam: io.github.offlineglass.hook.compat.callbacks.XC_LoadPackage.LoadPackageParam,
        spec: io.github.offlineglass.targets.TargetSpec,
    ) {
        // Optional comment/splash compatibility must never prevent home lifecycle hooks.
        if (io.github.offlineglass.BuildConfig.BETA_BUILD) return
        if (lpparam.processName == "tv.danmaku.bili:web") {
            BilibiliWebInsetsHooks.install()
            return
        }
        listOf<Pair<String, () -> Unit>>(
            "author space insets" to { BilibiliWebInsetsHooks.install(authorSpace = true) },
            "video ambient" to { BilibiliVideoAmbient.install(lpparam.classLoader) },
            "shop dormancy" to { BilibiliShopDormancy.install(lpparam.classLoader) },
            "splash" to { BilibiliSplashHooks.install(lpparam.classLoader) },
            "comment chrome" to { BilibiliCommentChromeHooks.install(lpparam.classLoader) },
            "detail insets" to {
                val host = BilibiliCommentBinding.viewport
                BilibiliDetailInsetsHooks.install(lpparam.classLoader, nativeCommentViewport = { host?.isInstance(it) == true })
                if (host != null) {
                    BilibiliDetailInsetsHooks.bindCommentViewportDispatch(host)
                    BilibiliDetailInsetsHooks.bindCompatViewportReader(lpparam.classLoader, host)
                }
            },
            "comment viewport" to { BilibiliCommentViewportHooks.install(lpparam.classLoader) },
            "story comments" to { BilibiliStoryCommentHooks.install(lpparam.classLoader) },
            "story video viewport" to { BilibiliStoryVideoViewport.install(lpparam.classLoader) },
            "playlist glass" to { BilibiliPlaylistGlassHooks.install() },
            "search page" to { BilibiliSearchPage.install() },
            "home layout" to { BilibiliHomeLayoutHooks.install(lpparam.classLoader) },
            "home feed edges" to { BilibiliHomeFeedEdges.install(lpparam.classLoader, spec.packageName) },
        ).forEach { (name, install) ->
            runCatching(install).onFailure { XposedBridge.log("LiquidTab Bilibili $name: $it") }
        }
    }
    override fun acceptPushedConfig(config: GlassConfig): Boolean {
        BilibiliHomeFeedEdges.configChanged("tv.danmaku.bili", config)
        BilibiliSearchPage.configChanged(config)
        return false
    }
    override val ownsNavigationFinding = true
    override fun configureNavigationInsets(decor: View, enabled: Boolean) {
        if (!io.github.offlineglass.BuildConfig.BETA_BUILD) BilibiliMainInsets.configure(decor, enabled)
    }
    override val recheckNavigationBindingOnLayout = true
    override val keepNavigationOverlayOnTop = true
    override fun acceptsNavigationSource(navigation: ViewGroup): Boolean = isHomeNavigation(navigation)
    override fun findNavigation(root: View, spec: io.github.offlineglass.targets.TargetSpec): NavigationCandidate? {
        val navigation = AdapterNavigationSearch.findFirst(root) {
            isHomeNavigation(it) && it.isAttachedToWindow && it.isShown && it.width > 0 && it.height > 0
        } ?: return null
        return NavigationCandidate(navigation, 5, 1_000)
    }
    private fun isHomeNavigation(view: ViewGroup): Boolean {
        var type: Class<*>? = view.javaClass
        while (type != null) {
            if (type.name == "com.bilibili.lib.homepage.widget.TabHost") return true
            if (type.name == "tv.danmaku.bili.home.components.bottomtab.WindowAwareComposeView" &&
                AdapterNavigationSearch.resourceEntryName(view) == "tab_host") return true
            type = type.superclass
        }
        return false
    }
    // The renderer draws each panel shadow; the host outline spans both panels.
    override val suppressPlatformElevation = true
    override val continuousIndicatorMask = true
    override val ownsNavigationTap = true
    override fun createNavigationState(context: android.content.Context): io.github.offlineglass.hook.adapters.AppNavigationState =
        BilibiliNavigationState()
    override val foregroundNavigationOverSelection = true
    override fun compactHostWidth(config: GlassConfig, density: Float, height: Int, tabRowWidth: (Int) -> Int) =
        twoTabCompoundWidth(config, 5, density, height, tabRowWidth)
    override val usesNavigationOpticalMix = true
    override val persistentNavigationOpticalMix = true
    private fun detachedActionIndex(config: GlassConfig): Int? = when {
        config.bilibiliDetachedSearch && config.hiddenMask and 31 != 0 -> SEARCH_INDEX
        config.detachedPublish && config.hiddenMask and (1 shl PUBLISH_INDEX) == 0 -> PUBLISH_INDEX
        else -> null
    }

    private fun navigationMask(config: GlassConfig, action: Int): Int =
        31 and config.hiddenMask.inv() and (1 shl action).inv()

    override fun barLayout(config: GlassConfig, width: Int, height: Int, density: Float,
        slots: Int): AdapterBarLayout? {
        if (slots != 5 || height <= 0 || width <= height + 12f * density) return null
        val action = detachedActionIndex(config) ?: return null
        val mask = navigationMask(config, action)
        val navigation = (0 until slots).filter { mask and (1 shl it) != 0 }
        if (navigation.isEmpty()) return null
        val actionLeft = width - height.toFloat()
        return AdapterBarLayout(
            mainWidth = actionLeft - 12f * density, actionLeft = actionLeft,
            actionSize = height.toFloat(), actionIndex = action, navigationIndices = navigation,
            actionFillColor = if (action == PUBLISH_INDEX) accentColor else null,
        )
    }
    override val ownsNavigationDrawing = true
    override val usesContentDarkMode = true
    override val sceneVisibilityAnimation = true
    override val drawsNavigationInOptics = true
    override val accentColor: Int = 0xFFFB7299.toInt()
    override val sourceIconScale = 1.15f
    override val sourceTextTranslationDp = 4f
    override val sourceIconTranslationDp = 0f
    override val snapIndicatorToSelectionOnRebind = true
    override val refreshHostGeometryOnRebind = true
    override fun screenReferenceHeight(rootHeight: Int?, displayHeight: Int): Int =
        maxOf(rootHeight ?: 0, displayHeight)

    const val PUBLISH_INDEX = 2
    const val SEARCH_INDEX = 5
    const val SHOP_INDEX = 3
    override fun drawNavigation(canvas: Canvas, frame: AdapterNavigationFrame) =
        BilibiliRenderer.draw(canvas, frame)
    override fun hookSignals() = io.github.offlineglass.hook.adapters.bilibili.hookSignals()
}
