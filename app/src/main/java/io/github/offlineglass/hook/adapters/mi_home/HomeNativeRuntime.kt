package io.github.offlineglass.hook.adapters.mi_home

/** Called only inside the scoped launcher process. No shell, su or ptrace. */
internal object HomeNativeRuntime {
    @JvmStatic external fun ready(): Boolean
    @JvmStatic external fun apply(directory: String, values: IntArray): String
    @JvmStatic external fun refresh(): Long
}
