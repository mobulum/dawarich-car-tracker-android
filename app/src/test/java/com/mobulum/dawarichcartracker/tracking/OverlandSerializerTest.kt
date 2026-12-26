package com.mobulum.dawarichcartracker.tracking

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlandSerializerTest {

    @Test
    fun serializesGeoJsonWithLonLatOrderAndMotion() {
        val point = GpsPoint(
            latitude = 52.2297,
            longitude = 21.0122,
            timestampMs = 1_766_700_000_000L,
            altitude = 112.5,
            speedMps = 13.8f,
            horizontalAccuracyM = 4.2f,
            verticalAccuracyM = 6.0f,
            courseDeg = 180.0f,
            deviceId = "car-tablet",
            batteryLevel = 0.85f,
            batteryState = "charging",
            isMoving = true,
        )

        val json = JSONObject(OverlandSerializer.toFeatureJson(point))
        assertEquals("Feature", json.getString("type"))

        val coords = json.getJSONObject("geometry").getJSONArray("coordinates")
        assertEquals(21.0122, coords.getDouble(0), 0.00001)
        assertEquals(52.2297, coords.getDouble(1), 0.00001)

        val props = json.getJSONObject("properties")
        assertEquals("car-tablet", props.getString("device_id"))
        assertEquals("driving", props.getJSONArray("motion").getString(0))
        assertTrue(props.getBoolean("motion_authoritative"))
        assertEquals("charging", props.getString("battery_state"))
        assertTrue(props.getString("timestamp").endsWith("Z"))
    }

    @Test
    fun wrapsMultipleFeaturesIntoLocationsBatch() {
        val p1 = OverlandSerializer.toFeatureJson(
            GpsPoint(52.1, 21.0, 1_000L, null, 0f, 5f, null, null, "tablet", null, null, false),
        )
        val p2 = OverlandSerializer.toFeatureJson(
            GpsPoint(52.2, 21.1, 2_000L, null, 5f, 5f, null, null, "tablet", null, null, true),
        )

        val batch = JSONObject(OverlandSerializer.wrapBatch(listOf(p1, p2)))
        val locations = batch.getJSONArray("locations")
        assertEquals(2, locations.length())
        assertEquals(
            "stationary",
            locations.getJSONObject(0).getJSONObject("properties").getJSONArray("motion").getString(0),
        )
        assertEquals(
            "driving",
            locations.getJSONObject(1).getJSONObject("properties").getJSONArray("motion").getString(0),
        )
    }
}
