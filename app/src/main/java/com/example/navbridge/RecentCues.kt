package com.example.navbridge

import java.security.MessageDigest
import java.util.Base64

// Session equality checks need no stored street text. Length-prefix the title for an unambiguous pair.
internal fun sessionFingerprint(value: String): String =
    Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(value.toByteArray()))

internal class RecentCues {
    private val sent = mutableMapOf<String, Long>()

    private fun fingerprint(cue: Cue) = sessionFingerprint("${cue.title.length}:${cue.title}${cue.body}")

    fun clear() = sent.clear()

    fun contains(cue: Cue, now: Long): Boolean {
        sent.entries.removeAll { now - it.value >= WINDOW_MS }
        return fingerprint(cue) in sent
    }

    fun record(cue: Cue, now: Long) {
        sent[fingerprint(cue)] = now
    }

    companion object {
        const val WINDOW_MS = 10_000L
    }
}
