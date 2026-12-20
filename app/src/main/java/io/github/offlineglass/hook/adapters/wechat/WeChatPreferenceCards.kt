package io.github.offlineglass.hook.adapters.wechat

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ListAdapter
import android.widget.ListView
import android.widget.TextView
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.setBottomBarSquircle
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.CardDefaults

/** Round native preference sections in Discover and Profile. */
internal object WeChatPreferenceCards {
    private val lists = WeakHashMap<ListView, Cards>()
    private var accountRole: Class<*>? = null
    private var preferenceRoles: Roles? = null

    fun matchesPage(list: ListView, profile: Boolean): Boolean {
        val adapter = list.adapter ?: return false
        if (adapter.count == 0) return false
        val first = adapter.getItem(0) ?: return false
        if (preferenceRoles?.preference?.isInstance(first) != true) {
            val owner = generateSequence<Class<*>>(first.javaClass) { it.superclass }.take(12)
                .firstOrNull { it.name == "com.tencent.mm.ui.base.preference.Preference" } ?: return false
            WeChatUiStartup.recoverOwner(owner, list.context.classLoader)
        }
        if (profile && preferenceRoles?.isAccount(first) != true &&
            first.javaClass.name == "com.tencent.mm.pluginsdk.ui.preference.AccountInfoPreference") {
            WeChatUiStartup.recoverOwner(first.javaClass, list.context.classLoader)
        }
        val roles = preferenceRoles ?: return false
        if (roles.account == null) return false
        return if (profile) roles.isAccount(first) else roles.preference.isInstance(first) && !roles.isAccount(first)
    }

    fun bind(list: ListView, profile: Boolean) {
        if (lists[list]?.let { it.profile == profile && it.friendFill == null } == true) return
        restoreProfileTop(list)
        restoreRowSpacing(list)
        lists[list] = Cards(profile)
        list.invalidate()
    }

    fun bindFriend(list: ListView, color: Int, coverHeaderPosition: Int = -1) {
        val cards = lists[list]
        val fill = cards?.friendFill
        if (fill == null) {
            restoreRowSpacing(list)
            lists[list] = Cards(profile = false, friendFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
                .apply { this.coverHeaderPosition = coverHeaderPosition }
            list.invalidate()
        } else if (fill.color != color || cards.coverHeaderPosition != coverHeaderPosition) {
            fill.color = color
            cards.coverHeaderPosition = coverHeaderPosition
            list.invalidate()
        }
    }

    fun unbindFriend(list: ListView) {
        if (lists[list]?.friendFill == null) return
        restoreRowSpacing(list)
        lists.remove(list)
        list.invalidate()
    }

    fun friendCardInset(list: ListView): Int = lists[list]?.takeIf { it.friendFill != null }
        ?.horizontalInset ?: (8f * list.resources.displayMetrics.density).roundToInt()

    fun coverContinuesIntoDetails(list: ListView, position: Int): Boolean {
        val adapter = list.adapter ?: return false
        return preferenceRoles?.isSectionItem(adapter, position + 1, profile = false) == true
    }

    fun updateProfileTop(list: ListView) {
        val cards = lists[list]?.takeIf { it.profile } ?: return
        if (HookConfigReader.cachedSnapshot("com.tencent.mm")?.enabled != true) {
            cards.restoreProfileTop()
            return
        }
        val adapter = list.adapter ?: return
        if (list.firstVisiblePosition != 0 || adapter.count == 0) return
        if (accountRole?.isInstance(adapter.getItem(0)) != true) {
            cards.restoreProfileTop()
            return
        }
        list.getChildAt(0)?.let { cards.updateProfileTop(list, it) }
    }

    fun restoreProfileTop(list: ListView) {
        lists[list]?.restoreProfileTop()
    }

    fun updateRowSpacing(list: ListView) {
        val cards = lists[list] ?: return
        val roles = preferenceRoles ?: return
        if (HookConfigReader.cachedSnapshot("com.tencent.mm")?.enabled != true) {
            cards.spacing.clear()
            return
        }
        cards.updateRowSpacing(list, roles)
    }

    fun restoreRowSpacing(list: ListView) {
        lists[list]?.spacing?.clear()
    }

    fun install(loader: ClassLoader) {
        val preference = WeChatUiHooks.findClass("com.tencent.mm.ui.base.preference.Preference", loader)
        val category = WeChatUiHooks.findClass("com.tencent.mm.ui.base.preference.PreferenceCategory", loader)
        val spacer = WeChatUiHooks.findClass("com.tencent.mm.ui.base.preference.PreferenceSmallCategory", loader)
        val text = runCatching {
            WeChatUiHooks.findClass("com.tencent.mm.ui.base.preference.TextPreference", loader)
        }.getOrNull()
        val account = runCatching {
            WeChatUiHooks.findClass("com.tencent.mm.pluginsdk.ui.preference.AccountInfoPreference", loader)
        }.getOrNull()
        accountRole = account
        val roles = Roles(preference, category, spacer, account, text)
        preferenceRoles = roles
        val children = ListView::class.java.getDeclaredMethod("dispatchDraw", Canvas::class.java)
        WeChatUiHooks.hookMethod(children, clipping(drawFriendFill = true) { cards, list ->
            cards.mask.takeIf { cards.prepare(list, roles) }
        })
        val listDraw = ListView::class.java.getMethod("draw", Canvas::class.java)
        WeChatUiHooks.hookMethod(listDraw, clipping { cards, list ->
            // MoreTabUI installs its account gradient as the list background.
            // It draws before dispatchDraw, behind the top half of the card.
            cards.accountMask.takeIf { cards.prepareAccountBackground(list, roles) }
        })
    }

    private fun clipping(drawFriendFill: Boolean = false, shape: (Cards, ListView) -> Path?) = object : XC_MethodHook() {
        private val saves = WeakHashMap<MethodHookParam, Int>()

        override fun beforeHookedMethod(param: MethodHookParam) {
            val list = param.thisObject as? ListView ?: return
            val cards = lists[list] ?: return
            if (HookConfigReader.cachedSnapshot("com.tencent.mm")?.enabled != true) return
            val canvas = param.args.firstOrNull() as? Canvas ?: return
            val path = shape(cards, list) ?: return
            saves[param] = canvas.save()
            canvas.clipPath(path)
            if (drawFriendFill) cards.friendFill?.let { canvas.drawPath(cards.friendSurfaces, it) }
        }

        override fun afterHookedMethod(param: MethodHookParam) {
            val save = saves.remove(param) ?: return
            (param.args[0] as Canvas).restoreToCount(save)
        }
    }

    private class Roles(
        val preference: Class<*>,
        val category: Class<*>,
        val spacer: Class<*>,
        val account: Class<*>?,
        val text: Class<*>?,
    ) {
        fun isAccount(item: Any?): Boolean = account?.isInstance(item) == true

        fun isEmptyText(item: Any?, row: View): Boolean {
            if (text?.isInstance(item) != true) return false
            val label = row.findViewById<View>(android.R.id.title) as? TextView ?: return false
            return label.text.isNullOrBlank()
        }

        fun isSectionItem(adapter: ListAdapter, position: Int, profile: Boolean): Boolean {
            if (position !in 0 until adapter.count) return false
            return isSectionItem(adapter.getItem(position), profile)
        }

        fun isSectionItem(item: Any?, profile: Boolean): Boolean {
            return preference.isInstance(item) && !category.isInstance(item) && !(profile && isAccount(item))
        }
    }

    private class Cards(val profile: Boolean, val friendFill: Paint? = null) {
        var coverHeaderPosition = -1
        val spacing = WeChatPreferenceRowSpacing(alignText = friendFill != null)
        val mask = Path()
        val friendSurfaces = Path()
        val accountMask = Path()
        private val contour = Path()
        private val rect = RectF()
        private val accountContour = Path()
        private val accountRect = RectF()
        private var accountRadius = 0f
        private var accountMaskReady = false
        private var accountMaskRowTop = 0
        private var accountMaskHeight = 0
        private var density = 0f
        private var inset = 0
        val horizontalInset: Int? get() = inset.takeIf { it > 0 }
        private var accountIdentity: WeakReference<LinearLayout>? = null
        private var nativeProfileTop = 0
        private var appliedProfileTop: Int? = null
        private var profileViewport: ProfileViewport? = null
        private val location = IntArray(2)

        private data class ProfileViewport(
            val insets: WindowInsets, val width: Int, val height: Int, val padding: Int, val cardPadding: Int,
        )

        fun updateRowSpacing(list: ListView, roles: Roles) {
            val adapter = list.adapter ?: return spacing.clear()
            val first = list.firstVisiblePosition
            if (first !in 0 until adapter.count) return spacing.clear()
            updateInsets(list, roles, adapter, first)
            val header = if (friendFill == null) -1 else list.headerViewsCount
            spacing.update(list, inset) { position, item ->
                position > header && roles.isSectionItem(item, profile)
            }
        }

        fun updateProfileTop(list: ListView, row: View) {
            if (list.translationY != 0f) return
            val insets = list.rootWindowInsets ?: return
            val identity = cachedIdentity(row) ?: run {
                restoreProfileTop()
                findIdentity(row).also { accountIdentity = it?.let(::WeakReference) } ?: return
            }
            val dp = list.resources.displayMetrics.density
            val cardPadding = if (inset > 0) 2 * inset else (16f * dp).roundToInt()
            val viewport = profileViewport?.takeIf {
                it.insets === insets && it.width == list.width && it.height == list.height &&
                    it.padding == list.listPaddingTop && it.cardPadding == cardPadding
            }
            if (viewport != null && appliedProfileTop == identity.paddingTop) return

            val status = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top
            list.getLocationInWindow(location)
            val rowStart = location[1] + list.listPaddingTop
            val gap = (8f * dp).roundToInt()
            // Shrink the native row reservation so the whole section moves up.
            // The clip above the card already preserves its interior padding.
            val top = (status + gap - rowStart).coerceAtLeast(0) + cardPadding
            if (identity.paddingTop != appliedProfileTop) nativeProfileTop = identity.paddingTop
            val target = minOf(nativeProfileTop, top)
            if (target != identity.paddingTop) setProfilePadding(identity, target)
            appliedProfileTop = target
            if (viewport == null) {
                profileViewport = ProfileViewport(insets, list.width, list.height, list.listPaddingTop, cardPadding)
            }
        }

        fun restoreProfileTop() {
            val identity = accountIdentity?.get()
            if (identity != null && identity.paddingTop == appliedProfileTop && nativeProfileTop != identity.paddingTop) {
                setProfilePadding(identity, nativeProfileTop)
            }
            appliedProfileTop = null
            profileViewport = null
        }

        private fun setProfilePadding(view: View, top: Int) {
            view.setPadding(view.paddingLeft, top, view.paddingRight, view.paddingBottom)
        }

        fun prepareAccountBackground(list: ListView, roles: Roles): Boolean {
            if (!profile || list.background == null) return false
            val adapter = list.adapter ?: return false
            val position = list.firstVisiblePosition
            if (position !in 0 until adapter.count || !roles.isAccount(adapter.getItem(position))) return false
            val row = list.getChildAt(0) ?: return false
            updateInsets(list, roles, adapter, position)
            val top = row.top + profileTopInset(row)
            if (!updateAccountContour(list.width, top, row.bottom, CardDefaults.CornerRadius.value * density)) return false
            if (accountMaskReady && accountMaskRowTop == row.top && accountMaskHeight == list.height) return true
            accountMask.rewind()
            accountMask.addPath(accountContour)
            if (row.top > 0) accountMask.addRect(0f, 0f, list.width.toFloat(), row.top.toFloat(), Path.Direction.CW)
            if (row.bottom < list.height) {
                accountMask.addRect(0f, row.bottom.toFloat(), list.width.toFloat(), list.height.toFloat(), Path.Direction.CW)
            }
            accountMaskReady = true
            accountMaskRowTop = row.top
            accountMaskHeight = list.height
            return true
        }

        fun prepare(list: ListView, roles: Roles): Boolean {
            val adapter = list.adapter ?: return false
            val first = list.firstVisiblePosition
            val count = list.childCount
            if (first < 0 || count == 0 || first + count > adapter.count) return false

            updateInsets(list, roles, adapter, first)

            mask.rewind()
            if (friendFill != null) friendSurfaces.rewind()
            val radius = CardDefaults.CornerRadius.value * density
            val cornerOutset = radius * 2f
            var index = 0
            var hasCard = false
            fun isEmptyText(index: Int) = friendFill != null &&
                roles.isEmptyText(adapter.getItem(first + index), list.getChildAt(index))
            val coverIndex = coverHeaderPosition - first
            while (index < count) {
                val row = list.getChildAt(index)
                if (isEmptyText(index)) {
                    index++
                    continue
                }
                if (profile && roles.isAccount(adapter.getItem(first + index))) {
                    // The account preference contains the avatar, identity,
                    // QR action and status controls plus a native top spacer.
                    val top = row.top + profileTopInset(row)
                    if (updateAccountContour(list.width, top, row.bottom, radius)) {
                        mask.addPath(accountContour)
                        hasCard = true
                    }
                    index++
                    continue
                }
                if (!roles.isSectionItem(adapter, first + index, profile)) {
                    // Gap and footer rows belong to the surrounding page.
                    mask.addRect(0f, row.top.toFloat(), list.width.toFloat(), row.bottom.toFloat(), Path.Direction.CW)
                    index++
                    continue
                }
                var end = index + 1
                while (end < count && roles.isSectionItem(adapter, first + end, profile) && !isEmptyText(end)) end++
                val top = row.top - if (index == 0 && roles.isSectionItem(adapter, first - 1, profile)) cornerOutset else 0f
                val bottom = list.getChildAt(end - 1).bottom +
                    if (end == count && roles.isSectionItem(adapter, first + end, profile)) cornerOutset else 0f
                val hasCover = coverIndex in index until end
                if (!appendCard(list.width, top, bottom, radius, fill = !hasCover)) return false
                if (hasCover) {
                    val fillTop = list.getChildAt(coverIndex).bottom.toFloat()
                    if (fillTop < bottom) {
                        friendSurfaces.addRect(inset.toFloat(), fillTop, (list.width - inset).toFloat(), bottom, Path.Direction.CW)
                    }
                }
                hasCard = true
                index = end
            }
            return hasCard || friendFill != null
        }

        private fun updateInsets(list: ListView, roles: Roles, adapter: ListAdapter, first: Int) {
            val currentDensity = list.resources.displayMetrics.density
            if (density != currentDensity) {
                density = currentDensity
                inset = (8f * density).roundToInt()
            }
            if (friendFill != null) return
            val visibleCount = minOf(list.childCount, adapter.count - first)
            for (index in 0 until visibleCount) {
                val row = list.getChildAt(index)
                if (roles.spacer.isInstance(adapter.getItem(first + index)) && row.height > 0) {
                    inset = row.height
                    break
                }
            }
        }

        private fun appendCard(width: Int, top: Float, bottom: Float, radius: Float, fill: Boolean = true): Boolean {
            rect.set(inset.toFloat(), top, (width - inset).toFloat(), bottom)
            if (rect.isEmpty) return false
            contour.setBottomBarSquircle(rect, radius)
            mask.addPath(contour)
            if (friendFill != null && fill) friendSurfaces.addPath(contour)
            return true
        }

        private fun updateAccountContour(width: Int, top: Int, bottom: Int, radius: Float): Boolean {
            rect.set(inset.toFloat(), top.toFloat(), (width - inset).toFloat(), bottom.toFloat())
            if (rect.isEmpty) return false
            if (rect != accountRect || radius != accountRadius) {
                accountRect.set(rect)
                accountRadius = radius
                accountContour.setBottomBarSquircle(accountRect, radius)
                accountMaskReady = false
            }
            return true
        }

        private fun profileTopInset(row: View): Int {
            val identity = cachedIdentity(row) ?: findIdentity(row) ?: return 0
            return (identity.top + identity.paddingTop - inset * 2).coerceIn(0, row.height / 2)
        }

        private fun cachedIdentity(row: View): LinearLayout? = accountIdentity?.get()?.takeIf {
            it.parent === row && it.visibility == View.VISIBLE && it.isClickable
        }

        private fun findIdentity(row: View): LinearLayout? {
            // The installed layouts use a single full-width interactive child
            // for the avatar and account text. The other branches are decorations.
            val account = row as? ViewGroup ?: return null
            var info: LinearLayout? = null
            for (index in 0 until account.childCount) {
                val child = account.getChildAt(index) as? LinearLayout ?: continue
                if (!child.isClickable || child.visibility != View.VISIBLE || child.width != account.width) continue
                if (info != null) return null
                info = child
            }
            return info
        }
    }
}
