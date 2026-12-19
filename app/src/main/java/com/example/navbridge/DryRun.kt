package com.example.navbridge

import android.content.Context
import android.os.Handler
import android.os.Looper

// Unverified synthetic samples exercise alternate field positions.
internal val replaySamples = listOf(
    listOf("1.2 km", "Turn left onto Oak Road", "5 min"),
    listOf("Turn left onto Oak Road", "200 m"),
    listOf("50 m", "Turn left onto Oak Road"),
    listOf("Slight right", "500 ft"),
    listOf("Keep left at the fork", "0.5 mi"),
    listOf("At the roundabout take the 2nd exit", "100 yd"),
    listOf("Make a U-turn", "50 m"),
    listOf("In 1,2 km, continue straight onto Canal Path"),
    listOf("Slight left", "30 m"),
    listOf("Keep right at the fork", "40 m"),
    listOf("Sharp left", "50 m"),
    listOf("Sharp right", "60 m"),
    listOf("Turn right onto Mill Road", "100 m"),
    listOf("Arrive at destination")
)

internal object DryRun {
    private val handler = Handler(Looper.getMainLooper())
    private var next: Runnable? = null
    val running get() = next != null
    var status = ""
        private set

    fun start(context: Context) {
        if (running) return
        val app = context.applicationContext
        val engine = CueEngine()
        var index = 0
        next = object : Runnable {
            override fun run() {
                val result = engine.deliver(app, NavigationParser.parse(replaySamples[index]), CueSettings(), replay = true)
                index++
                if (result != CueNotifier.Result.SENT) {
                    finish("Replay stopped at sample $index (${result?.name?.lowercase() ?: "no cue"}).")
                } else if (index == replaySamples.size) {
                    finish("Replay complete · $index cues sent.")
                } else {
                    status = "Replay · $index of ${replaySamples.size} sent"
                    DebugState.onChange?.invoke()
                    handler.postDelayed(this, 5_000L)
                }
            }
        }
        status = "Starting replay with default settings…"
        DebugState.onChange?.invoke()
        handler.postDelayed(checkNotNull(next), CueNotifier.startupDelayMs())
    }

    fun stop() = finish("Replay stopped.")

    private fun finish(message: String) {
        next?.let(handler::removeCallbacks)
        next = null
        status = message
        DebugState.onChange?.invoke()
    }
}
