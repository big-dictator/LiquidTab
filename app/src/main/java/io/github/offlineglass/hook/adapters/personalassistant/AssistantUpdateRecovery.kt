package io.github.offlineglass.hook.adapters.personalassistant

import android.app.Activity
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.offlineglass.BuildConfig
import io.github.offlineglass.config.LocalSettings
import io.github.offlineglass.ui.restartWithRoot

/** Package replacement does not necessarily recreate the launcher's bound overlay service. */
class AssistantUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED || !BuildConfig.INCLUDE_ASSISTANT) return
        if (!LocalSettings.configFor(context, AssistantGlass.PACKAGE).enabled) return
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val job = JobInfo.Builder(0x415355, ComponentName(context, AssistantUpdateRecovery::class.java))
            .setMinimumLatency(1_000L)
            .setOverrideDeadline(3_000L)
            .build()
        if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) {
            Log.w("LiquidTabAssistant", "Unable to schedule Assistant update recovery")
        }
    }
}

class AssistantUpdateRecovery : JobService() {
    private val main = Handler(Looper.getMainLooper())
    private var active: JobParameters? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (!enabled()) return false
        active = params
        askProcess(params, retry = true)
        return true
    }

    private fun enabled() = BuildConfig.INCLUDE_ASSISTANT &&
        LocalSettings.configFor(this, AssistantGlass.PACKAGE).enabled

    private fun askProcess(params: JobParameters, retry: Boolean) {
        if (active !== params) return
        if (!enabled()) return finish(params)
        val intent = Intent(AssistantReload.ACTION).setPackage(AssistantGlass.PACKAGE)
            .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY or Intent.FLAG_RECEIVER_FOREGROUND)
            .putExtra(AssistantReload.EXPECTED_APK, applicationInfo.sourceDir)
        sendOrderedBroadcast(intent, null, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (active !== params) return
                if (resultCode == Activity.RESULT_OK) {
                    finish(params)
                } else if (retry) {
                    // A newly starting process can still be inside Application.attach.
                    main.postDelayed({ askProcess(params, retry = false) }, 1_500L)
                } else {
                    Thread({
                        if (enabled()) {
                            Log.i("LiquidTabAssistant", restartWithRoot(applicationContext, AssistantGlass.PACKAGE, "智能助理"))
                        }
                        main.post { finish(params) }
                    }, "LiquidTab-AssistantRecovery").start()
                }
            }
        }, main, Activity.RESULT_CANCELED, null, null)
    }

    private fun finish(params: JobParameters) {
        if (active !== params) return
        active = null
        jobFinished(params, false)
    }

    override fun onStopJob(params: JobParameters): Boolean {
        active = null
        return true
    }
}
