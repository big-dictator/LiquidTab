package io.github.offlineglass.hook.adapters.wechat

import android.app.Activity
import android.app.Instrumentation
import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference

/** The package-ready loader can precede WeChat's application/patch loader. Wait for
 * a real activity, but hook before its onCreate inflates any chat or tab content. */
internal object WeChatUiStartup {
    private const val PACKAGE = "com.tencent.mm"
    private const val LAUNCHER = "com.tencent.mm.ui.LauncherUI"
    private const val CHAT_LAYOUT = "com.tencent.mm.pluginsdk.ui.chat.ChattingUILayout"
    var foreground = WeakReference<Activity>(null)
    private var installer: ((ClassLoader) -> Unit)? = null
    private var installedLoader: ClassLoader? = null
    private var installing = false
    private var boundTab = WeakReference<ViewGroup>(null)
    private var boundPager = WeakReference<ViewGroup>(null)
    private var boundContextLoader: ClassLoader? = null
    private var boundAppLoader: ClassLoader? = null
    private var boundActivityLoader: ClassLoader? = null

    fun start(packageLoader: ClassLoader, install: (ClassLoader) -> Unit) {
        if (installer != null) return
        installer = { loader ->
            XposedBridge.log("[LiquidTab][WeChat] UI loader differsFromPackage=${loader !== packageLoader}")
            install(loader)
        }
        attempt("pre-create") {
            XposedBridge.hookAllMethods(Instrumentation::class.java, "callActivityOnCreate", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val activity = param.args.firstOrNull() as? Activity ?: return
                    // Installing observers before inflation says nothing about which
                    // controls were actually created or intercepted.
                    attempt("activity owner") { activate(activity) }
                }
            })
        }
        attempt("resume") {
            XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    attempt("resumed owner") { resume(activity) }
                }
            })
        }
        // A verified configuration may arrive after onPostResume has already run.
        attempt("current activity") { foreground.get()?.let(::resume) }
        foreground.clear()
    }

    private fun installWith(loader: ClassLoader): Boolean {
        val install = installer ?: return false
        if (installing) return false
        installing = true
        try {
            install(loader)
            installedLoader = loader
            return true
        } finally {
            installing = false
        }
    }

    private fun activate(activity: Activity): Boolean {
        if (activity.packageName != PACKAGE || activity.isFinishing || activity.isDestroyed || installing) return false
        if (!activity.javaClass.name.startsWith("$PACKAGE.")) return false
        val launcher = activity.javaClass.name == LAUNCHER
        val previous = installedLoader
        if (previous != null) {
            if (!launcher || previous === activity.classLoader) return true
            val tab = boundTab.get()
            if (tab != null && tab.isAttachedToWindow && tab.rootView === activity.window?.peekDecorView()) return true
        }
        // Splash activities can already resolve the launcher in the base APK.
        // Only a real UI host may start installation before the bottom bar exists.
        if (!launcher && !hasFragmentHost(activity)) return false
        val loader = WeChatUiLoader.resolve(activity.javaClass, activity.classLoader) ?: return false
        if (loader === previous) return true
        if (!launcher && !WeChatUiLoader.canLoad(loader, CHAT_LAYOUT, ViewGroup::class.java)) return false
        return installWith(loader)
    }

    private fun hasFragmentHost(activity: Activity) = runCatching {
        val manager = activity.javaClass.getMethod("getSupportFragmentManager")
        List::class.java.isAssignableFrom(manager.returnType.getMethod("getFragments").returnType)
    }.getOrDefault(false)

    private fun resume(activity: Activity) {
        if (!activate(activity)) return
        val launcher = activity.javaClass.name == LAUNCHER
        val window = activity.window?.peekDecorView() ?: return
        window.post {
            if (!active(activity, window)) return@post
            if (launcher) {
                bindLauncher(activity, window)
            } else {
                // These binders check the page type and reuse existing instances.
                recoverOwner(activity.javaClass, activity.classLoader)
                attempt("details") { WeChatFriendProfile.bindExisting(activity) }
                attempt("moments") { WeChatMomentsTopGradient.bindExisting(activity) }
                attempt("standalone chat") { WeChatChatRecovery.standalone(activity, window) }
            }
        }
        if (launcher) window.postDelayed({
            if (active(activity, window)) bindLauncher(activity, window)
        }, 400)
    }

    internal fun active(activity: Activity, window: View) = !activity.isFinishing && !activity.isDestroyed &&
        window.isAttachedToWindow && activity.window?.peekDecorView() === window &&
        HookConfigReader.cachedSnapshot(PACKAGE)?.enabled == true

    internal fun recoverOwner(type: Class<*>, context: ClassLoader) {
        if (installing) return
        attempt("live page owner") {
            WeChatUiHooks.withLiveOwner(type) {
                val loader = WeChatUiLoader.resolve(type, context) ?: return@withLiveOwner
                // Do not change the process-wide navigation loader.
                installer?.invoke(loader)
            }
        }
    }

    fun onNavigationScan(window: View) {
        if (installedLoader == null) attempt("navigation owner") { WeChatChatInsets.activityOf(window)?.let(::resume) }
        attempt("toolbar") { WeChatChatToolbarGradient.bindWindow(window) }
    }

    // Called from the installed navigation host, including native onLayout installs
    // which bypass findNavigation. Never install hooks inside a draw traversal.
    fun onNavigationBound(tab: ViewGroup, pager: ViewGroup) {
        val window = tab.rootView
        window.post {
            attempt("live navigation") {
                if (!tab.isAttachedToWindow || !pager.isAttachedToWindow || tab.rootView !== window || pager.rootView !== window ||
                    WeChatLauncherPages.pagerFor(tab) !== pager) return@attempt
                val activity = WeChatChatInsets.activityOf(tab) ?: WeChatChatInsets.activityOf(window) ?: return@attempt
                if (activity.javaClass.name != LAUNCHER || !active(activity, window)) return@attempt
                bindNavigation(activity, tab, pager)
            }
        }
    }

    private fun bindNavigation(activity: Activity, tab: ViewGroup, pager: ViewGroup) {
        // Live controls remain authoritative even when no single loader can
        // reproduce all three classes. Keep the last good registrations then.
        attempt("navigation types") { ensureNavigation(activity, tab, pager) }
        bindPager(activity, pager)
        attempt("embedded chat") { WeChatChatRecovery.embedded(activity, tab, pager) }
    }

    private fun ensureNavigation(activity: Activity, tab: ViewGroup, pager: ViewGroup) {
        val context = tab.context.classLoader
        val app = activity.application?.classLoader
        val owner = activity.classLoader
        if (boundTab.get() === tab && boundPager.get() === pager &&
            boundContextLoader === context && boundAppLoader === app && boundActivityLoader === owner) {
            val installed = installedLoader ?: return
            if (WeChatUiHooks.hasRecoveredType(installed)) installWith(installed)
            return
        }
        val loader = WeChatUiLoader.resolveNavigation(activity.javaClass, tab.javaClass, pager.javaClass,
            context, owner, app)
        if (loader == null) {
            XposedBridge.log("[LiquidTab][WeChat] inconsistent navigation class identities")
            return
        }
        XposedBridge.log("[LiquidTab][WeChat] live navigation loaderChanged=${loader !== installedLoader}")
        if (!installWith(loader)) return
        boundTab = WeakReference(tab)
        boundPager = WeakReference(pager)
        boundContextLoader = context
        boundAppLoader = app
        boundActivityLoader = owner
    }

    private fun bindPager(activity: Activity, pager: ViewGroup) {
        attempt("pager toolbar") { WeChatChatToolbarGradient.bindPager(pager) }
        attempt("current tab fragments") { WeChatMainPageTopContent.bindExisting(activity) }
        attempt("visible tab") { WeChatMainPageTopContent.bindSelected(pager) }
    }

    private fun bindLauncher(activity: Activity, window: View) {
        val tab = boundTab.get()
        val pager = boundPager.get()
        if (tab != null && pager != null && tab.isAttachedToWindow && pager.isAttachedToWindow && tab.rootView === window &&
            WeChatLauncherPages.pagerFor(tab) === pager) {
            attempt("resumed navigation") {
                bindNavigation(activity, tab, pager)
            }
            return
        }
        attempt("toolbar") { WeChatChatToolbarGradient.bindWindow(window) }
        attempt("tab fragments") { WeChatMainPageTopContent.bindExisting(activity) }
    }

    // Lazy fragments can be created long after the two resume probes. On some
    // runtimes the native getView call is inlined and does not reach the hook.
    fun onPagerSettled(pager: View) {
        val activity = WeChatChatInsets.activityOf(pager) ?: return
        if (activity.javaClass.name != LAUNCHER || pager !is ViewGroup || !pager.isAttachedToWindow ||
            !WeChatLauncherPages.isMainPager(pager) || !active(activity, pager.rootView)) return
        bindPager(activity, pager)
    }

    internal inline fun attempt(name: String, action: () -> Unit) {
        try { action() } catch (error: Throwable) {
            XposedBridge.log("[LiquidTab][WeChat] $name binding failed: $error")
        }
    }
}
