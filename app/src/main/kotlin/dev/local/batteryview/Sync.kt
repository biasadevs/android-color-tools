package dev.local.batteryview

import android.Manifest.permission.DUMP
import android.Manifest.permission.PACKAGE_USAGE_STATS
import android.app.AppOpsManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.app.usage.UsageEvents.Event
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import kotlin.concurrent.thread

object Sync {
    private const val DAY = 86_400_000L

    /** What `dumpsys batterystats` demands on Android 17, found by testing on the phone. */
    val PERMISSIONS = listOf(DUMP, PACKAGE_USAGE_STATS, "android.permission.INTERACT_ACROSS_USERS")

    fun hasPermissions(c: Context): Boolean {
        val op = c.getSystemService(AppOpsManager::class.java)
            .checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, c.applicationInfo.uid, c.packageName)
        val usage = op == AppOpsManager.MODE_ALLOWED || op == AppOpsManager.MODE_DEFAULT
        return usage && PERMISSIONS.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    /** Reads the log and saves it. Throws, leaving saved data untouched, if the read is unusable. */
    @Synchronized
    fun run(c: Context) {
        val store = Store.get(c)
        val began = System.currentTimeMillis()
        val log = readLog(began)
        store.save(log) { a, b -> screenOnTime(c, a, b) }
        syncApps(c, store)
        Log.i("BatteryView", "Synced ${log.states.size} states in ${System.currentTimeMillis() - began} ms")
    }

    private fun readLog(now: Long): ParsedLog {
        val process = ProcessBuilder("/system/bin/dumpsys", "batterystats", "-c", "--history-start", "0")
            .redirectErrorStream(true).start()
        try {
            return process.inputStream.bufferedReader().useLines { HistoryParser.parse(it, now) }
        } finally {
            process.destroy()
        }
    }

    private inline fun events(c: Context, from: Long, to: Long, each: (Event) -> Unit) {
        val events = c.getSystemService(UsageStatsManager::class.java).queryEvents(from, to) ?: return
        val e = Event()
        while (events.getNextEvent(e)) each(e)
    }

    /** Fallback for stretches whose battery log was wiped before we saved it. */
    private fun screenOnTime(c: Context, a: Long, b: Long): Long {
        var on = -1L
        var sum = 0L
        var seen = false
        events(c, a, b) { e ->
            if (e.eventType == Event.SCREEN_INTERACTIVE) {
                if (on < 0) on = e.timeStamp
                seen = true
            } else if (e.eventType == Event.SCREEN_NON_INTERACTIVE) {
                if (on >= 0) sum += e.timeStamp - on else if (!seen) sum += e.timeStamp - a
                on = -1
                seen = true
            }
        }
        return sum + if (on >= 0) b - on else 0
    }

    private fun syncApps(c: Context, store: Store) {
        val now = System.currentTimeMillis()
        // Re-read the last day so sessions that were still open last time get their real end. Start at
        // the first screen-off in it: nothing is open then, so no saved session can overlap new ones.
        val previous = store.appsEnd
        val from = previous?.minus(DAY) ?: 0
        var first = -1L
        var builder = SessionBuilder()
        var aligned = previous == null
        events(c, from, now) { e ->
            if (first < 0) first = e.timeStamp
            when (e.eventType) {
                Event.ACTIVITY_RESUMED -> builder.resumed(e.packageName, e.className, e.timeStamp)
                Event.ACTIVITY_PAUSED -> builder.paused(e.packageName, e.className, e.timeStamp)
                Event.SCREEN_NON_INTERACTIVE, Event.DEVICE_SHUTDOWN, Event.DEVICE_STARTUP -> {
                    if (!aligned) { aligned = true; first = e.timeStamp; builder = SessionBuilder() }
                    builder.allStopped(e.timeStamp)
                }
            }
        }
        if (first >= 0) store.saveApps(builder.finish(now), first, now)
    }
}

/** Turns resume/pause events into per-app sessions. Split screen can have several apps open at once. */
class SessionBuilder {
    private class Open(val start: Long) { val activities = HashSet<String>() }
    private val open = HashMap<String, Open>()
    private val done = ArrayList<AppSession>()

    fun resumed(pkg: String, activity: String?, t: Long) {
        open.getOrPut(pkg) {
            // Moving between screens of one app pauses it for a moment; keep that as one session.
            val last = done.lastOrNull()?.takeIf { it.pkg == pkg && t - it.end < 500 }
            if (last != null) done.removeLast()
            Open(last?.start ?: t)
        }.activities.add(activity.orEmpty())
    }

    fun paused(pkg: String, activity: String?, t: Long) {
        val o = open[pkg] ?: return
        o.activities.remove(activity.orEmpty())
        if (o.activities.isEmpty()) close(pkg, t)
    }

    fun allStopped(t: Long) = open.keys.toList().forEach { close(it, t) }

    fun finish(t: Long): List<AppSession> { allStopped(t); return done }

    private fun close(pkg: String, t: Long) {
        val o = open.remove(pkg) ?: return
        if (t > o.start) done.add(AppSession(pkg, o.start, t))
    }
}

/** Runs only while charging: once soon after plugging in, then hourly so a long charge is saved too. */
class SyncJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (!Sync.hasPermissions(this)) return false
        thread(name = "sync") {
            try {
                Sync.run(this)
            } catch (e: Exception) {
                Log.w("BatteryView", "Charging sync failed", e)
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val ID = 1
        fun schedule(c: Context) {
            val jobs = c.getSystemService(JobScheduler::class.java)
            if (jobs.getPendingJob(ID) != null) return
            jobs.schedule(
                JobInfo.Builder(ID, ComponentName(c, SyncJob::class.java))
                    .setRequiresCharging(true).setPeriodic(3_600_000L).setPersisted(true).build()
            )
        }
    }
}
