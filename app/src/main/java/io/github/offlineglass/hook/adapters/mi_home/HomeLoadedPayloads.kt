package io.github.offlineglass.hook.adapters.mi_home

/** Own fixed-library payload metadata only; never inspects target app symbols. */
internal object HomeLoadedPayloads {
    private const val ROOT = "/data/local/tmp/liquidtab-home-probe/"
    private val library = Regex(Regex.escape(ROOT) + "(lib[A-Za-z0-9_]+\\.so)\u0000")
    private val mapped = Regex(Regex.escape(ROOT) + "(lib[A-Za-z0-9_]+\\.so)(?: \\(deleted\\))?$")

    fun libraryName(bytes: ByteArray): String? {
        if (bytes.size !in 4..262144 || bytes[0] != 0x7f.toByte() || bytes[1] != 'E'.code.toByte() ||
            bytes[2] != 'L'.code.toByte() || bytes[3] != 'F'.code.toByte()) return null
        return library.findAll(bytes.toString(Charsets.ISO_8859_1)).map { it.groupValues[1] }.distinct().toList().singleOrNull()
    }

    fun mappedLibraries(maps: String): Set<String> = maps.lineSequence().mapNotNull {
        mapped.find(it.trimEnd())?.groupValues?.get(1)
    }.toSet()
}
