package com.example.navbridge

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.*

internal object ProviderData {
    private fun number(o: JSONObject?, name: String) = o?.optDouble(name)?.takeIf { it.isFinite() }
    private fun number(a: JSONArray?, index: Int) = a?.optDouble(index)?.takeIf { it.isFinite() }

    fun weather(json: JSONObject, epoch: Long, emoji: Boolean): List<String> = buildList {
        val now = epoch / 1000
        val current = json.optJSONObject("current")
        number(current, "temperature_2m")?.let { add("Air ${it.roundToInt()}°C") }
        number(current, "apparent_temperature")?.let { add("Feels like ${it.roundToInt()}°C") }
        val hourly = json.optJSONObject("hourly")
        val times = hourly?.optJSONArray("time")
        // Open-Meteo's precipitation probability covers the hour ending at the timestamp.
        val index = (0 until (times?.length() ?: 0)).firstOrNull { times!!.optLong(it) in (now + 1)..(now + 3600) }
        if (index != null) {
            number(hourly?.optJSONArray("precipitation_probability"), index)?.takeIf { it in 0.0..100.0 }?.let {
                add("${if (emoji) "🌧" else "Rain"} ${it.roundToInt()}% next hour")
            }
            number(hourly?.optJSONArray("uv_index"), index)?.takeIf { it >= 0 }?.let {
                add(if (it >= 6) "UV ${it.roundToInt()} high, use sunscreen" else "UV index ${it.roundToInt()}")
            }
        }
        val sunsets = json.optJSONObject("daily")?.optJSONArray("sunset")
        val sunset = (0 until (sunsets?.length() ?: 0)).map { sunsets!!.optLong(it) }.firstOrNull { it >= now }
        if (sunset != null) {
            val mins = ceil((sunset - now) / 60.0).toInt()
            val zone = ZoneOffset.ofTotalSeconds(json.optInt("utc_offset_seconds", 0))
            val local = Instant.ofEpochSecond(sunset).atOffset(zone).format(DateTimeFormatter.ofPattern("HH:mm"))
            add(if (mins <= 60) "Sunset in $mins min, lights on" else "Sunset at $local")
        }
    }

    fun air(json: JSONObject): List<String> {
        val aqi = number(json.optJSONObject("current"), "us_aqi")?.roundToInt() ?: return emptyList()
        return if (aqi >= 151) listOf("Poor air, AQI $aqi") else emptyList()
    }

    private fun point(lat: Double?, lon: Double?): GeoPoint? {
        if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return GeoPoint(lat, lon)
    }

    fun places(json: JSONObject, fix: RideFix, enabled: Set<Place>, emoji: Boolean): List<String> {
        val elements = json.getJSONArray("elements")
        val nearest = mutableMapOf<Place, Pair<Double, GeoPoint>>()
        for (i in 0 until elements.length()) {
            val element = elements.optJSONObject(i) ?: continue
            val tag = element.optJSONObject("tags")?.optString("amenity")
            val place = enabled.firstOrNull { it.tag == tag } ?: continue
            val position = element.optJSONObject("center") ?: element
            val target = point(number(position, "lat"), number(position, "lon")) ?: continue
            val dist = fix.point.metresTo(target)
            if (dist <= 2000 && dist < (nearest[place]?.first ?: Double.POSITIVE_INFINITY)) {
                nearest[place] = dist to target
            }
        }
        return Place.entries.mapNotNull { place ->
            nearest[place]?.let { nearbyLine(if (emoji) place.icon else place.label, it.second, fix) }
        }
    }

    private val incidents = mapOf(1 to "Accident", 2 to "Fog", 3 to "Hazard", 4 to "Rain", 5 to "Ice",
        6 to "Traffic jam", 7 to "Lane closed", 8 to "Road closed", 9 to "Roadworks", 10 to "Wind",
        11 to "Flood", 14 to "Breakdown")

    private fun coordinate(a: JSONArray?) = point(number(a, 1), number(a, 0))
    private fun closestOnSegment(origin: GeoPoint, a: GeoPoint, b: GeoPoint): GeoPoint {
        val scale = cos(Math.toRadians(origin.lat))
        val dx = (b.lon - a.lon) * scale
        val dy = b.lat - a.lat
        val squared = dx * dx + dy * dy
        if (squared == 0.0) return a
        val t = (((origin.lon - a.lon) * scale * dx + (origin.lat - a.lat) * dy) / squared).coerceIn(0.0, 1.0)
        return GeoPoint(a.lat + t * dy, a.lon + t * (b.lon - a.lon))
    }

    fun road(json: JSONObject, fix: RideFix, emoji: Boolean): List<String> {
        val list = json.optJSONArray("incidents") ?: return emptyList()
        var closest = Double.POSITIVE_INFINITY
        var line: String? = null
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            // optInt coerces e.g. 1.9 to accident. Only accept actual integer categories.
            val category = item.optJSONObject("properties")?.opt("iconCategory") as? Number ?: continue
            val code = category.toInt()
            if (category.toDouble() != code.toDouble()) continue
            val label = incidents[code] ?: continue
            val geom = item.optJSONObject("geometry") ?: continue
            val coords = geom.optJSONArray("coordinates") ?: continue
            val points = when (geom.optString("type")) {
                "Point" -> listOfNotNull(coordinate(coords))
                "LineString" -> (0 until coords.length() - 1).mapNotNull { j ->
                    val a = coordinate(coords.optJSONArray(j)) ?: return@mapNotNull null
                    val b = coordinate(coords.optJSONArray(j + 1)) ?: return@mapNotNull null
                    closestOnSegment(fix.point, a, b)
                }
                else -> emptyList()
            }
            for (p in points) {
                val dist = fix.point.metresTo(p)
                if (dist < closest && abs(p.lat - fix.point.lat) <= 1500 / 111195.0 &&
                    abs(p.lon - fix.point.lon) * cos(Math.toRadians(fix.point.lat)) <= 1500 / 111195.0) {
                    closest = dist
                    line = nearbyLine("${if (emoji) "⚠" else "Alert"} $label", p, fix)
                }
            }
        }
        return listOfNotNull(line)
    }
}
