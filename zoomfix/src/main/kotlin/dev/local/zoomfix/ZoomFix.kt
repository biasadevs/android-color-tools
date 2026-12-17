package dev.local.zoomfix

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log

/**
 * Keeps ColorOS's Free-Flow Window off, so a four-finger pinch in a three-app split zooms out.
 * The ColorOS launcher rewrites the setting to 0 each time it re-checks the default home app.
 */
object ZoomFix {
    private const val TAG = "ZoomFix"
    const val KEY = "panoramic_forced_disable_state"
    private const val WATCH = 1
    private const val BACKUP = 2
    private const val BACKUP_EVERY_MS = 60 * 60 * 1000L

    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("zoomfix", Context.MODE_PRIVATE)

    fun enabled(c: Context) = prefs(c).getBoolean("enabled", true)

    fun permitted(c: Context) =
        c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun zoomOutOn(c: Context) = Settings.Secure.getInt(c.contentResolver, KEY, 0) == 1

    /** Puts the setting back if it was reset. Does nothing when it is already right, so it cannot loop. */
    fun apply(c: Context) {
        if (!enabled(c) || !permitted(c) || zoomOutOn(c)) return
        Settings.Secure.putInt(c.contentResolver, KEY, 1)
        val p = prefs(c)
        p.edit().putInt("fixes", p.getInt("fixes", 0) + 1).putLong("last", System.currentTimeMillis()).apply()
        Log.i(TAG, "setting was reset, put it back")
    }

    /** Waits for the next change to the setting. Must be called again after each time it fires. */
    fun watch(c: Context) {
        val uri = Settings.Secure.getUriFor(KEY)
        val job = JobInfo.Builder(WATCH, ComponentName(c, WatchJob::class.java))
            .addTriggerContentUri(JobInfo.TriggerContentUri(uri, 0))
            .setTriggerContentUpdateDelay(0)
            .setTriggerContentMaxDelay(0)
            .build()
        c.getSystemService(JobScheduler::class.java).schedule(job)
    }

    /** The watch cannot survive a reboot, so an hourly check that can also restarts it. */
    private fun scheduleBackup(c: Context) {
        val jobs = c.getSystemService(JobScheduler::class.java)
        if (jobs.getPendingJob(BACKUP) != null) return
        jobs.schedule(
            JobInfo.Builder(BACKUP, ComponentName(c, WatchJob::class.java))
                .setPeriodic(BACKUP_EVERY_MS)
                .setPersisted(true)
                .build()
        )
    }

    fun start(c: Context) {
        if (!enabled(c)) return
        watch(c)
        scheduleBackup(c)
        apply(c)
    }

    fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("enabled", on).apply()
        if (on) {
            start(c)
        } else {
            c.getSystemService(JobScheduler::class.java).cancelAll()
            if (permitted(c)) Settings.Secure.putInt(c.contentResolver, KEY, 0)
        }
    }
}
