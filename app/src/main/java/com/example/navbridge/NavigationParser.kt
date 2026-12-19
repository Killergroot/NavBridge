package com.example.navbridge

import java.util.Locale
import kotlin.math.roundToInt

internal enum class Maneuver(val arrow: String, val word: String) {
    LEFT("←", "Left"), RIGHT("→", "Right"), SLIGHT_LEFT("↖", "Slight left"),
    SLIGHT_RIGHT("↗", "Slight right"), KEEP_LEFT("↖", "Keep left"), KEEP_RIGHT("↗", "Keep right"),
    SHARP_LEFT("↰", "Sharp left"), SHARP_RIGHT("↱", "Sharp right"), STRAIGHT("↑", "Straight"),
    ROUNDABOUT("⟳", "Roundabout"), U_TURN("↶", "U-turn"), ARRIVE("⚑", "Arrive")
}

internal data class Instruction(
    val maneuver: Maneuver,
    val street: String,
    val distanceMetres: Double?,
    val exitNumber: String? = null,
    val key: String = maneuver.name
) {
    val metres get() = distanceMetres?.roundToInt()
    val detail get() = listOfNotNull(exitNumber?.let { "Exit $it" }, street.ifEmpty { null }).joinToString(" · ")
}

internal object NavigationParser {
    // Each language can contribute anchored maneuver phrases here.
    private val phrases = mapOf(
        Maneuver.SLIGHT_LEFT to """(?:turn\s+slightly\s+left|(?:turn\s+)?slight\s+left)""",
        Maneuver.SLIGHT_RIGHT to """(?:turn\s+slightly\s+right|(?:turn\s+)?slight\s+right)""",
        Maneuver.KEEP_LEFT to """keep\s+left(?:\s+at\s+the\s+fork)?""",
        Maneuver.KEEP_RIGHT to """keep\s+right(?:\s+at\s+the\s+fork)?""",
        Maneuver.SHARP_LEFT to """(?:turn\s+)?sharp\s+left""",
        Maneuver.SHARP_RIGHT to """(?:turn\s+)?sharp\s+right""",
        Maneuver.LEFT to """turn\s+left""",
        Maneuver.RIGHT to """turn\s+right""",
        Maneuver.ROUNDABOUT to """(?:at\s+the\s+)?roundabout""",
        Maneuver.U_TURN to """(?:make\s+a\s+)?u[-‐‑– ]turn""",
        Maneuver.ARRIVE to """(?:arrive(?:d)?\s+at\s+(?:(?:your|the)\s+)?destination)""",
        Maneuver.STRAIGHT to """(?:continue|go)\s+straight"""
    ).mapValues { (_, phrase) -> Regex("""^(?:$phrase)\b""", RegexOption.IGNORE_CASE) }

    private const val DISTANCE = """(\d+(?:[.,]\d+)?)\s*(km|m|ft|mi|yd)\b"""
    private val standalone = Regex("""^(?:in\s+)?$DISTANCE$""", RegexOption.IGNORE_CASE)
    private val prefix = Regex("""^(?:in\s+)?$DISTANCE[\s,:·–—-]+""", RegexOption.IGNORE_CASE)
    private val suffix = Regex("""(?:[,\s]+in\s+)$DISTANCE$""", RegexOption.IGNORE_CASE)
    private val streetPrefix = Regex("""^(?:onto|on)\s+""", RegexOption.IGNORE_CASE)
    private val exit = Regex("""^(?:take\s+)?(?:the\s+)?(\d+)(?:st|nd|rd|th)\s+exit\b""", RegexOption.IGNORE_CASE)
    private val whitespace = Regex("""[\s\p{Z}]+""")

    private fun metres(match: MatchResult): Double? {
        val scale = when (match.groupValues[2].lowercase(Locale.ROOT)) {
            "km" -> 1000.0
            "ft" -> 0.3048
            "mi" -> 1609.344
            "yd" -> 0.9144
            else -> 1.0
        }
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        return (value * scale).takeIf { it <= Int.MAX_VALUE }
    }

    private fun clean(s: String) = s.replace(whitespace, " ").trim()

    fun distanceMetres(text: String): Int? = standalone.matchEntire(clean(text))?.let(::metres)?.roundToInt()

    // Recognize explicit street text without treating arbitrary labels or ETA summaries as streets.
    private val roadName = Regex(
        """[\p{L}\p{N}][\p{L}\p{M}\p{N} .'’/-]*\s(?:street|st|road|rd|avenue|ave|lane|ln|drive|dr|boulevard|blvd|way|court|ct|place|pl|path|trail|highway|hwy|marg)\.?""",
        RegexOption.IGNORE_CASE
    )

    private fun standaloneStreet(line: String): String? = when {
        streetPrefix.containsMatchIn(line) -> streetPrefix.replaceFirst(line, "").ifBlank { null }
        roadName.matches(line) -> line
        else -> null
    }

    fun parse(fields: List<String>, subText: String? = null, streetFields: List<String> = emptyList()): Instruction? {
        val lines = fields.flatMap { it.lines() }.map(::clean).filter { it.isNotEmpty() }.distinct()
        val parsed = lines.associateWith { parseLine(it)?.instruction }
        val commands = parsed.values.filterNotNull()
        val first = commands.firstOrNull() ?: return null
        if (commands.any { it.maneuver != first.maneuver }) return null
        val detailed = commands.filter { it.detail.isNotEmpty() }.distinctBy { it.detail.lowercase(Locale.ROOT) }
        if (detailed.size > 1) return null
        val selected = detailed.singleOrNull() ?: first

        val otherLines = parsed.filterValues { it == null }.keys
        val splitFields = otherLines.mapNotNull { line ->
            val distance = prefix.find(line) ?: return@mapNotNull null
            val street = standaloneStreet(line.drop(distance.value.length)) ?: return@mapNotNull null
            metres(distance)?.let { it to street }
        }
        val extrasStreet = subText?.let(::clean)?.let(::standaloneStreet)
        val detached = otherLines.filter { prefix.find(it) == null }.mapNotNull(::standaloneStreet) +
            splitFields.map { it.second }
        val candidates = (streetFields.map(::clean).filter { it.isNotEmpty() } + detached)
            .distinctBy { it.lowercase(Locale.ROOT) }
        val street = selected.street.ifEmpty { candidates.singleOrNull().orEmpty() }
        val inline = commands.mapNotNull { it.distanceMetres }.distinct()
        val distances = inline.ifEmpty {
            val standaloneDistances = (otherLines + listOfNotNull(subText?.let(::clean)))
                .mapNotNull { standalone.matchEntire(it)?.let(::metres) }
            (standaloneDistances + splitFields.map { it.first }).distinct()
        }
        // subText can supply a display value, but never contributes text to identity.
        return selected.copy(
            street = street.ifEmpty { extrasStreet.orEmpty() },
            distanceMetres = distances.singleOrNull(),
            key = selected.key + "\n" + street.lowercase(Locale.ROOT)
        )
    }

    private data class Match(val instruction: Instruction, val redacted: String)

    private val duration = Regex("""\d+(?:[.,]\d+)?\s*min""", RegexOption.IGNORE_CASE)

    fun redact(text: String): String = text.lines().joinToString("\n") { raw ->
        val line = clean(raw)
        when {
            line.isEmpty() || standalone.matches(line) || duration.matches(line) -> line
            else -> parseLine(line)?.redacted ?: "[redacted]"
        }
    }

    private fun parseLine(line: String): Match? {
        val before = prefix.find(line)
        val after = suffix.find(line)
        val start = before?.range?.last?.plus(1) ?: 0
        val end = after?.range?.first ?: line.length
        if (start >= end) return null
        val command = line.substring(start, end)
        for ((maneuver, phrase) in phrases) {
            val match = phrase.find(command) ?: continue
            val rest = command.substring(match.range.last + 1).trimStart(' ', ',')
            val exitMatch = if (maneuver == Maneuver.ROUNDABOUT) exit.find(rest) else null
            val street = streetPrefix.replaceFirst(rest.drop(exitMatch?.value?.length ?: 0).trim(), "")
            val instruction = Instruction(maneuver, street, (before ?: after)?.let(::metres),
                exitMatch?.groupValues?.get(1), command.lowercase(Locale.ROOT))
            val safe = if (street.isEmpty()) line else line.take(end - street.length) + "[redacted]" + line.drop(end)
            return Match(instruction, safe)
        }
        return null
    }
}
