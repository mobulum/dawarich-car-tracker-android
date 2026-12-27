package com.mobulum.dawarichcartracker.tracking

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class LocationSample(
    val latitude: Double,
    val longitude: Double,
    val timestampMs: Long,
    val speedMps: Float?,
    val accuracyM: Float?,
    val isFallbackProvider: Boolean = false,
)

data class SampleDecision(
    val accept: Boolean,
    val isMoving: Boolean,
    val reason: String,
    val isFallback: Boolean = false,
)

/**
 * Adaptive 1 Hz GPS sampling policy with indoor network/fused fallback:
 * - Records every ~1 second (900 ms tolerance for GPS clock jitter) while driving.
 * - Throttles to once every 30 seconds when completely stationary (< 0.3 m/s and < 5 m moved).
 * - Rejects invalid coordinates and overly coarse fixes (> 100 m GPS, > 500 m fallback).
 * - Uses fallback providers only when no fresh GPS fix was received in the last 15 seconds,
 *   and immediately upgrades back to real GPS as soon as one arrives.
 */
class SamplingPolicy {
    private var lastAccepted: LocationSample? = null
    private var lastPrimaryFixTimeMs: Long = Long.MIN_VALUE
    private var lastAcceptedWasFallback: Boolean = false

    fun reset() {
        lastAccepted = null
        lastPrimaryFixTimeMs = Long.MIN_VALUE
        lastAcceptedWasFallback = false
    }

    fun evaluate(sample: LocationSample): SampleDecision {
        if (!isValidCoordinate(sample.latitude, sample.longitude)) {
            return SampleDecision(accept = false, isMoving = false, reason = "invalid_coords", isFallback = sample.isFallbackProvider)
        }

        val prev = lastAccepted
        val accuracy = sample.accuracyM
        val validAccuracy = accuracy?.takeIf { it.isFinite() && it >= 0f }

        if (sample.isFallbackProvider) {
            if (lastPrimaryFixTimeMs != Long.MIN_VALUE &&
                (sample.timestampMs - lastPrimaryFixTimeMs) in 0L..GPS_PRIORITY_WINDOW_MS
            ) {
                return SampleDecision(accept = false, isMoving = false, reason = "gps_active", isFallback = true)
            }

            if (validAccuracy != null && validAccuracy > FALLBACK_MAX_ACCURACY_M) {
                return SampleDecision(accept = false, isMoving = false, reason = "fallback_low_accuracy", isFallback = true)
            }

            if (prev == null) {
                lastAccepted = sample
                lastAcceptedWasFallback = true
                return SampleDecision(accept = true, isMoving = false, reason = "first_fallback_fix", isFallback = true)
            }

            val elapsedMs = sample.timestampMs - prev.timestampMs
            if (elapsedMs < 0L) {
                return SampleDecision(accept = false, isMoving = false, reason = "out_of_order", isFallback = true)
            }

            val distanceM = distanceMeters(prev.latitude, prev.longitude, sample.latitude, sample.longitude)
            val speed = sample.speedMps?.takeIf { it.isFinite() && it >= 0f } ?: 0f
            val driftThresholdM = maxOf(MOVING_DISTANCE_M, (validAccuracy ?: 0f).toDouble() * 1.5)
            val isMoving = speed >= MOVING_SPEED_MPS || distanceM >= driftThresholdM

            return if (isMoving) {
                if (elapsedMs >= FALLBACK_MOVING_INTERVAL_MS) {
                    lastAccepted = sample
                    lastAcceptedWasFallback = true
                    SampleDecision(accept = true, isMoving = true, reason = "fallback_moving", isFallback = true)
                } else {
                    SampleDecision(accept = false, isMoving = true, reason = "fallback_throttled", isFallback = true)
                }
            } else {
                if (elapsedMs >= STATIONARY_INTERVAL_MS) {
                    lastAccepted = sample
                    lastAcceptedWasFallback = true
                    SampleDecision(accept = true, isMoving = false, reason = "fallback_stationary_30s", isFallback = true)
                } else {
                    SampleDecision(accept = false, isMoving = false, reason = "fallback_throttled", isFallback = true)
                }
            }
        }

        // Primary GPS provider
        if (validAccuracy != null) {
            if ((prev == null || lastAcceptedWasFallback) && validAccuracy > INITIAL_MAX_ACCURACY_M) {
                return SampleDecision(accept = false, isMoving = false, reason = "initial_low_accuracy")
            }
            if (prev != null && !lastAcceptedWasFallback && validAccuracy > MAX_ACCURACY_M) {
                return SampleDecision(accept = false, isMoving = false, reason = "low_accuracy")
            }
        }

        if (prev == null) {
            lastAccepted = sample
            lastPrimaryFixTimeMs = sample.timestampMs
            lastAcceptedWasFallback = false
            val initialMoving = (sample.speedMps ?: 0f) >= MOVING_SPEED_MPS
            return SampleDecision(accept = true, isMoving = initialMoving, reason = "first_fix")
        }

        if (lastAcceptedWasFallback && sample.timestampMs >= prev.timestampMs) {
            lastAccepted = sample
            lastPrimaryFixTimeMs = sample.timestampMs
            lastAcceptedWasFallback = false
            val moving = (sample.speedMps ?: 0f) >= MOVING_SPEED_MPS
            return SampleDecision(accept = true, isMoving = moving, reason = "gps_upgrade")
        }

        val elapsedMs = sample.timestampMs - prev.timestampMs
        if (elapsedMs < 0L) {
            return SampleDecision(accept = false, isMoving = false, reason = "out_of_order")
        }

        // Valid GPS fix keeps fallback suppressed even if throttled for timing.
        lastPrimaryFixTimeMs = sample.timestampMs

        val distanceM = distanceMeters(prev.latitude, prev.longitude, sample.latitude, sample.longitude)
        val speed = sample.speedMps?.takeIf { it.isFinite() && it >= 0f } ?: 0f
        val isMoving = speed >= MOVING_SPEED_MPS || distanceM >= MOVING_DISTANCE_M

        return if (isMoving) {
            if (elapsedMs >= MOVING_INTERVAL_MS) {
                lastAccepted = sample
                lastAcceptedWasFallback = false
                SampleDecision(accept = true, isMoving = true, reason = "moving_1hz")
            } else {
                SampleDecision(accept = false, isMoving = true, reason = "moving_throttled")
            }
        } else {
            if (elapsedMs >= STATIONARY_INTERVAL_MS) {
                lastAccepted = sample
                lastAcceptedWasFallback = false
                SampleDecision(accept = true, isMoving = false, reason = "stationary_30s")
            } else {
                SampleDecision(accept = false, isMoving = false, reason = "stationary_throttled")
            }
        }
    }

    companion object {
        const val MOVING_INTERVAL_MS = 900L
        const val STATIONARY_INTERVAL_MS = 30_000L
        const val GPS_PRIORITY_WINDOW_MS = 15_000L
        const val FALLBACK_MOVING_INTERVAL_MS = 5_000L
        const val MOVING_SPEED_MPS = 0.3f
        const val MOVING_DISTANCE_M = 5.0
        const val MAX_ACCURACY_M = 100.0f
        const val INITIAL_MAX_ACCURACY_M = 500.0f
        const val FALLBACK_MAX_ACCURACY_M = 500.0f
        private const val EARTH_RADIUS_M = 6_371_000.0

        fun isValidCoordinate(lat: Double, lon: Double): Boolean {
            if (!lat.isFinite() || !lon.isFinite()) return false
            if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) return false
            if (lat == 0.0 && lon == 0.0) return false
            return true
        }

        fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val rLat1 = Math.toRadians(lat1)
            val rLat2 = Math.toRadians(lat2)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(rLat1) * cos(rLat2) * sin(dLon / 2) * sin(dLon / 2)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return EARTH_RADIUS_M * c
        }
    }
}
