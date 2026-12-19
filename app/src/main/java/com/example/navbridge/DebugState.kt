package com.example.navbridge

import android.app.Notification
import android.service.notification.StatusBarNotification
import java.time.Instant

internal data class ViewText(val text: String, val viewId: String? = null) {
    val isStreetField get() = viewId != null && streetId.containsMatchIn(viewId)

    companion object {
        private val streetId = Regex("""(?:^|_)(?:street|road)(?:_?name)?(?:_?text)?$""", RegexOption.IGNORE_CASE)
    }
}

internal data class LayoutCapture(val source: String, val texts: List<ViewText> = emptyList(), val status: String? = null)

internal data class MapsCapture(
    val title: String?, val text: String?, val subText: String?, val bigText: String?,
    val bigTitle: String?, val category: String?, val ongoing: Boolean, val timestamp: Long,
    val layouts: List<LayoutCapture> = emptyList()
) {
    val instruction: Instruction? by lazy {
        val (streetFields, otherFields) = layouts.flatMap { it.texts }.partition { it.isStreetField }
        val fields = listOfNotNull(title, text, bigText, bigTitle) + otherFields.map { it.text }
        NavigationParser.parse(fields, subText, streetFields.map { it.text })
    }

    fun describe(redact: Boolean = false): String {
        fun field(value: String?): String = when {
            value == null -> "(absent)"
            value.isEmpty() -> "(empty)"
            redact -> Privacy.safeField(value)
            else -> value
        }
        val lines = mutableListOf(
            "title = ${field(title)}", "text = ${field(text)}", "subText = ${field(subText)}",
            "bigText = ${field(bigText)}", "titleBig = ${field(bigTitle)}",
            "category = ${if (category == Notification.CATEGORY_NAVIGATION) category else field(category)}",
            "isOngoing = $ongoing", "timestamp = ${if (redact) "[redacted]" else Instant.ofEpochMilli(timestamp)}"
        )
        for (layout in layouts) {
            val source = if (!redact || layout.source in setOf("contentView", "bigContentView", "headsUpContentView"))
                layout.source else "layout"
            if (layout.status != null || layout.texts.isEmpty()) {
                val status = if (!redact || layout.status in listOf(null, "absent")) layout.status else "unreadable"
                lines.add("$source = (${status ?: "no text"})")
            }
            layout.texts.forEachIndexed { index, entry ->
                val id = when {
                    !redact -> entry.viewId?.let { " ($it)" }.orEmpty()
                    entry.isStreetField -> " (street_name)"
                    else -> ""
                }
                val value = if (redact && entry.isStreetField) "X" else field(entry.text)
                lines.add("$source[$index]$id = $value")
            }
        }
        val step = instruction
        if (step != null) {
            if (step.metres == null && step.detail.isEmpty()) lines.add("Parsed cue = direction only")
            lines.add("Turn distance = " + (step.metres?.let { "$it m" } ?: "not found"))
            lines.add("Street = " + when {
                step.street.isEmpty() -> "not found"
                redact -> "X"
                else -> step.street
            })
        }
        val output = lines.joinToString("\n")
        return if (redact) Privacy.scrub(output, "") else output
    }

    companion object {
        fun from(sbn: StatusBarNotification): MapsCapture {
            val n = sbn.notification
            fun value(key: String) = n.extras?.getCharSequence(key)?.toString()
            return MapsCapture(value(Notification.EXTRA_TITLE), value(Notification.EXTRA_TEXT),
                value(Notification.EXTRA_SUB_TEXT), value(Notification.EXTRA_BIG_TEXT),
                value(Notification.EXTRA_TITLE_BIG), n.category, sbn.isOngoing, sbn.postTime)
        }
    }
}

internal class DiagnosticBuffer {
    private data class Entry(val maps: Boolean, val safe: String, var raw: String?)
    private val entries = ArrayDeque<Entry>()
    var showRaw = false
        set(value) {
            field = value
            if (!value) entries.forEach { it.raw = null }
        }
    val size get() = entries.size
    val export get() = entries.lastOrNull { it.maps }?.safe
    val lastMaps get() = entries.lastOrNull { it.maps }?.let { it.raw ?: it.safe }
    val lastCue get() = entries.lastOrNull { !it.maps }?.let { it.raw ?: it.safe }

    fun record(capture: MapsCapture) {
        add(true, capture.describe(redact = true)) { capture.describe() }
    }

    fun recordCue(cue: Cue, reason: String) {
        // Cue titles and reasons are generated locally. The body can contain an arbitrary street.
        val distance = cue.body.substringBefore(" · ").takeIf { it.matches(Regex("""\d+ m""")) }
        val detail = when {
            cue.body.isEmpty() -> ""
            reason == "manual test" && cue.body == "Test cue" -> " · Test cue"
            cue.body == distance -> " · $distance"
            distance != null -> " · $distance · X"
            else -> " · X"
        }
        add(false, "${cue.title}$detail ($reason)") { "${cue.title} · ${cue.body} ($reason)" }
    }

    private inline fun add(maps: Boolean, safe: String, raw: () -> String) {
        if (entries.size == 50) entries.removeFirst()
        entries.addLast(Entry(maps, safe.take(8192), if (showRaw) Privacy.scrub(raw().take(8192), "") else null))
    }

    fun clear() {
        showRaw = false
        entries.clear()
    }
}

internal object DebugState {
    var connected = false
    val diagnostics = DiagnosticBuffer()
    var onChange: (() -> Unit)? = null
    var onTripEnd: (() -> Unit)? = null

    fun clear() {
        diagnostics.clear()
        features.clearDiagnostics()
        onChange?.invoke()
    }
}
