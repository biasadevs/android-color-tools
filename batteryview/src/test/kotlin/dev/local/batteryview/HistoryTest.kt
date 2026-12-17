package dev.local.batteryview

import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test

private const val MIN = 60_000L

/** A real log is private, so it isn't in the repository. Tests that need it are skipped without it. */
private fun realLog(): List<String> {
    val file = RealLogTest::class.java.getResource("/real_history.txt")
    assumeNotNull(file)
    return file!!.readText().lines()
}

class RealLogTest {
    private val lines = realLog()
    private val log = HistoryParser.parse(lines.asSequence(), 0)
    private val line = Timeline(log.states, log.end)

    @Test fun `matches what batterystats reported for the same period`() {
        // `--charged` from the same log: Screen on 3h 19m 18s 342ms, time on battery 7h 54m 9s 478ms
        val s = line.stats(log.start, log.end)
        assertEquals(11958342.0, s.sot.toDouble(), 2_000.0)
        assertEquals(28449478.0, s.onBattery.toDouble(), 2_000.0)
        assertEquals(0, s.missing)
    }

    @Test fun `splits battery use between screen on and off like batterystats`() {
        // `--charged`: 1754 of 2086 mAh with the screen on. Splitting by percentage steps would give 0.68.
        assertEquals(1754.0 / 2086, line.stats(log.start, log.end).screenShare!!, 0.03)
    }

    @Test fun `reads levels and the plug`() {
        assertEquals(1797293140765, log.start)
        assertEquals(55, log.states.first().level)
        assertEquals(2, log.states.zipWithNext().count { (a, b) -> !a.plugged && b.plugged })
        assertEquals(1, log.states.zipWithNext().count { (a, b) -> a.plugged && !b.plugged })
        assertEquals(2, line.cycles().size)
        println("SOT ${line.sot(log.start, log.end)} drain ${line.stats(log.start, log.end).drain}")
        line.cycles().forEach { println("cycle ${it.fromLevel}->${it.toLevel} ${(it.end - it.start) / 60000} min, SOT ${line.sot(it.start, it.end)}") }
    }

    @Test fun `time never runs backwards`() =
        assertTrue(log.states.zipWithNext().all { (a, b) -> a.t < b.t })

    @Test fun `splitting a range never changes the total`() {
        val whole = line.sot(log.start, log.end)
        val step = (log.end - log.start) / 997
        assertEquals(whole, (0..997).sumOf { line.sot(log.start + it * step, minOf(log.end, log.start + (it + 1) * step)) })
    }

    @Test(expected = LogFormatException::class) fun `rejects a truncated read`() {
        HistoryParser.parse(lines.take(lines.size / 2).asSequence(), 0)
    }
}

class ParserTest {
    private fun parse(vararg l: String) = HistoryParser.parse((l.toList() + "NEXT: 1").asSequence(), 0)

    @Test(expected = LogFormatException::class) fun `rejects a permission error`() {
        HistoryParser.parse(sequenceOf("Permission Denial: can't dump"), 0)
    }

    @Test fun `phone off is not screen time`() {
        val log = parse(
            "9,h,0:RESET:TIME:1000000", "9,h,0,Bl=50,Bp=n,+S", "9,h,60000:SHUTDOWN",
            "9,h,5:START", "9,h,10,Bl=50,Bp=n,+S", "9,h,0:TIME:5000000", "9,h,60000,-S",
        )
        val t = Timeline(log.states, log.end)
        assertEquals(120_000, t.sot(0, log.end))
        assertEquals(0, t.stats(log.start, log.end).missing)
        assertEquals(1, t.cycles(0).size)
    }

    @Test fun `setting the clock forward adds no time`() {
        val log = parse("9,h,0:TIME:1000000", "9,h,0,Bl=50,Bp=n,+S", "9,h,60000:TIME:9000000", "9,h,60000,-S")
        assertEquals(120_000, Timeline(log.states, log.end).sot(0, log.end))
    }

    @Test fun `setting the clock back never double counts`() {
        val log = parse("9,h,0:TIME:9000000", "9,h,0,Bl=50,Bp=n,+S", "9,h,60000,-S", "9,h,0:TIME:1000000", "9,h,0,+S", "9,h,60000,-S")
        assertTrue(Timeline(log.states, log.end).sot(0, log.end) <= 120_000)
    }

    @Test fun `quoted text cannot fake an event`() {
        val log = parse("9,h,0:TIME:1000000", "9,h,0,Bl=50,Bp=n", "9,hsp,4,10001,\"9,h,0,+S\"", "9,h,9000,-w=3")
        assertEquals(0, Timeline(log.states, log.end).sot(0, log.end))
    }
}

/** Replays syncs the way the database does: delete rows from log.start, then insert. */
class SyncTest {
    private var saved = listOf<State>()
    private var savedEnd: Long? = null
    private fun sync(log: ParsedLog) {
        val rows = Merge.rows(savedEnd, log) { a, b -> (b - a) / 2 }
        saved = (saved.filter { it.t < rows.first().t && it.t < log.start } + rows)
        savedEnd = log.end
    }
    private fun line() = Timeline(saved, savedEnd!!)
    private fun s(min: Int, level: Int, screen: Boolean = false, plugged: Boolean = false) =
        State(min * MIN, true, screen, plugged, level)
    private fun log(start: Int, end: Int, vararg s: State) = ParsedLog(s.toList(), start * MIN, end * MIN)

    @Test fun `real log synced in growing pieces equals one read`() {
        val all = realLog()
        for (part in listOf(.2, .2, .5, .51, .9, 1.0, 1.0)) {
            val cut = all.take((all.size * part).toInt()).filterNot { it.startsWith("NEXT:") } + "NEXT: 1"
            sync(HistoryParser.parse(cut.asSequence(), 0))
        }
        val once = HistoryParser.parse(all.asSequence(), 0)
        assertEquals(once.states, saved)
    }

    @Test fun `trimmed log keeps the older saved part`() {
        sync(log(0, 60, s(0, 90, true), s(30, 80)))
        sync(log(40, 100, s(40, 80), s(70, 70, true)))
        assertEquals(60 * MIN, line().sot(0, 100 * MIN))
        assertEquals(0, line().stats(0, 100 * MIN).missing)
    }

    @Test fun `wiped log shows a hole instead of guessing`() {
        sync(log(0, 60, s(0, 60, true)))
        sync(log(80, 100, s(80, 55, true)))
        val st = line().stats(0, 100 * MIN)
        assertEquals(80 * MIN, st.sot)
        assertEquals(20 * MIN, st.missing)
        assertEquals(10 * MIN, st.missingScreen)
        assertEquals(5, st.drain)
        assertEquals(1, line().cycles().size)
        assertNull(line().lastUnplug())
    }

    @Test fun `log wiped at unplug after a full charge`() {
        sync(log(0, 60, s(0, 30), s(20, 30, plugged = true), s(50, 90, plugged = true)))
        sync(log(90, 200, s(90, 100), s(120, 98, true), s(140, 97)))
        assertEquals(90 * MIN, line().lastUnplug())
        assertEquals(90 * MIN, line().lastFullCharge())
        assertEquals(20 * MIN, line().sot(90 * MIN, 200 * MIN))
        assertEquals(2, line().cycles().size)
    }

    @Test fun `partial charge does not move the last full charge`() {
        sync(log(0, 300, s(0, 100, plugged = true), s(10, 100, true), s(60, 80), s(100, 80, true, plugged = true), s(130, 90, true), s(160, 85)))
        assertEquals(10 * MIN, line().lastFullCharge())
        assertEquals(130 * MIN, line().lastUnplug())
        assertEquals(80 * MIN, line().sot(10 * MIN, 300 * MIN))
        assertEquals(25, line().stats(10 * MIN, 300 * MIN).drain)
    }

    @Test fun `app time excludes charging and screen off`() {
        sync(log(0, 100, s(0, 50, true), s(20, 49), s(40, 48, true, plugged = true), s(60, 60, true)))
        val apps = line().apps(listOf(AppSession("a", 0, 50 * MIN), AppSession("b", 50 * MIN, 70 * MIN)), 0, 100 * MIN)
        assertEquals(listOf("a" to 20 * MIN, "b" to 10 * MIN), apps)
    }
}

class GapTest {
    private val before = State(0, true, false, false, 60)
    private val gap = State(10 * MIN, false, gapScreenMs = 20 * MIN)
    private val after = State(110 * MIN, true, false, false, 50)
    private fun fill(after: State = this.after, on: List<LongRange>? = listOf(20 * MIN..30 * MIN, 50 * MIN..60 * MIN)) =
        Gaps.fill(before, gap, after) { _, _ -> on }

    @Test fun `a wiped stretch on battery is filled in`() {
        val rows = fill()!!
        assertEquals(gap.t, rows.first().t) // takes the place of the gap
        assertTrue(rows.zipWithNext().all { (a, b) -> a.t < b.t && a.level >= b.level })
        val line = Timeline(listOf(before) + rows + after, 120 * MIN)
        val st = line.stats(0, 120 * MIN)
        assertEquals(20 * MIN, st.sot)
        assertEquals(120 * MIN, st.onBattery)
        assertEquals(10, st.drain)
        assertEquals(0, st.missing)
        assertEquals(100 * MIN, st.estimated)
        assertEquals(55, line.levelAt(60 * MIN))
        assertEquals(10 * MIN, line.sot(25 * MIN, 55 * MIN))
        assertEquals(1, line.cycles().size)
    }

    @Test fun `nothing is filled in if it may have charged`() {
        assertNull(fill(after.copy(level = 61)))
        assertNull(fill(after.copy(plugged = true)))
        assertNull(Gaps.fill(before.copy(plugged = true), gap, after) { _, _ -> null })
    }

    @Test fun `without screen events the screen stayed as it was`() {
        assertTrue(fill(on = null)!!.none { it.screen })
        assertTrue(Gaps.fill(before.copy(screen = true), gap, after.copy(level = 60)) { _, _ -> null }!!.single().screen)
    }
}

class SessionTest {
    private fun build(f: SessionBuilder.() -> Unit) = SessionBuilder().apply(f).finish(100_000).map { Triple(it.pkg, it.start, it.end) }

    @Test fun `switching screens inside an app is one session`() = assertEquals(
        listOf(Triple("a", 0L, 9_000L)),
        build { resumed("a", "x", 0); paused("a", "x", 4_000); resumed("a", "y", 4_020); paused("a", "y", 9_000) },
    )

    @Test fun `split screen counts each app once`() = assertEquals(
        listOf(Triple("a", 0L, 5_000L), Triple("b", 1_000L, 8_000L)),
        build { resumed("a", "x", 0); resumed("b", "x", 1_000); paused("a", "x", 5_000); allStopped(8_000) },
    )
}

class SnapTest {
    private val line = Timeline(
        listOf(
            State(0, true, level = 50), State(24 * MIN, true, level = 49, plugged = true),
            State(50 * MIN, known = false), State(182 * MIN, true, level = 90),
        ), 300 * MIN,
    )

    @Test fun `finds plug and unplug moments, even across a hole`() =
        assertEquals(listOf(24 * MIN, 182 * MIN), line.plugChanges(0, 300 * MIN))

    @Test fun `only looks inside the visible range`() =
        assertEquals(listOf(182 * MIN), line.plugChanges(60 * MIN, 300 * MIN))

    @Test fun `charging points beat a closer hour`() {
        val points = line.plugChanges(0, 300 * MIN)
        assertEquals(182 * MIN, Snap.to(179 * MIN, points, 10 * MIN, 0))
        assertEquals(240 * MIN, Snap.to(215 * MIN, points, 10 * MIN, 0))
    }

    @Test fun `uses local hours in half-hour time zones`() =
        assertEquals(90 * MIN, Snap.to(100 * MIN, emptyList(), 0, 330 * MIN))

    @Test fun `no level inside a hole`() {
        assertEquals(49, line.levelAt(30 * MIN))
        assertNull(line.levelAt(60 * MIN))
    }
}

class RangeTest {
    private val hour = 60 * MIN
    private fun recorded(hours: Int) = Timeline(listOf(State(0, true, level = 50)), hours * hour)

    @Test fun `ranges differ once there is enough data`() {
        val week = recorded(200)
        assertEquals(listOf(176 * hour, 128 * hour, 32 * hour), listOf(24, 72, 168).map { week.last(it * hour).first })
    }

    @Test fun `ranges are cut to what was recorded`() =
        assertEquals(listOf(0L, 0L, 0L), listOf(24, 72, 168).map { recorded(9).last(it * hour).first })
}

class PaceTest {
    private fun s(min: Int, level: Int, screen: Boolean = false, plugged: Boolean = false, charge: Int = -1) =
        State(min * MIN, true, screen, plugged, level, charge = charge)

    @Test fun `projects this charge to empty`() {
        // 100 to 80 in 4 hours with 1 hour of screen: 5 hours of screen in all, empty 16 hours from now.
        val p = Timeline(listOf(s(0, 100, true), s(60, 90), s(120, 80)), 240 * MIN).pace()!!
        assertEquals(300 * MIN, p.total)
        assertEquals(240 * MIN, p.left)
        assertEquals((240 + 960) * MIN, p.emptyAt)
        assertTrue(p.fromThisCharge)
    }

    @Test fun `says nothing while charging or too early`() {
        assertNull(Timeline(listOf(s(0, 100, true), s(60, 70, plugged = true)), 90 * MIN).pace())
        assertNull(Timeline(listOf(s(0, 100, true), s(60, 95)), 90 * MIN).pace())
    }

    @Test fun `uses recent days right after unplugging`() {
        val p = Timeline(listOf(s(0, 100, true), s(60, 80), s(120, 80, plugged = true), s(180, 100)), 190 * MIN).pace()!!
        assertFalse(p.fromThisCharge)
        assertEquals(300 * MIN, p.total)
    }

    @Test fun `a charge drop is shared by the time before it`() {
        val st = Timeline(listOf(s(0, 50, true, charge = 1000), s(30, 50, false, charge = 1000), s(40, 49, false, charge = 960)), 50 * MIN).stats(0, 50 * MIN)
        assertEquals(0.75, st.screenShare!!, 0.001)
        assertEquals(40 * MIN, st.onBattery - 10 * MIN)
        assertEquals(20 * MIN, st.idle)
    }

    @Test fun `no split without charge data`() =
        assertNull(Timeline(listOf(s(0, 50, true), s(30, 49)), 50 * MIN).stats(0, 50 * MIN).screenDrain)
}
