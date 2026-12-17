package dev.local.batteryview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Date
import kotlin.math.abs

/**
 * Battery level over time, with bars underneath splitting each hour into screen on and screen off.
 * Drag sideways to select a period.
 */
@SuppressLint("ViewConstructor")
class GraphView(context: Context, private val colors: Colors) : View(context) {
    /** Called with the new selection, or null when it is cleared. */
    var onSelect: ((LongRange?) -> Unit)? = null

    var selection: LongRange? = null
        private set

    /** Makes selection edges jump to whole hours and to plug-in and unplug moments. */
    var snap = false

    /** Adds faint unlabelled lines every 10%. */
    var fineGrid = false
        set(on) { field = on; invalidate() }
    private var snapPoints = listOf<Long>()
    private var line = Timeline(emptyList(), 0)
    private var from = 0L
    private var to = 1L
    private var dataEnd = 1L // the graph runs past this when it shows a forecast
    private var emptyAt: Long? = null

    private val d = resources.displayMetrics.density
    private val left get() = LABEL_DP * d
    private val right get() = width - 8 * d
    private val barTop = 34 * d // below the first legend
    private val top = barTop + 24 * d // headroom for the level labels, clear of the 100% line
    private val bottom = top + 170 * d
    private val barsTop = bottom + 48 * d // below the second legend
    private val barsBottom = barsTop + 72 * d
    private val chargeLane = barsBottom + 10 * d
    private val laneHeight = 8 * d
    private val axisText = chargeLane + 30 * d

    private val grid = Paint().apply { color = colors.grid; strokeWidth = d }
    private val fine = Paint().apply { color = colors.grid; alpha = 150; strokeWidth = d / 2 }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.secondary; textSize = 11 * resources.displayMetrics.scaledDensity }
    private val forecast = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colors.level; strokeWidth = 2 * d; style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND; pathEffect = DashPathEffect(floatArrayOf(1f, 6 * d), 0f)
    }
    private val dashes = DashPathEffect(floatArrayOf(6 * d, 4 * d), 0f)
    private val edgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colors.primary
        textSize = 14 * resources.displayMetrics.scaledDensity
        typeface = Typeface.create(Typeface.DEFAULT, 600, false)
    }
    private val level = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colors.level; strokeWidth = 2 * d; style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint()
    private val path = Path()

    init { contentDescription = "Battery level graph. Drag sideways to select a period." }

    /** With [emptyAt], the graph adds room on the right for a dotted line towards it. */
    fun show(line: Timeline, from: Long, to: Long, selection: LongRange?, emptyAt: Long?) {
        this.line = line
        this.from = from
        dataEnd = maxOf(to, from + 1)
        this.emptyAt = emptyAt
        this.to = if (emptyAt == null) dataEnd else minOf(emptyAt, dataEnd + (dataEnd - from) * 2 / 5)
        this.selection = selection
        snapPoints = line.plugChanges(from, dataEnd) + listOf(from, dataEnd)
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) =
        setMeasuredDimension(MeasureSpec.getSize(w), (axisText + 8 * d + (text.textSize - 11 * d).coerceAtLeast(0f)).toInt())

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        // Keep the system back gesture from stealing drags that start near the screen edge.
        systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
    }

    private fun x(t: Long) = left + (right - left) * ((t - from).toDouble() / (to - from)).toFloat()
    private fun y(level: Int) = bottom - (bottom - top) * level / 100f
    private fun time(x: Float) = from + ((to - from) * ((x - left) / (right - left)).coerceIn(0f, 1f).toDouble()).toLong().coerceAtMost(dataEnd)

    override fun onDraw(c: Canvas) {
        if (fineGrid) for (v in 10..90 step 10) c.drawLine(left, y(v), right, y(v), fine)
        legend(c, 12 * d, listOfNotNull(
            "Battery level" to colors.level, "Charging" to colors.charging,
            if (emptyAt != null) "Forecast" to null else null,
        ))
        legend(c, bottom + 30 * d, listOf("Screen on" to colors.level, "Screen off" to colors.idle))
        for (v in 0..100 step 25) {
            c.drawLine(left, y(v), right, y(v), grid)
            c.drawText("$v%", 0f, y(v) + text.textSize / 3, text)
        }
        c.drawText("Charging", 0f, chargeLane + laneHeight, text)

        selection?.let {
            fill.color = colors.selection
            c.drawRect(x(it.first), barTop, x(it.last), chargeLane + laneHeight, fill)
        }
        drawData(c)
        drawBars(c)
        drawForecast(c)
        selection?.let {
            fill.color = colors.primary
            for (t in listOf(it.first, it.last)) {
                c.drawRect(x(t) - d, barTop, x(t) + d, chargeLane + laneHeight, fill)
                c.drawCircle(x(t), barTop, 5 * d, fill)
            }
            drawLevels(c, it)
        }
        drawTimes(c)
    }

    /** A row of colour keys with names. A null colour is the dotted forecast. */
    private fun legend(c: Canvas, baseline: Float, items: List<Pair<String, Int?>>) {
        var lx = 0f
        val middle = baseline - text.textSize * 0.35f
        for ((name, color) in items) {
            if (color == null) {
                path.reset()
                path.moveTo(lx, middle)
                path.lineTo(lx + 14 * d, middle)
                c.drawPath(path, forecast)
                lx += 20 * d
            } else {
                fill.color = color
                c.drawRoundRect(lx, middle - 5 * d, lx + 10 * d, middle + 5 * d, 2 * d, 2 * d, fill)
                lx += 16 * d
            }
            c.drawText(name, lx, baseline, text)
            lx += text.measureText(name) + 16 * d
        }
    }

    /** Battery level beside the top of each bar: to its right, or wherever there is room. */
    private fun drawLevels(c: Canvas, s: LongRange) {
        val gap = 9 * d
        val y = barTop + edgeText.textSize * 0.6f
        val a = line.levelAt(s.first)?.let { "$it%" }
        val b = line.levelAt(s.last)?.let { "$it%" }
        val aw = a?.let(edgeText::measureText) ?: 0f
        val bw = b?.let(edgeText::measureText) ?: 0f
        val ax = x(s.first)
        val bx = x(s.last)
        val bOutside = bx + gap + bw <= width
        val needed = aw + 2 * gap + if (bOutside) 0f else bw + gap
        val aInside = bx - ax >= needed
        if (a != null) c.drawText(a, if (aInside) ax + gap else (ax - gap - aw).coerceAtLeast(0f), y, edgeText)
        if (b != null) c.drawText(b, if (bOutside) bx + gap else bx - gap - bw, y, edgeText)
    }

    private fun drawData(c: Canvas) {
        val states = line.states
        if (states.isEmpty()) return
        path.reset()
        var drawing = false
        var charging = false
        var estimated = false
        fun finishLine() {
            level.color = if (charging) colors.charging else colors.level
            level.pathEffect = if (estimated) dashes else null
            level.strokeWidth = (if (charging) 3.5f else 2f) * d
            c.drawPath(path, level)
            path.reset()
            drawing = false
        }
        for (i in line.indexAt(from).coerceAtLeast(0) until states.size) {
            val s = states[i]
            if (s.t >= dataEnd) break
            val a = maxOf(s.t, from)
            val b = minOf(line.endOf(i), dataEnd)
            if (!s.known) {
                finishLine()
                fill.color = colors.grid
                if (!s.off) {
                    c.drawRect(x(a), top, x(b), bottom, fill)
                    val w = text.measureText("No data")
                    if (x(b) - x(a) > w + 8 * d) c.drawText("No data", (x(a) + x(b) - w) / 2, (top + bottom) / 2, text)
                }
                continue
            }
            if (drawing && (s.plugged != charging || s.estimated != estimated)) {
                path.lineTo(x(a), y(s.level))
                finishLine()
            }
            if (!drawing) path.moveTo(x(a), y(s.level)) else if (states[i - 1].level != s.level) path.lineTo(x(a), y(s.level))
            charging = s.plugged
            estimated = s.estimated
            drawing = true
            if (i == states.size - 1 || !states[i + 1].known || line.endOf(i) >= dataEnd) path.lineTo(x(b), y(s.level))
            if (s.plugged) lane(c, a, b, chargeLane, colors.charging)
        }
        finishLine()
    }

    /** Each bar is one slice of time: screen on at the bottom, screen off on top, nothing for charging. */
    private fun drawBars(c: Canvas) {
        val step = BAR_MINUTES.firstOrNull { (dataEnd - from) / (it * 60_000.0) <= MAX_BARS } ?: BAR_MINUTES.last()
        val full = step * 60_000L
        val name = if (step < 120) "${step}m" else "${step / 60}h"
        c.drawLine(left, barsTop, right, barsTop, grid)
        c.drawLine(left, barsBottom, right, barsBottom, grid)
        c.drawText(name, 0f, barsTop + text.textSize / 3, text)
        c.drawText("0", 0f, barsBottom + text.textSize / 3, text)

        fun height(ms: Long) = (barsBottom - barsTop) * minOf(ms, full) / full
        for ((start, end) in marks(step, from - full, to).zipWithNext()) {
            val a = maxOf(start, from)
            val b = minOf(end, dataEnd)
            if (b <= a) continue
            val s = line.stats(a, b)
            val slot = x(end) - x(start)
            val w = (slot * 0.64f).coerceIn(d, 22 * d)
            val middle = (x(start) + x(end)) / 2
            val l = maxOf(middle - w / 2, left)
            val r = minOf(middle + w / 2, right)
            if (r <= l) continue
            val on = barsBottom - height(s.sot)
            fill.color = colors.level
            if (s.sot > 0) c.drawRect(l, on, r, barsBottom, fill)
            val idle = height(s.idle) - if (s.sot > 0) d else 0f // a hairline keeps the two apart
            fill.color = colors.idle
            if (idle > 0) c.drawRect(l, on - height(s.idle), r, on - height(s.idle) + idle, fill)
        }
    }

    private fun drawForecast(c: Canvas) {
        val empty = emptyAt ?: return
        val now = line.levelAt(dataEnd) ?: return
        c.save()
        c.clipRect(left, top, right, bottom + d)
        path.reset()
        path.moveTo(x(dataEnd), y(now))
        path.lineTo(x(empty), y(0))
        c.drawPath(path, forecast)
        c.restore()
        path.reset()
    }

    /** Clock times every [minutes], counted from midnight, covering [a] to [b] with one past the end. */
    private fun marks(minutes: Int, a: Long, b: Long): List<Long> {
        val midnight = Instant.ofEpochMilli(a).atZone(ZoneId.systemDefault()).truncatedTo(ChronoUnit.DAYS)
        val out = ArrayList<Long>()
        var i = 0L
        while (true) {
            val m = minutes * i++
            // Whole days go through the calendar so marks stay on midnight across clock changes.
            val at = midnight.plusDays(m / 1440).plusMinutes(m % 1440).toInstant().toEpochMilli()
            if (at >= a) out.add(at)
            if (at > b) return out
        }
    }

    private fun lane(c: Canvas, a: Long, b: Long, y: Float, color: Int) {
        fill.color = color
        c.drawRect(x(a), y, maxOf(x(b), x(a) + 1), y + laneHeight, fill)
    }

    private fun drawTimes(c: Canvas) {
        val length = (to - from) / 60_000.0
        val most = ((right - left) / (52 * d)).coerceAtLeast(2f)
        val step = TICK_MINUTES.firstOrNull { length / it <= most } ?: TICK_MINUTES.last()
        val format = when {
            step >= 1440 -> "EEE d"
            step < 60 -> if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
            else -> if (DateFormat.is24HourFormat(context)) "HH:mm" else "h a"
        }
        for (at in marks(step, from, to)) {
            if (at > to) break
            val label = DateFormat.format(format, Date(at)).toString()
            val w = text.measureText(label)
            val lx = x(at) - w / 2
            if (lx < left - 8 * d || lx + w > width) continue
            c.drawText(label, lx, axisText, text)
        }
    }

    private var downX = 0f
    private var downY = 0f
    private var anchor = 0L
    private var dragging = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                dragging = false
                // Grabbing an edge of the selection moves that edge; anywhere else starts a new one.
                val s = selection
                val grab = 20 * d
                anchor = when {
                    s != null && abs(x(s.last) - e.x) < grab -> s.first
                    s != null && abs(x(s.first) - e.x) < grab -> s.last
                    else -> time(e.x)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.x - downX) > slop && abs(e.x - downX) > abs(e.y - downY)) {
                    dragging = true
                    parent.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) {
                    select(snapped(anchor), snapped(time(e.x)))
                }
            }
            MotionEvent.ACTION_UP -> if (!dragging) setSelection(null)
        }
        return true
    }

    private fun snapped(t: Long): Long {
        if (!snap) return t
        val reach = ((to - from) * (16 * d / (right - left)).toDouble()).toLong()
        val offset = ZoneId.systemDefault().rules.getOffset(Instant.ofEpochMilli(t)).totalSeconds * 1000L
        return Snap.to(t, snapPoints, reach, offset).coerceIn(from, dataEnd)
    }

    /** Applies a change of [snap] to the current selection. */
    fun resnap() = selection?.let { select(snapped(it.first), snapped(it.last)) }

    private fun select(a: Long, b: Long) {
        if (a == b) return // both edges snapped to the same point: wait until there is a period
        val range = minOf(a, b)..maxOf(a, b)
        if (snap && range != selection) performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
        setSelection(range)
    }

    private fun setSelection(range: LongRange?) {
        if (range == selection) return
        selection = range
        invalidate()
        onSelect?.invoke(range)
    }

    private companion object {
        const val LABEL_DP = 56
        const val MAX_BARS = 28
        val BAR_MINUTES = listOf(5, 15, 60, 180, 360, 1440)
        val TICK_MINUTES = listOf(5, 15, 30, 60, 120, 180, 240, 360, 720, 1440, 2880, 10080)
    }
}

class Colors(dark: Boolean) {
    private fun hex(s: String) = android.graphics.Color.parseColor(s)
    val page = hex(if (dark) "#101010" else "#F4F4F3")
    val card = hex(if (dark) "#191919" else "#FFFFFF")
    val primary = hex(if (dark) "#EFEFEF" else "#191919")
    val secondary = hex(if (dark) "#A3A3A3" else "#5F5F5F")
    val grid = hex(if (dark) "#303030" else "#E4E4E4")
    val level = hex(if (dark) "#338CED" else "#257DE0")
    val idle = hex(if (dark) "#4A5A70" else "#B9CCE3")
    val charging = hex(if (dark) "#0AAC23" else "#008A17")
    val selection = hex(if (dark) "#33338CED" else "#26257DE0")
}
