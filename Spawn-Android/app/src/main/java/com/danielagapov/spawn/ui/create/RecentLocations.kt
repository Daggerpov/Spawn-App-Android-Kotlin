package com.danielagapov.spawn.ui.create

import android.content.Context
import com.danielagapov.spawn.core.session.Spawn
import com.danielagapov.spawn.core.model.LocationDTO
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.math.cos
import kotlin.math.hypot

/**
 * The places this user picked for their activities, newest first, kept on the device per user
 * (like iOS RecentLocationsStore). The location step lists them instead of hardcoded suggestions.
 */
object RecentLocations {
    const val MAX = 5
    /** Two picks closer than this are the same place even if the name differs (address vs place name). */
    private const val SAME_PLACE_METERS = 30.0
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(LocationDTO.serializer())

    private fun prefs(context: Context) = context.getSharedPreferences("recent_locations", Context.MODE_PRIVATE)
    private fun key(userId: String) = "locations.${userId.ifBlank { "anonymous" }}"

    fun load(context: Context, userId: String = Spawn.userId): List<LocationDTO> {
        val raw = prefs(context).getString(key(userId), null) ?: return emptyList()
        return runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList()).take(MAX)
    }

    fun record(context: Context, location: LocationDTO, userId: String = Spawn.userId) {
        val updated = merged(location, load(context, userId))
        prefs(context).edit().putString(key(userId), json.encodeToString(serializer, updated)).apply()
    }

    /** `location` goes on top; an earlier pick of the same place is dropped; only the newest [MAX] stay. */
    fun merged(location: LocationDTO, existing: List<LocationDTO>): List<LocationDTO> {
        val name = location.name.trim()
        if (name.isEmpty() || !location.latitude.isFinite() || !location.longitude.isFinite()) return existing
        val others = existing.filter { it.name.trim() != name && !it.name.equals(name, ignoreCase = true) && metersBetween(it, location) > SAME_PLACE_METERS }
        return (listOf(location.copy(name = name)) + others).take(MAX)
    }

    private fun metersBetween(a: LocationDTO, b: LocationDTO): Double {
        val metersPerDegree = 111_320.0
        val dLat = (a.latitude - b.latitude) * metersPerDegree
        val dLon = (a.longitude - b.longitude) * metersPerDegree * cos(Math.toRadians((a.latitude + b.latitude) / 2))
        return hypot(dLat, dLon)
    }
}
