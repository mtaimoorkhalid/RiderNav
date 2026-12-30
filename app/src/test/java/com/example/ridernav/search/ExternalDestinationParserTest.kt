package com.example.ridernav.search

import com.example.ridernav.search.ExternalDestination.Coordinates
import com.example.ridernav.search.ExternalDestination.Query
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalDestinationParserTest {
    private fun parse(text: String) = ExternalDestinationParser.parse(text)

    @Test fun geoWithCoordinates() =
        assertEquals(Coordinates(59.3105, 18.0745, null), parse("geo:59.3105,18.0745"))

    @Test fun geoWithLabelledQuery() =
        assertEquals(Coordinates(59.3105, 18.0745, "Gyrella"), parse("geo:0,0?q=59.3105,18.0745(Gyrella)"))

    @Test fun geoWithAddressQuery() =
        assertEquals(Query("Götgatan 93, Stockholm"), parse("geo:0,0?q=G%C3%B6tgatan%2093%2C%20Stockholm"))

    @Test fun geoPinKeepsAddressAsLabel() =
        assertEquals(Coordinates(59.31, 18.07, "Götgatan 93"), parse("geo:59.31,18.07?q=Götgatan 93"))

    @Test fun googleNavigation() =
        assertEquals(Coordinates(59.31, 18.07, null), parse("google.navigation:q=59.31,18.07&mode=b"))

    @Test fun googleNavigationAddress() =
        assertEquals(Query("Götgatan 93 Stockholm"), parse("google.navigation:q=G%C3%B6tgatan+93+Stockholm"))

    @Test fun googleDirectionsApiLink() =
        assertEquals(Coordinates(59.31, 18.07, null),
            parse("https://www.google.com/maps/dir/?api=1&destination=59.31,18.07&travelmode=bicycling"))

    @Test fun googlePlaceLink() {
        val result = parse("https://www.google.com/maps/place/Gyrella/@59.3105,18.0745,17z/data=!3m1")
        assertEquals(Coordinates(59.3105, 18.0745, "Gyrella"), result)
    }

    @Test fun googleSearchLink() =
        assertEquals(Query("Götgatan 93"), parse("https://www.google.com/maps/search/G%C3%B6tgatan+93"))

    @Test fun wazeLink() =
        assertEquals(Coordinates(59.31, 18.07, null), parse("https://waze.com/ul?ll=59.31%2C18.07&navigate=yes"))

    @Test fun sharedTextPrefersLink() {
        val result = parse("Order 4411\nhttps://maps.google.com/?q=59.31,18.07")
        assertEquals(Coordinates(59.31, 18.07, null), result)
    }

    @Test fun sharedPlainAddress() =
        assertEquals(Query("Götgatan 93, 118 26 Stockholm"), parse("Götgatan 93\n118 26 Stockholm"))

    @Test fun rejectsEmptyAndTiny() {
        assertNull(parse(""))
        assertNull(parse("ab"))
    }

    @Test fun detectsShortLink() =
        assertEquals("https://maps.app.goo.gl/abc123",
            ExternalDestinationParser.shortLink("See https://maps.app.goo.gl/abc123"))

    @Test fun rejectsOutOfRangeCoordinates() =
        assertTrue(parse("geo:123.0,18.0") == null)
}
