package com.example.navbridge

import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.URL
import java.net.URLEncoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import kotlin.math.*

internal val InfoId.interval: Long get() = when (this) {
    InfoId.WEATHER -> 15L
    InfoId.AIR -> 30L
    InfoId.PLACES -> 10L
    InfoId.ROAD -> 5L
    InfoId.VIBE -> 0L
} * 60_000

private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
private fun decimal(n: Double, digits: Int) = String.format(Locale.ROOT, "%.${digits}f", n)
internal fun requestUrl(id: InfoId, p: GeoPoint, options: InfoSettings, credential: String = ""): URL {
    val approx = "latitude=${decimal(p.lat, 2)}&longitude=${decimal(p.lon, 2)}"
    return URL(when (id) {
        InfoId.WEATHER -> "https://api.open-meteo.com/v1/forecast?$approx&current=temperature_2m,apparent_temperature" +
            "&hourly=precipitation_probability,uv_index&daily=sunset&timeformat=unixtime&timezone=auto&forecast_days=2"
        InfoId.AIR -> "https://air-quality-api.open-meteo.com/v1/air-quality?$approx&current=us_aqi"
        InfoId.PLACES -> {
            val tags = options.places.joinToString("|") { it.tag }
            val query = """[out:json][timeout:8];nwr["amenity"~"^($tags)$"](around:2000,${decimal(p.lat, 3)},${decimal(p.lon, 3)});out center;"""
            "https://overpass-api.de/api/interpreter?data=${encode(query)}"
        }
        InfoId.ROAD -> {
            val dy = 1500 / 111195.0
            val dx = dy / cos(Math.toRadians(p.lat)).coerceAtLeast(0.0001)
            val box = listOf((p.lon - dx).coerceAtLeast(-180.0), (p.lat - dy).coerceAtLeast(-90.0),
                (p.lon + dx).coerceAtMost(180.0), (p.lat + dy).coerceAtMost(90.0)).joinToString(",") { decimal(it, 3) }
            val fields = encode("{incidents{geometry{type,coordinates},properties{iconCategory}}}")
            "https://api.tomtom.com/traffic/services/5/incidentDetails?bbox=$box&fields=$fields&timeValidityFilter=present&key=${encode(credential)}"
        }
        InfoId.VIBE -> error("Local provider")
    })
}

internal data class FetchStatus(val time: Long, val error: String?)

// Use fixed messages only. Exception text can include the entire URL, including a key or coordinates.
internal fun fetchError(error: Exception): String = when (error) {
    is SocketTimeoutException -> "Timed out after 8 seconds"
    is UnknownHostException -> "Host lookup failed"
    is SSLException -> "Secure connection failed"
    is JSONException -> "Invalid response data"
    else -> "Request failed"
}

// One worker at a time per provider. Revoking a session removes its location data and prevents
// further requests. Disconnect the returned connection on a worker, never on the cue path.
internal class OnlineSession(private val id: InfoId) {
    @Volatile private var active = true
    private var connection: HttpsURLConnection? = null
    private data class Entry(val fetched: Long, val json: JSONObject)
    @Volatile private var cache: Entry? = null
    @Volatile private var lastPlacesAttempt: GeoPoint? = null

    @Synchronized fun revoke(): HttpsURLConnection? {
        active = false
        cache = null
        lastPlacesAttempt = null
        return connection
    }

    @Synchronized private fun register(conn: HttpsURLConnection): Boolean {
        if (!active) return false
        connection = conn
        return true
    }

    companion object {
        private val deadlines = Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "NavBridge timeout").apply { isDaemon = true }
        }
        // Process-only cooldowns have no request contents, timestamps of day, or location data.
        private val nextAllowed = mutableMapOf<InfoId, Long>()
        private var backoff = 0L
        private var retryAt = 0L
        private fun elapsedMs() = System.nanoTime() / 1_000_000
    }

    private class HttpError(val code: Int, val retryMs: Long) : IOException()

    internal fun download(url: URL): JSONObject {
        if (url.protocol != "https") throw IOException()
        val conn = url.openConnection() as HttpsURLConnection
        if (!register(conn)) throw IOException()
        val deadline = elapsedMs() + 8000
        val timer = deadlines.schedule({ conn.disconnect() }, 8, TimeUnit.SECONDS)
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "NavBridge/1.0")
            if (!active) throw IOException()
            val code = conn.responseCode
            if (code !in 200..299) {
                val retry = conn.getHeaderField("Retry-After").orEmpty()
                val wait = retry.toLongOrNull()?.coerceIn(0, Long.MAX_VALUE / 1000)?.times(1000)
                    ?: runCatching { ZonedDateTime.parse(retry, DateTimeFormatter.RFC_1123_DATE_TIME)
                        .toInstant().toEpochMilli() - System.currentTimeMillis() }.getOrDefault(0L)
                throw HttpError(code, wait)
            }
            if (conn.contentLengthLong > 1_000_000L) throw JSONException("Oversize response")
            val payload = ByteArrayOutputStream()
            conn.inputStream.use { stream ->
                val buffer = ByteArray(8192)
                while (active && elapsedMs() < deadline) {
                    val n = stream.read(buffer)
                    if (elapsedMs() >= deadline) throw SocketTimeoutException()
                    if (n < 0) return ResponseJson.parse(payload.toString("UTF-8"))
                    if (payload.size() + n > 1_000_000) throw JSONException("Oversize response")
                    payload.write(buffer, 0, n)
                }
            }
            throw SocketTimeoutException()
        } catch (e: IOException) {
            if (e !is HttpError && elapsedMs() >= deadline) throw SocketTimeoutException()
            throw e
        } finally {
            timer.cancel(false)
            synchronized(this) { connection = null }
            conn.disconnect()
        }
    }

    fun lines(c: RequestContext, status: (FetchStatus) -> Unit): List<String> {
        val fix = c.ride?.fix ?: return emptyList()
        if (!active || !c.settings.allows(id) || (id == InfoId.PLACES && c.settings.places.isEmpty())) return emptyList()
        val now = System.currentTimeMillis()
        val clock = elapsedMs()
        val centre = if (id == InfoId.PLACES) GeoPoint(decimal(fix.point.lat, 3).toDouble(),
            decimal(fix.point.lon, 3).toDouble()) else null
        val moved = centre != null && lastPlacesAttempt?.let { it.metresTo(centre) > 1000 } == true
        val due = synchronized(nextAllowed) {
            val next = nextAllowed[id] ?: Long.MIN_VALUE
            val allowed = active && (clock >= next || (moved && clock >= next - id.interval + 30_000)) &&
                (id != InfoId.PLACES || clock >= retryAt)
            if (allowed) nextAllowed[id] = clock + id.interval
            allowed
        }
        if (due) {
            if (centre != null) synchronized(this) {
                if (!active) return emptyList()
                lastPlacesAttempt = centre
            }
            try {
                val credential = if (id == InfoId.ROAD) RoadSecret.open(c.settings.sealedKey) else ""
                status(FetchStatus(now, null))
                val json = download(requestUrl(id, fix.point, c.settings, credential))
                synchronized(this) {
                    if (!active) return emptyList()
                    cache = Entry(c.elapsed, json)
                }
                if (id == InfoId.PLACES) synchronized(nextAllowed) {
                    retryAt = 0
                    backoff = 0
                }
            } catch (e: Exception) {
                if (!active) return emptyList()
                if (id == InfoId.PLACES && e is HttpError && e.code in setOf(429, 504)) {
                    synchronized(nextAllowed) {
                        backoff = (backoff.coerceAtLeast(300_000) * 2).coerceAtMost(86_400_000)
                        retryAt = clock + maxOf(backoff, e.retryMs).coerceAtMost(Long.MAX_VALUE - clock)
                    }
                }
                cache = null
                status(FetchStatus(now, if (e is HttpError) "HTTP ${e.code}" else fetchError(e)))
                return emptyList()
            }
        }
        val entry = cache ?: return emptyList()
        if (c.elapsed - entry.fetched >= id.interval || !active) return emptyList()
        if (moved && !due) return emptyList()
        return try {
            val lines = when (id) {
                InfoId.WEATHER -> ProviderData.weather(entry.json, c.epoch, c.settings.emoji)
                InfoId.AIR -> ProviderData.air(entry.json)
                InfoId.PLACES -> ProviderData.places(entry.json, fix, c.settings.places, c.settings.emoji)
                InfoId.ROAD -> ProviderData.road(entry.json, fix, c.settings.emoji)
                InfoId.VIBE -> emptyList()
            }
            lines
        } catch (_: Exception) {
            cache = null
            status(FetchStatus(now, "Invalid response data"))
            emptyList()
        }
    }

    fun expiry(): Long = cache?.let { it.fetched + id.interval } ?: 0
}
