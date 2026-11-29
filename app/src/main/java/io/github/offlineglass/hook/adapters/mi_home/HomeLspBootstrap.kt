package io.github.offlineglass.hook.adapters.mi_home

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.HookConfigReader
import io.github.offlineglass.hook.compat.XC_MethodHook
import io.github.offlineglass.hook.compat.XposedBridge
import io.github.offlineglass.hook.compat.callbacks.XC_LoadPackage
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

/** LSP scope is the entry. All discovery is in this launcher's own process. */
internal object HomeLspBootstrap {
    private const val PACKAGE = "com.miui.home"
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "LiquidTab-HomeRuntime").apply { isDaemon = true } }
    private val busy = AtomicBoolean()
    private val installed = AtomicBoolean()
    private var context: Context? = null
    private var receiverInstalled = false
    private var nativeLoaded = false
    private var directory: File? = null
    private var attempts = 0
    private var semanticAttempts = 0
    private var fatal: String? = null
    private var lastConfig: IntArray? = null

    fun install(input: XC_LoadPackage.LoadPackageParam) {
        if (input.packageName != PACKAGE || input.processName != PACKAGE) return
        installProcess(input.processName)
    }

    fun installProcess(processName: String) {
        if (processName != PACKAGE || !installed.compareAndSet(false, true)) return
        XposedBridge.hookAllMethods(Application::class.java, "attach", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) { (param.args.firstOrNull() as? Context)?.let(::attach) }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                (param.thisObject as? Activity)?.takeIf { it.packageName == PACKAGE }?.let { attach(it); attempts = 0; request() }
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onConfigurationChanged", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) { request() }
        })
        // Covers native initialization after attach; requests are coalesced and
        // capability probing stops after its startup window, never a tree scan.
        for (name in listOf("load", "loadLibrary")) XposedBridge.hookAllMethods(System::class.java, name, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) { main.post { if (context != null && !nativeLoaded) request() } }
        })
        android.util.Log.i("LiquidTabHomeRuntime", "LSP launcher entry installed")
    }

    private fun attach(value: Context) {
        if (value.packageName != PACKAGE) return
        val app = value.applicationContext ?: value
        context = app
        if (!receiverInstalled) report(app, "entry=attached backend=lsp-in-process")
        if (!receiverInstalled) {
            receiverInstalled = true
            app.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    val b = intent.extras ?: return
                    if (b.getString(ConfigContract.KEY_PACKAGE) != PACKAGE || !b.containsKey(ConfigContract.KEY_REVISION)) return
                    HookConfigReader.acceptPushedConfig(PACKAGE, GlassConfig.fromBundle(b), revision = b.getLong(ConfigContract.KEY_REVISION))
                    attempts = 0; request()
                }
            }, IntentFilter(ConfigContract.ACTION_CONFIG_RESPONSE), Context.RECEIVER_EXPORTED)
        }
        request()
    }

    private fun request() {
        if (fatal != null || context == null || !busy.compareAndSet(false, true)) return
        val app = context!!
        worker.execute {
            var retry = false
            try {
                val config = HookConfigReader.readStartupConfig(app, PACKAGE)
                if (config == null) {
                    HookConfigReader.requestConfigSync(app, PACKAGE) { main.post { request() } }
                    retry = true
                } else {
                    val root = directory ?: stage(app).also { directory = it }
                    if (!nativeLoaded) { System.load(File(root, "libliquidtab_home_runtime.so").absolutePath); nativeLoaded = true }
                    if (!HomeNativeRuntime.ready()) retry = true
                    else {
                        val values = HomeNativeSettings.values(config, HomeNativeSettings.isDark(app))
                        if (lastConfig?.contentEquals(values) != true) {
                            val result = HomeNativeRuntime.apply(root.absolutePath, values)
                            check(result == "active" || result == "disabled") { result }
                            lastConfig = values
                            report(app, "active=${values[0]} liquid=${values[3]} backend=lsp-in-process generation=${root.name}")
                        }
                        if (values[0] == 1 && semanticAttempts < 40 && HomeNativeRuntime.refresh() == 0L) { semanticAttempts++; retry = true }
                    }
                }
            } catch (error: Throwable) {
                fatal = error.toString(); report(app, "unavailable=$fatal")
                android.util.Log.e("LiquidTabHomeRuntime", "LSP initialization failed", error)
            } finally {
                busy.set(false)
                if (retry && attempts++ < 120) main.postDelayed({ request() }, 250)
            }
        }
    }

    private fun stage(context: Context): File {
        val apk = File(XposedBridge.framework().moduleApplicationInfo.sourceDir)
        ZipFile(apk).use { zip ->
            val prefix = "assets/mi_home_inprocess/"
            val manifestBytes = zip.getInputStream(requireNotNull(zip.getEntry(prefix + "manifest.json"))).use { it.readBytes() }
            val manifest = JSONObject(manifestBytes.toString(Charsets.UTF_8))
            check(manifest.getString("backend") == "lsp-in-process")
            val root = File(context.codeCacheDir, "liquidtab-home/" + digest(manifestBytes).take(24)).apply { check(isDirectory || mkdirs()) }
            val files = manifest.getJSONArray("files"); check(files.length() == 10)
            for (i in 0 until files.length()) {
                val row = files.getJSONObject(i); val name = row.getString("name"); val hash = row.getString("sha256")
                check(name.matches(Regex("lib[A-Za-z0-9_]+\\.so")) && hash.matches(Regex("[a-f0-9]{64}")))
                val dest = File(root, name)
                if (dest.isFile) check(digest(dest.readBytes()) == hash)
                else {
                    val entry = requireNotNull(zip.getEntry(prefix + name)); check(entry.size in 4..8_388_608)
                    val bytes = zip.getInputStream(entry).use { it.readBytes() }; check(digest(bytes) == hash)
                    dest.writeBytes(bytes); check(dest.setReadOnly())
                }
            }
            return root
        }
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun report(context: Context, value: String) {
        android.util.Log.i("LiquidTabHomeRuntime", value)
        runCatching { File(context.getExternalFilesDir(null), "liquidtab-home-runtime.txt").writeText("pid=${android.os.Process.myPid()} $value\n") }
    }
}
