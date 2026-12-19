package com.example.navbridge

import java.text.BreakIterator
import java.util.Locale

internal data class Cue(val title: String, val body: String) {
    companion object {
        fun format(instruction: Instruction, style: CueStyle): Cue {
            val body = listOfNotNull(instruction.metres?.let { "$it m" }, instruction.detail.ifEmpty { null })
                .joinToString(" · ")
            return Cue(fit(style.title(instruction.maneuver), 16), fit(body, 40))
        }

        fun fit(text: String, limit: Int): String {
            if (text.length <= limit) return text
            val boundary = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(text) }
            return text.substring(0, boundary.preceding(limit)).trimEnd() + "…"
        }
    }
}
