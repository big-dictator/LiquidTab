package io.github.offlineglass.hook.adapters.systemui

import android.view.Choreographer
import android.view.View
import android.widget.SeekBar
import java.lang.ref.WeakReference
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Follow the native panel animation clock, including its release/exit frames. */
internal object SystemUiMotion {
    internal fun usesPanelMaterial(view: View) = view !is SystemUiStackTileRoute.ChipTransition

    fun installHost(loader: ClassLoader) = runCatching {
        val owner = Class.forName("com.android.systemui.shade.NotificationPanelViewController", false, loader)
        // The verified MIUI injector delegates all drag and fling heights here.
        val height = SystemUiMemberContract.unique(owner, "setExpandedHeightInternalAosp", Void.TYPE,
            Float::class.javaPrimitiveType)
        val heights = WeakHashMap<Any, Float>()
        XposedBridge.hookMethod(height, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val value = (p.args[0] as Float).coerceAtLeast(0f)
                if (value.isFinite() && heights.put(p.thisObject, value) != value) SystemUiGlass.nativeAnimationFrame()
            }
        })
        SystemUiGlass.diagnostic("notification animation frame contract installed")
    }.onFailure { SystemUiGlass.diagnostic("notification animation contract: ${it.javaClass.simpleName}") }

    fun installPlugin(loader: ClassLoader, handles: MutableList<XC_MethodHook.Unhook>) {
        // In-window control-center transitions use retained compositor backdrops.
        // Their clock must not recapture the display for independent legacy windows.
        installSecondaryMorph(loader, handles)
        if (SystemUiMaterial.livePopup) return
        runCatching {
            val owner = Class.forName("com.android.systemui.miui.volume.VolumeExpandCollapsedAnimator", false, loader)
            followClock(owner, handles)
        }.onFailure { SystemUiGlass.diagnostic("native volume clock: ${it.javaClass.simpleName}") }
        runCatching {
            val owner = Class.forName("com.android.systemui.miui.volume.VolumeShowHideAnimatorRT", false, loader)
            require(android.view.View::class.java.isAssignableFrom(owner.getDeclaredField("volumeView").type))
            require(owner.getDeclaredField("volumeScale").type == Float::class.javaPrimitiveType)
            val nodeMap = owner.getDeclaredField("rtNodeMap").apply {
                require(Map::class.java.isAssignableFrom(type)); isAccessible = true
            }
            val rebound = java.util.Collections.synchronizedMap(WeakHashMap<Any, Boolean>())
            val frame = owner.declaredMethods.single { it.name == "updateRtNodes" && it.returnType == Void.TYPE &&
                it.parameterCount == 2 && it.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                it.parameterTypes[0].isInterface && it.parameterTypes[0].name.startsWith("com.mi.rtfolme.anim.") &&
                runCatching { it.parameterTypes[0].getMethod("get", String::class.java).returnType == java.lang.Float::class.java }.getOrDefault(false) }
                .apply { isAccessible = true }
            handles.add(XposedBridge.hookMethod(frame, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!rebound.containsKey(p.thisObject)) {
                        val nodes = nodeMap.get(p.thisObject) as? Map<*, *> ?: return
                        if (nodes.isNotEmpty()) {
                            rebound[p.thisObject] = true // Failed discovery is bounded too.
                            runCatching { SystemUiRtSampling.bindExisting(nodes) }
                                .onFailure { SystemUiGlass.diagnostic("existing native RT nodes: ${it.javaClass.simpleName}") }
                        }
                    }
                }
                override fun afterHookedMethod(p: MethodHookParam) { SystemUiGlass.nativeAnimationFrame() }
            }))
        }.onFailure { SystemUiGlass.diagnostic("volume RT frame contract: ${it.javaClass.simpleName}") }
    }

    private fun installSecondaryMorph(loader: ClassLoader, handles: MutableList<XC_MethodHook.Unhook>) = runCatching {
        val owner = Class.forName("miui.systemui.controlcenter.panel.secondary.SecondaryPanelAnimatorBase", false, loader)
        val spec = Class.forName("miui.systemui.controlcenter.panel.secondary.SdfTargetSpec", false, loader)
        val collect = SystemUiMemberContract.unique(owner, "collectSdfTargets", List::class.java)
        val target = SystemUiMemberContract.unique(spec, "getView", android.view.View::class.java)
        val apply = SystemUiMemberContract.unique(owner, "applySdfOptimize", Void.TYPE)
        val release = SystemUiMemberContract.unique(owner, "onAnimComplete", Void.TYPE)
        val transitioning = SystemUiMemberContract.unique(owner, "isCollapsing", Boolean::class.javaPrimitiveType)
        val style = loader.loadClass("miui.systemui.util.MiBackgroundStyle")
        val sdfSize = SystemUiMemberContract.unique(style, "setMiGlassSdfMaxSizeCompat", Void.TYPE,
            View::class.java, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType)
        require(java.lang.reflect.Modifier.isStatic(sdfSize.modifiers))
        val brightness = Class.forName("miui.systemui.controlcenter.panel.secondary.brightness.BrightnessPanelAnimator", false, loader)
        val volume = Class.forName("miui.systemui.controlcenter.panel.secondary.volume.VolumePanelAnimator", false, loader)
        val media = loader.loadClass("miui.systemui.controlcenter.panel.secondary.media.MediaPanelAnimator")
        val detail = loader.loadClass("miui.systemui.controlcenter.panel.secondary.detail.DetailPanelAnimator")
        val animators = listOf(brightness to "brightness", volume to "volume", media to "media", detail to "detail")
        require(animators.all { owner.isAssignableFrom(it.first) })
        animators.forEach { (type, role) -> SystemUiSecondaryRadius.install(type, role, handles) }
        val column = Class.forName("com.android.systemui.miui.volume.VolumeColumn", false, loader)
        val visibleColumns = volume.getDeclaredField("volumeColumnList").apply {
            val list = genericType as? java.lang.reflect.ParameterizedType
            require(type == List::class.java && list?.actualTypeArguments?.singleOrNull() == column)
            isAccessible = true
        }
        val slider = SystemUiMemberContract.unique(column, "getSlider", SeekBar::class.java)
        val glassBg = SystemUiMemberContract.unique(column, "getGlassBg", View::class.java)
        val expandBg = SystemUiMemberContract.unique(column, "getExpandBg", View::class.java)
        val targets = WeakHashMap<Any, List<WeakReference<View>>>()
        fun begin(animator: Any) {
            if (SystemUiGlass.config?.usesShadeLiquidGlass != true || SystemUiGlass.config?.enabled != true ||
                animators.none { it.first.isInstance(animator) }) return
            val list = collect.invoke(animator) as? List<*> ?: return
            if (list.size > 16 || list.any { !spec.isInstance(it) }) return
            // DetailPanelAnimator also publishes the fading source as a glass
            // target. Our icon replica has no native background or outline.
            // Registering it as a second panel draws a rectangle behind its fill.
            val views = list.mapNotNull { item ->
                (target.invoke(item) as? View)?.takeIf(::usesPanelMaterial)
            }

            if (views.isEmpty()) return
            val sliders = if (volume.isInstance(animator)) {
                val columns = visibleColumns.get(animator) as? List<*> ?: emptyList<Any>()
                if (columns.size > 16 || columns.any { !column.isInstance(it) }) return
                buildList {
                    for (model in columns) {
                        val track = slider.invoke(model) as? View ?: continue
                        if (!SystemUiGlass.isSlider(track)) continue
                        add(track)
                        for (getter in listOf(glassBg, expandBg)) {
                            (getter.invoke(model) as? View)?.takeIf { it.parent === track.parent }?.let(::add)
                        }
                    }
                }
            } else views.mapNotNull(SystemUiGlass::sliderCompanion)
            val previous = targets[animator].orEmpty().mapNotNull { it.get() }
            val next = (views + sliders).distinct()
            previous.filterNot(next::contains).forEach {
                SystemUiSecondaryRadius.unbind(it, animator)
                SystemUiGlass.nativeSdfMorph(it, false)
            }
            next.forEach {
                SystemUiSecondaryRadius.bind(it, animator)
                SystemUiGlass.surface(it, secondary = true)
                SystemUiGlass.nativeSdfMorph(it, true, keepLens = true)
            }
            targets[animator] = next.map { WeakReference(it) }
        }
        handles.add(XposedBridge.hookMethod(apply, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                runCatching { begin(p.thisObject) }
                    .onFailure { SystemUiGlass.diagnostic("secondary expand geometry: ${it.javaClass.simpleName}") }
            }
        }))
        // The native call also manages layout observers. Skip only the SDF buffer
        // dimensions on surfaces that already draw the module's material.
        handles.add(XposedBridge.hookMethod(sdfSize, object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val view = p.args[0] as View
                if (!usesPanelMaterial(view) || SystemUiGlass.drawsSecondaryMaterial(view))
                    p.result = null
            }
        }))
        for ((animator) in animators) {
            val collapse = SystemUiMemberContract.unique(animator, "collapse", Void.TYPE, Boolean::class.javaPrimitiveType)
            handles.add(XposedBridge.hookMethod(collapse, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!p.hasThrowable()) runCatching {
                        if (transitioning.invoke(p.thisObject) == true) begin(p.thisObject)
                    }.onFailure { SystemUiGlass.diagnostic("secondary collapse geometry: ${it.javaClass.simpleName}") }
                }
            }))
        }
        // The concrete animators can run a final frame after base completion.
        for ((animator) in animators) {
            val complete = SystemUiMemberContract.unique(animator, release.name, Void.TYPE)
            handles.add(XposedBridge.hookMethod(complete, object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    targets.remove(p.thisObject)?.forEach { target ->
                        target.get()?.let {
                            SystemUiSecondaryRadius.unbind(it, p.thisObject)
                            SystemUiGlass.nativeSdfMorph(it, false)
                        }
                    }
                }
            }))
        }
        SystemUiGlass.diagnostic("native secondary SDF handoff installed")
    }.onFailure { SystemUiGlass.diagnostic("native secondary SDF handoff: ${it.message}") }

    private fun followClock(owner: Class<*>, handles: MutableList<XC_MethodHook.Unhook>) {
            val callback = owner.getDeclaredField("frameCallback").apply {
                require(type == Choreographer.FrameCallback::class.java); isAccessible = true
            }
            val schedule = SystemUiMemberContract.unique(owner, "scheduleUpdate", Void.TYPE)
            val callbacks = WeakHashMap<Any, Boolean>()
            val methods = mutableSetOf<Method>()
            handles.add(XposedBridge.hookMethod(schedule, object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val actual = callback.get(p.thisObject) ?: return
                    if (callbacks.containsKey(actual)) return
                    callbacks[actual] = false // Cache failed discovery too.
                    runCatching {
                        // Resolve the real generated implementation from the typed native field.
                        // Its class name is never a runtime locator.
                        val frame = SystemUiMemberContract.unique(actual.javaClass, "doFrame", Void.TYPE,
                            Long::class.javaPrimitiveType)
                        if (frame !in methods) {
                            require(methods.size < 4) { "Ambiguous native callback implementations" }
                            handles.add(XposedBridge.hookMethod(frame, object : XC_MethodHook() {
                                override fun afterHookedMethod(p: MethodHookParam) {
                                    if (callbacks[p.thisObject] == true) SystemUiGlass.nativeAnimationFrame()
                                }
                            }))
                            methods.add(frame)
                        }
                        callbacks[actual] = true
                    }.onFailure { SystemUiGlass.diagnostic("native row frame contract: ${it.javaClass.simpleName}") }
                }
            }))
    }
}
