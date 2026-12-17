package dev.local.zoomfix

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class WatchJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (ZoomFix.enabled(this)) {
            // Watch first, then fix: a reset that lands in between still fires the new watch.
            ZoomFix.watch(this)
            ZoomFix.apply(this)
        }
        return false
    }

    override fun onStopJob(params: JobParameters) = false
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            ZoomFix.start(context)
        }
    }
}
