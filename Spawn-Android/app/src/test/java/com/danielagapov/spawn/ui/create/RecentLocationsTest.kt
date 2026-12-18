package com.danielagapov.spawn.ui.create

import com.danielagapov.spawn.core.model.LocationDTO
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentLocationsTest {
    private fun loc(name: String, lat: Double = 49.0, lon: Double = -123.0) = LocationDTO(name = name, latitude = lat, longitude = lon)

    @Test fun newestFirst() {
        val list = RecentLocations.merged(loc("B", 49.1), RecentLocations.merged(loc("A", 49.0), emptyList()))
        assertEquals(listOf("B", "A"), list.map { it.name })
    }

    @Test fun samePlaceByNameMovesToTop() {
        val list = RecentLocations.merged(loc("a", 49.5), listOf(loc("B", 49.1), loc("A", 49.0)))
        assertEquals(listOf("a", "B"), list.map { it.name })
    }

    @Test fun samePlaceByCoordinateReplaces() {
        val list = RecentLocations.merged(loc("123 Main St", 49.00001), listOf(loc("Cafe", 49.0)))
        assertEquals(listOf("123 Main St"), list.map { it.name })
    }

    @Test fun cappedAtFive() {
        var list = emptyList<LocationDTO>()
        for (i in 1..8) list = RecentLocations.merged(loc("P$i", 49.0 + i), list)
        assertEquals(listOf("P8", "P7", "P6", "P5", "P4"), list.map { it.name })
    }

    @Test fun blankNameIgnored() {
        assertEquals(emptyList<LocationDTO>(), RecentLocations.merged(loc("  "), emptyList()))
    }
}
