package com.example.navbridge

import android.content.Context

internal enum class Place(val tag: String, val label: String, val icon: String) {
    CHARGER("charging_station", "Charger", "⚡"), WATER("drinking_water", "Water", "💧"),
    REPAIR("bicycle_repair_station", "Bike repair", "🔧"), HOSPITAL("hospital", "Hospital", "🏥"),
    TOILETS("toilets", "Toilets", "🚻"), CAFE("cafe", "Cafe", "☕")
}

internal class InfoSettings(
    val online: Boolean = false,
    val enabled: Set<InfoId> = InfoId.entries.toSet() - InfoId.ROAD,
    val places: Set<Place> = setOf(Place.CHARGER, Place.WATER, Place.REPAIR, Place.HOSPITAL),
    val sealedKey: String = "",
    val emoji: Boolean = false,
    val pings: Boolean = false
) {
    fun allows(id: InfoId) = id in enabled && (id == InfoId.VIBE || online) &&
        (id != InfoId.ROAD || sealedKey.isNotBlank())

    // Display and ping preferences don't change the data returned by a provider.
    fun canReuseRequest(id: InfoId, previous: InfoSettings): Boolean =
        allows(id) && previous.allows(id) && when (id) {
            InfoId.PLACES -> places == previous.places
            InfoId.ROAD -> sealedKey == previous.sealedKey
            InfoId.WEATHER, InfoId.AIR -> true
            InfoId.VIBE -> false
        }

    fun save(context: Context) {
        prefs(context).edit().clear().putBoolean("online", online)
            .putStringSet("providers", enabled.map { it.name }.toSet())
            .putStringSet("places", places.map { it.tag }.toSet())
            .apply { if (sealedKey.isNotEmpty()) putString("traffic_sealed", sealedKey) }
            .putBoolean("emoji", emoji).putBoolean("pings", pings).apply()
    }

    companion object {
        fun prefs(context: Context) = context.getSharedPreferences("ride_extras", Context.MODE_PRIVATE)
        fun read(context: Context): InfoSettings {
            val p = prefs(context)
            val defaults = InfoSettings()
            val ids = p.getStringSet("providers", null)
            val tags = p.getStringSet("places", null)
            return InfoSettings(p.getBoolean("online", false),
                ids?.let { InfoId.entries.filter { id -> id.name in it }.toSet() } ?: defaults.enabled,
                tags?.let { Place.entries.filter { place -> place.tag in it }.toSet() } ?: defaults.places,
                p.getString("traffic_sealed", "").orEmpty(), p.getBoolean("emoji", false), p.getBoolean("pings", false))
        }
    }
}
