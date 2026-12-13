package io.github.offlineglass.hook.adapters.wechat

import android.app.Activity
import android.app.Application
import android.os.Process
import io.github.offlineglass.BuildConfig
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import java.io.File

/** Debug evidence for self-exits intercepted by WeChat before Android reports a crash. */
internal object WeChatChatExitTrace {
    @Volatile private var output: File? = null

    fun observe(activity: Activity) {
        if (BuildConfig.DEBUG && output == null) {
            output = activity.getExternalFilesDir(null)?.let { File(it, "liquidtab-independent-chat-exit.txt") }
        }
    }

    fun install() {
        if (!BuildConfig.DEBUG || Application.getProcessName() != "com.tencent.mm") return
        XposedBridge.hookAllMethods(Thread::class.java, "dispatchUncaughtException", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                (param.args.firstOrNull() as? Throwable)?.let { record("uncaught", it) }
            }
        })
        XposedBridge.hookAllMethods(Runtime::class.java, "exit", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val code = param.args.firstOrNull() as? Int ?: return
                if (code != 0) record("exit($code)", Throwable())
            }
        })
    }

    private fun record(event: String, error: Throwable) {
        val file = output ?: return
        runCatching {
            val trace = buildString {
                appendLine("${System.currentTimeMillis()} pid=${Process.myPid()} $event")
                generateSequence(error) { it.cause }.take(4).forEach { cause ->
                    appendLine(cause.javaClass.name)
                    cause.stackTrace.take(48).forEach { appendLine("  $it") }
                }
            }
            if (file.length() > 40_000) file.writeText(trace) else file.appendText(trace)
        }
    }
}
