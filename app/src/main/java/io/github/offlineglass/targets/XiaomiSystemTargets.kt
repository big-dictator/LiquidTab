package io.github.offlineglass.targets

/** These adapters target Xiaomi system software, including Xiaomi's SystemUI implementation. */
internal object XiaomiSystemTargets {
    private val xiaomiRom by lazy {
        hasXiaomiFramework() && (
            readProperty("ro.mi.os.version.name").startsWith("OS") ||
            readProperty("ro.miui.ui.version.name").matches(Regex("V[0-9]+")))
    }

    fun isAvailable(packageName: String): Boolean = when (packageName) {
        "com.miui.home" -> xiaomiRom
        else -> true
    }

    fun isVisibleInManager(target: TargetSpec, installedPackages: Set<String>): Boolean =
        target.packageName in installedPackages

    private fun hasXiaomiFramework(): Boolean = runCatching {
        Class.forName("miui.os.Build", false, null)
    }.isSuccess || listOf("/system/framework", "/system_ext/framework").any { directory ->
        java.io.File(directory, "miui-framework.jar").isFile
    }

    private fun readProperty(name: String): String = runCatching {
        val process = ProcessBuilder("/system/bin/getprop", name).start()
        try {
            process.inputStream.bufferedReader().use { it.readLine()?.trim().orEmpty() }
        } finally {
            process.destroy()
        }
    }.getOrDefault("")
}
