package dev.local.batteryview

/**
 * The phone's state from [t] until the next State's t.
 * When [known] is false we have no data for that stretch: the phone was [off], or the log was wiped.
 */
data class State(
    val t: Long,
    val known: Boolean,
    val screen: Boolean = false,
    val plugged: Boolean = false,
    val level: Int = -1,
    val full: Boolean = false,
    val off: Boolean = false,
    /** Only for wiped stretches: screen-on ms according to usage events, charging unknown. */
    val gapScreenMs: Long = 0,
    /** Charge counter in mAh, much finer than [level]. -1 if unknown. */
    val charge: Int = -1,
    /** Filled in after the log was wiped: screen times are from usage events, levels are a straight line. */
    val estimated: Boolean = false,
) {
    fun sameAs(o: State) = copy(t = 0) == o.copy(t = 0)
}

/** One complete read of the log. [start] is the oldest moment it covers, [end] the newest. */
class ParsedLog(val states: List<State>, val start: Long, val end: Long)

class LogFormatException(message: String) : Exception(message)

/**
 * Parses `dumpsys batterystats -c --history-start 0`.
 *
 * Lines look like `9,h,<ms since previous line>[:COMMAND][,token...]`. TIME commands carry epoch
 * milliseconds and re-anchor the clock. Tokens used: Bl=level, Bs=status, Bp=plug, Bcc=charge
 * counter, ±BP, ±S=screen.
 */
object HistoryParser {
    private val LINE = Regex("""^\d+,h,(\d+)(?::([^,]*))?(?:,(.*))?$""")
    private const val CLOCK_JUMP_MS = 60_000L

    /** [now] is the wall clock just before the dump was requested. */
    fun parse(lines: Sequence<String>, now: Long): ParsedLog {
        val out = ArrayList<State>()
        var wall = -1L
        var start = -1L
        var complete = false
        var firstLine = ""
        var firstAfterBoot = -1 // index of first row since a boot whose TIME we haven't seen yet

        var screen = false
        var plugged: Boolean? = null
        var level = -1
        var full = false
        var charge = -1

        fun emit(s: State) {
            // Small clock corrections can step backwards; never let time run in reverse.
            val last = out.lastOrNull()
            val row = if (last != null && s.t < last.t) s.copy(t = last.t) else s
            if (last != null && last.sameAs(row)) return
            if (last != null && last.t == row.t && out.size > firstAfterBoot.coerceAtLeast(0)) out.removeLast()
            if (out.lastOrNull()?.sameAs(row) != true) out.add(row)
        }

        fun emitCurrent() {
            val p = plugged ?: return
            if (level >= 0) emit(State(wall, true, screen, p, level, full, charge = charge))
        }

        for (line in lines) {
            if (firstLine.isEmpty()) firstLine = line.trim().take(300)
            if (line.startsWith("NEXT:")) { complete = true; continue }
            val m = LINE.matchEntire(line) ?: continue
            val (delta, command, tokens) = m.destructured
            if (wall >= 0) wall += delta.toLong()

            if (command.isNotEmpty()) {
                val epoch = command.substringAfter("TIME:", "").toLongOrNull()
                when {
                    epoch != null -> {
                        if (wall >= 0 && firstAfterBoot >= 0) {
                            // Rows logged between boot and this anchor used the pre-boot clock.
                            val shift = epoch - wall
                            for (i in firstAfterBoot until out.size) {
                                val floor = if (i > 0) out[i - 1].t else 0L
                                out[i] = out[i].copy(t = maxOf(out[i].t + shift, floor))
                            }
                            wall = epoch
                        } else if (wall >= 0 && epoch - wall > CLOCK_JUMP_MS) {
                            // Clock set forward: the skipped hours never happened.
                            emit(State(wall, false, off = true))
                            wall = epoch
                            emitCurrent()
                        } else {
                            wall = epoch
                        }
                        firstAfterBoot = -1
                        if (start < 0) start = epoch
                    }
                    command == "START" || command == "SHUTDOWN" -> if (wall >= 0) {
                        emit(State(wall, false, off = true))
                        screen = false; plugged = null; level = -1; full = false; charge = -1
                        if (command == "START") firstAfterBoot = out.size
                    }
                }
            }
            if (wall < 0 || tokens.isEmpty()) continue

            var touched = false
            for (token in tokens.split(',')) {
                when {
                    token == "+S" -> screen = true
                    token == "-S" -> screen = false
                    token == "+BP" -> plugged = true
                    token == "-BP" -> plugged = false
                    token.startsWith("Bp=") -> plugged = token != "Bp=n"
                    token.startsWith("Bs=") -> full = token == "Bs=f"
                    token.startsWith("Bcc=") -> charge = token.substring(4).toIntOrNull() ?: charge
                    token.startsWith("Bl=") ->
                        level = token.substring(3).substringBefore(' ').toIntOrNull() ?: level
                    else -> continue
                }
                touched = true
            }
            if (touched) emitCurrent()
        }

        if (start < 0) throw LogFormatException("No battery history in the output. It began: $firstLine")
        if (!complete) throw LogFormatException("Battery history was cut short")
        return ParsedLog(out, start, maxOf(now, wall))
    }
}
