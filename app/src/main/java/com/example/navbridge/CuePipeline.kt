package com.example.navbridge

import android.content.Context
import android.os.SystemClock

internal fun CueEngine.deliver(
    context: Context, step: Instruction?, settings: CueSettings, replay: Boolean = false
): CueNotifier.Result? {
    var result: CueNotifier.Result? = null
    accept(step, SystemClock.elapsedRealtime(), settings) { cue, reason ->
        result = CueNotifier.post(context, cue, if (replay) "replay · $reason" else reason)
        result == CueNotifier.Result.SENT
    }
    return result
}
