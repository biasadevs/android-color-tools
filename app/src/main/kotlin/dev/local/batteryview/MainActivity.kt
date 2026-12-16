package dev.local.batteryview

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR
private const val TOP_APPS = 8
private const val FIRST_ROWS = 14

class MainActivity : Activity() {
    private class App(val name: String, val icon: Drawable?)
    private class Span(val start: Long, val end: Long, val title: String)

    private val worker = Executors.newSingleThreadExecutor()
    private val apps = HashMap<String, App>()
    private val settings by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private lateinit var colors: Colors
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var graph: GraphView
    private lateinit var selectionBox: LinearLayout
    private lateinit var appsBox: LinearLayout

    private var line = Timeline(emptyList(), 0)
    private var sessions = listOf<AppSession>()
    private var error: String? = null
    private var updated: Long? = null
    private var refreshing = false

    /** The graph shows either the last [hours] hours, or the fixed [span] the user tapped. */
    private var hours = 24L
    private var span: Span? = null
    private var selection: LongRange? = null
    private var allDays = false
    private var allCycles = false

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        colors = Colors(resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
        saved?.let {
            hours = it.getLong("hours", 24)
            it.getString("title")?.let { title -> span = Span(it.getLong("a"), it.getLong("b"), title) }
            if (it.containsKey("sa")) selection = it.getLong("sa")..it.getLong("sb")
        }
        content = column()
        scroll = ScrollView(this).apply {
            setBackgroundColor(colors.page)
            addView(content)
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left + dp(16), bars.top + dp(16), bars.right + dp(16), bars.bottom + dp(16))
                insets
            }
        }
        setContentView(scroll)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putLong("hours", hours)
        span?.let { out.putLong("a", it.start); out.putLong("b", it.end); out.putString("title", it.title) }
        selection?.let { out.putLong("sa", it.first); out.putLong("sb", it.last) }
    }

    override fun onResume() {
        super.onResume()
        if (!Sync.hasPermissions(this)) return renderSetup()
        SyncJob.schedule(this)
        load(sync = false)
        refresh()
    }

    private fun refresh() {
        if (refreshing) return
        refreshing = true
        load(sync = true)
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    private fun load(sync: Boolean) = worker.execute {
        var failure: String? = null
        if (sync) try {
            Sync.run(this)
        } catch (e: Exception) {
            Log.w("BatteryView", "Sync failed", e)
            failure = e.message ?: e.toString()
        }
        val fresh = Store.get(this).timeline()
        val (a, b) = window(fresh)
        val found = Store.get(this).sessions(a, b)
        fresh.apps(found, a, b).forEach { app(it.first) }
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            line = fresh
            sessions = found
            if (sync) {
                error = failure
                refreshing = false
                if (failure == null) updated = System.currentTimeMillis()
            }
            if (fresh.states.isNotEmpty() || sync) render()
        }
    }

    private fun window(t: Timeline): Pair<Long, Long> =
        span?.let { it.start to it.end } ?: t.last(hours * HOUR)

    private fun app(pkg: String): App = synchronized(apps) {
        apps.getOrPut(pkg) {
            try {
                val info = packageManager.getApplicationInfo(pkg, 0)
                App(packageManager.getApplicationLabel(info).toString(), packageManager.getApplicationIcon(info))
            } catch (_: Exception) {
                App(pkg, null)
            }
        }
    }

    // ---- Screens ----

    private fun renderSetup() {
        content.removeAllViews()
        content.addView(label("One-time setup", 24f, bold = true))
        content.addView(label("This app needs three permissions that can only be granted from a computer. Connect the phone with USB debugging on, then run:", 15f, colors.secondary).pad(top = 8))
        val commands = Sync.PERMISSIONS.joinToString("\n\n") { "adb shell pm grant $packageName $it" }
        content.addView(card().apply {
            addView(label(commands, 13f).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) })
        })
        content.addView(label("If ColorOS refuses, turn on \"Disable system optimization\" in Developer options first. Then reopen this app.", 15f, colors.secondary).pad(top = 12))
    }

    private fun render() {
        val y = scroll.scrollY
        content.removeAllViews()
        content.addView(row().apply {
            addView(label("Battery use", 24f, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(label("Refresh", 15f, colors.level, bold = true).apply {
                gravity = Gravity.CENTER
                minHeight = dp(48)
                setPadding(dp(16), 0, dp(4), 0)
                setOnClickListener { if (!refreshing) { text = "Refreshing…"; refresh() } }
            })
        })
        updated?.let { content.addView(label("Updated ${clock(it)}", 14f, colors.secondary)) }
        content.addView(label("Time on battery only. Charging is left out.", 14f, colors.secondary))
        error?.let { content.addView(card().apply {
            addView(label("Couldn't read new battery data", 15f, bold = true))
            addView(label("Showing what was saved earlier. $it", 14f, colors.secondary))
        }) }
        if (line.states.isEmpty()) return

        // The inner screen has room for two columns.
        val wide = resources.configuration.screenWidthDp >= 600
        val first = column()
        val second = column()
        if (wide) content.addView(row().apply {
            gravity = Gravity.TOP
            addView(first, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(16) })
            addView(second, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }) else {
            content.addView(first)
            content.addView(second)
        }
        addTotals(first)
        addGraph(first)
        addDays(second)
        addCycles(second)
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun addTotals(to: LinearLayout) {
        fun tile(title: String, from: Long?, empty: String, size: Float) = card().apply {
            addView(label(title, 14f, colors.secondary))
            if (from == null) {
                addView(label("–", 26f, bold = true))
                addView(label(empty, 13f, colors.secondary))
            } else {
                val s = line.stats(from, line.end)
                addView(keyed("Screen on", colors.level).pad(top = 10))
                addView(label(duration(s.sot), size, bold = true))
                addView(keyed("Screen off", colors.idle).pad(top = 8))
                addView(label(duration(s.idle), size, bold = true))
                addView(label("${s.drain}% battery used", 13f, colors.secondary).pad(top = 8))
                val note = if (from < line.start) "No data before ${DateUtils.formatDateTime(context, line.start, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL or DateUtils.FORMAT_SHOW_TIME)}" else missing(s)
                note?.let { addView(label(it, 13f, colors.secondary)) }
                if (line.end > from) setOnClickListener { show(Span(from, line.end, title)) }
            }
        }
        to.addView(tile("Since last full charge", line.lastFullCharge(), "Appears after the next charge to 100%", 30f))
        to.addView(row().apply {
            isBaselineAligned = false
            val gap = dp(12)
            addView(tile("Since last unplug", line.lastUnplug(), "No unplug recorded yet", 26f), LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { marginEnd = gap })
            addView(tile("Last 24 hours", line.end - DAY, "", 26f), LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
        addPace(to)
    }

    private fun addPace(to: LinearLayout) {
        val last = line.states.last()
        if (last.known && last.plugged) return
        to.addView(card().apply {
            addView(label("On pace for", 14f, colors.secondary))
            val pace = line.pace()
            if (pace == null) {
                addView(label("–", 26f, bold = true))
                addView(label("Appears once 10% of the battery has been used", 13f, colors.secondary))
                return@apply
            }
            addView(label(duration(pace.total), 32f, bold = true))
            addView(label("of screen time on this charge, with about ${duration(pace.left)} to go", 13f, colors.secondary))
            val basis = if (pace.fromThisCharge) "if you keep using it like this" else "going by the last few days"
            val at = DateUtils.formatDateTime(context, pace.emptyAt, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL or DateUtils.FORMAT_SHOW_TIME)
            addView(label("Empty around $at $basis", 13f, colors.secondary))
        })
    }

    private fun addGraph(to: LinearLayout) = to.addView(card().apply {
        addView(row().apply {
            for ((h, name) in listOf(24L to "24 hours", 72L to "3 days", 168L to "7 days")) addView(
                label(name, 14f, if (span == null && hours == h) colors.primary else colors.secondary, bold = span == null && hours == h).apply {
                    gravity = Gravity.CENTER
                    minHeight = dp(44)
                    if (span == null && hours == h) background = rounded(colors.grid, 22)
                    setOnClickListener { hours = h; show(null) }
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            )
        })
        val (a, b) = window(line)
        selection = selection?.takeIf { it.last > a && it.first < b }
        graph = GraphView(this@MainActivity, colors)
        graph.show(line, a, b, selection, if (b == line.end) line.pace()?.emptyAt else null)
        graph.snap = settings.getBoolean("snap", true)
        graph.fineGrid = settings.getBoolean("fine_grid", false)
        graph.onSelect = { selection = it; renderSelection() }
        addView(graph, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
        if (span == null && line.end - line.start < hours * HOUR) addView(
            label("Only ${duration(line.end - line.start)} recorded so far, so this shows all of it.", 13f, colors.secondary).pad(top = 8)
        )
        selectionBox = column()
        addView(selectionBox)
        addView(toggle("Snap to hours and charging", graph.snap) { on ->
            settings.edit().putBoolean("snap", on).apply()
            graph.snap = on
            graph.resnap()
        })
        addView(toggle("Extra lines every 10%", graph.fineGrid) { on ->
            settings.edit().putBoolean("fine_grid", on).apply()
            graph.fineGrid = on
        })
        appsBox = column()
        addView(appsBox)
        renderSelection()
    })

    private fun renderSelection() = selectionBox.run {
        removeAllViews()
        appsBox.removeAllViews()
        val (wa, wb) = window(line)
        val a = selection?.first ?: wa
        val b = selection?.last ?: wb
        val s = line.stats(a, b)
        val name = if (selection == null) span?.title else null
        addView(label(name ?: range(a, b), 15f, bold = true).pad(top = 12))
        addView(label(if (selection == null) "Drag across the graph to pick a period" else "${duration(b - a)} selected. Tap the graph to clear.", 13f, colors.secondary))
        addView(row().apply {
            gravity = Gravity.TOP
            fun figure(name: String, color: Int, ms: Long, used: Int?) = addView(column().apply {
                addView(keyed(name, color))
                addView(label(duration(ms), 24f, bold = true))
                if (used != null) addView(label("$used% used" + if (ms >= HOUR / 2) ", ${perHour(used, ms)} an hour" else "", 13f, colors.secondary))
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            figure("Screen on", colors.level, s.sot, s.screenDrain)
            figure("Screen off", colors.idle, s.idle, s.idleDrain)
        }.pad(top = 12))
        addView(label("${s.drain}% used in ${duration(s.onBattery)} on battery", 13f, colors.secondary).pad(top = 8))
        missing(s)?.let { addView(label(it, 13f, colors.secondary).pad(top = 8)) }

        val top = line.apps(sessions, a, b)
        if (top.isEmpty()) return@run
        appsBox.addView(label("Top apps", 15f, bold = true).pad(top = 16))
        val most = top.first().second
        for ((pkg, ms) in top.take(TOP_APPS)) appsBox.addView(appRow(app(pkg), ms, most))
    }

    private fun appRow(app: App, ms: Long, most: Long) = row().apply {
        addView(ImageView(context).apply { setImageDrawable(app.icon) }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(12) })
        addView(column().apply {
            addView(row().apply {
                addView(label(app.name, 15f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(label(duration(ms), 15f))
            })
            addView(row().apply {
                addView(View(context).apply { background = rounded(colors.level, 2) }, LinearLayout.LayoutParams(0, dp(4), ms.toFloat()))
                addView(View(context), LinearLayout.LayoutParams(0, dp(4), (most - ms).toFloat()))
            }.pad(top = 4))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }.pad(top = 12)

    private fun addDays(to: LinearLayout) = to.addView(card().apply {
        addView(label("Past days", 17f, bold = true))
        addView(label("Screen on and screen off time each day", 13f, colors.secondary))
        val zone = ZoneId.systemDefault()
        val oldest = Instant.ofEpochMilli(line.start).atZone(zone).toLocalDate()
        val newest = Instant.ofEpochMilli(line.end).atZone(zone).toLocalDate()
        val days = generateSequence(newest) { it.minusDays(1) }.takeWhile { it >= oldest }.toList()
        for (day in if (allDays) days else days.take(FIRST_ROWS)) {
            val a = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val b = minOf(day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), line.end)
            val s = line.stats(a, b)
            val title = if (day == newest) "Today" else DateUtils.formatDateTime(context, a, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)
            val note = if (day == oldest) "Recording began ${clock(line.start)}" else missing(s)
            val charging = if (s.sotCharging >= 60_000) "Plus ${duration(s.sotCharging)} screen on while charging" else null
            addView(item(title, listOfNotNull("${s.drain}% battery used", charging, note).joinToString("\n"), "${duration(s.sot)} on", "${duration(s.idle)} off") { show(Span(maxOf(a, line.start), b, title)) })
        }
        if (!allDays && days.size > FIRST_ROWS) addView(more("Show all ${days.size} days") { allDays = true; render() })
    })

    private fun addCycles(to: LinearLayout) = to.addView(card().apply {
        addView(label("Charge cycles", 17f, bold = true))
        addView(label("Each stretch from unplugging to charging again", 13f, colors.secondary))
        val cycles = line.cycles()
        for (c in if (allCycles) cycles else cycles.take(FIRST_ROWS)) {
            val s = line.stats(c.start, c.end)
            val title = "${c.fromLevel}% to ${c.toLevel}%" + if (c.ongoing) " (now)" else ""
            addView(item(title, range(c.start, c.end), "${duration(s.sot)} on", "${duration(s.idle)} off") { show(Span(c.start, c.end, title)) })
        }
        if (cycles.isEmpty()) addView(label("None recorded yet", 14f, colors.secondary).pad(top = 12))
        if (!allCycles && cycles.size > FIRST_ROWS) addView(more("Show all ${cycles.size} cycles") { allCycles = true; render() })
    })

    /** Points the graph at [target], or back at the last [hours] hours when null. */
    private fun show(target: Span?) {
        span = target
        selection = null
        if (target != null) scroll.post { scroll.smoothScrollTo(0, graphTop()) }
        load(sync = false)
    }

    private fun graphTop(): Int {
        var y = -dp(60)
        var v: View = graph
        while (v !== content) { y += v.top; v = v.parent as View }
        return y
    }

    // ---- Small view helpers ----

    private fun item(title: String, note: String, value: String, valueNote: String, onClick: () -> Unit) = row().apply {
        minimumHeight = dp(56)
        addView(column().apply {
            addView(label(title, 15f))
            addView(label(note, 13f, colors.secondary))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(column().apply {
            addView(label(value, 15f, bold = true).apply { gravity = Gravity.END })
            addView(label(valueNote, 13f, colors.secondary).apply { gravity = Gravity.END })
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
        setOnClickListener { onClick() }
    }.pad(top = 8)

    /** A name with the colour it has on the graph. */
    private fun keyed(name: String, color: Int) = row().apply {
        addView(View(context).apply { background = rounded(color, 5) }, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(8) })
        addView(label(name, 14f, colors.secondary))
    }

    private fun toggle(name: String, on: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
        text = name
        textSize = 14f
        setTextColor(colors.primary)
        minHeight = dp(48)
        isChecked = on
        setOnCheckedChangeListener { _, checked -> onChange(checked) }
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    }

    private fun more(text: String, onClick: () -> Unit) = label(text, 14f, colors.level, bold = true).apply {
        gravity = Gravity.CENTER
        minHeight = dp(48)
        setOnClickListener { onClick() }
    }

    private fun label(s: String, size: Float, color: Int = colors.primary, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create(Typeface.DEFAULT, 600, false)
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

    private fun card() = column().apply {
        background = rounded(colors.card, 20)
        setPadding(dp(16), dp(16), dp(16), dp(16))
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) }
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun <T : View> T.pad(top: Int) = apply { setPadding(paddingLeft, dp(top), paddingRight, paddingBottom) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun duration(ms: Long): String {
        val m = (ms + 30_000) / 60_000
        return when {
            ms < 60_000 -> "${ms / 1000}s"
            m < 60 -> "${m}m"
            else -> "${m / 60}h ${m % 60}m"
        }
    }

    private fun perHour(percent: Int, ms: Long): String = String.format(Locale.getDefault(), "%.1f%%", percent * HOUR.toDouble() / ms)

    private fun clock(t: Long): String = DateFormat.getTimeFormat(this).format(Date(t))

    private fun range(a: Long, b: Long): String = DateUtils.formatDateRange(
        this, a, b, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL
    )

    private fun missing(s: Stats): String? {
        val filled = if (s.estimated < 60_000) null else
            "${duration(s.estimated)} of this is estimated (dashed on the graph)"
        if (s.missing < 60_000) return filled
        val extra = if (s.missingScreen >= 60_000) ", with about ${duration(s.missingScreen)} of screen time (may include charging)" else ""
        return listOfNotNull("${duration(s.missing)} not recorded$extra", filled).joinToString("\n")
    }
}
