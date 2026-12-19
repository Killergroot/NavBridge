package com.example.navbridge

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

// Keep only fields used to compute a line. No server-provided label, URL or message is displayed.
internal object ResponseJson {
    private val fields = setOf("current", "temperature_2m", "apparent_temperature", "hourly", "time",
        "precipitation_probability", "uv_index", "daily", "sunset", "utc_offset_seconds", "us_aqi",
        "elements", "tags", "amenity", "center", "lat", "lon", "incidents", "properties",
        "iconCategory", "geometry", "type", "coordinates")
    private val controls = Regex("""[\p{Cc}\p{Cf}]""")

    fun parse(body: String): JSONObject {
        // Bound nesting before the platform JSON parser recurses. Reject non-JSON quote/comment forms.
        var depth = 0
        var inString = false
        var escaped = false
        for (ch in body) {
            if (inString) {
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '"') inString = false
            } else when (ch) {
                '"' -> inString = true
                '{', '[' -> if (++depth > 24) throw JSONException("Too deep")
                '}', ']' -> if (--depth < 0) throw JSONException("Unmatched delimiter")
                '\'', '/', '#' -> throw JSONException("Invalid JSON")
            }
        }
        if (depth != 0 || inString) throw JSONException("Incomplete JSON")
        val tokens = JSONTokener(body)
        val root = tokens.nextValue() as? JSONObject ?: throw JSONException("Expected object")
        if (tokens.nextClean() != '\u0000' || root.has("error") || root.has("remark")) {
            throw JSONException("Invalid payload")
        }
        return filter(root) as JSONObject
    }

    private fun filter(value: Any?): Any = when (value) {
        is JSONObject -> JSONObject().apply {
            for (key in value.keys()) if (key in fields) put(key, filter(value.opt(key)))
        }
        is JSONArray -> JSONArray().apply {
            for (index in 0 until value.length()) put(filter(value.opt(index)))
        }
        is String -> controls.replace(value.take(64), "")
        is Number -> value.takeIf { it.toDouble().isFinite() } ?: JSONObject.NULL
        else -> JSONObject.NULL
    }
}
