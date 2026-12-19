package com.example.navbridge

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.time.Instant
import java.util.concurrent.Executors

internal object InfoRuntime : AppFeatures {
    override val supportsRide = true
    override val rideActive get() = RideState.current != null
    override fun navigationUpdate() { RideState.navigationUpdate?.invoke() }
    override fun showSettings(activity: MainActivity) = activity.showExtrasSettings()
    override fun rideAction(activity: MainActivity, afterPermission: Boolean) {
        if (afterPermission) activity.startRide() else activity.toggleRide()
    }
    private val main = Handler(Looper.getMainLooper())
    private val workers = Executors.newFixedThreadPool(5)
    private val deck = TailDeck()
    private lateinit var app: android.app.Application
    private val requests = mutableMapOf<InfoId, FetchStatus>()
    lateinit var settings: InfoSettings
        private set
    private val sessions = mutableMapOf<InfoId, OnlineSession>()
    private val pending = mutableMapOf<InfoId, InfoContext>()
    private var vibeUpdated = -60_000L

    override fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext as android.app.Application
        settings = InfoSettings.read(app)
        // Rewrite only current settings, discarding legacy plaintext and persisted trip metadata.
        settings.save(app)
        refresh()
    }

    fun configure(value: InfoSettings) {
        value.save(app)
        val previous = settings
        settings = value
        if (!value.online && RideState.stop != null) RideState.stop?.invoke() else reset(previous)
    }

    // Ride start/stop invalidates everything. Settings edits only invalidate affected requests.
    fun reset(previous: InfoSettings? = null) {
        for (id in InfoId.entries) {
            if (previous != null && settings.canReuseRequest(id, previous)) continue
            pending.remove(id)
            sessions.remove(id)?.revoke()?.let { connection -> workers.execute { connection.disconnect() } }
        }
        deck.clear()
        vibeUpdated = -60_000L
        refresh()
        DebugState.onChange?.invoke()
    }

    fun refresh(localOnly: Boolean = false) {
        val elapsed = SystemClock.elapsedRealtime()
        val ride = if (settings.online) RideState.current else null
        val freshFix = ride?.fix?.takeIf { elapsed - it.elapsed in 0..15_000 }
        val request = RequestContext(settings, ride?.copy(fix = freshFix), elapsed, System.currentTimeMillis())
        val frame = InfoContext(request.ride?.stats(), elapsed, request.epoch)
        for (id in InfoId.entries) {
            if ((localOnly && id != InfoId.VIBE) || !settings.allows(id) || id in pending) continue
            val online = if (id == InfoId.VIBE) {
                if (elapsed - vibeUpdated < (if (ride == null) 60_000 else 5000)) continue
                vibeUpdated = elapsed
                null
            } else {
                if (freshFix == null) continue
                sessions.getOrPut(id) { OnlineSession(id) }
            }
            pending[id] = frame
            val provider = LineProvider(id, settings.allows(id)) { c ->
                if (online == null) Vibe.lines(c) else online.lines(request) { result ->
                    main.post {
                        if (sessions[id] === online) {
                            requests[id] = result
                            DebugState.onChange?.invoke()
                        }
                    }
                }
            }
            deck.prepare(provider, frame, workers) { lines ->
                val until = when {
                    id == InfoId.VIBE && ride == null -> elapsed + 3_600_000
                    id == InfoId.VIBE -> elapsed + 15_000
                    else -> minOf(online!!.expiry(), freshFix!!.elapsed + 15_000)
                }
                main.post {
                    if (pending[id] !== frame) return@post
                    pending.remove(id)
                    if (online != null && settings.emoji != request.settings.emoji) {
                        // A request finished after a prefix change. Reformat its cached response.
                        refresh()
                        return@post
                    }
                    val preferred = if (id == InfoId.VIBE && ride != null) Vibe.pendingMilestone(ride.stats())?.let(Vibe::milestone) else null
                    deck.publish(id, TailBatch(lines, until, preferred))
                }
            }
        }
    }

    override fun withTail(context: Context, infoOnly: Boolean, send: (String?) -> Boolean): Boolean {
        init(context)
        // Only the local greeting needs a warm-up between rides. Selecting a tail only reads the deck.
        refresh(localOnly = true)
        val delivered = deck.dispatch(SystemClock.elapsedRealtime(), infoOnly) { tail ->
            val sent = send(tail?.line)
            val ride = RideState.current
            if (sent && ride != null && tail?.id == InfoId.VIBE) {
                val km = Vibe.pendingMilestone(ride.stats())
                if (km != null && tail.line == Vibe.milestone(km)) {
                    RideState.current = ride.copy(milestoneSent = km)
                }
            }
            sent
        }
        return delivered
    }

    fun endRide() {
        deck.endRide()
        DebugState.onTripEnd?.invoke()
        DebugState.clear()
        CueNotifier.clearTrip(app)
        reset()
    }

    fun deleteKey(): Boolean {
        val s = settings
        configure(InfoSettings(s.online, s.enabled - InfoId.ROAD, s.places, "", s.emoji, s.pings))
        return runCatching { RoadSecret.delete() }.isSuccess
    }

    override fun disableOnline(): Boolean {
        val local = settings.enabled.intersect(setOf(InfoId.VIBE))
        configure(InfoSettings(enabled = local, places = settings.places, emoji = settings.emoji))
        DebugState.clear()
        return runCatching { RoadSecret.delete() }.isSuccess
    }

    override fun privacySummary(): String = buildString {
        appendLine("Online build · " + if (settings.online) "enabled" else "off")
        appendLine("Internet, coarse and precise location, foreground service and foreground location service. Only Ride mode requests a fix. The latest fix and provider caches are cleared when it stops.")
        appendLine("The optional traffic key is encrypted on this device. Providers see your IP and a rounded area. Last requests this ride (UTC)")
        for (id in InfoId.entries.filter { it != InfoId.VIBE }) {
            val purpose = when (id) {
                InfoId.WEATHER -> "api.open-meteo.com · weather, 2 decimals"
                InfoId.AIR -> "air-quality-api.open-meteo.com · air, 2 decimals"
                InfoId.PLACES -> "overpass-api.de · categories and centre, 3 decimals"
                InfoId.ROAD -> "api.tomtom.com · key and box, 3 decimals"
                else -> continue
            }
            appendLine(purpose)
            appendLine(requests[id]?.let { Instant.ofEpochMilli(it.time).toString() } ?: "No request")
        }
    }

    override fun clearDiagnostics() { requests.clear() }

    override fun diagnostics(): String = InfoId.entries.filter { it != InfoId.VIBE }.joinToString("\n") { id ->
        val result = requests[id]
        val last = result?.let { Instant.ofEpochMilli(it.time).toString() } ?: "No request"
        "${id.label} · $last" + (result?.error?.let { "\nLast error · $it" } ?: "")
    }
}
