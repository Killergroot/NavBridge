package com.example.navbridge

import android.content.Context

internal enum class CueStyle(val label: String) {
    ARROW_WORD("Arrow plus word"), WORD("Word only"), ARROW("Arrow only");

    fun title(maneuver: Maneuver) = when (this) {
        ARROW_WORD -> "${maneuver.arrow} ${maneuver.word}"
        WORD -> maneuver.word
        ARROW -> maneuver.arrow
    }
}

internal data class CueSettings(
    val thresholds: List<Int> = listOf(200, 50),
    val gapSeconds: Int = 4,
    val style: CueStyle = CueStyle.ARROW_WORD,
    val cueOnNew: Boolean = true
) {
    fun save(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("thresholds", thresholds.joinToString(","))
            .putInt("gapSeconds", gapSeconds)
            .putString("style", style.name)
            .putBoolean("cueOnNew", cueOnNew)
            .apply()
    }

    companion object {
        private const val PREFS = "cue_settings"

        fun parseThresholds(raw: String): List<Int>? {
            val values = raw.split(',').map {
                it.trim().toIntOrNull()?.takeIf { n -> n > 0 } ?: return null
            }
            return values.distinct().sortedDescending()
        }

        fun read(context: Context): CueSettings {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val defaults = CueSettings()
            return CueSettings(
                prefs.getString("thresholds", null)?.let(::parseThresholds) ?: defaults.thresholds,
                prefs.getInt("gapSeconds", defaults.gapSeconds).coerceAtLeast(0),
                CueStyle.entries.find { it.name == prefs.getString("style", null) } ?: defaults.style,
                prefs.getBoolean("cueOnNew", defaults.cueOnNew)
            )
        }
    }
}
