package dev.local.batteryview

import kotlin.math.abs

class Stats(
    /** Screen on while on battery. */
    val sot: Long,
    val sotCharging: Long,
    val onBattery: Long,
    /** Battery percentage points used while on battery. */
    val drain: Int,
    /** Time lost to a wiped log, and the screen-on time usage events report inside it. */
    val missing: Long,
    val missingScreen: Long,
)

/** A stretch on battery between two charges. [ongoing] is true when it is still running. */
class Cycle(val start: Long, val end: Long, val fromLevel: Int, val toLevel: Int, val ongoing: Boolean)

class AppSession(val pkg: String, val start: Long, val end: Long)

/**
 * Non-overlapping states with running totals, so any range is a subtraction of two lookups.
 * Each moment belongs to exactly one state, which is what rules out double counting.
 */
class Timeline(val states: List<State>, val end: Long) {
    val start: Long get() = states.firstOrNull()?.t ?: end
    private val n = states.size
    private val sot = LongArray(n + 1)
    private val charging = LongArray(n + 1)
    private val battery = LongArray(n + 1)
    private val missing = LongArray(n + 1)
    private val drain = IntArray(n)

    init {
        for (i in 0 until n) {
            val s = states[i]
            val len = endOf(i) - s.t
            sot[i + 1] = sot[i] + if (s.known && s.screen && !s.plugged) len else 0
            charging[i + 1] = charging[i] + if (s.known && s.screen && s.plugged) len else 0
            battery[i + 1] = battery[i] + if (s.known && !s.plugged) len else 0
            missing[i + 1] = missing[i] + if (!s.known && !s.off) len else 0
            if (i > 0) drain[i] = drain[i - 1] + if (continues(i)) states[previousKnown(i)].level - s.level else 0
        }
    }

    private fun isUnplugged(i: Int) = states[i].known && !states[i].plugged

    private fun previousKnown(i: Int): Int {
        var j = i - 1
        while (j >= 0 && !states[j].known) j--
        return j
    }

    /**
     * True if state [i] is the same stretch on battery as the last known state before it.
     * Across a hole (reboot or wiped log) a higher level means it was charged in between; a point
     * or two is allowed because the gauge can read slightly higher after a restart.
     */
    private fun continues(i: Int): Boolean {
        if (!isUnplugged(i)) return false
        val j = previousKnown(i)
        if (j < 0 || !isUnplugged(j)) return false
        return j == i - 1 || states[i].level <= states[j].level + 2
    }

    fun endOf(i: Int) = if (i + 1 < n) states[i + 1].t else maxOf(end, states[i].t)

    /** Index of the state in force at [t], or -1 before the first one. */
    fun indexAt(t: Long): Int {
        var lo = 0
        var hi = n
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (states[mid].t <= t) lo = mid + 1 else hi = mid
        }
        return lo - 1
    }

    private fun total(sums: LongArray, t: Long): Long {
        val i = indexAt(t)
        if (i < 0) return 0
        val len = endOf(i) - states[i].t
        val counts = sums[i + 1] > sums[i]
        return sums[i] + if (counts) minOf(t - states[i].t, len) else 0
    }

    /** The last [ms], cut short if recording began later than that. */
    fun last(ms: Long): Pair<Long, Long> = maxOf(end - ms, start) to end

    /** Battery level at [t], or null if nothing was recorded then. */
    fun levelAt(t: Long): Int? = states.getOrNull(indexAt(t))?.takeIf { it.known }?.level

    /** Moments in the range when the charger was plugged in or unplugged. */
    fun plugChanges(a: Long, b: Long): List<Long> {
        val out = ArrayList<Long>()
        for (i in indexAt(a).coerceAtLeast(1) until n) {
            val s = states[i]
            if (s.t > b) break
            val p = previousKnown(i)
            if (s.t >= a && s.known && p >= 0 && states[p].plugged != s.plugged) out.add(s.t)
        }
        return out
    }

    /** On-battery screen time between two moments. */
    fun sot(a: Long, b: Long) = if (b <= a) 0 else total(sot, b) - total(sot, a)

    fun stats(a: Long, b: Long): Stats {
        fun diff(sums: LongArray) = if (b <= a) 0L else total(sums, b) - total(sums, a)
        fun drainAt(t: Long) = indexAt(t).let { if (it < 0) 0 else drain[it] }
        var gapScreen = 0L
        if (n > 0) for (i in indexAt(a).coerceAtLeast(0) until n) {
            val s = states[i]
            if (s.t >= b) break
            val len = endOf(i) - s.t
            if (!s.known && s.gapScreenMs > 0 && len > 0) {
                val inside = minOf(b, endOf(i)) - maxOf(a, s.t)
                if (inside > 0) gapScreen += s.gapScreenMs * inside / len
            }
        }
        return Stats(
            diff(sot), diff(charging), diff(battery),
            if (b <= a) 0 else drainAt(b) - drainAt(a),
            diff(missing) + (minOf(b, start) - a).coerceAtLeast(0), gapScreen,
        )
    }

    /**
     * Start of the current or most recent stretch on battery, or null if no unplug was seen.
     * If the log was wiped at the unplug, the first reading after it is the best estimate.
     */
    fun lastUnplug(): Long? {
        for (i in n - 1 downTo 1) {
            if (isUnplugged(i) && !continues(i) && previousKnown(i) >= 0) return states[i].t
        }
        return null
    }

    /**
     * Where to count from for "since last full charge": the unplug that followed it.
     * Android often wipes its log at that unplug, so a stretch that begins at 100% counts too.
     */
    fun lastFullCharge(): Long? {
        val i = states.indexOfLast { it.known && (it.full || it.level == 100) }
        if (i < 0) return null
        if (states[i].plugged) {
            val unplug = (i + 1 until n).firstOrNull { isUnplugged(it) }
            return unplug?.let { states[it].t } ?: end
        }
        var j = i
        while (continues(j)) j = previousKnown(j)
        return states[j].t
    }

    /** Stretches on battery, newest first, ignoring momentary unplugs. */
    fun cycles(minMs: Long = 5 * 60_000L): List<Cycle> {
        val out = ArrayList<Cycle>()
        var i = 0
        while (i < n) {
            if (!isUnplugged(i)) { i++; continue }
            var j = i
            var k = i + 1
            while (k < n && (!states[k].known || continues(k))) { if (states[k].known) j = k; k++ }
            val c = Cycle(states[i].t, endOf(j), states[i].level, states[j].level, j == n - 1)
            if (c.end - c.start >= minMs) out.add(c)
            i = j + 1
        }
        return out.asReversed()
    }

    /** Per-app foreground time in the range, counting only on-battery screen-on time. */
    fun apps(sessions: List<AppSession>, a: Long, b: Long): List<Pair<String, Long>> {
        val sums = HashMap<String, Long>()
        for (s in sessions) {
            val ms = sot(maxOf(a, s.start), minOf(b, s.end))
            if (ms > 0) sums.merge(s.pkg, ms, Long::plus)
        }
        return sums.toList().sortedByDescending { it.second }
    }
}

object Snap {
    private const val HOUR = 3_600_000L

    /**
     * Moves [t] to the nearest of [points] within [reach], otherwise to the nearest whole hour.
     * [points] win because hours are everywhere and would usually be closer.
     */
    fun to(t: Long, points: List<Long>, reach: Long, zoneOffsetMs: Long): Long {
        points.minByOrNull { abs(it - t) }?.takeIf { abs(it - t) <= reach }?.let { return it }
        return Math.floorDiv(t + zoneOffsetMs + HOUR / 2, HOUR) * HOUR - zoneOffsetMs
    }
}

/**
 * Joins a fresh read of the log onto what is already saved. The log always wins for the period it
 * covers, so re-reading the same events replaces them instead of adding them again.
 */
object Merge {
    private const val SLACK_MS = 2_000L

    /**
     * Rows to write after deleting every saved row at or after [ParsedLog.start].
     * [savedEnd] is how far saved data reaches, or null if nothing is saved.
     */
    fun rows(savedEnd: Long?, log: ParsedLog, screenOnIn: (Long, Long) -> Long): List<State> {
        val lost = savedEnd != null && log.start - savedEnd > SLACK_MS
        if (!lost) return log.states
        val gap = State(savedEnd!!, known = false, gapScreenMs = screenOnIn(savedEnd, log.start))
        return listOf(gap) + log.states
    }
}
