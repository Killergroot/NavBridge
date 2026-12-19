package com.example.navbridge

import android.app.AlertDialog
import android.content.Context
import android.os.SystemClock
import android.widget.CheckBox
import java.util.concurrent.Executor

internal object InfoRuntime : AppFeatures {
    private val deck = TailDeck()
    private var enabled = true
    private var nextUpdate = 0L
    private var initialized = false

    override fun init(context: Context) {
        if (initialized) return
        initialized = true
        val p = context.getSharedPreferences("ride_extras", Context.MODE_PRIVATE)
        enabled = p.getStringSet("providers", null)?.contains("VIBE") ?: true
        p.edit().clear().putStringSet("providers", if (enabled) setOf("VIBE") else emptySet()).apply()
        refresh()
    }

    private fun refresh() {
        val now = SystemClock.elapsedRealtime()
        if (!enabled || now < nextUpdate) return
        val context = InfoContext(null, now, System.currentTimeMillis())
        nextUpdate = now + 60_000
        deck.prepare(LineProvider(InfoId.VIBE, true, Vibe::lines), context, Executor { it.run() }) {
            deck.publish(InfoId.VIBE, TailBatch(it, nextUpdate))
        }
    }

    override fun withTail(context: Context, infoOnly: Boolean, send: (String?) -> Boolean): Boolean {
        init(context)
        if (infoOnly) return false
        refresh()
        return deck.dispatch(SystemClock.elapsedRealtime(), false) { send(it?.line) }
    }

    override fun showSettings(activity: MainActivity) {
        val vibe = CheckBox(activity).apply { text = "Vibe"; isChecked = enabled }
        activity.protect(AlertDialog.Builder(activity).setTitle("Info tail settings").setView(vibe)
            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                enabled = vibe.isChecked
                activity.getSharedPreferences("ride_extras", Context.MODE_PRIVATE).edit()
                    .putStringSet("providers", if (enabled) setOf("VIBE") else emptySet()).apply()
                deck.clear()
                nextUpdate = 0
                refresh()
            }.show())
    }
}
