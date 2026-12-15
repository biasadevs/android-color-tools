package dev.local.batteryview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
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

/** Battery level over time, with lanes for screen-on and charging. Drag sideways to select a period. */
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

    private val d = resources.displayMetrics.density
    private val left get() = LABEL_DP * d
    private val right get() = width - 8 * d
    private val barTop = 10 * d
    private val top = barTop + 24 * d // headroom for the level labels, clear of the 100% line
    private val bottom = top + 170 * d
    private val screenLane = bottom + 14 * d
    private val chargeLane = screenLane + 18 * d
    private val laneHeight = 8 * d
    private val axisText = chargeLane + 30 * d

    private val grid = Paint().apply { color = colors.grid; strokeWidth = d }
    private val fine = Paint().apply { color = colors.grid; alpha = 150; strokeWidth = d / 2 }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.secondary; textSize = 11 * resources.displayMetrics.scaledDensity }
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

    fun show(line: Timeline, from: Long, to: Long, selection: LongRange?) {
        this.line = line
        this.from = from
        this.to = maxOf(to, from + 1)
        this.selection = selection
        snapPoints = line.plugChanges(from, this.to) + listOf(from, this.to)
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
    private fun time(x: Float) = from + ((to - from) * ((x - left) / (right - left)).coerceIn(0f, 1f).toDouble()).toLong()

    override fun onDraw(c: Canvas) {
        if (fineGrid) for (v in 10..90 step 10) c.drawLine(left, y(v), right, y(v), fine)
        for (v in 0..100 step 25) {
            c.drawLine(left, y(v), right, y(v), grid)
            c.drawText("$v%", 0f, y(v) + text.textSize / 3, text)
        }
        c.drawText("Screen", 0f, screenLane + laneHeight, text)
        c.drawText("Charging", 0f, chargeLane + laneHeight, text)

        selection?.let {
            fill.color = colors.selection
            c.drawRect(x(it.first), barTop, x(it.last), chargeLane + laneHeight, fill)
        }
        drawData(c)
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
        fun finishLine() {
            level.color = if (charging) colors.charging else colors.level
            level.strokeWidth = (if (charging) 3.5f else 2f) * d
            c.drawPath(path, level)
            path.reset()
            drawing = false
        }
        for (i in line.indexAt(from).coerceAtLeast(0) until states.size) {
            val s = states[i]
            if (s.t >= to) break
            val a = maxOf(s.t, from)
            val b = minOf(line.endOf(i), to)
            if (!s.known) {
                finishLine()
                fill.color = colors.grid
                if (!s.off) c.drawRect(x(a), top, x(b), bottom, fill)
                continue
            }
            if (drawing && s.plugged != charging) {
                path.lineTo(x(a), y(s.level))
                finishLine()
            }
            if (!drawing) path.moveTo(x(a), y(s.level)) else if (states[i - 1].level != s.level) path.lineTo(x(a), y(s.level))
            charging = s.plugged
            drawing = true
            if (i == states.size - 1 || !states[i + 1].known || line.endOf(i) >= to) path.lineTo(x(b), y(s.level))
            if (s.screen) lane(c, a, b, screenLane, colors.screen)
            if (s.plugged) lane(c, a, b, chargeLane, colors.charging)
        }
        finishLine()
    }

    private fun lane(c: Canvas, a: Long, b: Long, y: Float, color: Int) {
        fill.color = color
        c.drawRect(x(a), y, maxOf(x(b), x(a) + 1), y + laneHeight, fill)
    }

    private fun drawTimes(c: Canvas) {
        val hours = (to - from) / 3_600_000.0
        val most = ((right - left) / (52 * d)).coerceAtLeast(2f)
        val step = STEPS.firstOrNull { hours / it <= most } ?: STEPS.last()
        val zone = ZoneId.systemDefault()
        val midnight = Instant.ofEpochMilli(from).atZone(zone).truncatedTo(ChronoUnit.DAYS)
        val format = when {
            step >= 24 -> "EEE d"
            step < 1 -> if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
            else -> if (DateFormat.is24HourFormat(context)) "HH:mm" else "h a"
        }
        var i = 0
        while (true) {
            val minutes = (step * 60 * i++).toLong()
            // Whole days go through the calendar so labels stay on midnight across clock changes.
            val at = midnight.plusDays(minutes / 1440).plusMinutes(minutes % 1440).toInstant().toEpochMilli()
            if (at > to) break
            if (at < from) continue
            val label = DateFormat.format(format, Date(at)).toString()
            val w = text.measureText(label)
            val lx = x(at) - w / 2
            if (lx < left - 8 * d || lx + w > width) continue
            c.drawLine(x(at), bottom, x(at), bottom + 4 * d, grid)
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
        return Snap.to(t, snapPoints, reach, offset).coerceIn(from, to)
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
        val STEPS = listOf(0.25, 0.5, 1.0, 2.0, 3.0, 4.0, 6.0, 12.0, 24.0, 48.0, 168.0)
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
    val screen = hex(if (dark) "#B8B8B8" else "#5F5F5F")
    val charging = hex(if (dark) "#0AAC23" else "#008A17")
    val selection = hex(if (dark) "#33338CED" else "#26257DE0")
}
