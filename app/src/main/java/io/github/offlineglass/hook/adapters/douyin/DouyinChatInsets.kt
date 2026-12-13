package io.github.offlineglass.hook.adapters.douyin

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.MotionEvent
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.GlassInstaller
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.ref.WeakReference
import java.util.IdentityHashMap
import java.util.WeakHashMap

/** Apply the system navigation clearance to the native IM composer only. */
internal object DouyinChatInsets {
    private val sessions = WeakHashMap<View, Session>()
    private data class MainNavigation(val host: WeakReference<GlassHostLayout>,
                                      val messages: WeakReference<DouyinMessageViewport>)
    private val mainNavigationRoots = WeakHashMap<View, MainNavigation>()
    private val watchedWindowTypes = HashSet<Class<*>>()
    private val watchedInsetsTypes = HashSet<Class<*>>()
    private val watchedTouchTypes = HashSet<Class<*>>()
    private val heldChatViews = WeakHashMap<View, WeakReference<ViewGroup>>()
    private val observedViewAttachments = WeakHashMap<View, Unit>()
    private var firstDrawGuardInstalled = false
    private var installed = false
    private var inputDiscoveryInstalled = false

    fun installInputDiscovery(loader: ClassLoader) {
        if (inputDiscoveryInstalled) return
        installFirstDrawGuard()
        installChatContainerDiscovery(loader)
        installNativeChatAppearanceBoundary(loader)
        runCatching {
            val editType = Class.forName("com.ss.android.ugc.aweme.im.widget.SearchableEditText", false, loader)
            require(EditText::class.java.isAssignableFrom(editType))
            XposedBridge.hookAllConstructors(editType, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val edit = param.thisObject as? EditText ?: return
                    if (observedViewAttachments.put(edit, Unit) != null) return
                    edit.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(view: View) {
                            val root = view.rootView
                            val activity = DouyinDetailCommentGlass.activity(view.context) ?: return
                            if (activity.window.peekDecorView() !== root || runCatching {
                                    view.resources.getResourceEntryName(view.id)
                                }.getOrNull() != "msg_et") return
                            watch(activity)
                            sessions[root]?.observeEditor(edit)
                        }
                        override fun onViewDetachedFromWindow(view: View) = Unit
                    })
                }
            })
            inputDiscoveryInstalled = true
        }.onFailure { XposedBridge.log("[LiquidTab] IM editor attach binding unavailable: $it") }
    }

    private fun installFirstDrawGuard() {
        if (firstDrawGuardInstalled) return
        runCatching {
            val draw = ViewGroup::class.java.getDeclaredMethod("drawChild", Canvas::class.java, View::class.java,
                Long::class.javaPrimitiveType)
            XposedBridge.hookMethod(draw, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (heldChatViews.isEmpty()) return
                    val child = param.args[1] as? View ?: return
                    if (heldChatViews[child]?.get() === param.thisObject) param.result = false
                }
            })
            firstDrawGuardInstalled = true
        }.onFailure { XposedBridge.log("[LiquidTab] IM first-draw binding unavailable: $it") }
    }

    private fun installChatContainerDiscovery(loader: ClassLoader) {
        runCatching {
            val type = Class.forName("com.ss.android.ugc.aweme.im.sdk.chat.view.ChatDiggLayout", false, loader)
            require(FrameLayout::class.java.isAssignableFrom(type))
            XposedBridge.hookAllConstructors(type, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? FrameLayout ?: return
                    if (observedViewAttachments.put(view, Unit) != null) return
                    view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            val column = view.getChildAt(0) as? LinearLayout ?: return
                            if (view.childCount != 1 || column.orientation != LinearLayout.VERTICAL ||
                                column.childCount != 2 || !type.isInstance(column.getChildAt(0)) ||
                                column.getChildAt(1) !is FrameLayout) return
                            val activity = DouyinDetailCommentGlass.activity(v.context) ?: return
                            val root = activity.window.peekDecorView() ?: return
                            if (v.rootView !== root) return
                            watch(activity)
                            sessions[root]?.observeContainer(view)
                        }
                        override fun onViewDetachedFromWindow(v: View) = Unit
                    })
                }
            })
        }.onFailure { XposedBridge.log("[LiquidTab] IM native container binding unavailable: $it") }
    }

    private fun installNativeChatAppearanceBoundary(loader: ClassLoader) {
        runCatching {
            val fragment = Class.forName("com.ss.android.ugc.aweme.im.business.chat.root.RipsChatRoomFragment", false, loader)
            val fullScreen = Class.forName(
                "com.ss.android.ugc.aweme.im.business.chat.root.RipsChatRoomFullScreenFragment", false, loader,
            )
            require(fragment.isAssignableFrom(fullScreen))
            val getActivity = fragment.getMethod("getActivity")
            val getView = fragment.getMethod("getView")
            require(Activity::class.java.isAssignableFrom(getActivity.returnType) && getView.returnType == View::class.java)
            val callback = fragment.getDeclaredMethod("onViewCreated", View::class.java, Bundle::class.java)
            require(callback.returnType == Void.TYPE)
            val calls = IdentityHashMap<XC_MethodHook.MethodHookParam, Session>()
            XposedBridge.hookMethod(callback, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val chat = param.thisObject
                    if (!fullScreen.isInstance(chat)) return
                    val view = param.args[0] as? ViewGroup ?: return
                    if (getView.invoke(chat) !== view) return
                    val activity = getActivity.invoke(chat) as? Activity ?: return
                    val root = activity.window.peekDecorView() ?: return
                    val session = sessions[root] ?: return
                    if (session.beginNativeChatAppearance(view)) calls[param] = session
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    calls.remove(param)?.endNativeChatAppearance()
                }
            })
        }.onFailure { XposedBridge.log("[LiquidTab] IM full-screen appearance boundary unavailable: $it") }
    }

    @Suppress("DEPRECATION")
    fun install(context: Context) {
        if (!installed) {
            val app = context.applicationContext as? Application ?: return
            installed = true
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) = watch(activity)
                override fun onActivityPaused(activity: Activity) = unwatch(activity)
                override fun onActivityDestroyed(activity: Activity) = unwatch(activity)
                override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
                override fun onActivityStarted(activity: Activity) = Unit
                override fun onActivityStopped(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            })
            runCatching {
                val setter = View::class.java.getMethod("setSystemUiVisibility", Int::class.javaPrimitiveType)
                XposedBridge.hookMethod(setter, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val decor = param.thisObject as? View ?: return
                        val session = sessions[decor] ?: return
                        val flags = param.args[0] as? Int ?: return
                        param.args[0] = session.navigationLayoutFlags(flags)
                    }
                })
            }.onFailure { XposedBridge.log("[LiquidTab] IM navigation edge ownership unavailable: $it") }
        }
        (context as? Activity)?.let(::watch)
    }

    fun watch(activity: Activity) {
        val root = activity.window.decorView
        sessions.getOrPut(root) { Session(activity, root).also { it.start() } }
        installNavigationColorGuard(activity.window)
        installNavigationInsetsGuard(root)
        installTouchObserver(root)
    }

    private fun installNavigationInsetsGuard(decor: View) {
        runCatching {
            val apply = decor.javaClass.getMethod("onApplyWindowInsets", WindowInsets::class.java)
            if (!watchedInsetsTypes.add(apply.declaringClass)) return
            XposedBridge.hookMethod(apply, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val session = sessions[param.thisObject as? View ?: return] ?: return
                    val insets = param.args[0] as? WindowInsets ?: return
                    param.args[0] = session.navigationInsetsForLayout(insets)
                }
            })
        }.onFailure { XposedBridge.log("[LiquidTab] IM navigation insets binding unavailable: $it") }
    }

    private fun installTouchObserver(decor: View) {
        runCatching {
            // The window receives touch before any Activity override or child control handles it.
            val dispatch = decor.javaClass.getMethod("dispatchTouchEvent", MotionEvent::class.java)
            if (!watchedTouchTypes.add(dispatch.declaringClass)) return
            XposedBridge.hookMethod(dispatch, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val session = sessions[param.thisObject as? View ?: return] ?: return
                    session.observeTouch(param.args[0] as? MotionEvent ?: return)
                }
            })
        }.onFailure { XposedBridge.log("[LiquidTab] IM press feedback binding unavailable: $it") }
    }

    @Suppress("DEPRECATION")
    private fun installNavigationColorGuard(window: Window) {
        if (!watchedWindowTypes.add(window.javaClass)) return
        runCatching {
            val setter = window.javaClass.getMethod("setNavigationBarColor", Int::class.javaPrimitiveType)
            XposedBridge.hookMethod(setter, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val decor = (param.thisObject as? Window)?.peekDecorView() ?: return
                    if (sessions[decor]?.keepsTransparentNavigation() == true) param.args[0] = Color.TRANSPARENT
                }
            })
        }.onFailure { XposedBridge.log("[LiquidTab] IM navigation color binding unavailable: $it") }
    }

    private fun unwatch(activity: Activity) {
        activity.window.peekDecorView()?.let { sessions.remove(it)?.close() }
    }

    fun markMainNavigation(host: GlassHostLayout, messages: DouyinMessageViewport) {
        mainNavigationRoots[host.rootView] = MainNavigation(WeakReference(host), WeakReference(messages))
    }
    fun active(root: View): Boolean = sessions[root]?.blocksMainNavigation() == true
    fun keepsNavigationEdge(root: View): Boolean = sessions[root]?.keepsNavigationEdge() == true
    fun consumeImmediateEntrance(root: View): Boolean = sessions[root]?.consumeImmediateEntrance() == true

    private class Session(
        private val activity: Activity,
        private val root: View,
    ) : ViewTreeObserver.OnGlobalLayoutListener, ViewTreeObserver.OnPreDrawListener {
        private val editorId = root.resources.getIdentifier("msg_et", "id", root.context.packageName)
        private var attachedEditor = WeakReference<EditText>(null)
        private var editorRef = WeakReference<View>(null)
        private var footerRef = WeakReference<View>(null)
        private var columnRef = WeakReference<LinearLayout>(null)
        private val bounds = Rect()
        private val footerPosition = IntArray(2)
        private var originalPadding = 0
        private var appliedPadding = 0
        private var awaitingKeyboardLayout = false
        private var bottomInset = 0
        private var nextConfig = 0L
        private var config: GlassConfig? = null
        private var glass: DouyinChatComposerGlass? = null
        private var drawsToBottom = false
        private var chatPage = WeakReference<View>(null)
        private var heldPage: View? = null
        private var heldAlpha = 1f
        private var openingPasses = 0
        private var nativeAppearanceDepth = 0
        private val retiredOpeningPages = WeakHashMap<View, Unit>()
        private var ownsPage = false
        private var returningToList = false
        private var immediateEntrance = false
        private var returnAppearanceUntil = 0L
        private var returnFrames = 0
        private var readyReturnFrames = 0
        private var nextDiscovery = 0L
        private val retry = Runnable { discover() }
        private var lastInsets: WindowInsets? = null
        private var navTop: Int? = null
        private val lightNavigationBars = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        private data class Appearance(val color: Int, val darkIcons: Boolean)
        private var originalAppearance: Appearance? = null
        private var appliedAppearance: Appearance? = null
        private var footerColor: Int? = null
        private var reported = false

        fun start() {
            root.viewTreeObserver.addOnGlobalLayoutListener(this)
            root.viewTreeObserver.addOnPreDrawListener(this)
            onGlobalLayout()
        }

        fun observeEditor(editor: EditText) {
            attachedEditor = WeakReference(editor)
            observePage(editor)
            if (editorRef.get() !== editor && ownsPage && heldPage == null && glass?.isMounted == true) {
                chatPage.get()?.let(::holdInitialDraw)
            }
            if (editorRef.get()?.let { it !== editor } == true && heldPage != null) clearComposerBinding()
            nextDiscovery = 0L
            onGlobalLayout()
        }

        private fun observePage(editor: EditText) {
            val center = editor.parent as? FrameLayout ?: return
            val row = center.parent as? LinearLayout ?: return
            if (row.orientation != LinearLayout.HORIZONTAL) return
            observeContainer(row)
        }

        fun observeContainer(view: View) {
            val page = findChatPage(view)
            if (page != null && page.isShown && (!ownsPage || chatPage.get() !== page)) {
                chatPage.get()?.takeIf { it !== page && it.isShown }?.let(::retirePageWhileDrawing)
                chatPage = WeakReference(page)
                ownsPage = true
                returningToList = false
                immediateEntrance = false
                val settings = HookConfigReader.cachedSnapshot(activity.packageName)
                    ?: HookConfigReader.startupSnapshot(activity.packageName)
                if (settings?.enabled == true && settings.liquidGlassEnabled) {
                    holdInitialDraw(page)
                    if (editorRef.get()?.let { !belongsToPage(it, page) } == true) clearComposerBinding()
                    if (attachedEditor.get()?.let { !belongsToPage(it, page) } == true) attachedEditor.clear()
                    if (root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) != true) {
                        drawsToBottom = true
                        GlassInstaller.setNavigationBarImmersion(activity, true)
                    }
                }
            }
        }

        private fun findChatPage(view: View): View? {
            val content = root.findViewById<ViewGroup>(android.R.id.content) ?: return null
            var branch = view
            var hasChatLayout = view.javaClass.name == "com.ss.android.ugc.aweme.im.sdk.chat.view.ChatDiggLayout"
            repeat(16) {
                val parent = branch.parent as? ViewGroup ?: return null
                if (parent === content) return branch.takeIf { hasChatLayout && it is FrameLayout }
                if (parent.javaClass.name == "com.ss.android.ugc.aweme.im.sdk.chat.view.ChatDiggLayout") {
                    hasChatLayout = true
                }
                branch = parent
            }
            return null
        }

        private fun pageStillOwned(): Boolean = chatPage.get()?.let {
            it.isAttachedToWindow && it.isShown && it.rootView === root
        } == true

        fun blocksMainNavigation(): Boolean = ownsPage || returningToList || editor() != null
        fun observeTouch(event: MotionEvent) {
            if (heldPage == null && !returningToList) glass?.observeTouch(event)
        }
        fun keepsNavigationEdge(): Boolean = nativeAppearanceDepth > 0 || drawsToBottom || returningToList

        private fun visibleMessagesHost(): GlassHostLayout? =
            mainNavigationRoots[root]?.host?.get()?.takeIf {
                it.rootView === root && it.isShown && it.alpha > .01f && it.adapterSelectedIndex == 3
            }

        private fun usesMessagesNavigation(): Boolean {
            if (visibleMessagesHost() == null) return false
            val settings = HookConfigReader.cachedSnapshot(activity.packageName)
                ?: HookConfigReader.startupSnapshot(activity.packageName)
            return settings?.enabled == true && settings.liquidGlassEnabled
        }

        fun navigationInsetsForLayout(insets: WindowInsets): WindowInsets {
            if (insets.isVisible(WindowInsets.Type.ime()) ||
                (!keepsNavigationEdge() && !keepsReturnAppearance() && !usesMessagesNavigation())
            ) return insets
            val type = WindowInsets.Type.navigationBars()
            val visible = insets.getInsets(type)
            val stable = insets.getInsetsIgnoringVisibility(type)
            if (visible.bottom == 0 && stable.bottom == 0) return insets
            // Filter the inset before DecorView lays out android.R.id.content. The root's
            // original gesture and tappable insets remain available to the IM composer.
            return WindowInsets.Builder(insets)
                .setInsets(type, Insets.of(visible.left, visible.top, visible.right, 0))
                .setInsetsIgnoringVisibility(type, Insets.of(stable.left, stable.top, stable.right, 0))
                .build()
        }

        @Suppress("DEPRECATION")
        fun beginNativeChatAppearance(view: View): Boolean {
            val host = mainNavigationRoots[root]?.host?.get() ?: return false
            if (!host.isAttachedToWindow || host.rootView !== root || host.adapterSelectedIndex != 3 ||
                (view.isAttachedToWindow && view.rootView !== root) ||
                root.systemUiVisibility and View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION == 0 ||
                root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) return false
            val settings = HookConfigReader.cachedSnapshot(activity.packageName)
                ?: HookConfigReader.startupSnapshot(activity.packageName)
            if (settings?.enabled != true || !settings.liquidGlassEnabled) return false
            nativeAppearanceDepth++
            return true
        }

        fun endNativeChatAppearance() {
            nativeAppearanceDepth--
        }

        @Suppress("DEPRECATION")
        fun navigationLayoutFlags(flags: Int): Int {
            if (!keepsNavigationEdge() && !usesMessagesNavigation()) return flags
            val edge = (flags and View.SYSTEM_UI_FLAG_HIDE_NAVIGATION.inv()) or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (heldPage == null && nativeAppearanceDepth == 0) return edge
            val light = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            return (edge and light.inv()) or (root.systemUiVisibility and light)
        }

        fun keepsTransparentNavigation() =
            nativeAppearanceDepth > 0 || drawsToBottom || keepsReturnAppearance() ||
                (root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) != true && usesMessagesNavigation())

        private fun keepsReturnAppearance(): Boolean = returningToList ||
            (immediateEntrance && SystemClock.uptimeMillis() < returnAppearanceUntil)
        fun consumeImmediateEntrance(): Boolean {
            if (!immediateEntrance || ownsPage || returningToList) return false
            immediateEntrance = false
            restoreAppearance(keepNavigationEdge = true)
            return true
        }

        private fun holdInitialDraw(page: View) {
            if (heldPage === page) return
            heldPage = page
            retiredOpeningPages.remove(page)
            heldAlpha = page.transitionAlpha
            openingPasses = 0
            val parent = page.parent as? ViewGroup
            if (firstDrawGuardInstalled && parent != null) heldChatViews[page] = WeakReference(parent)
            else page.transitionAlpha = 0f
        }

        private fun retirePageWhileDrawing(page: View) {
            val parent = page.parent as? ViewGroup ?: return
            if (!firstDrawGuardInstalled) {
                releaseInitialDraw()
                return
            }
            retiredOpeningPages[page] = Unit
            heldChatViews[page] = WeakReference(parent)
        }

        private fun releaseRetiredPages(all: Boolean = false) {
            val pages = retiredOpeningPages.keys.iterator()
            while (pages.hasNext()) {
                val page = pages.next()
                if (all || !page.isAttachedToWindow || !page.isShown) {
                    heldChatViews.remove(page)
                    pages.remove()
                }
            }
        }

        private fun releaseInitialDraw() {
            heldPage?.let {
                if (heldChatViews.remove(it) == null && it.transitionAlpha == 0f) it.transitionAlpha = heldAlpha
            }
            heldPage = null
        }

        private fun settleInitialDraw(ready: Boolean) {
            val page = heldPage ?: return
            if (ready && editorRef.get()?.let { belongsToPage(it, page) } == true) {
                releaseInitialDraw()
            } else {
                if (page !in heldChatViews && page.transitionAlpha != 0f) {
                    heldAlpha = page.transitionAlpha
                    page.transitionAlpha = 0f
                }
                // Native layout drives later retries if async content is still pending.
                if (++openingPasses <= 8) root.postInvalidateOnAnimation()
            }
        }

        private fun belongsToPage(view: View, page: View): Boolean =
            generateSequence(view) { it.parent as? View }.take(20).any { it === page }

        private fun clearComposerBinding() {
            restore()
            glass?.close()
            glass = null
            editorRef.clear()
            footerRef.clear()
            columnRef.clear()
        }

        fun editor(): View? = editorRef.get()?.takeIf {
            val boundRow = glass?.visibleRow()
            val visible = boundRow ?: it
            it.rootView === root && it.isAttachedToWindow && visible.isShown && visible.alpha > .01f &&
                (ownsPage || (boundRow != null && glass?.isMounted == true) || visible.getGlobalVisibleRect(bounds))
        }

        override fun onGlobalLayout() {
            awaitingKeyboardLayout = false
            glass?.onNativeLayout()
            val current = editor() as? EditText
            if (current != null) {
                if (!ownsPage) observePage(current)
                return
            }
            if (SystemClock.uptimeMillis() >= nextDiscovery) discover()
            root.removeCallbacks(retry)
            root.postDelayed(retry, 180L)
        }

        private fun discover() {
            if (!root.isAttachedToWindow) return
            nextDiscovery = SystemClock.uptimeMillis() + 180L
            val input = attachedEditor.get()?.takeIf { it.rootView === root && it.isShown }
                ?: (if (editorId != 0) root.findViewById<View>(editorId) as? EditText else null)
                ?: return
            val center = input.parent as? FrameLayout ?: return
            val row = center.parent as? LinearLayout ?: return
            if (!row.isShown || row.orientation != LinearLayout.HORIZONTAL || row.width < root.width * .8f) return
            val singleLineHeight = DouyinChatComposerGlass.singleLineHeight(input)
            var branch: View = row
            repeat(10) {
                val parent = branch.parent as? ViewGroup ?: return
                if (parent is LinearLayout && parent.orientation == LinearLayout.VERTICAL &&
                    parent.indexOfChild(branch) == parent.childCount - 1 && parent.childCount >= 2 &&
                    branch.width >= row.width
                ) {
                    val previous = parent.getChildAt(parent.childCount - 2)
                    if (previous.width >= row.width && previous.height >= singleLineHeight * 3 &&
                        previous.bottom <= branch.top
                    ) {
                        restore()
                        glass?.close()
                        columnRef = WeakReference(parent)
                        footerRef = WeakReference(branch)
                        originalPadding = parent.paddingBottom
                        appliedPadding = originalPadding
                        editorRef = WeakReference(input)
                        glass = DouyinChatComposerGlass.bind(root, parent, previous, branch, row, center,
                            singleLineHeight)
                        if (!ownsPage) observePage(input)
                        if (io.github.offlineglass.BuildConfig.DEBUG) {
                            android.util.Log.d("LiquidTab.DouyinChat", "bound chat footer, glass=${glass != null}")
                        }
                        return
                    }
                }
                branch = parent
            }
        }

        @Suppress("DEPRECATION")
        override fun onPreDraw(): Boolean {
            if (retiredOpeningPages.isNotEmpty()) releaseRetiredPages()
            if (returningToList) {
                GlassInstaller.setNavigationBarImmersion(activity, true)
                appliedAppearance?.let { applyAppearance(Color.TRANSPARENT, it.darkIcons) }
                val content = root.findViewById<View>(android.R.id.content)
                val messagesReady = prepareMessageList()
                val laidOut = content != null && !content.isLayoutRequested && content.height == root.height &&
                    messagesReady != false
                readyReturnFrames = if (laidOut) readyReturnFrames + 1 else 0
                if (++returnFrames >= 5 || readyReturnFrames >= 2) returningToList = false
                root.postInvalidateOnAnimation()
                return true
            }
            if (immediateEntrance && !keepsReturnAppearance()) restoreAppearance(keepNavigationEdge = true)
            if (ownsPage && !pageStillOwned()) {
                ownsPage = false
                chatPage.clear()
                finishChat()
                return true
            }
            if (heldPage != null && drawsToBottom) prepareMessageList()
            if (editor() == null && ownsPage && heldPage != null) discover()
            if (editor() == null) {
                if (ownsPage) {
                    settleInitialDraw(false)
                    return true
                }
                finishChat()
                return true
            }
            val now = SystemClock.uptimeMillis()
            if (now >= nextConfig) {
                config = HookConfigReader.read(activity, activity.packageName)
                nextConfig = now + 1_000L
                footerColor = editor()?.let(::findFooterColor)
            }
            val footer = footerRef.get()
            val column = columnRef.get()
            val insets = root.rootWindowInsets
            val settings = config
            if (settings?.enabled != true || footer == null || column == null ||
                footer.parent !== column || insets == null
            ) {
                if (settings?.enabled == false) releaseInitialDraw() else settleInitialDraw(false)
                if (heldPage != null) return true
                releaseGlass()
                restore()
                restoreAppearance()
                return true
            }
            if (settings.liquidGlassEnabled && glass?.isValid() != true && now >= nextDiscovery) {
                discover()
                if (glass == null) nextDiscovery = now + 750L
            }
            if (settings.liquidGlassEnabled && glass?.isValid() == true) {
                val ime = insets.isVisible(WindowInsets.Type.ime())
                if (!ime) restore()
                val layer = checkNotNull(glass)
                val edge = layer.update(settings, insets, ime)
                if (ime && layer.isMounted) updateKeyboardClearance(column, layer, insets)
                if (heldPage != null) {
                    settleInitialDraw(layer.initialGeometryReady(edge, settings.douyinTopBar))
                    if (heldPage != null) return true
                }
                // The native chat reapplies its system UI flags after opening.
                // Reassert only the navigation layout when that flag was lost.
                if (drawsToBottom != edge ||
                    (edge && root.systemUiVisibility and View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION == 0)) {
                    drawsToBottom = edge
                    GlassInstaller.setNavigationBarImmersion(activity, edge)
                }
                if (edge) applyAppearance(Color.TRANSPARENT, layer.isLight()) else restoreAppearance()
                if (edge) prepareMessageList()
                if (layer.isMounted) return true
            } else if (glass?.isMounted == true || drawsToBottom) {
                if (heldPage == null || !settings.liquidGlassEnabled) releaseGlass()
            }
            settleInitialDraw(false)
            if (heldPage != null) return true
            if (insets !== lastInsets) {
                lastInsets = insets
                val metrics = activity.windowManager.currentWindowMetrics
                val bars = WindowInsets.Type.navigationBars()
                bottomInset = metrics.windowInsets.getInsets(bars).bottom
                navTop = (metrics.bounds.bottom - bottomInset).takeIf { bottomInset > 0 }
            }
            if (insets.isVisible(WindowInsets.Type.ime())) {
                restore()
                restoreAppearance()
                return true
            }
            footerColor?.let(::applyAppearance)
            if (column.isLayoutRequested) return true
            if (column.paddingBottom != appliedPadding) {
                originalPadding = column.paddingBottom
                appliedPadding = originalPadding
            }
            footer.getLocationOnScreen(footerPosition)
            val originalBottom = footerPosition[1] + footer.height + appliedPadding - originalPadding
            val overlap = navTop?.let { (originalBottom - it).coerceIn(0, bottomInset) } ?: 0
            appliedPadding = originalPadding + overlap
            if (column.paddingBottom != appliedPadding) setBottomPadding(column, appliedPadding)
            if (!reported && io.github.offlineglass.BuildConfig.DEBUG) {
                reported = true
                runCatching {
                    java.io.File(activity.getExternalFilesDir(null), "dy_chat_insets_status.txt")
                        .writeText("time=${System.currentTimeMillis()} inset=$bottomInset lift=$overlap color=$footerColor")
                }
            }
            return true
        }

        private fun finishChat() {
            returningToList = (drawsToBottom || glass?.isMounted == true) && root in mainNavigationRoots
            if (returningToList) {
                immediateEntrance = true
                returnAppearanceUntil = SystemClock.uptimeMillis() + 250L
                root.postInvalidateDelayed(250L)
            }
            returnFrames = 0
            readyReturnFrames = 0
            releaseInitialDraw()
            releaseGlass(keepNavigationEdge = returningToList)
            restore()
            if (returningToList) root.postInvalidateOnAnimation() else if (!immediateEntrance) restoreAppearance()
        }

        private fun prepareMessageList(): Boolean? {
            val binding = mainNavigationRoots[root] ?: return null
            val host = binding.host.get() ?: return null
            val messages = binding.messages.get() ?: return null
            val decor = root as? ViewGroup ?: return null
            if (host.adapterSelectedIndex != 3 || host.height <= 0) return null
            val ready = messages.reachesBottom(decor) == true
            if (!ready) messages.update(decor, host.adapterSelectedIndex, host.height)
            return ready
        }

        private fun restore() {
            awaitingKeyboardLayout = false
            val column = columnRef.get() ?: return
            if (column.paddingBottom == appliedPadding && appliedPadding != originalPadding) {
                setBottomPadding(column, originalPadding)
            } else originalPadding = column.paddingBottom
            appliedPadding = originalPadding
        }

        private fun updateKeyboardClearance(column: View, layer: DouyinChatComposerGlass, insets: WindowInsets) {
            if (awaitingKeyboardLayout) return
            val current = column.paddingBottom
            if (current != appliedPadding) originalPadding = current
            val clearance = layer.keyboardClearance(insets, current - originalPadding)
            appliedPadding = originalPadding + clearance
            if (current != appliedPadding) {
                awaitingKeyboardLayout = true
                setBottomPadding(column, appliedPadding)
            }
        }

        private fun setBottomPadding(column: View, bottom: Int) =
            column.setPaddingRelative(column.paddingStart, column.paddingTop, column.paddingEnd, bottom)

        private fun findFooterColor(input: View): Int? {
            val column = columnRef.get() ?: return null
            var current = input.parent as? View
            while (current != null) {
                val view = current
                if (view.width >= column.width * .9f) {
                    val color = view.backgroundTintList?.getColorForState(view.drawableState, Color.TRANSPARENT)
                        ?: when (val background = view.background) {
                            is ColorDrawable -> background.color
                            is GradientDrawable -> background.color?.getColorForState(view.drawableState, Color.TRANSPARENT)
                            else -> null
                        }
                    if (color != null && Color.alpha(color) == 255) return color
                }
                if (view === column) break
                current = view.parent as? View
            }
            val themeColor = TypedValue()
            return if (input.context.theme.resolveAttribute(android.R.attr.colorBackground, themeColor, true) &&
                themeColor.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT
            ) themeColor.data.takeIf { Color.alpha(it) == 255 } else null
        }

        @Suppress("DEPRECATION")
        private fun applyAppearance(color: Int, darkIcons: Boolean = Color.luminance(color) > .179f) {
            val window = activity.window
            val controller = window.insetsController ?: return
            val current = Appearance(window.navigationBarColor, controller.systemBarsAppearance and lightNavigationBars != 0)
            val desired = Appearance(color, darkIcons)
            if (current == desired) return
            if (originalAppearance == null) originalAppearance = current
            appliedAppearance = desired
            if (current.color != desired.color) window.navigationBarColor = desired.color
            if (current.darkIcons != desired.darkIcons) {
                controller.setSystemBarsAppearance(if (desired.darkIcons) lightNavigationBars else 0, lightNavigationBars)
            }
        }

        @Suppress("DEPRECATION")
        private fun restoreAppearance(keepNavigationEdge: Boolean = false) {
            val original = originalAppearance ?: return
            val applied = appliedAppearance ?: return
            originalAppearance = null
            appliedAppearance = null
            val window = activity.window
            if (!keepNavigationEdge && window.navigationBarColor == applied.color) window.navigationBarColor = original.color
            val controller = window.insetsController ?: return
            if (original.darkIcons != applied.darkIcons &&
                (controller.systemBarsAppearance and lightNavigationBars != 0) == applied.darkIcons) {
                controller.setSystemBarsAppearance(if (original.darkIcons) lightNavigationBars else 0, lightNavigationBars)
            }
        }

        fun close() {
            root.removeCallbacks(retry)
            root.viewTreeObserver.takeIf { it.isAlive }?.let {
                it.removeOnGlobalLayoutListener(this)
                it.removeOnPreDrawListener(this)
            }
            releaseInitialDraw()
            releaseRetiredPages(all = true)
            returningToList = false
            immediateEntrance = false
            releaseGlass()
            restore()
            restoreAppearance()
        }

        private fun releaseGlass(keepNavigationEdge: Boolean = false) {
            glass?.close()
            glass = null
            if (drawsToBottom) {
                drawsToBottom = false
                if (!keepNavigationEdge) GlassInstaller.setNavigationBarImmersion(activity, false)
            }
        }
    }
}
