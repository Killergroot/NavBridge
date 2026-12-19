package com.example.navbridge

// Maps can replace its notification ID during a ride. All live sessions share the same clock.
internal class CueInterval {
    var lastSentAt: Long? = null
}

internal class CueEngine(private val interval: CueInterval = CueInterval()) {
    private var current: String? = null
    private var lastMetres: Double? = null
    private var newInstruction = false
    private val announced = mutableSetOf<Int>()

    fun accept(step: Instruction?, now: Long, settings: CueSettings, post: (Cue, String) -> Boolean) {
        val previous = lastMetres
        val distance = step?.distanceMetres
        lastMetres = distance
        if (step == null) return
        val distanceJump = previous != null && distance != null && distance > previous + 30.0
        if (step.key != current || distanceJump) {
            current = step.key
            newInstruction = settings.cueOnNew
            announced.clear()
        }
        if (!settings.cueOnNew) newInstruction = false
        val metres = step.metres
        val reached = settings.thresholds.filter { metres != null && metres <= it && it !in announced }
        val reason = when {
            newInstruction -> "new instruction"
            reached.isNotEmpty() -> "threshold ${reached.min()} m"
            else -> return
        }
        if (interval.lastSentAt?.let { now - it < settings.gapSeconds * 1_000L } == true) return
        if (post(Cue.format(step, settings.style), reason)) {
            interval.lastSentAt = now
            newInstruction = false
            announced.addAll(reached)
        }
    }
}
