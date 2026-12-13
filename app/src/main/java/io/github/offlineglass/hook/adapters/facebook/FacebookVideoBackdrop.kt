package io.github.offlineglass.hook.adapters.facebook

import io.github.offlineglass.hook.GlassHostLayout
import io.github.offlineglass.hook.adapters.DecoderBandBackdrop

internal class FacebookVideoBackdrop(host: GlassHostLayout) {
    private val sampler = DecoderBandBackdrop(host, "LiquidTabFacebook")
    val frame get() = sampler.frame
    fun request(pager: android.view.ViewGroup) = sampler.request(pager)
    fun pause() = sampler.pause()
    fun close() = sampler.close()
}
