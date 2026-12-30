package com.example.ridernav.search

import com.example.ridernav.recording.json
import com.mapbox.geojson.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedPlacesTest {
    private val parking = RiderAddress("Exempelgatan 12", "111 11 Stockholm", "Exempelgatan 12, 111 11 Stockholm",
        Point.fromLngLat(18.0602, 59.3301), Point.fromLngLat(18.0600, 59.3302))

    @Test fun savedAndRestored() {
        val places = listOf(SavedPlace("Moped", parking))
        val restored = SavedPlace.listFromJson(SavedPlace.listToJson(places))
        assertEquals(1, restored.size)
        assertEquals("Moped", restored[0].name)
        assertEquals("Exempelgatan 12", restored[0].address.streetAddress)
        assertEquals(18.0600, restored[0].address.pin.longitude(), 1e-9)
    }

    @Test fun brokenDataIsIgnored() {
        assertTrue(SavedPlace.listFromJson("not json").isEmpty())
        assertTrue(SavedPlace.listFromJson(null).isEmpty())
    }
}
