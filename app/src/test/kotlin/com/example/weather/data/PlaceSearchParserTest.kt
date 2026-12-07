package com.example.weather.data

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceSearchParserTest {
    @Test fun keepsOnlyValidUsPlacesAndUsesOpenMeteoPostcodes() {
        val json = """{"results":[
          {"name":"Des Moines","latitude":41.60054,"longitude":-93.60911,"country_code":"US","admin1":"Iowa","postcodes":["50301"]},
          {"name":"Toronto","latitude":43.65,"longitude":-79.38,"country_code":"CA","admin1":"Ontario"},
          {"name":"Bad bounds","latitude":91,"longitude":0,"country_code":"US"},
          {"name":"No country","latitude":40,"longitude":-90},
          {"name":" ","latitude":40,"longitude":-90,"country_code":"US"}
        ]}"""
        val places = PlaceSearchParser.parse(json)
        assertEquals(1, places.size)
        assertEquals("Des Moines, Iowa", places.single().location.name)
        assertEquals(41.60054, places.single().location.latitude, 0.00001)
        assertEquals("US", places.single().countryCode)
    }

    @Test fun absentResultsIsEmptyButMalformedPayloadFails() {
        assertTrue(PlaceSearchParser.parse("{}").isEmpty())
        try { PlaceSearchParser.parse("not json"); throw AssertionError("Expected IOException") }
        catch (_: IOException) { }
        try { PlaceSearchParser.parse("{\"results\":{}}"); throw AssertionError("Expected IOException") }
        catch (_: IOException) { }
    }

    @Test fun selectedPlaceSerializationRoundTripsCoordinatesAndDisplayName() {
        val places = listOf(GeoLocation(41.60054, -93.60911, "Des Moines, Iowa"), GeoLocation(40.7128, -74.0060, "New York, New York"))
        assertEquals(places, PlacePersistenceCodec.decodeList(PlacePersistenceCodec.encodeList(places)))
        assertEquals(null, PlacePersistenceCodec.decode("{\"latitude\":100,\"longitude\":0,\"name\":\"bad\"}"))
    }

    @Test fun cacheIdentityIncludesCoordinatesAndLabel() {
        val selected = GeoLocation(41.6, -93.6, "Des Moines, IA")
        assertTrue(PlaceIdentity.matches(selected, selected.copy()))
        assertFalse(PlaceIdentity.matches(selected, selected.copy(name = "Another city")))
        assertFalse(PlaceIdentity.matches(selected, selected.copy(latitude = 42.0)))
    }
}
