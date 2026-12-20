package io.github.offlineglass.hook.adapters.netease

import android.view.View
import android.view.ViewGroup
import android.content.Context
import android.app.Activity
import android.os.Bundle
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.XposedHelpers
import io.github.offlineglass.hook.compat.callbacks.XC_LoadPackage
import io.github.offlineglass.hook.NavigationCandidate
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import io.github.offlineglass.hook.adapters.TargetAdapter
import io.github.offlineglass.hook.adapters.TargetHookSignal
import io.github.offlineglass.targets.TargetSpec

/** CloudMusic 9.5.x navigation, mini-player sub-pages, and VIP banner hooks. */
internal object NeteaseAdapter : TargetAdapter {
    private val viewportHookedClasses = HashSet<Class<*>>()
    override val key = "netease"
    override val alwaysFullTabWidth = true
    override val useGlasmioContour = true
    override val managesNativeTabVisibility = true
    override val ownsNavigationTap = true
    override val managesHostSiblingOrder = true
    override val snapIndicatorToSelectionOnRebind = true
    override fun estimateSlotCount(group: ViewGroup, spec: TargetSpec) =
        if (acceptsNavigationSource(group)) NETEASE_LABELS.size else 0
    override fun acceptsNavigationSource(navigation: ViewGroup) =
        if (navigation.javaClass.name == NETEASE_NAVIGATION_TAB_LAYOUT_CLASS)
            NeteaseTabs.read(navigation) != null
        else AdapterNavigationSearch.resourceEntryName(navigation) in miniPlayerIds
    private val miniPlayerIds = setOf("minPlayerBarContainer", "minPlayerBar", "miniPlayBarReallyRoot")
    override val recheckNavigationBindingOnLayout = true
    override fun normalizeConfig(config: io.github.offlineglass.config.GlassConfig) =
        config.copy(hiddenMask = config.hiddenMask and 6.inv())

    override fun acceptPushedConfig(config: io.github.offlineglass.config.GlassConfig): Boolean {
        NeteaseTabsSync.onConfig(config.hiddenMask and 6)
        return false
    }
    override fun surfaceOpacityScale(config: io.github.offlineglass.config.GlassConfig) = config.spotifyBarOpacity
    // The same finder can return a mini-player outside the home navigation.
    // Playback/queue actions are not page visits and must remain immediate.
    override fun isFirstVisitPage(source: ViewGroup, index: Int, slots: Int): Boolean =
        source.javaClass.name == "com.netease.cloudmusic.theme.ui.NavigationTabLayout"
    // The mini-player skin and 心动-page state are maintained from the host's
    // pre-draw callback. Keep that callback enabled after moving them here.
    override val hasPerFrameScene = true
    override val allowRenderNodeRefresh = true
    override val suppressPlatformElevation = true
    override val ownsNavigationFinding = true
    override val ownsNavigationDrawing = true
    override val keepNavigationSourceVisible = true

    override fun createNavigationState(context: Context) = NeteaseNavigationState(context)

    override fun findNavigation(root: View, spec: TargetSpec): NavigationCandidate? {
        val navigation = AdapterNavigationSearch.findFirst(root) { view ->
            view.javaClass.name == "com.netease.cloudmusic.theme.ui.NavigationTabLayout" &&
                view.isAttachedToWindow && view.visibility == View.VISIBLE &&
                view.width > 0 && view.height > 0 && view.childCount in 2..4
        }
        if (navigation != null) {
            if (NeteaseTabs.read(navigation) == null) return null
            return NavigationCandidate(navigation, NETEASE_LABELS.size, 1_000)
        }
        val miniPlayer = AdapterNavigationSearch.findFirst(root) { view ->
            view.isAttachedToWindow && view.visibility == View.VISIBLE &&
                view.width > 0 && view.height > 0 &&
                AdapterNavigationSearch.resourceEntryName(view) in miniPlayerIds
        }
        return miniPlayer?.let { NavigationCandidate(it, 4, 900) }
    }

    override fun hookSignals() = listOf(
        TargetHookSignal("com.netease.cloudmusic.theme.ui.NavigationTabLayout", listOf("onAttachedToWindow")),
        TargetHookSignal("com.netease.cloudmusic.activity.MainActivity", listOf("onDrawerOpened", "onDrawerClosed")),
        TargetHookSignal("com.netease.cloudmusic.music.biz.recentplay.ui.activity.MyRecentPlayActivity", listOf("onCreate", "onResume")),
        TargetHookSignal("com.netease.cloudmusic.music.biz.rn.activity.MainProcessRNActivity", listOf("onCreate", "onResume")),
    )

    override fun installHooks(lpparam: XC_LoadPackage.LoadPackageParam, spec: TargetSpec) {
        installSplashAdHooks(lpparam.classLoader)
        // These two exact promo views own the image/colour plate above the
        // mini-player. Hiding only their text leaves that plate behind.
        val promoTypes = listOf(
            "com.netease.cloudmusic.module.minibar.widget.VipRenewPopupMinibarGuideView",
            "com.netease.cloudmusic.ui.ad.dslview.common.AdMinibarGuideDSLView",
        ).mapNotNull { name -> runCatching { Class.forName(name, false, lpparam.classLoader) }.getOrNull() }
        runCatching {
            XposedBridge.hookAllMethods(View::class.java, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? View ?: return
                    if (!NeteasePromoVisibilityGuard.owns(view) && promoTypes.none { it.isInstance(view) }) return
                    if (promoTypes.any { it.isInstance(view) }) {
                        NeteasePromoVisibilityGuard.hideAdContainer(view)
                    } else NeteasePromoVisibilityGuard.hide(view)
                }
            })
            XposedBridge.hookAllMethods(View::class.java, "setVisibility", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? View ?: return
                    if (NeteasePromoVisibilityGuard.owns(view) || promoTypes.any { it.isInstance(view) }) {
                        param.args[0] = View.GONE
                    }
                }
            })
        }
        // Bind the stable, semantic promotion views. Their plugin class names
        // are obfuscated and change independently of the view contract.
        runCatching {
            val guide = Class.forName(
                "com.netease.cloudmusic.module.minibar.widget.VipRenewPopupMinibarGuideView",
                false, lpparam.classLoader,
            )
            guide.declaredMethods.filter {
                it.returnType == Void.TYPE && it.parameterTypes.size == 1 &&
                    it.parameterTypes[0].simpleName == "MinibarVipRenewPopupGuideResource"
            }.map { it.name }.distinct().forEach { method ->
                XposedBridge.hookAllMethods(guide, method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        (param.thisObject as? View)?.let {
                            it.animate().cancel()
                            it.visibility = View.GONE
                            it.background = null
                            it.foreground = null
                        }
                        param.result = null
                    }
                })
            }
        }
        runCatching {
            val container = XposedHelpers.findClass(
                "com.netease.cloudmusic.module.minibar.widget.MiniBarContainer",
                lpparam.classLoader,
            )
            XposedBridge.hookAllMethods(container, "setMinibarVipTextVisibility", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.args[0] = View.GONE
                }
            })
        }
        runCatching {
            val banner = XposedHelpers.findClass(
                "com.netease.cloudmusic.ui.ad.dslview.common.AdMinibarGuideDSLView",
                lpparam.classLoader,
            )
            XposedBridge.hookAllMethods(banner, "setVisibility", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.args[0] = View.GONE
                }
            })
            XposedBridge.hookAllMethods(banner, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? View)?.let(NeteasePromoVisibilityGuard::hideAdContainer)
                }
            })
            // GaiaX binds the ad after the wrapper has been created. Its
            // MinibarNewStyleHintRootView can keep drawing a background even
            // when the nested AdMinibarGuideDSLView is GONE.
            XposedBridge.hookAllMethods(banner, "onBindData", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? View)?.let(NeteasePromoVisibilityGuard::hideAdContainer)
                }
            })
        }
    }

    private fun installSplashAdHooks(loader: ClassLoader) {
        // The loading page has two independent visual callbacks: an AdInfo
        // fragment and a launcher photograph. Both belong to the same native
        // loading delegate, whose delay route is identified by its full type
        // signature. Keep the native redirect/login decision in that delegate.
        runCatching {
            val loading = Class.forName("com.netease.cloudmusic.activity.LoadingActivity", false, loader)
            val adInfo = Class.forName("com.netease.cloudmusic.module.ad.meta.AdInfo", false, loader)
            val launcherPhoto = Class.forName(
                "com.netease.cloudmusic.module.launcher.model.LauncherPhotoResource", false, loader,
            )
            val adCallbacks = loading.declaredMethods.filter { method ->
                method.returnType == Void.TYPE && method.parameterTypes.contentEquals(
                    arrayOf(adInfo, Int::class.javaPrimitiveType, Long::class.javaPrimitiveType))
            }
            val photoCallbacks = loading.declaredMethods.filter { method ->
                method.returnType == Void.TYPE && method.parameterTypes.contentEquals(arrayOf(launcherPhoto))
            }
            val continueRoutes = loading.declaredMethods.filter { method ->
                method.returnType == Void.TYPE && method.parameterTypes.contentEquals(
                    arrayOf(Long::class.javaPrimitiveType, String::class.java, adInfo, Boolean::class.javaPrimitiveType))
            }
            if (adCallbacks.size == 1 && photoCallbacks.size == 1 && continueRoutes.size == 1) {
                val continueRoute = continueRoutes.single().apply { isAccessible = true }
                val skipVisual = object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        if (activity.isFinishing) return
                        if (runCatching {
                            continueRoute.invoke(activity, 0L, "liquidtab_skip_launch_ad", null, true)
                        }.isSuccess) param.result = null
                    }
                }
                XposedBridge.hookMethod(adCallbacks.single(), skipVisual)
                XposedBridge.hookMethod(photoCallbacks.single(), skipVisual)
            }
        }
        runCatching {
            val adActivity = Class.forName("com.netease.cloudmusic.activity.LoadingAdActivity", false, loader)
            XposedBridge.hookAllMethods(adActivity, "onCreate", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? Activity)?.window?.decorView?.alpha = 0f
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? Activity)?.finish()
                }
            })
        }
    }

    /** Keep the app's content viewport fitted without leaking NetEase classes into the host. */
    override fun suppressNativeBottomChrome(navigation: android.view.ViewGroup) {
        val ownerClass = (navigation.parent as? android.view.ViewGroup)?.javaClass ?: return
        synchronized(viewportHookedClasses) {
            if (!viewportHookedClasses.add(ownerClass)) return
        }
        fun extend(parent: android.view.ViewGroup, remeasure: Boolean) {
            val id = parent.resources.getIdentifier(
                "mainActivityViewPager", "id", "com.netease.cloudmusic",
            )
            if (id == 0) return
            val pager = parent.findViewById<View>(id) ?: return
            val wantedHeight = parent.measuredHeight - pager.top
            val wantedWidth = parent.measuredWidth - pager.left - parent.paddingRight
            if (wantedHeight <= 0 || wantedWidth <= 0) return
            if (remeasure && (pager.measuredHeight != wantedHeight || pager.measuredWidth != wantedWidth)) {
                pager.measure(
                    View.MeasureSpec.makeMeasureSpec(wantedWidth, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(wantedHeight, View.MeasureSpec.EXACTLY),
                )
            }
            if (!remeasure && (pager.height != wantedHeight || pager.width != wantedWidth)) {
                pager.layout(pager.left, pager.top, pager.left + wantedWidth, pager.top + wantedHeight)
            }
            parent.clipChildren = false
            parent.clipToPadding = false
        }
        XposedBridge.hookAllMethods(ownerClass, "onMeasure", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                (param.thisObject as? android.view.ViewGroup)?.let { extend(it, true) }
            }
        })
        XposedBridge.hookAllMethods(ownerClass, "onLayout", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                (param.thisObject as? android.view.ViewGroup)?.let { extend(it, false) }
            }
        })
    }
}

/** Only the identified mini-player promotion container is protected. */
internal object NeteasePromoVisibilityGuard {
    private val owned = java.util.WeakHashMap<View, Boolean>()

    fun own(view: View) { owned[view] = true }

    fun owns(view: View): Boolean = owned[view] == true

    fun hide(view: View) {
        own(view)
        if (view.visibility != View.GONE) view.visibility = View.GONE
        view.background = null
        view.foreground = null
    }

    fun hideAdContainer(adView: View) {
        hide(adView)
        var ancestor = adView.parent as? View
        var wrapper: View? = null
        repeat(8) {
            val current = ancestor ?: return@repeat
            when (current.javaClass.name) {
                "com.netease.cloudmusic.module.minibar.dsl.MinibarNewStyleHintRootView" -> {
                    hide(current)
                    return
                }
                "com.netease.luna.cm.dslwrapper.DSLWrapperViewV2" -> wrapper = current
                "com.netease.cloudmusic.module.minibar.widget.MiniBarContainer" -> {
                    wrapper?.let(::hide)
                    return
                }
            }
            ancestor = current.parent as? View
        }
        wrapper?.let(::hide)
    }
}
