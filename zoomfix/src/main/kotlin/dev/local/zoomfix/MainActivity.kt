package dev.local.zoomfix

import android.app.Activity
import android.os.Bundle
import android.text.format.DateUtils
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var toggle: Switch
    private lateinit var status: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val pad = (24 * resources.displayMetrics.density).toInt()
        toggle = Switch(this).apply {
            text = "Keep the four-finger zoom-out"
            textSize = 18f
            isChecked = ZoomFix.enabled(this@MainActivity)
            setOnCheckedChangeListener { _, on ->
                ZoomFix.setEnabled(this@MainActivity, on)
                showStatus()
            }
        }
        status = TextView(this).apply {
            textSize = 15f
            setPadding(0, pad, 0, 0)
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(toggle, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        })
    }

    override fun onResume() {
        super.onResume()
        ZoomFix.start(this)
        showStatus()
    }

    private fun showStatus() {
        val p = ZoomFix.prefs(this)
        val fixes = p.getInt("fixes", 0)
        status.text = when {
            !ZoomFix.permitted(this) ->
                "Missing permission. With the phone plugged in, run:\n\n" +
                    "adb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS"
            !ZoomFix.enabled(this) -> "Off. A four-finger pinch makes floating windows."
            !ZoomFix.zoomOutOn(this) -> "The setting did not take. Close and reopen this app."
            else -> "On. A four-finger pinch in a split zooms out.\n\n" +
                (if (fixes == 0) "Not reset yet."
                else "Put back $fixes ${if (fixes == 1) "time" else "times"}, last " +
                    "${DateUtils.getRelativeTimeSpanString(p.getLong("last", 0))}.") +
                "\n\nA split that was already open may need to be closed and reopened."
        }
    }
}
