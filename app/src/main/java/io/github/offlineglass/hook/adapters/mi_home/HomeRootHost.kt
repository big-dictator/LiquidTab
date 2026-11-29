package io.github.offlineglass.hook.adapters.mi_home

import android.os.Process
import org.json.JSONObject
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Root-only owner of fixed launcher bridges. No icon gestures or launcher restarts. */
object HomeRootHost {
    const val ROOT = "/data/local/tmp/liquidtab-home-probe"
    private data class Control(val enabled: Boolean, val radius: Int, val glassRadius: Int, val liquidGlass: Boolean, val dockMargin: Int, val glassRefraction: Int, val menuTint: Int, val menuDim: Int, val widgetGlass: Boolean, val dockRadius: Int)
    @JvmStatic fun main(args: Array<String>) {
        check(Process.myUid() == 0)
        HiddenApiBypass.addHiddenApiExemptions("")
        HiddenApiBypass.invoke(Process::class.java, null, "setArgV0", "liquidtab-home-host")
        val lockFile = RandomAccessFile("$ROOT/host.lock", "rw")
        val lock = lockFile.channel.tryLock() ?: return
        val manifest = JSONObject(File("$ROOT/manifest.json").readText())
        val rows = manifest.getJSONArray("files")
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i);val file = File(ROOT, row.getString("name"))
            val hash = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it.toInt() and 255) }
            check(hash == row.getString("sha256")) { "Desktop payload hash mismatch: ${file.name}" }
        }
        // Ack only after this APK's manifest and lock have been validated.
        File("$ROOT/host-ready").writeText(File("$ROOT/manager-version").readText().trim())
        var semanticPending = false
        var night = false; var nightCheckedAt = 0L; var appliedTint = -1
        var observedPid = 0; var active = false; var previous: Control? = null; var rejectedPid = 0; var rejectedControl: Control? = null
        try {
            while (!Thread.currentThread().isInterrupted) {
                val control = runCatching { File("$ROOT/manager-config").readText().trim().split(' ').let { Control(it[0] == "1", it[1].toInt().coerceIn(0, 10000), it.getOrNull(2)?.toInt()?.coerceIn(0, 10000) ?: 0, it.getOrNull(3) != "0", it.getOrNull(4)?.toInt()?.coerceIn(0, 100) ?: 100, it.getOrNull(5)?.toInt()?.coerceIn(0, 300) ?: 100, it.getOrNull(6)?.toInt()?.coerceIn(0, 100) ?: 8, it.getOrNull(7)?.toInt()?.coerceIn(0, 100) ?: 0, it.getOrNull(8) != "0", it.getOrNull(9)?.toInt()?.coerceIn(0, 200) ?: 100) } }.getOrNull()
                val pid = launcherPid()
                if (control?.enabled == true && android.os.SystemClock.elapsedRealtime() - nightCheckedAt >= 5000L) {
                    night = systemNightMode() ?: night
                    nightCheckedAt = android.os.SystemClock.elapsedRealtime()
                }
                if (pid != observedPid) { observedPid = pid;active = false;semanticPending = false;previous = null;rejectedPid = 0; appliedTint = -1 }
                if (rejectedPid == pid && control != rejectedControl) rejectedPid = 0
                if (pid > 0 && control != null && rejectedPid != pid) {
                    try {
                        if (control.enabled && !active && nativeReady(pid)) {
                            val resume = loadedSessionPayloads(pid).filter { enabled(it, pid) }
                            val desired = ENABLE_ORDER.filter { it != RENDERER || control.liquidGlass }
                            val installed = ENABLE_ORDER.filter { enabled(it, pid) }.toMutableSet()
                            // Preload only an inactive producer. Never disable an active one
                            // merely because this owning host has been recreated.
                            if ("loader-v3" !in installed) invoke("loader-v3", pid, "0")
                            val applied = mutableListOf<String>()
                            try {
                                for (loader in resume.sortedBy { it.startsWith("code-guard-") }) if (loader !in ENABLE_ORDER) invoke(loader, pid, "0")
                                // The interaction observer chains the provider's real callback.
                                // Reinstall it whenever that provider is being installed again.
                                if ("semantic-provider-loader" !in installed && "folder-interactions-loader-v6" in installed) {
                                    invoke("folder-interactions-loader-v6", pid, "0")
                                    installed -= "folder-interactions-loader-v6"
                                }
                                if (!control.liquidGlass && RENDERER in installed) invoke(RENDERER, pid, "0")
                                for (loader in desired) if (loader !in installed) {
                                    applied += loader;invoke(loader, pid, "1", requireEnabled = true)
                                }
                                // Material mode and menu configuration have separate ownership.
                                // Keep the configuration API available when native material is selected.
                                if (!control.liquidGlass && RENDERER !in installed) invoke(RENDERER, pid, "0")
                            } catch (error: Throwable) {
                                for (loader in applied.asReversed()) runCatching { invoke(loader, pid, "0") }
                                for (loader in resume.sortedBy { !it.startsWith("code-guard-") }) runCatching { invoke(loader, pid, "1", requireEnabled = true) }
                                throw error
                            }
                            active = true
                            invoke(DOCK_LAYOUT, pid, "5", control.dockMargin.toString())
                            invoke("folder-interactions-loader-v6", pid, "4")
                            invoke("menu-scene-background-loader-v11", pid, "5", control.radius.toString())
                            invoke("menu-scene-background-loader-v11", pid, "6", control.menuDim.toString())
                            invoke(RENDERER, pid, "5", control.glassRadius.toString())
                            invoke(RENDERER, pid, "6", control.glassRefraction.toString())
                            invoke(RENDERER, pid, "9", control.dockRadius.toString())
                            invoke(RENDERER, pid, "8", if (control.widgetGlass) "1" else "0")
                            semanticPending = !hasSemanticFrames(pid)
                            println("Desktop bridge active pid=$pid")
                        } else if (!control.enabled && (active || control != previous)) {
                            // Reconcile a host restart with an already enabled native bridge.
                            for (loader in (ENABLE_ORDER + SESSION_BASELINE).distinct().reversed())
                                if (enabled(loader, pid)) invoke(loader, pid, "0")
                            active = false;println("Desktop bridge disabled pid=$pid")
                        } else if (active && control != previous) {
                            if (control.dockRadius != previous?.dockRadius) invoke(RENDERER, pid, "9", control.dockRadius.toString())
                            val dockChanged = control.dockMargin != previous?.dockMargin
                            if (control.widgetGlass != previous?.widgetGlass) invoke(RENDERER, pid, "8", if (control.widgetGlass) "1" else "0")
                            if (control.glassRefraction != previous?.glassRefraction) invoke(RENDERER, pid, "6", control.glassRefraction.toString())
                            if (dockChanged) invoke(DOCK_LAYOUT, pid, "5", control.dockMargin.toString())
                            if (control.liquidGlass != previous?.liquidGlass) {
                                if (control.liquidGlass) invoke(RENDERER, pid, "1", requireEnabled = true)
                                else invoke(RENDERER, pid, "0")
                            }
                            if (dockChanged || control.liquidGlass != previous?.liquidGlass) invoke("folder-interactions-loader-v6", pid, "4")
                            invoke("menu-scene-background-loader-v11", pid, "5", control.radius.toString())
                            invoke("menu-scene-background-loader-v11", pid, "6", control.menuDim.toString())
                            invoke(RENDERER, pid, "5", control.glassRadius.toString())
                        }
                        if (active) {
                            val tint = control.menuTint or (if (night) 128 else 0)
                            if (tint != appliedTint) { invoke(RENDERER, pid, "7", tint.toString()); appliedTint = tint }
                        }
                        if (active && semanticPending) {
                            if (hasSemanticFrames(pid)) semanticPending = false else {
                                // Native frame observer learns the real Shell even when
                                // this host loads after the initial accessibility signal.
                                val result = invoke("shell-bootstrap-loader-v3", pid, "4")
                                if (result.contains("enabled=1 ")) invoke("folder-interactions-loader-v6", pid, "4")
                            }
                        }
                        previous = control
                    } catch (error: Throwable) {
                        error.printStackTrace();rejectedPid = pid;rejectedControl = control
                        // Undo only this host's target-specific patches; no target restart.
                        // The transaction above already undid only its successful changes.
                        active = false
                    }
                }
                Thread.sleep(if (pid == 0) 250 else 1000)
            }
        } finally { lock.release();lockFile.close() }
    }
    private const val RENDERER = "kyant-loader-v163"
    private const val DOCK_LAYOUT = "dock-layout-loader-v16"
    private val ENABLE_ORDER = listOf("code-guard-settings-loader-v33", "shell-bootstrap-loader-v3", "loader-v3", "semantic-provider-loader",
        "folder-interactions-loader-v6", "material-roles-loader-v59", "menu-scene-background-loader-v11", "dock-layout-loader-v16", RENDERER)
    private val SESSION_BASELINE = listOf("kyant-loader-v162", "kyant-loader-v161", "kyant-loader-v160", "kyant-loader-v159", "kyant-loader-v158", "kyant-loader-v157", "kyant-loader-v156", "kyant-loader-v155", "kyant-loader-v154", "kyant-loader-v153", "kyant-loader-v152", "kyant-loader-v151", "kyant-loader-v150", "kyant-loader-v149", "kyant-loader-v148", "kyant-loader-v147", "kyant-loader-v146", "kyant-loader-v145", "kyant-loader-v144", "material-roles-loader-v58", "kyant-loader-v143", "kyant-loader-v142", "material-roles-loader-v57", "kyant-loader-v141", "material-roles-loader-v56", "code-guard-settings-loader-v32", "kyant-loader-v140", "material-roles-loader-v55", "code-guard-settings-loader-v31", "kyant-loader-v139", "material-roles-loader-v54", "code-guard-settings-loader-v30", "kyant-loader-v138", "kyant-loader-v137", "kyant-loader-v136", "kyant-loader-v135", "kyant-loader-v134", "material-roles-loader-v53", "kyant-loader-v133", "kyant-loader-v132", "kyant-loader-v131", "code-guard-settings-loader-v29", "kyant-loader-v130", "kyant-loader-v129", "kyant-loader-v128", "kyant-loader-v127", "material-roles-loader-v52", "code-guard-settings-loader-v28", "kyant-loader-v126", "material-roles-loader-v41", "code-guard-settings-loader-v22", "kyant-loader-v111", "kyant-loader-v119", "material-roles-loader-v49", "code-guard-settings-loader-v26", "kyant-loader-v124", "kyant-loader-v123", "kyant-loader-v122", "kyant-loader-v121", "material-roles-loader-v51", "code-guard-settings-loader-v27", "kyant-loader-v163", "material-roles-loader-v59", "code-guard-settings-loader-v33", "kyant-loader-v163", "material-roles-loader-v59", "code-guard-settings-loader-v33", "kyant-loader-v120", "material-roles-loader-v50", "kyant-loader-v163", "material-roles-loader-v59", "code-guard-settings-loader-v33", "kyant-loader-v163", "material-roles-loader-v59", "code-guard-settings-loader-v33", "kyant-loader-v163", "material-roles-loader-v59", "code-guard-settings-loader-v33", "kyant-loader-v118", "material-roles-loader-v48", "kyant-loader-v117", "material-roles-loader-v47", "code-guard-settings-loader-v25", "kyant-loader-v116", "material-roles-loader-v46", "code-guard-settings-loader-v24", "kyant-loader-v115", "material-roles-loader-v45", "kyant-loader-v114", "material-roles-loader-v44", "code-guard-settings-loader-v23", "kyant-loader-v113", "material-roles-loader-v43", "code-guard-settings-loader-v33", "kyant-loader-v112", "material-roles-loader-v42", "kyant-loader-v163", "material-roles-loader-v59", "kyant-loader-v110", "material-roles-loader-v40", "kyant-loader-v109", "material-roles-loader-v39", "kyant-loader-v108", "material-roles-loader-v38", "kyant-loader-v107", "material-roles-loader-v37", "kyant-loader-v106", "material-roles-loader-v36", "kyant-loader-v105", "material-roles-loader-v35", "kyant-loader-v104", "kyant-loader-v103", "material-roles-loader-v34", "menu-scene-background-loader-v10", "menu-scene-background-loader-v9", "menu-scene-background-loader-v8", "menu-scene-background-loader-v7", "code-guard-settings-loader-v21", "menu-scene-background-loader-v6", "code-guard-settings-loader-v20", "menu-scene-background-loader-v5", "kyant-loader-v102", "material-roles-loader-v33", "kyant-loader-v101", "dock-layout-loader-v15", "material-roles-loader-v32", "kyant-loader-v100", "dock-layout-loader-v14", "dock-layout-loader-v13", "dock-layout-loader-v12", "dock-layout-loader-v11", "dock-layout-loader-v10", "dock-layout-loader-v9", "dock-layout-loader-v8", "dock-layout-loader-v7", "code-guard-settings-loader-v19", "dock-layout-loader-v6", "code-guard-settings-loader-v18", "shell-bootstrap-loader-v2", "dock-layout-loader-v5", "dock-layout-loader-v4", "dock-layout-loader-v3", "code-guard-settings-loader-v17", "material-roles-loader-v31", "kyant-loader-v99", "code-guard-settings-loader-v16", "kyant-loader-v98", "kyant-loader-v97", "material-roles-loader-v30", "kyant-loader-v96", "kyant-loader-v95", "material-roles-loader-v29", "kyant-loader-v94", "material-roles-loader-v28", "kyant-loader-v93", "material-roles-loader-v26", "kyant-loader-v91", "code-guard-settings-loader-v15", "kyant-loader-v90", "material-roles-loader-v25", "kyant-loader-v89", "code-guard-settings-loader-v14", "material-roles-loader-v24", "kyant-loader-v88", "material-roles-loader-v23", "kyant-loader-v87", "material-roles-loader-v22", "kyant-loader-v86", "material-roles-loader-v21", "kyant-loader-v85", "kyant-loader-v84", "folder-interactions-loader-v10", "kyant-loader-v83", "folder-interactions-loader-v9", "kyant-loader-v82", "folder-interactions-loader-v6", "code-guard-settings-loader-v13", "code-guard-settings-loader-v12", "menu-scene-background-loader-v4", "kyant-loader-v81", "code-guard-settings-loader-v11", "menu-scene-background-loader-v3", "kyant-loader-v80", "code-guard-settings-loader-v10", "kyant-loader-v79", "menu-scene-background-loader-v2", "kyant-loader-v78", "material-roles-loader-v20", "kyant-loader-v77", "material-roles-loader-v19", "kyant-loader-v76", "material-roles-loader-v18", "kyant-loader-v75", "material-roles-loader-v17", "kyant-loader-v74", "material-roles-loader-v16", "code-guard-settings-loader-v9", "kyant-loader-v73", "material-roles-loader-v15", "kyant-loader-v72", "material-roles-loader-v14", "kyant-loader-v70", "material-roles-loader-v13", "kyant-loader-v68", "material-roles-loader-v12", "code-guard-settings-loader-v8", "kyant-loader-v69", "kyant-loader-v67", "kyant-loader-v66", "kyant-loader-v65", "kyant-loader-v64", "kyant-loader-v63", "kyant-loader-v62", "kyant-loader-v61", "kyant-loader-v60", "kyant-loader-v59", "kyant-loader-v58", "kyant-loader-v57", "folder-interactions-loader-v8", "folder-interactions-loader-v7", "material-roles-loader-v11", "code-guard-settings-loader-v7", "code-guard-settings-loader-v6", "code-guard-settings-loader-v5", "shortcut-live-loader-v1", "kyant-loader-v56", "folder-interactions-loader-v5", "kyant-loader-v55", "shell-bootstrap-loader-v1", "kyant-loader-v54", "kyant-loader-v53", "kyant-loader-v52", "kyant-loader-v51", "material-roles-loader-v10", "material-roles-loader-v9", "material-roles-loader-v8", "code-guard-settings-loader-v4", "code-guard-settings-loader-v3", "folder-interactions-loader-v4", "kyant-loader-v50", "folder-interactions-loader-v3", "kyant-loader-v49", "code-guard-settings-loader-v2", "menu-background-loader-v1", "code-guard-settings-loader", "code-guard-layout-loader-v2", "loader-v3", "semantic-provider-loader", "search-owner-loader-v3", "search-copies-loader", "dock-layout-loader-v16", "kyant-loader-v31")
    // Public Android night-mode state; bounded, cached and independent of target symbols.
    private fun systemNightMode(): Boolean? = runCatching {
        val process = ProcessBuilder("/system/bin/dumpsys", "uimode").redirectErrorStream(true).start()
        if (!process.waitFor(1500, TimeUnit.MILLISECONDS)) { process.destroy(); null }
        else if (process.exitValue() != 0) null
        else process.inputStream.bufferedReader().use { reader ->
            Regex("mComputedNightMode=(true|false)").find(reader.readText())?.groupValues?.get(1)?.toBooleanStrictOrNull()
        }
    }.getOrNull()
    private fun enabled(loader: String, pid: Int): Boolean {
        if (!File("$ROOT/$loader").isFile) return false
        return runCatching {
            val process = ProcessBuilder("$ROOT/$loader", pid.toString(), "2").redirectErrorStream(true).start()
            if (!process.waitFor(5, TimeUnit.SECONDS)) { process.destroy();false } else {
                val output = process.inputStream.bufferedReader().use { it.readText() }
                process.exitValue() == 0 && Regex("status=0x([0-9a-f]+)").find(output)?.groupValues?.get(1)?.toInt(16)?.let { it and 3 == 3 } == true
            }
        }.getOrDefault(false)
    }
    private val sessionLibraries = mutableMapOf<String, String?>()
    private fun loadedSessionPayloads(pid: Int): List<String> {
        // A cold launcher has no legacy libraries. Avoid hundreds of pointless
        // attach/status calls against artifacts left by past module updates.
        // Loaded-state discovery is refreshed on each activation/rebinding;
        // immutable loader metadata (including negative results) is host-local.
        val maps = runCatching { File("/proc/$pid/maps").readText() }.getOrNull() ?: return emptyList()
        val loaded = HomeLoadedPayloads.mappedLibraries(maps)
        return SESSION_BASELINE.distinct().filter { loader ->
            val name = if (sessionLibraries.containsKey(loader)) sessionLibraries[loader] else {
                val file = File(ROOT, loader)
                val resolved = runCatching {
                    if (file.isFile && file.length() in 4L..262144L) HomeLoadedPayloads.libraryName(file.readBytes()) else null
                }.getOrNull()
                sessionLibraries[loader] = resolved
                resolved
            }
            name != null && name in loaded
        }
    }
    private fun launcherPid(): Int {
        val process = ProcessBuilder("/system/bin/pidof", "com.miui.home").redirectErrorStream(true).start()
        if (!process.waitFor(2, TimeUnit.SECONDS)) { process.destroy();return 0 }
        val pid = process.inputStream.bufferedReader().use { it.readText() }.trim().toIntOrNull() ?: return 0
        return if (runCatching { File("/proc/$pid/cmdline").readText().substringBefore('\u0000') == "com.miui.home" }.getOrDefault(false)) pid else 0
    }
    private fun nativeReady(pid: Int): Boolean = runCatching {
        val maps = File("/proc/$pid/maps").readText()
        // Android can map uncompressed native libraries directly from base.apk;
        // /proc/maps then names the APK rather than libapp.so. This is only a
        // readiness hint; each native bridge verifies its complete ABI contract.
        maps.contains("/libhyper_os_flutter.so") && maps.lineSequence().any {
            it.contains("r-xp") && (it.contains("/com.miui.home-") && it.trimEnd().endsWith("/base.apk") || it.trimEnd().endsWith("/libapp.so"))
        }
    }.getOrDefault(false)
    private fun invoke(loader: String, pid: Int, operation: String, value: String? = null, requireEnabled: Boolean = false): String {
        val command = mutableListOf("$ROOT/$loader", pid.toString(), operation).apply { if (value != null) add(value) }
        var output = ""
        var exitCode = -1
        for (attempt in 0..2) {
            val process = ProcessBuilder(command).redirectErrorStream(true).start()
            if (!process.waitFor(12, TimeUnit.SECONDS)) {
                process.destroy()
                error("Desktop bridge timed out: $loader operation=$operation")
            }
            output = process.inputStream.bufferedReader().use { it.readText() }.trim()
            exitCode = process.exitValue()
            // Our fixed-package loaders restore registers and detach peers on
            // every normal exit. An idempotent enable/disable may fail before
            // reaching its callback (including a disappearing native thread).
            // Bound the retry; explicit capability/permission errors stay final.
            if (attempt == 2 || operation !in listOf("0", "1") || exitCode != 5 || output.isNotEmpty()) break
            println("$loader operation=$operation incomplete attempt=${attempt + 1}; retrying")
            Thread.sleep(100L * (attempt + 1))
        }
        check(exitCode == 0) { "$loader operation=$operation exit=$exitCode: $output" }
        if (requireEnabled) {
            val status = Regex("enabled=(\\d+)").find(output)?.groupValues?.get(1)?.toLongOrNull() ?: 0
            check((status and 3L) == 3L) { "$loader rejected its native capability: $output" }
        }
        println("$loader $operation: $output")
        return output
    }
    private fun hasSemanticFrames(pid: Int): Boolean = runCatching {
        val process = ProcessBuilder("$ROOT/semantic-provider-loader", pid.toString(), "2").redirectErrorStream(true).start()
        if (!process.waitFor(5, TimeUnit.SECONDS)) { process.destroy();false } else {
            val output = process.inputStream.bufferedReader().use { it.readText() }
            Regex("high=([0-9]+)").find(output)?.groupValues?.get(1)?.toLongOrNull()?.let { it > 0 } == true
        }
    }.getOrDefault(false)
}
