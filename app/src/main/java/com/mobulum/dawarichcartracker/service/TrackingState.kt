package com.mobulum.dawarichcartracker.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class TrackerMode {
    STOPPED,
    SEARCHING_GPS,
    FALLBACK_LOCATION,
    ACTIVE_MOVING,
    STATIONARY,
    OFFLINE_BUFFERING,
    AUTH_ERROR,
    NO_PERMISSION,
}

data class TrackingStatus(
    val mode: TrackerMode = TrackerMode.STOPPED,
    val isRunning: Boolean = false,
    val bufferedPoints: Int = 0,
    val uploadedCount: Long = 0L,
    val lastFixTimeMs: Long = 0L,
    val lastUploadTimeMs: Long = 0L,
    val lastUploadError: String = "",
    val lastSpeedKmh: Float = 0f,
    val lastAccuracyM: Float = -1f,
)

object TrackingState {
    private val _status = MutableStateFlow(TrackingStatus())
    val status: StateFlow<TrackingStatus> = _status.asStateFlow()

    fun update(transform: (TrackingStatus) -> TrackingStatus) {
        _status.update(transform)
    }

    fun reset(bufferedPoints: Int = 0) {
        _status.value = TrackingStatus(bufferedPoints = bufferedPoints)
    }
}
