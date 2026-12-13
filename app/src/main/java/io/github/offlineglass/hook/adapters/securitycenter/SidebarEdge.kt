package io.github.offlineglass.hook.adapters.securitycenter

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RuntimeShader
import android.graphics.drawable.Drawable
import android.view.View
import androidx.core.view.OneShotPreDrawListener
import io.github.offlineglass.hook.adapters.personalassistant.AssistantDesktopWidgetEffect
import io.github.offlineglass.hook.adapters.personalassistant.AssistantLiveGlass

/** The host supplies the live backdrop and outer clip. Only shade the inner rim. */
internal class SidebarEdge : Drawable(), View.OnLayoutChangeListener {
    private val shader = RuntimeShader(SOURCE)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = this@SidebarEdge.shader }
    private val band = Path()
    private val outline = Outline()
    private val rect = Rect()
    private var radius = -1f
    private var density = 0f
    private var strength = -1f
    private var dark = false
    private var pending: OneShotPreDrawListener? = null

    fun outlineChanged(view: View) {
        if (pending != null || !view.isAttachedToWindow) return
        pending = OneShotPreDrawListener.add(view) {
            pending = null
            update(view)
        }
    }

    fun cancelUpdate() {
        pending?.removeListener()
        pending = null
    }

    fun update(view: View, light: Float = strength) {
        outline.setEmpty()
        view.outlineProvider?.getOutline(view, outline)
        if (!outline.getRect(rect) || rect.isEmpty || outline.radius < 0f) {
            if (!bounds.isEmpty) setBounds(0, 0, 0, 0)
            return
        }
        val r = outline.radius.coerceAtMost(minOf(rect.width(), rect.height()) * .5f)
        val dp = view.resources.displayMetrics.density
        val night = AssistantLiveGlass.isDark(view)
        if (bounds == rect && radius == r && density == dp && dark == night && strength == light) return
        setBounds(rect)
        radius = r
        density = dp
        dark = night
        strength = light
        shader.setFloatUniform("center", rect.exactCenterX(), rect.exactCenterY())
        shader.setFloatUniform("extent", rect.width() * .5f, rect.height() * .5f)
        shader.setFloatUniform("radius", r)
        shader.setFloatUniform("density", dp)
        shader.setFloatUniform("light", light)
        shader.setFloatUniform("dark", if (night) 1f else 0f)
        val reach = if (night) 1.8f * maxOf(.75f, rect.height() * .004f) else 4.25f * dp
        val inset = maxOf(reach, .75f * dp) + 2f
        band.rewind()
        band.fillType = Path.FillType.EVEN_ODD
        band.addRect(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat(), Path.Direction.CW)
        if (2f * inset < minOf(rect.width(), rect.height())) {
            val inner = (r - inset).coerceAtLeast(0f)
            band.addRoundRect(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset,
                inner, inner, Path.Direction.CW)
        }
        invalidateSelf()
    }

    override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) = outlineChanged(v)
    override fun draw(canvas: Canvas) { if (!bounds.isEmpty) canvas.drawPath(band, paint) }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Android") override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        private const val SOURCE = """
            uniform float2 center, extent;
            uniform float radius, density, light, dark;
            ${AssistantDesktopWidgetEffect.WIDGET_EDGE}
            half4 main(float2 p) {
                float2 local = p-center, q = abs(local)-extent+radius, outside = max(q,0.0);
                float len = length(outside);
                float sd = len+min(max(q.x,q.y),0.0)-radius;
                float2 n = sign(local)*(len > 0.0 ? outside/max(len,0.00001) :
                    (q.x >= q.y ? float2(1,0) : float2(0,1)));
                float aa = max(0.75,abs(n.x)+abs(n.y));
                float cover = 1.0-smoothstep(-aa,aa,sd);
                float ink = widgetOutline(sd,aa,density,dark,cover)/max(cover,0.00001);
                float white = widgetLight(sd,n,extent.y*2.0,density,light,dark)*(1.0-ink);
                return half4(half3(white),white+ink);
            }
        """
    }
}
