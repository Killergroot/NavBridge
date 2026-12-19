package com.example.navbridge

import java.util.concurrent.Executor
import java.security.MessageDigest

internal enum class InfoId(val label: String) {
    VIBE("Vibe"), WEATHER("Weather"), AIR("Air quality"), PLACES("Nearby places"), ROAD("Road alerts")
}

internal data class RideStats(val started: Long, val metres: Double, val milestoneSent: Int, val speedKmh: Double?)
internal data class InfoContext(val ride: RideStats?, val elapsed: Long, val epoch: Long)

internal interface InfoProvider {
    val id: InfoId
    fun isEnabled(): Boolean
    fun nextLine(context: InfoContext): String?
}

// One instance supplies one refresh. All provider code, including the first read, runs on a worker.
internal class LineProvider(
    override val id: InfoId, private val enabled: Boolean,
    private val lines: (InfoContext) -> List<String>
) : InfoProvider {
    private var iterator: Iterator<String>? = null
    override fun isEnabled() = enabled
    override fun nextLine(context: InfoContext): String? {
        val iter = iterator ?: lines(context).iterator().also { iterator = it }
        return if (iter.hasNext()) iter.next() else null
    }
}

internal data class Tail(val id: InfoId, val line: String)
internal data class TailBatch(val lines: List<String>, val until: Long, val preferred: String? = null)

internal class TailDeck {
    private val ready = mutableMapOf<InfoId, TailBatch>()
    private val lastLine = mutableMapOf<InfoId, String>()
    private val history = mutableListOf<String?>()
    private var lastProvider: InfoId? = null

    // Keep only fingerprints of recent lines in memory.
    private fun fingerprint(line: String): String =
        java.util.Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(line.toByteArray(Charsets.UTF_8)))

    fun endRide() {
        clear()
        lastLine.clear()
        history.clear()
        lastProvider = null
    }

    fun prepare(provider: InfoProvider, context: InfoContext, worker: Executor, done: (List<String>) -> Unit) {
        worker.execute {
            val lines = try {
                if (provider.isEnabled()) buildList {
                    while (size < 128) {
                        val line = provider.nextLine(context) ?: break
                        add(Cue.fit(line.lineSequence().joinToString(" ").trim(), 28))
                    }
                }.filter { it.isNotBlank() }.distinct() else emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            done(lines)
        }
    }

    // Publish, choose and record are main-thread only. Choosing never invokes provider code.
    fun publish(id: InfoId, batch: TailBatch) { ready[id] = batch }
    fun clear() = ready.clear()

    fun choose(now: Long): Tail? {
        val ids = InfoId.entries
        val previous = lastProvider?.ordinal ?: -1
        for (offset in 1..ids.size) {
            val id = ids[(previous + offset) % ids.size]
            val batch = ready[id] ?: continue
            if (now >= batch.until || batch.lines.isEmpty()) continue
            val preferred = batch.preferred
            if (preferred != null && preferred in batch.lines && fingerprint(preferred) !in history) return Tail(id, preferred)
            val start = batch.lines.indexOf(lastLine[id]) + 1
            for (i in batch.lines.indices) {
                val line = batch.lines[(start + i) % batch.lines.size]
                if (fingerprint(line) !in history) return Tail(id, line)
            }
        }
        return null
    }

    fun dispatch(now: Long, infoOnly: Boolean, send: (Tail?) -> Boolean): Boolean {
        val tail = choose(now)
        if (tail == null && infoOnly) return false
        if (!send(tail)) return false
        posted(tail)
        return true
    }

    fun posted(tail: Tail?) {
        if (tail != null) {
            lastProvider = tail.id
            lastLine[tail.id] = tail.line
        }
        history.add(tail?.line?.let(::fingerprint))
        if (history.size > 20) history.removeAt(0)
    }
}
