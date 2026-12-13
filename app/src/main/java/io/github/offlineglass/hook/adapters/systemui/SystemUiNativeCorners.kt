package io.github.offlineglass.hook.adapters.systemui

import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RenderNode
import android.view.View
import java.util.WeakHashMap

/** Use the vendor's smooth-corner renderer in the view's native coordinate space. */
internal object SystemUiNativeCorners {
    // Verified against View.setSmoothCornerEnabled and getSmoothCornerEnabled.
    private const val FORCE_ON = 4
    private const val FORCE_OFF = 8
    private const val OVERRIDES = FORCE_ON or FORCE_OFF

    private class Contract {
        val state = View::class.java.getDeclaredField("mSmoothCornerState").apply {
            require(type == Int::class.javaPrimitiveType)
            isAccessible = true
        }
        val effective = SystemUiMemberContract.unique(View::class.java, "getSmoothCornerEnabled",
            Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType).apply { isAccessible = true }
        val setView = SystemUiMemberContract.unique(View::class.java, "setSmoothCornerEnabled",
            Void.TYPE, Boolean::class.javaPrimitiveType)
        val renderNode = SystemUiMemberContract.unique(View::class.java, "getRenderNode", RenderNode::class.java)
        val getNode = SystemUiMemberContract.unique(RenderNode::class.java, "getSmoothCornerEnabled",
            Boolean::class.javaPrimitiveType)
        val setNode = SystemUiMemberContract.unique(RenderNode::class.java, "setSmoothCornerEnabled",
            Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
    }

    private data class Original(val flags: Int, val nodeEnabled: Boolean)
    private val originals = WeakHashMap<View, Original>()
    private val outline = Outline()
    private val bounds = Rect()
    private val contract by lazy {
        runCatching { Contract() }.onFailure {
            SystemUiGlass.diagnostic("native smooth corner contract: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
    }

    fun update(view: View) {
        val api = contract ?: return
        if (!view.isAttachedToWindow || view.width <= 0 || view.height <= 0) return
        runCatching {
            outline.setEmpty()
            view.outlineProvider?.getOutline(view, outline)
            if (outline.isEmpty || !outline.getRect(bounds) || bounds.isEmpty ||
                !outline.radius.isFinite() || outline.radius <= 0f) {
                clear(view)
                return
            }
            val state = api.state.getInt(view)
            val forced = (state and OVERRIDES.inv()) or FORCE_ON
            if (api.effective.invoke(view, forced) != true) return
            if (originals.containsKey(view) && state == forced) return
            val node = api.renderNode.invoke(view) as RenderNode
            val nodeEnabled = api.getNode.invoke(node) as Boolean
            if (nodeEnabled && api.effective.invoke(view, state) == true) return
            val previous = originals[view]
            originals[view] = Original(state and OVERRIDES, previous?.nodeEnabled ?: nodeEnabled)
            api.setView.invoke(view, true)
            api.setNode.invoke(node, true)
            view.invalidate()
            SystemUiGlass.diagnostic("native smooth corners enabled")
        }.onFailure {
            clear(view)
            SystemUiGlass.diagnostic("native smooth corners: ${it.javaClass.simpleName}")
        }
    }

    fun clear(view: View) {
        val original = originals.remove(view) ?: return
        val api = contract ?: return
        runCatching {
            val current = api.state.getInt(view)
            if (current and OVERRIDES == FORCE_ON) {
                api.state.setInt(view, (current and OVERRIDES.inv()) or original.flags)
            }
            api.setNode.invoke(api.renderNode.invoke(view), original.nodeEnabled)
            view.invalidate()
        }.onFailure { SystemUiGlass.diagnostic("native smooth corner restore: ${it.javaClass.simpleName}") }
    }
}
