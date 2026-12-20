package io.github.offlineglass.hook.adapters

import android.content.Context
import android.os.Bundle
import io.github.offlineglass.config.ConfigContract
import java.util.concurrent.ForkJoinPool

/** Publish in native index order, including entries hidden by the module. */
internal class ReaderTabLabels {
    private var last = emptyList<String>()
    fun update(context: Context, titles: List<String>) {
        if (titles == last || titles.size !in 2..7 || titles.any { it.isBlank() } ||
            titles.distinct().size != titles.size) return
        last = titles
        val app = context.applicationContext
        ForkJoinPool.commonPool().execute {
            runCatching {
                app.contentResolver.call(ConfigContract.URI, ConfigContract.METHOD_REPORT_NAVIGATION,
                    app.packageName, Bundle().apply {
                        putStringArrayList(ConfigContract.KEY_NAVIGATION_LABELS, ArrayList(titles))
                    })
            }
        }
    }
}
