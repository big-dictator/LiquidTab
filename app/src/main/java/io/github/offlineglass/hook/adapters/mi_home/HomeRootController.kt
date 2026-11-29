package io.github.offlineglass.hook.adapters.mi_home

import android.content.Context
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Upgrade cleanup only. Fresh installs initialize inside the scoped launcher. */
internal object HomeRootController {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "LiquidTab-HomeRetire").apply { isDaemon = true } }
    @Volatile private var requested = false
    @Synchronized fun ensureStarted(context: Context) = synchronize(context)
    @Synchronized fun synchronize(context: Context, finished: () -> Unit = {}) {
        HomeNativeSettings.publish(context)
        val retired = File(context.filesDir, "home_lsp_legacy_retired")
        if (retired.isFile) { finished(); return }
        val legacy = runCatching {
            val info = Os.lstat(HomeRootHost.ROOT)
            info.st_uid == 0 && OsConstants.S_ISDIR(info.st_mode) && info.st_mode and 18 == 0 &&
                File(HomeRootHost.ROOT, "host-ready").isFile
        }.getOrDefault(false)
        if (!legacy || requested) { finished(); return }
        requested = true
        worker.execute {
            try {
                val root = HomeRootHost.ROOT
                val dollar = '$'
                // Retire only this module's root-owned legacy host. Never launch
                // a loader or enable a target from the manager application.
                val script = """
                    set -e
                    peers=${dollar}(pidof liquidtab-home-host || true)
                    [ -n "${dollar}peers" ] || exit 0
                    for pid in ${dollar}peers; do
                      name=${dollar}(tr '\000' '\n' < /proc/${dollar}pid/cmdline | head -n 1)
                      [ "${dollar}name" = liquidtab-home-host ] || continue
                      printf '0 0 0 0 100 100 8 0 0 100\n' > $root/manager-config.retire
                      chmod 600 $root/manager-config.retire
                      mv -f $root/manager-config.retire $root/manager-config
                      sleep 1
                      kill "${dollar}pid"
                    done
                """.trimIndent()
                val log = File(context.cacheDir, "mi_home_legacy_retire.log")
                val process = ProcessBuilder("su", "-c", script).redirectErrorStream(true).redirectOutput(log).start()
                check(process.waitFor(8, TimeUnit.SECONDS) && process.exitValue() == 0) { "Legacy desktop host retirement failed" }
                retired.writeText("lsp-in-process-v1\n")
            } catch (error: Throwable) {
                requested = false
                android.util.Log.e("HomeRootController", "Legacy cleanup failed; new installs do not use this path", error)
            } finally { finished() }
        }
    }
}
