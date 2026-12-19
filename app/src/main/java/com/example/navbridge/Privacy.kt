package com.example.navbridge

internal object Privacy {
    // Rebuild from known maneuver names and numeric distances. Never interpolate arbitrary Maps text.
    fun safeField(value: String): String {
        NavigationParser.distanceMetres(value)?.let { return "$it m" }
        val step = NavigationParser.parse(listOf(value)) ?: return "[redacted]"
        val action = when (step.maneuver) {
            Maneuver.LEFT -> "Turn left"
            Maneuver.RIGHT -> "Turn right"
            else -> step.maneuver.word
        }
        return action + if (step.street.isEmpty()) "" else " onto X"
    }

    private val coordinates = Regex("""(?<![\w.])[+-]?\d{1,3}(?:\.\d+)?(?:\s*[,;/]\s*|\s+(?=[+-]?\d{1,3}\.))[+-]?\d{1,3}(?:\.\d+)?(?![\w.])(?!\s*(?:km|m|mi|ft|yd)\b)""", RegexOption.IGNORE_CASE)
    private val labelled = Regex("""\b(lat(?:itude)?|lon(?:gitude)?|lng)\s*[:=]\s*[+-]?\d+(?:\.\d+)?""", RegexOption.IGNORE_CASE)
    private val decimal = Regex("""(?<![\w.])[+-]?\d{1,3}\.\d{3,}(?![\w.])""")
    private val keyParameter = Regex("""\b(?:api[_-]?key|key)\s*[:=]\s*[^\s&#]+""", RegexOption.IGNORE_CASE)

    fun scrub(text: String, key: String): String {
        val masked = keyParameter.replace(text, "[API key]")
        val withoutKey = if (key.isEmpty()) masked else masked.replace(key, "[API key]")
        return decimal.replace(coordinates.replace(labelled.replace(withoutKey,
            "[coordinate]"), "[coordinates]"), "[coordinate]")
    }
}
