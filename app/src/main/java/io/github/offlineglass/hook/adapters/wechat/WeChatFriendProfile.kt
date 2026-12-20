package io.github.offlineglass.hook.adapters.wechat

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RelativeLayout
import android.widget.TextView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.adapters.AdapterOwnedOverlay
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.setBottomBarSquircle
import top.yukonga.miuix.kmp.basic.CardDefaults
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Card groups and floating actions for the native personal ContactInfoUI. */
internal object WeChatFriendProfile {
    private const val PACKAGE = "com.tencent.mm"
    private const val BODY = "com.tencent.mm.ui.ProfileDispatchTouchEventLayout"
    private const val APPCOMPAT_OVERLAY = "androidx.appcompat.widget.ActionBarOverlayLayout"
    private const val AVATAR = "com.tencent.mm.plugin.patmsg.ui.AvatarPatTipImageView"
    private const val PROFILE_NAME = "com.tencent.mm.ui.widget.MMNeat7extView"
    private const val PROFILE_TEXT = "com.tencent.neattextview.textview.view.NeatTextView"
    private const val STATUS_COVER = "com.tencent.mm.plugin.textstatus.ui.view.StatusCardVerticalRecyclerView"
    private const val GROUP_BODY = "com.tencent.mm.ui.FrostedContentView"
    private val observed = WeakHashMap<ListView, Unit>()
    private val paddingOwners = WeakHashMap<View, ProfilePadding>()
    private val identityOwners = WeakHashMap<View, WeakReference<Chrome.IdentityLabel>>()
    private val pendingEntries = WeakHashMap<Activity, Unit>()
    private val detailBinders = HashMap<Class<out Activity>, (Activity, Boolean) -> Unit>()
    private val interactionHooks = HashSet<Method>()
    private val observedStatus = WeakHashMap<View, Unit>()
    private val statusCovers = WeakHashMap<ViewGroup, WeakHashMap<View, WeakReference<View>>>()

    fun install(loader: ClassLoader) {
        val screen = WeChatUiHooks.findClass("com.tencent.mm.plugin.profile.ui.ContactInfoUI", loader)
            .asSubclass(Activity::class.java)
        val profile = WeChatUiHooks.findClass("com.tencent.mm.plugin.profile.ui.NormalProfileHeaderPreference", loader)
        val getList = screen.getMethod("getListView")
        val getColor = screen.getMethod("getActionbarColor")
        val readName = runCatching {
            WeChatUiHooks.findClass(PROFILE_TEXT, loader).asSubclass(View::class.java).declaredMethods.singleOrNull {
                Modifier.isPublic(it.modifiers) && !Modifier.isStatic(it.modifiers) && !it.isBridge &&
                    it.parameterCount == 0 && it.returnType == CharSequence::class.java && it.name != "getHint"
            }
        }.getOrNull()
        check(ListView::class.java.isAssignableFrom(getList.returnType) && getColor.returnType == Int::class.javaPrimitiveType)
        installStatusCover(loader)
        installIdentityRebind(profile)
        WeChatUiHooks.hookMethod(
            View::class.java.getMethod("setPadding", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType),
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    paddingOwners[param.thisObject]?.keepLayout(param.args)
                }
            },
        )
        observeDetails(screen, getList, profile, getColor, readName)
    }

    fun installGroup(loader: ClassLoader) {
        val screen = WeChatUiHooks.findClass("com.tencent.mm.chatroom.ui.ChatroomInfoUI", loader)
            .asSubclass(Activity::class.java)
        val members = WeChatUiHooks.findClass("com.tencent.mm.pluginsdk.ui.applet.ContactListExpandPreference", loader)
        val getList = screen.getMethod("getListView")
        check(ListView::class.java.isAssignableFrom(getList.returnType))
        observeDetails(screen, getList, members, getColor = null, readName = null)
    }

    fun bindExisting(activity: Activity) {
        // A late configuration must never rewind an already scrolled profile.
        detailBinders[activity.javaClass]?.invoke(activity, false)
    }

    private fun observeDetails(
        screen: Class<out Activity>,
        getList: Method,
        firstRowType: Class<*>,
        getColor: Method?,
        readName: Method?,
    ) {
        val group = getColor == null
        val bodyType = if (group) GROUP_BODY else BODY
        val interaction = screen.getMethod("onUserInteraction")
        if (interactionHooks.add(interaction)) {
            XposedBridge.hookMethod(interaction, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    // A tap, gesture or key takes ownership of the scroll position.
                    pendingEntries.remove(param.thisObject)
                }
            })
        }
        fun observe(activity: Activity, freshEntry: Boolean) {
            if (activity.javaClass !== screen || activity.isFinishing || activity.isDestroyed) return
            val list = getList.invoke(activity) as? ListView ?: return
            if (list.id != android.R.id.list || observed.containsKey(list)) return
            val body = generateSequence(list.parent as? ViewGroup) { it.parent as? ViewGroup }
                .take(8).firstOrNull { it.javaClass.name == bodyType } ?: return
            val binding = Binding(activity, list, body, firstRowType, getColor, readName)
            observed[list] = Unit
            if (freshEntry) pendingEntries[activity] = Unit
            list.addOnAttachStateChangeListener(binding)
            if (list.isAttachedToWindow) binding.onViewAttachedToWindow(list)
        }
        detailBinders[screen] = ::observe
        val create = screen.getDeclaredMethod("onCreate", Bundle::class.java)
        WeChatUiHooks.hookMethod(create, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!param.hasThrowable()) observe(param.thisObject as Activity, param.args[0] == null)
            }
        })
    }

    private fun installIdentityRebind(profile: Class<*>) {
        val preference = profile.superclass?.takeIf { it.name == "com.tencent.mm.ui.base.preference.Preference" } ?: return
        // Both variants override the preference's void bind(View) contract.
        // The click handler has the same signature but does not override Preference.
        val bind = profile.declaredMethods.singleOrNull { method ->
            method.returnType == Void.TYPE && !Modifier.isStatic(method.modifiers) && !method.isBridge &&
                method.parameterTypes.contentEquals(arrayOf(View::class.java)) &&
                runCatching { preference.getDeclaredMethod(method.name, View::class.java).returnType == Void.TYPE }
                    .getOrDefault(false)
        } ?: return
        WeChatUiHooks.hookMethod(bind, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.hasThrowable()) return
                val label = identityOwners[param.args[0]]?.get() ?: return
                val settings = HookConfigReader.cachedSnapshot(PACKAGE) ?: return
                if (settings.enabled) label.hideInCard()
            }
        })
    }

    private fun installStatusCover(loader: ClassLoader) {
        val type = runCatching { WeChatUiHooks.findClass(STATUS_COVER, loader).asSubclass(ViewGroup::class.java) }
            .getOrNull() ?: return
        WeChatUiHooks.hookAllConstructors(type, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val cover = param.thisObject as View
                if (observedStatus.put(cover, Unit) != null) return
                cover.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    private var owner: WeakReference<ViewGroup>? = null

                    override fun onViewAttachedToWindow(v: View) {
                        // A cover is mounted under a sibling of the preference
                        // viewport. Text-status recyclers on other pages are unrelated.
                        val branch = generateSequence(v) { it.parent as? View }.take(16)
                            .firstOrNull { (it.parent as? ViewGroup)?.javaClass?.name == BODY } ?: return
                        val body = branch.parent as ViewGroup
                        owner = WeakReference(body)
                        statusCovers.getOrPut(body) { WeakHashMap() }[v] = WeakReference(branch)
                    }

                    override fun onViewDetachedFromWindow(v: View) {
                        owner?.get()?.let { statusCovers[it]?.remove(v) }
                        owner = null
                    }
                })
            }
        })
    }

    private class Binding(
        private val activity: Activity,
        private val list: ListView,
        private val body: ViewGroup,
        private val firstRowType: Class<*>,
        private val getColor: Method?,
        private val readName: Method?,
    ) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private val group = getColor == null
        private var observer: ViewTreeObserver? = null
        private var chrome: Chrome? = null
        private var nextProbe = 0L
        private var cards = false
        private var colorMode = Int.MIN_VALUE
        private var coverActive = false
        private var coverCard: CoverCard? = null
        private var nativeLightStatus: Int? = null
        private var color = Color.WHITE
        private var nextColorCheck = 0L
        private val backId = list.resources.getIdentifier("actionbar_up_indicator", "id", PACKAGE)
        private val backIconId = list.resources.getIdentifier("actionbar_up_indicator_btn", "id", PACKAGE)
        private val listBranch = generateSequence(list as View) { it.parent as? View }.take(8)
            .firstOrNull { it.parent === body }

        override fun onViewAttachedToWindow(v: View) {
            observer = v.viewTreeObserver.also { it.addOnPreDrawListener(this) }
        }

        override fun onViewDetachedFromWindow(v: View) {
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer = null
            list.post { if (!list.isAttachedToWindow) release() }
        }

        override fun onPreDraw(): Boolean {
            if (activity.isDestroyed || activity.isFinishing || !list.isShown) return true
            val settings = HookConfigReader.cachedSnapshot(PACKAGE) ?: return true
            if (!settings.enabled) {
                release()
                return true
            }
            val adapter = list.adapter ?: return true
            val firstPreference = list.headerViewsCount
            if (firstPreference >= adapter.count || !firstRowType.isInstance(adapter.getItem(firstPreference))) return true

            val now = SystemClock.uptimeMillis()
            val mode = list.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            val cover = if (group) null else findStatusCover()
            val nativeCover = cover != null
            if (nativeCover != coverActive) {
                releaseChrome()
                nextProbe = 0L
            }
            if (!cards || nativeCover != coverActive || mode != colorMode || now >= nextColorCheck) {
                colorMode = mode
                coverActive = nativeCover
                nextColorCheck = now + 1_000L
                val native = getColor?.invoke(activity) as? Int
                color = if (!nativeCover && native != null && Color.alpha(native) == 255) native else {
                    if (mode == Configuration.UI_MODE_NIGHT_YES) 0xFF191919.toInt() else Color.WHITE
                }
                cards = true
            }
            WeChatPreferenceCards.bindFriend(list, color, if (nativeCover) firstPreference else -1)
            if (!group) WeChatPreferenceCards.updateRowSpacing(list)
            val pageColor = (if (group) null else body.background as? ColorDrawable)?.color
                ?.takeIf { Color.alpha(it) == 255 }
                ?: if (mode == Configuration.UI_MODE_NIGHT_YES) 0xFF111111.toInt() else 0xFFEDEDED.toInt()
            if (cover != null) {
                if (coverCard?.cover !== cover) {
                    coverCard?.dispose()
                    coverCard = CoverCard(cover, findCoverBottom(cover, pageColor))
                }
                coverCard?.update(list, firstPreference)
            } else {
                coverCard?.dispose()
                coverCard = null
            }
            WeChatChatComposerGlass.refreshBackgroundMask(list)

            val bound = chrome?.takeIf(Chrome::valid) ?: run {
                if (now < nextProbe) return true
                nextProbe = now + 250L
                val next = discover(nativeCover) ?: return true
                if (chrome != null) releaseChrome()
                chrome = next
                next
            }
            val viewport = WeChatStatusGradientSurface.showProfile(
                activity.window, bound.header, pageColor, nativeCover, scrollingContent = list.takeIf { group },
            )
            if (nativeCover) syncStatusIcons(light = mode != Configuration.UI_MODE_NIGHT_YES && coverCard?.underStatus != true)
            val entryTop = bound.update(settings, now, if (group) -1 else firstPreference, pageColor, viewport)
            if ((nativeCover || group) && entryTop != null && pendingEntries.containsKey(activity)) {
                // Keep a native jump to a settings row. Only align the group
                // member card when the list actually opened at its start.
                if ((group && list.firstVisiblePosition > firstPreference) ||
                    placeFirstCard(list, firstPreference, entryTop)) {
                    pendingEntries.remove(activity)
                }
            }
            return true
        }

        private fun findStatusCover(): View? {
            val viewport = listBranch ?: return null
            val index = body.indexOfChild(viewport)
            if (index < 1) return null
            return statusCovers[body]?.entries?.firstNotNullOfOrNull { (cover, reference) ->
                reference.get()?.takeIf { branch ->
                    branch.parent === body && body.indexOfChild(branch) in 0 until index && cover.isShown
                }
            }
        }

        private fun findCoverBottom(cover: View, pageColor: Int): View? {
            val start = body.indexOfChild(cover) + 1
            val end = body.indexOfChild(listBranch)
            return (start until end).asSequence().map(body::getChildAt).singleOrNull {
                it.javaClass == View::class.java && (it.background as? ColorDrawable)?.color == pageColor
            }
        }

        private fun syncStatusIcons(light: Boolean) {
            val controller = activity.window.insetsController ?: return
            val flag = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            val current = controller.systemBarsAppearance and flag
            if (nativeLightStatus == null) nativeLightStatus = current
            val target = if (light) flag else 0
            if (current != target) controller.setSystemBarsAppearance(target, flag)
        }

        private fun discover(nativeCover: Boolean): Chrome? {
            if (backId == 0 || backIconId == 0) return null
            var content: ViewGroup = body
            repeat(12) {
                val owner = content.parent as? ViewGroup ?: return null
                val matches = children(owner).filterIsInstance<FrameLayout>().filter {
                    it !== content && it.isShown && it.width > owner.width / 2 && it.height > 0 &&
                        it.findViewById<View>(backId)?.hasOnClickListeners() == true
                }
                if (matches.size > 1) return null
                if (matches.size == 1) {
                    val header = matches.single()
                    val back = header.findViewById<View>(backId) ?: return null
                    val icon = back.findViewById<ImageView>(backIconId) ?: return null
                    val title = if (group) {
                        header.findViewById<TextView>(android.R.id.text1)
                            ?.takeIf { !it.isClickable && !under(it, back) } ?: return null
                    } else null
                    return Chrome(body, list, owner, content, header, back, icon, readName, nativeCover, title)
                }
                content = owner
            }
            return null
        }

        private fun release() {
            pendingEntries.remove(activity)
            releaseChrome()
            coverCard?.dispose()
            coverCard = null
            if (cards) {
                WeChatPreferenceCards.unbindFriend(list)
                WeChatChatComposerGlass.restoreBackground(list)
                cards = false
            }
        }

        private fun releaseChrome() {
            chrome?.dispose()
            chrome = null
            WeChatStatusGradientSurface.hide(activity.window.decorView)
            nativeLightStatus?.let { original ->
                activity.window.insetsController?.setSystemBarsAppearance(original, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
            }
            nativeLightStatus = null
        }
    }

    private fun placeFirstCard(list: ListView, position: Int, top: Int): Boolean {
        // Wait for the native ListView to consume the new padding. During a
        // data relayout it can retain the first child's previous top.
        if (list.isLayoutRequested || list.childCount == 0 || list.translationY != 0f) return false
        val firstCard = list.getChildAt(position - list.firstVisiblePosition)
        if (firstCard?.top != top) {
            // PullDownListView uses this entry point to return to its start.
            list.setSelectionFromTop(position, top - list.listPaddingTop)
        }
        return true
    }

    private class CoverCard(val cover: View, private val bottomMask: View?) {
        private val originalOutline = cover.outlineProvider
        private val originalClip = cover.clipBounds
        private val originalClipToOutline = cover.clipToOutline
        private val clip = Rect()
        private val nextClip = Rect()
        private val shape = Path()
        private val rect = RectF()
        private val rowPosition = IntArray(2)
        private val coverPosition = IntArray(2)
        private var positioned = false
        private var joinsDetails = false
        var underStatus = false
            private set
        private val cardOutline = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                if (shape.isEmpty) outline.setEmpty() else outline.setPath(shape)
            }
        }

        init {
            cover.outlineProvider = cardOutline
            cover.clipToOutline = true
        }

        fun update(list: ListView, position: Int) {
            bottomMask?.let(WeChatChatComposerGlass::refreshBackgroundMask)
            val row = list.getChildAt(position - list.firstVisiblePosition)
            if (row == null || row.width == 0 || row.height == 0) {
                underStatus = false
                nextClip.setEmpty()
                rect.setEmpty()
            } else {
                row.getLocationInWindow(rowPosition)
                cover.getLocationInWindow(coverPosition)
                val statusHeight = WeChatStatusGradientSurface.statusHeight(list.rootView)
                underStatus = rowPosition[1] < statusHeight && rowPosition[1] + row.height > statusHeight
                val inset = WeChatPreferenceCards.friendCardInset(list)
                val x = rowPosition[0] - coverPosition[0]
                val y = rowPosition[1] - coverPosition[1]
                rect.set((x + inset).toFloat(), y.toFloat(), (x + list.width - inset).toFloat(), (y + row.height).toFloat())
                rect.round(nextClip)
            }
            val continues = row != null && WeChatPreferenceCards.coverContinuesIntoDetails(list, position)
            if (positioned && clip == nextClip && joinsDetails == continues) return
            positioned = true
            joinsDetails = continues
            clip.set(nextClip)
            shape.rewind()
            if (!rect.isEmpty) {
                val radius = CardDefaults.CornerRadius.value * list.resources.displayMetrics.density
                if (continues) rect.bottom += radius * 2f
                shape.setBottomBarSquircle(rect, radius)
            }
            cover.clipBounds = clip
            cover.invalidateOutline()
        }

        fun dispose() {
            if (cover.outlineProvider === cardOutline) cover.outlineProvider = originalOutline
            cover.clipToOutline = originalClipToOutline
            cover.clipBounds = originalClip
            bottomMask?.let(WeChatChatComposerGlass::restoreBackground)
        }
    }

    private class ProfilePadding(view: View) {
        var nativeTop = view.paddingTop
            private set
        var nativeBottom = view.paddingBottom
            private set
        private var top: Int? = null
        private var bottom: Int? = null
        private var applying = false

        fun keepLayout(args: Array<Any?>) {
            if (applying) return
            nativeTop = args[1] as Int
            nativeBottom = args[3] as Int
            top?.let { args[1] = it }
            bottom?.let { args[3] = it }
        }

        fun apply(view: View, top: Int? = null, bottom: Int? = null) {
            this.top = top
            this.bottom = bottom
            paddingOwners[view] = this
            val targetTop = top ?: nativeTop
            val targetBottom = bottom ?: nativeBottom
            if (view.paddingTop == targetTop && view.paddingBottom == targetBottom) return
            applying = true
            try { view.setPadding(view.paddingLeft, targetTop, view.paddingRight, targetBottom) }
            finally { applying = false }
        }

        fun restore(view: View) {
            paddingOwners.remove(view)
            if (view.paddingTop != nativeTop || view.paddingBottom != nativeBottom) {
                view.setPadding(view.paddingLeft, nativeTop, view.paddingRight, nativeBottom)
            }
        }
    }

    private class ProfileViewportBackground(original: Drawable?, color: Int) : DrawableWrapper(original) {
        private val tint = ColorDrawable(color)

        fun update(color: Int) {
            if (tint.color == color) return
            tint.color = color
            invalidateSelf()
        }

        override fun draw(canvas: Canvas) {
            tint.bounds = bounds
            tint.draw(canvas)
        }
    }

    private class Chrome(
        private val scene: ViewGroup,
        private val list: ListView,
        private val owner: ViewGroup,
        private val content: ViewGroup,
        val header: FrameLayout,
        back: View,
        backIcon: ImageView,
        private val readName: Method?,
        private val nativeCover: Boolean,
        private val groupTitle: TextView?,
    ) {
        private val back = Action(back, backIcon)
        private var more: Action? = null
        private var nextMenuProbe = 0L
        private val headerClips = header.clipChildren to header.clipToPadding
        private val ownerClips = owner.clipChildren to owner.clipToPadding
        private val originalOutline = header.outlineProvider
        private val originalListClip = list.clipToPadding
        private val actionClips = LinkedHashMap<ViewGroup, Pair<Boolean, Boolean>>()
        private val listPadding = ProfilePadding(list)
        private val listPath = generateSequence(list as View) { it.parent as? View }
            .takeWhile { it !== owner }.take(14).toList()
        private var identityRow: View? = null
        private var identityPanel: ViewGroup? = null
        private var identityAvatar: ImageView? = null
        private var identityContent: LinearLayout? = null
        private var identityLabel: IdentityLabel? = null
        private var titleChip: TitleChip? = null
        private var nativeTitleAlpha: Float? = null
        private var identityPadding: ProfilePadding? = null
        private var identityContentPadding: ProfilePadding? = null
        private var contentMargin: Int? = null
        private var overlaySetter: Method? = null
        private var viewportBackground: ProfileViewportBackground? = null
        private var prepared = false
        private var nativeHeaderY = header.translationY
        private var appliedHeaderY = nativeHeaderY
        private val bounds = Rect()
        private val backgroundOwners = listOf(header) + children(header).filterIsInstance<ViewGroup>()

        fun valid() = header.parent === owner && content.parent === owner && under(back.button, header) &&
            (groupTitle == null || under(groupTitle, header))

        fun update(
            settings: GlassConfig,
            now: Long,
            identityPosition: Int,
            pageColor: Int,
            viewport: WeChatStatusGradientSurface.ProfileViewport?,
        ): Int? {
            if (!header.isShown || header.width <= 0 || header.height <= 0) return null
            if (!prepared) {
                prepared = true
                header.clipChildren = false
                header.clipToPadding = false
                owner.clipChildren = false
                owner.clipToPadding = false
                header.outlineProvider = null
                if (!nativeCover) openContentViewport()
            }
            if (viewport != null) {
                if (header.translationY != appliedHeaderY) nativeHeaderY = header.translationY
                appliedHeaderY = nativeHeaderY + viewport.toolbarOffset()
                if (header.translationY != appliedHeaderY) header.translationY = appliedHeaderY
            }
            // The native bounce moves the profile body and its own background
            // together. Keep the fixed viewport filled behind the moving body.
            val backdrop = viewportBackground
            if (backdrop != null && content.background === backdrop) {
                backdrop.update(pageColor)
            } else {
                viewportBackground = ProfileViewportBackground(content.background, pageColor).also {
                    content.background = it
                }
            }
            backgroundOwners.forEach(WeChatChatComposerGlass::refreshBackgroundMask)
            val listTop = updateListPadding(viewport?.inset ?: 0)
            val cardInset = WeChatPreferenceCards.friendCardInset(list)
            if (identityPosition >= 0) updateIdentityPadding(identityPosition, cardInset)

            val moreAction = more?.takeIf { under(it.button, header) } ?: run {
                more?.dispose()
                more = null
                if (now >= nextMenuProbe) {
                    nextMenuProbe = now + 250L
                    more = findMore()?.let { Action(it, it) }
                }
                more
            }
            val density = header.resources.displayMetrics.density
            val headerHeight = header.height - header.paddingTop - header.paddingBottom
            val headerWidth = header.width - header.paddingLeft - header.paddingRight
            val side = (44 * density).roundToInt().coerceAtMost(headerHeight)
            val listLeft = listPath.sumOf { it.left } - header.left - header.paddingLeft
            val left = (listLeft + cardInset).coerceAtLeast(0)
            val right = (listLeft + list.width - cardInset).coerceAtMost(headerWidth)
            if (right - left < side * 2 || side <= 0) return null
            val rightStart = right - side
            val label = identityLabel
            val name = groupTitle?.text ?: label?.displayName()
            val chip = if (!name.isNullOrBlank()) {
                (titleChip ?: TitleChip().also { titleChip = it }).apply { bind(name, label?.gender) }
            } else {
                null
            }
            val titleEnd = if (groupTitle != null && moreAction == null) right else rightStart
            val chipWidth = chip?.width(side, titleEnd - left, density) ?: side
            if (nativeCover) {
                val dark = header.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                val foreground = if (dark) 0xFFECECEC.toInt() else 0xFF191919.toInt()
                back.tint(foreground)
                moreAction?.tint(foreground)
            }
            val backTop = back.update(settings, left, side, density, chipWidth)
            if (chip != null && backTop != null && chipWidth > side) {
                chip.place(left, backTop, chipWidth, side, density)
                if (groupTitle != null) {
                    if (groupTitle.alpha != 0f) {
                        nativeTitleAlpha = groupTitle.alpha
                        groupTitle.alpha = 0f
                    }
                } else {
                    identityLabel?.hideInCard()
                    tightenIdentityBottom()
                }
            } else {
                titleChip?.hide()
                identityLabel?.restore()
                restoreIdentityBottom()
            }
            moreAction?.update(settings, rightStart, side, density)
            return listTop.takeIf { backTop != null }
        }

        private fun openContentViewport() {
            val params = content.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            if (params.topMargin <= 0 || content.top != header.bottom) return
            when {
                // VAS lays its content frame below the toolbar in a common
                // FrameLayout. The margin is the native toolbar reservation.
                owner is FrameLayout && content is FrameLayout && params is FrameLayout.LayoutParams -> {
                    contentMargin = params.topMargin
                    params.topMargin = (params.topMargin - header.height).coerceAtLeast(0)
                    content.layoutParams = params
                }
                owner.javaClass.name == APPCOMPAT_OVERLAY -> {
                    val setter = runCatching {
                        owner.javaClass.getMethod("setOverlayMode", Boolean::class.javaPrimitiveType)
                    }.getOrNull() ?: return
                    setter.invoke(owner, true)
                    overlaySetter = setter
                    owner.requestLayout()
                }
            }
        }

        private fun updateListPadding(statusInset: Int): Int {
            // The native bounce and entry transition move the viewport without
            // changing its layout. Their animated position cannot reserve space.
            val layoutTop = listPath.sumOf { it.top }
            val gap = (8f * list.resources.displayMetrics.density).roundToInt()
            val toolbarBottom = if (nativeCover) header.top + back.bottomInHeader() else header.bottom
            val top = maxOf(listPadding.nativeTop, toolbarBottom - layoutTop + statusInset + gap)
            listPadding.apply(list, top = top)
            if (list.clipToPadding) list.clipToPadding = false
            return top
        }

        private fun updateIdentityPadding(position: Int, cardInset: Int) {
            val index = position - list.firstVisiblePosition
            if (index !in 0 until list.childCount) return
            val row = list.getChildAt(index)
            if (identityRow !== row) {
                restoreIdentityPadding()
                identityRow = row
                identityAvatar = identifyIdentityAvatar(row)
                identityPanel = (row as? RelativeLayout)?.takeIf { identityAvatar != null }
                identityContent = ((identityAvatar?.parent as? View)?.parent as? LinearLayout)
                    ?.takeIf { it.parent === identityPanel && it.orientation == LinearLayout.VERTICAL }
                identityLabel = identityPanel?.let(::identifyLabel)
            }
            val panel = identityPanel ?: return
            // Match the actual distance from the avatar to the card's left edge.
            val avatar = identityAvatar ?: return
            if (avatar.width <= 0 || avatar.height <= 0) return
            bounds.set(0, 0, avatar.width, avatar.height)
            panel.offsetDescendantRectToMyCoords(avatar, bounds)
            val innerTop = (bounds.top - panel.paddingTop).coerceAtLeast(0)
            val top = (bounds.left - cardInset - innerTop).coerceAtLeast(0)
            val padding = identityPadding ?: ProfilePadding(panel).also { identityPadding = it }
            padding.apply(panel, top = top)
        }

        private fun tightenIdentityBottom() {
            val content = identityContent ?: return
            val padding = identityContentPadding ?: ProfilePadding(content).also { identityContentPadding = it }
            val inset = (12f * content.resources.displayMetrics.density).roundToInt()
            padding.apply(content, bottom = minOf(padding.nativeBottom, inset))
        }

        private fun restoreIdentityBottom() {
            identityContent?.let { identityContentPadding?.restore(it) }
            identityContentPadding = null
        }

        private fun identifyIdentityAvatar(row: View): ImageView? {
            val panel = row as? RelativeLayout ?: return null
            return children(panel).filterIsInstance<LinearLayout>()
                .filter { it.orientation == LinearLayout.VERTICAL }
                .flatMap(::children).filterIsInstance<LinearLayout>()
                .filter { it.orientation == LinearLayout.HORIZONTAL }
                .flatMap(::children).filterIsInstance<ImageView>().singleOrNull { it.javaClass.name == AVATAR }
        }

        private fun restoreIdentityPadding() {
            identityLabel?.restore()
            identityLabel = null
            restoreIdentityBottom()
            identityPanel?.let { identityPadding?.restore(it) }
            identityPanel = null
            identityAvatar = null
            identityContent = null
            identityPadding = null
        }

        private fun identifyLabel(panel: View): IdentityLabel? {
            // Both profile layouts place the avatar beside a vertical stack.
            // Its nickname row starts with the formatted name and native sex image.
            val body = children(panel as ViewGroup).filterIsInstance<LinearLayout>()
                .filter { it.orientation == LinearLayout.VERTICAL }.flatMap(::children)
                .filterIsInstance<LinearLayout>().singleOrNull { group ->
                    children(group).any { it is ImageView && it.javaClass.name == AVATAR }
                } ?: return null
            val info = children(body).filterIsInstance<LinearLayout>()
                .singleOrNull { it.orientation == LinearLayout.VERTICAL } ?: return null
            val names = children(info).filterIsInstance<LinearLayout>().filter { group ->
                group.orientation == LinearLayout.HORIZONTAL && group.getChildAt(0)?.javaClass?.name == PROFILE_NAME
            }
            val row = names.singleOrNull() ?: return null
            val name = row.getChildAt(0)
            val gender = row.getChildAt(1) as? ImageView ?: return null
            if (gender.hasOnClickListeners()) return null
            val text = readName?.takeIf { it.declaringClass.isInstance(name) } ?: return null
            val spacer = children(row).singleOrNull { view ->
                val params = view.layoutParams as? LinearLayout.LayoutParams ?: return@singleOrNull false
                view.javaClass == View::class.java && view.background == null && view.foreground == null &&
                    !view.isClickable && params.width == 0 && params.weight > 0f &&
                    params.height in 1..(2f * row.resources.displayMetrics.density).roundToInt()
            }
            val tray = row.getChildAt(row.childCount - 1) as? LinearLayout
            val badges = if (spacer != null && tray != null && row.indexOfChild(tray) > row.indexOfChild(spacer) &&
                tray.childCount > 0 && children(tray).all { it is ImageView }) BadgeSpace(info, row, spacer, tray) else null
            return IdentityLabel(panel, name, gender, spacer, text, badges)
        }

        // Native trailing badges share the old nickname line. Once the name moves into the
        // toolbar, let the details use that line while keeping the badges in their own views.
        class BadgeSpace(
            private val info: LinearLayout,
            private val line: LinearLayout,
            private val spacer: View,
            private val tray: LinearLayout,
        ) {
            private val bottom = (line.layoutParams as LinearLayout.LayoutParams).bottomMargin
            private val minimum = info.minimumHeight
            private val margins = HashMap<View, Int>()

            fun update() {
                if (line.isLayoutRequested || info.isLayoutRequested) return
                val hasBadge = tray.visibility == View.VISIBLE && tray.width > 0 && tray.height > 0
                val clearLead = (0 until line.indexOfChild(spacer)).none {
                    val view = line.getChildAt(it)
                    view.visibility == View.VISIBLE && view.width > 0 && view.height > 0
                }
                if (!hasBadge || !clearLead || info.layoutDirection != View.LAYOUT_DIRECTION_LTR) {
                    restore()
                    return
                }
                val height = line.height
                setBottom(bottom - height)
                val minHeight = maxOf(minimum, line.top + height)
                if (info.minimumHeight != minHeight) info.minimumHeight = minHeight
                var depth = 0
                val reserve = (info.width - line.left - tray.left).coerceAtLeast(0)
                for (i in info.indexOfChild(line) + 1 until info.childCount) {
                    val detail = info.getChildAt(i)
                    val params = detail.layoutParams as LinearLayout.LayoutParams
                    val overlaps = detail.visibility == View.VISIBLE && depth + params.topMargin < height
                    if (overlaps) {
                        val native = margins.getOrPut(detail) { params.marginEnd }
                        setEnd(detail, native + reserve)
                    } else {
                        margins.remove(detail)?.let { setEnd(detail, it) }
                    }
                    if (detail.visibility != View.GONE) depth += detail.height + params.topMargin + params.bottomMargin
                }
            }

            fun restore() {
                setBottom(bottom)
                if (info.minimumHeight != minimum) info.minimumHeight = minimum
                for ((view, end) in margins) setEnd(view, end)
                margins.clear()
            }

            private fun setBottom(value: Int) {
                val params = line.layoutParams as LinearLayout.LayoutParams
                if (params.bottomMargin != value) {
                    params.bottomMargin = value
                    line.layoutParams = params
                }
            }

            private fun setEnd(view: View, value: Int) {
                val params = view.layoutParams as LinearLayout.LayoutParams
                if (params.marginEnd == value) return
                if (params.isMarginRelative) params.marginEnd = value else params.rightMargin = value
                view.layoutParams = params
            }
        }

        class IdentityLabel(
            private val panel: View,
            private val name: View,
            val gender: ImageView,
            private val spacer: View?,
            private val text: Method,
            private val badges: BadgeSpace?,
        ) {
            private var nameVisibility = name.visibility
            private var genderAlpha = gender.alpha
            private var genderWidth = gender.layoutParams.width
            private var genderHeight = gender.layoutParams.height
            private var hidden = false
            private var spacerHeight = spacer?.layoutParams?.height ?: 0

            // The subclass exposes an empty accessibility description when
            // touch exploration is off. Its base text reader has no such gate.
            fun displayName(): CharSequence? = text.invoke(name) as? CharSequence

            fun hideInCard() {
                if (!hidden) identityOwners[panel] = WeakReference(this)
                if (!hidden || name.visibility != View.GONE) nameVisibility = name.visibility
                if (!hidden || gender.alpha != 0f) genderAlpha = gender.alpha
                val params = gender.layoutParams
                if (!hidden || params.width != 0) genderWidth = params.width
                if (!hidden || params.height != 0) genderHeight = params.height
                hidden = true
                if (name.visibility != View.GONE) name.visibility = View.GONE
                if (gender.alpha != 0f) gender.alpha = 0f
                if (params.width != 0 || params.height != 0) {
                    params.width = 0
                    params.height = 0
                    gender.layoutParams = params
                }
                // Collapse the one-dp spacer at its source. Keep its width
                // weight for any native badges that appear beside the name.
                spacer?.let { view ->
                    val layout = view.layoutParams
                    if (layout.height != 0) {
                        spacerHeight = layout.height
                        layout.height = 0
                        view.layoutParams = layout
                    }
                }
                badges?.update()
            }

            fun restore() {
                if (!hidden) return
                hidden = false
                badges?.restore()
                if (identityOwners[panel]?.get() === this) identityOwners.remove(panel)
                spacer?.let { view ->
                    val layout = view.layoutParams
                    if (layout.height == 0 && spacerHeight != 0) {
                        layout.height = spacerHeight
                        view.layoutParams = layout
                    }
                }
                if (name.visibility == View.GONE) name.visibility = nameVisibility
                if (gender.alpha == 0f) gender.alpha = genderAlpha
                val params = gender.layoutParams
                if (params.width == 0 && params.height == 0) {
                    params.width = genderWidth
                    params.height = genderHeight
                    gender.layoutParams = params
                }
            }
        }

        private inner class TitleChip {
            private var sourceIcon: Drawable? = null
            private val title = TextView(header.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                typeface = Typeface.create(Typeface.DEFAULT, 800, false)
                textSize = 20f
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
            }
            private val gender = object : View(header.context) {
                private val sourceBounds = Rect()

                override fun onDraw(canvas: Canvas) {
                    val icon = sourceIcon ?: return
                    icon.copyBounds(sourceBounds)
                    val temporaryBounds = sourceBounds.isEmpty
                    if (temporaryBounds) {
                        icon.setBounds(0, 0, icon.intrinsicWidth.coerceAtLeast(1), icon.intrinsicHeight.coerceAtLeast(1))
                    }
                    val bounds = icon.bounds
                    val scale = minOf(width.toFloat() / bounds.width(), height.toFloat() / bounds.height())
                    val save = canvas.save()
                    try {
                        canvas.translate((width - bounds.width() * scale) / 2f, (height - bounds.height() * scale) / 2f)
                        canvas.scale(scale, scale)
                        canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
                        icon.draw(canvas)
                    } finally {
                        canvas.restoreToCount(save)
                        if (temporaryBounds) icon.bounds = sourceBounds
                    }
                }
            }.apply { visibility = View.GONE }
            private val labels = (object : LinearLayout(header.context), AdapterOwnedOverlay {}).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(title, LinearLayout.LayoutParams(-2, -1))
                addView(gender, LinearLayout.LayoutParams(0, 0))
                header.addView(this, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
            }
            private var desiredTextWidth = 0f

            fun bind(name: CharSequence, nativeGender: ImageView?) {
                if (!TextUtils.equals(title.text, name)) {
                    val plainName = name.toString()
                    title.text = plainName
                    desiredTextWidth = title.paint.measureText(plainName)
                }
                val dark = header.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
                val color = if (dark) 0xFFECECEC.toInt() else 0xFF191919.toInt()
                if (title.currentTextColor != color) title.setTextColor(color)
                val icon = nativeGender?.takeIf { it.visibility == View.VISIBLE }?.drawable
                if (sourceIcon !== icon) {
                    sourceIcon = icon
                    gender.visibility = if (icon == null) View.GONE else View.VISIBLE
                    gender.invalidate()
                }
            }

            fun width(side: Int, available: Int, density: Float): Int {
                val maximum = available - (8 * density).roundToInt()
                val start = textStart(side)
                val reserve = iconSpace(density) + endInset(density)
                val textWidth = minOf(kotlin.math.ceil(desiredTextWidth).toInt(), maximum - start - reserve)
                if (textWidth < (18 * density).roundToInt()) return side
                if (title.maxWidth != textWidth) title.maxWidth = textWidth
                return maxOf(side + 1, start + textWidth + reserve)
            }

            fun place(left: Int, top: Int, width: Int, side: Int, density: Float) {
                val start = textStart(side)
                val params = labels.layoutParams as FrameLayout.LayoutParams
                if (params.leftMargin != left + start || params.topMargin != top ||
                    params.width != width - start || params.height != side) {
                    params.leftMargin = left + start
                    params.topMargin = top
                    params.width = width - start
                    params.height = side
                    labels.layoutParams = params
                }
                val iconParams = gender.layoutParams as LinearLayout.LayoutParams
                val iconSize = (14 * density).roundToInt()
                val iconGap = (4 * density).roundToInt()
                if (iconParams.width != iconSize || iconParams.height != iconSize || iconParams.marginStart != iconGap) {
                    iconParams.width = iconSize
                    iconParams.height = iconSize
                    iconParams.marginStart = iconGap
                    gender.layoutParams = iconParams
                }
                labels.visibility = View.VISIBLE
            }

            fun hide() { labels.visibility = View.INVISIBLE }

            fun dispose() { header.removeView(labels) }

            private fun textStart(side: Int) = (.84f * side).roundToInt()
            private fun endInset(density: Float) = (12 * density).roundToInt()
            private fun iconSpace(density: Float) = if (sourceIcon == null) 0 else (18 * density).roundToInt()
        }

        private fun findMore(): ImageView? {
            val queue = ArrayDeque<View>()
            queue.add(header)
            var found: ImageView? = null
            var count = 0
            while (queue.isNotEmpty() && count++ < 96) {
                val v = queue.removeFirst()
                if (v is AdapterOwnedOverlay || !v.isShown || v.width <= 0 || v.height <= 0 || v === back.button) continue
                if (v is ImageView && v.drawable != null && v.hasOnClickListeners()) {
                    bounds.set(0, 0, v.width, v.height)
                    header.offsetDescendantRectToMyCoords(v, bounds)
                    if (bounds.centerX() > header.width / 2) {
                        if (found != null) return null
                        found = v
                    }
                }
                if (v is ViewGroup) for (i in 0 until v.childCount) queue.add(v.getChildAt(i))
            }
            return found.takeIf { queue.isEmpty() }
        }

        fun dispose() {
            if (!prepared) return
            viewportBackground?.let { if (content.background === it) content.background = it.drawable }
            viewportBackground = null
            restoreIdentityPadding()
            titleChip?.dispose()
            titleChip = null
            nativeTitleAlpha?.let { if (groupTitle?.alpha == 0f) groupTitle.alpha = it }
            nativeTitleAlpha = null
            back.dispose()
            more?.dispose()
            backgroundOwners.forEach(WeChatChatComposerGlass::restoreBackground)
            header.clipChildren = headerClips.first
            header.clipToPadding = headerClips.second
            owner.clipChildren = ownerClips.first
            owner.clipToPadding = ownerClips.second
            for ((group, flags) in actionClips) {
                group.clipChildren = flags.first
                group.clipToPadding = flags.second
            }
            actionClips.clear()
            if (header.outlineProvider == null) header.outlineProvider = originalOutline
            if (header.translationY == appliedHeaderY) header.translationY = nativeHeaderY
            listPadding.restore(list)
            list.clipToPadding = originalListClip
            contentMargin?.let { original ->
                val params = content.layoutParams as? FrameLayout.LayoutParams
                if (params != null) {
                    params.topMargin = original
                    content.layoutParams = params
                }
            }
            overlaySetter?.let { it.invoke(owner, false); owner.requestLayout() }
        }

        private inner class Action(val button: View, private val icon: ImageView) {
            private var glass: WeChatConversationGlassPanel? = null
            private var target: View? = null
            private val branch = generateSequence(button) { it.parent as? View }.takeWhile { it !== header }.take(10)
                .firstOrNull {
                    val parent = it.parent as? RelativeLayout
                    parent != null && parent.width >= header.width * .8f && it.width <= header.width / 2
                } ?: button
            private var nativeX = branch.translationX
            private var appliedX = nativeX
            private var nativeFilter = icon.colorFilter
            private var appliedFilter: PorterDuffColorFilter? = null
            private var appliedFilterColor: Int? = null
            private val nativeTint = if (nativeCover) runCatching {
                val getter = icon.javaClass.getMethod("getIconColor")
                val setter = icon.javaClass.getMethod("setIconColor", Int::class.javaPrimitiveType)
                (getter to setter).takeIf { getter.returnType == Int::class.javaPrimitiveType && setter.returnType == Void.TYPE }
            }.getOrNull() else null
            private var nativeTintColor: Int? = null

            fun tint(color: Int) {
                val api = nativeTint
                if (api != null) {
                    val current = api.first.invoke(icon) as Int
                    if (nativeTintColor == null || current != appliedFilterColor) nativeTintColor = current
                    if (current != color) api.second.invoke(icon, color)
                    appliedFilterColor = color
                    return
                }
                val filter = appliedFilter
                if (icon.colorFilter !== filter) nativeFilter = icon.colorFilter
                val next = filter?.takeIf { appliedFilterColor == color } ?: PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
                if (icon.colorFilter !== next) icon.colorFilter = next
                appliedFilter = next
                appliedFilterColor = color
            }

            fun bottomInHeader(): Int {
                bounds.set(0, 0, icon.width, icon.height)
                header.offsetDescendantRectToMyCoords(icon, bounds)
                return bounds.bottom
            }

            fun update(settings: GlassConfig, left: Int, side: Int, density: Float, width: Int = side): Int? {
                if (!button.isShown || icon.width <= 0 || icon.height <= 0) {
                    glass?.visibility = View.INVISIBLE
                    target?.visibility = View.INVISIBLE
                    return null
                }
                bounds.set(0, 0, icon.width, icon.height)
                header.offsetDescendantRectToMyCoords(icon, bounds)
                val top = (bounds.centerY() - header.paddingTop - side / 2)
                    .coerceIn(0, header.height - header.paddingTop - header.paddingBottom - side)
                if (branch.translationX != appliedX) nativeX = branch.translationX
                appliedX = left + header.paddingLeft + side / 2f - bounds.exactCenterX()
                if (branch.translationX != appliedX) branch.translationX = appliedX
                val panel = glass ?: run {
                    generateSequence(icon.parent as? ViewGroup) { it.parent as? ViewGroup }
                        .takeWhile { it !== header }.take(10).forEach { group ->
                            actionClips.putIfAbsent(group, group.clipChildren to group.clipToPadding)
                            group.clipChildren = false
                            group.clipToPadding = false
                        }
                    WeChatConversationGlassPanel(
                        header.context, scene, settings, side / density, 50f,
                        interactive = true, shadowOpacity = .72f,
                    )
                        .also {
                            glass = it
                            header.addView(it, 0, FrameLayout.LayoutParams(-1, -1))
                        }
                }
                panel.visibility = View.VISIBLE
                panel.update(settings, left, top, width, side, 50f)
                val hit = target ?: mountTarget(panel).also { target = it }
                hit.visibility = View.VISIBLE
                if (hit.left != left || hit.top != top || hit.width != width || hit.height != side) {
                    val params = hit.layoutParams as FrameLayout.LayoutParams
                    if (params.leftMargin != left || params.topMargin != top || params.width != width || params.height != side) {
                        params.leftMargin = left
                        params.topMargin = top
                        params.width = width
                        params.height = side
                        hit.layoutParams = params
                    }
                }
                return top
            }

            private fun mountTarget(panel: WeChatConversationGlassPanel): View =
                (object : View(header.context), AdapterOwnedOverlay {}).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    isFocusable = false
                    setOnClickListener { if (button.isShown && button.isEnabled) button.performClick() }
                    if (button.isLongClickable) setOnLongClickListener { button.isShown && button.performLongClick() }
                    setOnTouchListener { _, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> panel.press(left + event.x, top + event.y)
                            MotionEvent.ACTION_UP -> panel.releasePress(completeTap = true)
                            MotionEvent.ACTION_CANCEL -> panel.releasePress(completeTap = false)
                        }
                        false
                    }
                    header.addView(this, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
                }

            fun dispose() {
                glass?.let(header::removeView)
                target?.let(header::removeView)
                glass = null
                target = null
                if (branch.translationX == appliedX) branch.translationX = nativeX
                if (appliedFilter != null && icon.colorFilter === appliedFilter) icon.colorFilter = nativeFilter
                nativeTintColor?.let { color ->
                    nativeTint?.let { (get, set) ->
                        if (get.invoke(icon) == appliedFilterColor) set.invoke(icon, color)
                    }
                }
            }
        }
    }

    private fun under(view: View, ancestor: View): Boolean =
        generateSequence(view) { it.parent as? View }.take(14).any { it === ancestor }

    private fun children(group: ViewGroup): List<View> = (0 until group.childCount).map(group::getChildAt)
}
