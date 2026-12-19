package com.example.navbridge

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProviderDataTest {
    // Small hand-written, unverified API fixtures. None are live responses.
    private val fix = RideFix(GeoPoint(0.0, 0.0), 0L, 10.0, 0.0)

    @Test fun defaultsDisableOnlineProviders() {
        val options = InfoSettings()
        assertTrue(options.allows(InfoId.VIBE))
        assertFalse(options.pings)
        assertFalse(options.online)
        assertTrue((InfoId.entries - InfoId.VIBE).none(options::allows))
        assertFalse(InfoSettings(online = true).allows(InfoId.ROAD))
    }

    @Test fun displayEditsRetainRequestsButDisabledOrChangedSourcesAreRevoked() {
        val all = InfoId.entries.toSet()
        val original = InfoSettings(online = true, enabled = all, sealedKey = "first")
        val display = InfoSettings(online = true, enabled = all, sealedKey = "first", emoji = true, pings = true)
        val changed = InfoSettings(online = true, enabled = all, sealedKey = "second", places = setOf(Place.REPAIR))
        for (id in all - InfoId.VIBE) {
            assertTrue(display.canReuseRequest(id, original))
            assertFalse(InfoSettings().canReuseRequest(id, original))
            assertFalse(InfoSettings(true, all - id, sealedKey = "first").canReuseRequest(id, original))
            assertEquals(id == InfoId.WEATHER || id == InfoId.AIR, changed.canReuseRequest(id, original))
        }
    }

    @Test fun networkDiagnosticsDoNotEchoUrlsCredentialsOrCoordinates() {
        val detail = "https://example.invalid/?key=hidden&latitude=12.345678"
        assertEquals("Timed out after 8 seconds", fetchError(java.net.SocketTimeoutException(detail)))
        assertEquals("Host lookup failed", fetchError(java.net.UnknownHostException(detail)))
        assertEquals("Secure connection failed", fetchError(javax.net.ssl.SSLException(detail)))
        assertEquals("Invalid response data", fetchError(org.json.JSONException(detail)))
        assertEquals("Request failed", fetchError(java.io.IOException(detail)))
    }

    @Test fun mileageRejectsStationaryJitterAndLargeGapsBetweenFixes() {
        val next = fix.copy(point = GeoPoint(0.0002, 0.0), elapsed = 5000)
        assertEquals(22.24, riddenSegment(fix, next), 0.02)
        assertEquals(0.0, riddenSegment(fix, next.copy(speedKmh = 0.0)), 0.0)
        assertEquals(0.0, riddenSegment(fix, next.copy(elapsed = 120_000)), 0.0)
        assertEquals(0.0, riddenSegment(fix, next.copy(point = GeoPoint(15.0, 0.0))), 0.0)
    }

    @Test fun requestScopesAndRefreshIntervalsMatchEachProvider() {
        val opts = InfoSettings(online = true, sealedKey = "sealed")
        val point = GeoPoint(20.12345, -10.98765)
        for (id in listOf(InfoId.WEATHER, InfoId.AIR)) {
            val url = requestUrl(id, point, opts)
            assertTrue(url.query.contains("latitude=20.12&longitude=-10.99"))
            assertFalse(url.query.contains("dummy"))
        }
        val query = java.net.URLDecoder.decode(requestUrl(InfoId.PLACES, point, opts).query, "UTF-8")
        assertTrue(query.contains("around:2000,"))
        assertTrue(opts.places.all { query.contains(it.tag) })
        val traffic = requestUrl(InfoId.ROAD, point, opts, "dummy&test").query
        assertTrue(traffic.contains("timeValidityFilter=present"))
        assertTrue(traffic.contains("key=dummy%26test"))
        val bounds = traffic.substringAfter("bbox=").substringBefore('&').split(',').map { it.toDouble() }
        val width = GeoPoint(point.lat, bounds[0]).metresTo(GeoPoint(point.lat, bounds[2]))
        assertEquals(3000.0, width, 112.0)
        assertTrue(traffic.substringAfter("bbox=").substringBefore('&').split(',').all { it.substringAfter('.').length == 3 })
        assertTrue(query.contains("around:2000,20.123,-10.988"))
        assertEquals(listOf(15L, 30L, 10L, 5L), listOf(InfoId.WEATHER, InfoId.AIR, InfoId.PLACES, InfoId.ROAD).map { it.interval / 60000 })
    }

    @Test fun relativeDirectionsWrapAroundAndRequireSpeedAndBearing() {
        assertEquals("ahead", relativeDirection(1.0, 359.0, 6.0))
        assertEquals("left", relativeDirection(-90.0, 0.0, 12.0))
        assertEquals("right", relativeDirection(45.0, 0.0, 5.1))
        assertEquals("behind", relativeDirection(0.0, 180.0, 8.0))
        assertNull(relativeDirection(0.0, 0.0, 5.0))
        assertNull(relativeDirection(0.0, null, 50.0))
        assertNull(relativeDirection(0.0, 90.0, null))
    }

    @Test fun unverifiedWeatherSelectsFutureHourAndComputesSunsetFromTheClock() {
        val json = JSONObject("""{"current":{"temperature_2m":20.4,"apparent_temperature":18.8},
            "hourly":{"time":[3600,7200,10800],"precipitation_probability":[2,70,3],"uv_index":[1,7,2]},
            "daily":{"sunset":[6000]},"utc_offset_seconds":3600}""")
        val lines = ProviderData.weather(json, 3600_000, false)
        assertTrue(lines.containsAll(listOf("Air 20°C", "Feels like 19°C", "Rain 70% next hour",
            "UV 7 high, use sunscreen", "Sunset in 40 min, lights on")))
        val distant = ProviderData.weather(json, 0, false)
        assertTrue(distant.contains("Sunset at 02:40"))
        assertTrue(ProviderData.weather(JSONObject("""{"current":{"temperature_2m":null}}"""), 0, true).isEmpty())
    }

    @Test fun unverifiedAirOnlyShowsUnhealthyUsAqi() {
        assertEquals(listOf("Poor air, AQI 160"), ProviderData.air(JSONObject("""{"current":{"us_aqi":160}}""")))
        assertTrue(ProviderData.air(JSONObject("""{"current":{"us_aqi":90}}""")).isEmpty())
        assertTrue(ProviderData.air(JSONObject("{}")).isEmpty())
    }

    @Test fun unverifiedOverpassChoosesNearestOfEachEnabledCategory() {
        val json = JSONObject("""{"elements":[
            {"tags":{"amenity":"drinking_water"},"lat":0.001,"lon":0},
            {"tags":{"amenity":"drinking_water"},"lat":0,"lon":0.005},
            {"tags":{"amenity":"hospital"},"center":{"lat":0,"lon":0.002}},
            {"tags":{"amenity":"bicycle_repair_station"},"lat":0.1,"lon":0},
            {"tags":{"amenity":"cafe"},"lat":0.001,"lon":0}]}""")
        val set = InfoSettings().places
        assertEquals(listOf("Water 111 m ahead", "Hospital 222 m right"), ProviderData.places(json, fix, set, false))
        assertEquals(listOf("💧 111 m", "🏥 222 m"), ProviderData.places(json, fix.copy(speedKmh = 5.0), set, true))
    }

    @Test fun unverifiedTomTomHandlesPointsLinesUnknownCategoriesAndEmptyAreas() {
        val json = JSONObject("""{"incidents":[
            {"properties":{"iconCategory":8},"geometry":{"type":"Point","coordinates":[0.01,0]}},
            {"properties":{"iconCategory":1},"geometry":{"type":"LineString","coordinates":[[-0.01,0.001],[0.01,0.001]]}},
            {"properties":{"iconCategory":0},"geometry":{"type":"Point","coordinates":[0,0]}}]}""")
        assertEquals(listOf("Alert Accident 111 m ahead"), ProviderData.road(json, fix, false))
        for (response in listOf("{}", """{"incidents":[]}""",
            """{"incidents":[{"properties":{"iconCategory":1},"geometry":{"type":"Point","coordinates":[91,100]}}]}""")) {
            assertTrue(ProviderData.road(JSONObject(response), fix, true).isEmpty())
        }
    }

    @Test fun unverifiedTomTomRejectsMalformedCategoriesInsteadOfGuessingAnIncident() {
        for (category in listOf("1.9", "4294967297", "null", "\"1\"", "true")) {
            val json = JSONObject("""{"incidents":[{"properties":{"iconCategory":$category},
                "geometry":{"type":"Point","coordinates":[0,0.001]}}]}""")
            assertTrue(ProviderData.road(json, fix, false).isEmpty())
        }
    }
}
