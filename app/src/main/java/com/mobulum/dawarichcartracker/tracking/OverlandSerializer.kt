package com.mobulum.dawarichcartracker.tracking

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.format.DateTimeFormatter

data class GpsPoint(
    val latitude: Double,
    val longitude: Double,
    val timestampMs: Long,
    val altitude: Double?,
    val speedMps: Float?,
    val horizontalAccuracyM: Float?,
    val verticalAccuracyM: Float?,
    val courseDeg: Float?,
    val deviceId: String,
    val batteryLevel: Float?,
    val batteryState: String?,
    val isMoving: Boolean,
)

/**
 * Serializes GPS fixes into Dawarich's Overland GeoJSON batch format
 * (`POST /api/v1/overland/batches`).
 */
object OverlandSerializer {
    fun formatTimestampUtc(timestampMs: Long): String =
        DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(timestampMs))

    fun toFeatureJson(point: GpsPoint): String {
        val coordinates = JSONArray()
            .put(point.longitude)
            .put(point.latitude)

        val geometry = JSONObject()
            .put("type", "Point")
            .put("coordinates", coordinates)

        val motion = JSONArray()
            .put(if (point.isMoving) "driving" else "stationary")

        val properties = JSONObject()
            .put("timestamp", formatTimestampUtc(point.timestampMs))
            .put("device_id", point.deviceId)
            .put("motion", motion)
            .put("motion_authoritative", true)

        point.altitude?.takeIf { it.isFinite() }?.let {
            properties.put("altitude", it)
        }
        point.speedMps?.takeIf { it.isFinite() && it >= 0f }?.let {
            properties.put("speed", it.toDouble())
        }
        point.horizontalAccuracyM?.takeIf { it.isFinite() && it >= 0f }?.let {
            properties.put("horizontal_accuracy", it.toDouble())
        }
        point.verticalAccuracyM?.takeIf { it.isFinite() && it >= 0f }?.let {
            properties.put("vertical_accuracy", it.toDouble())
        }
        point.courseDeg?.takeIf { it.isFinite() }?.let {
            properties.put("course", it.toDouble())
        }
        point.batteryLevel?.takeIf { it.isFinite() && it in 0f..1f }?.let {
            properties.put("battery_level", it.toDouble())
        }
        point.batteryState?.takeIf { it.isNotBlank() }?.let {
            properties.put("battery_state", it)
        }

        return JSONObject()
            .put("type", "Feature")
            .put("geometry", geometry)
            .put("properties", properties)
            .toString()
    }

    fun wrapBatch(featureJsonList: List<String>): String {
        val locations = JSONArray()
        for (raw in featureJsonList) {
            locations.put(JSONObject(raw))
        }
        return JSONObject().put("locations", locations).toString()
    }
}
