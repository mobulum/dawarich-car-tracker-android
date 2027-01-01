package com.mobulum.dawarichcartracker.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.mobulum.dawarichcartracker.R
import com.mobulum.dawarichcartracker.data.PointQueueDb
import com.mobulum.dawarichcartracker.data.Prefs
import com.mobulum.dawarichcartracker.network.DawarichApiClient
import com.mobulum.dawarichcartracker.network.LoginResult
import com.mobulum.dawarichcartracker.network.UploadResult
import com.mobulum.dawarichcartracker.review.InAppReviewManager
import com.mobulum.dawarichcartracker.tracking.GpsPoint
import com.mobulum.dawarichcartracker.tracking.LocationSample
import com.mobulum.dawarichcartracker.tracking.OverlandSerializer
import com.mobulum.dawarichcartracker.tracking.SamplingPolicy
import com.mobulum.dawarichcartracker.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class TrackingService : Service() {

    private data class PendingFix(
        val point: GpsPoint,
        val isFallbackProvider: Boolean,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var queueDb: PointQueueDb
    private lateinit var locationManager: LocationManager
    private lateinit var connectivityManager: ConnectivityManager
    private lateinit var notificationManager: NotificationManager

    private val flushTrigger = Channel<Unit>(Channel.CONFLATED)
    private val notificationLock = Any()

    private var fixChannel: Channel<PendingFix>? = null
    private var fixConsumerJob: Job? = null
    private var uploadJob: Job? = null
    private var probeJob: Job? = null
    private var seedJob: Job? = null
    private var initialCountJob: Job? = null

    private var gpsRegistered = false
    private var fallbackRegistered = false
    private var networkRegistered = false
    private var lastNotificationUpdateMs = 0L
    private var lastNotifiedMode: TrackerMode? = null
    @Volatile
    private var authFailed = false
    @Volatile
    private var serverUnreachable = false
    @Volatile
    private var lastLocationMode: TrackerMode = TrackerMode.SEARCHING_GPS

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleLocation(location, isFallbackProvider = false)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

        override fun onProviderEnabled(provider: String) {}

        override fun onProviderDisabled(provider: String) {
            if (lastLocationMode == TrackerMode.ACTIVE_MOVING || lastLocationMode == TrackerMode.STATIONARY) {
                lastLocationMode = if (fallbackRegistered) TrackerMode.FALLBACK_LOCATION else TrackerMode.SEARCHING_GPS
            }
            if (!authFailed && isOnline() && !serverUnreachable && !fallbackRegistered) {
                TrackingState.update { state ->
                    if (state.isRunning) state.copy(mode = TrackerMode.SEARCHING_GPS) else state
                }
                updateNotificationIfNeeded(force = true)
            }
        }
    }

    private val fallbackListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleLocation(location, isFallbackProvider = true)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

        override fun onProviderEnabled(provider: String) {}

        override fun onProviderDisabled(provider: String) {}
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            flushTrigger.trySend(Unit)
        }

        override fun onLost(network: Network) {
            if (!isOnline() && !authFailed) {
                TrackingState.update { state ->
                    if (state.isRunning) state.copy(mode = TrackerMode.OFFLINE_BUFFERING) else state
                }
                updateNotificationIfNeeded(force = true)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        queueDb = PointQueueDb.getInstance(this)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs.setTrackingEnabled(this, false)
            stopTracking()
            stopSelf()
            return START_NOT_STICKY
        }

        if (!Prefs.isConfigured(this)) {
            TrackingState.update { it.copy(mode = TrackerMode.STOPPED, isRunning = false) }
            refreshBufferedCountAsync(queueDb)
            stopSelf()
            return START_NOT_STICKY
        }

        if (!hasLocationPermission(this)) {
            TrackingState.update { it.copy(mode = TrackerMode.NO_PERMISSION, isRunning = false) }
            refreshBufferedCountAsync(queueDb)
            stopSelf()
            return START_NOT_STICKY
        }

        authFailed = false
        serverUnreachable = false
        lastLocationMode = TrackerMode.SEARCHING_GPS
        if (!startForegroundCompat()) {
            return START_NOT_STICKY
        }

        val initialOnline = isOnline()
        TrackingState.update {
            it.copy(
                mode = if (initialOnline) TrackerMode.SEARCHING_GPS else TrackerMode.OFFLINE_BUFFERING,
                isRunning = true,
                lastUploadError = "",
            )
        }

        startFixConsumer()
        startLocationUpdates()
        registerNetworkCallback()
        startUploadLoop()

        initialCountJob?.cancel()
        initialCountJob = scope.launch {
            val pendingCount = queueDb.count()
            if (!isActive) return@launch
            TrackingState.update { state ->
                if (state.isRunning) state.copy(bufferedPoints = pendingCount) else state
            }
            if (initialOnline && pendingCount == 0) {
                probeServerReachability()
            }
        }
        updateNotificationIfNeeded(force = true)

        return START_STICKY
    }

    override fun onDestroy() {
        stopTracking()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun stopTracking() {
        if (gpsRegistered) {
            runCatching { locationManager.removeUpdates(gpsListener) }
            gpsRegistered = false
        }
        if (fallbackRegistered) {
            runCatching { locationManager.removeUpdates(fallbackListener) }
            fallbackRegistered = false
        }
        if (networkRegistered) {
            runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
            networkRegistered = false
        }

        initialCountJob?.cancel()
        initialCountJob = null
        probeJob?.cancel()
        probeJob = null
        seedJob?.cancel()
        seedJob = null
        uploadJob?.cancel()
        uploadJob = null
        fixConsumerJob?.cancel()
        fixConsumerJob = null
        fixChannel?.close()
        fixChannel = null

        serverUnreachable = false
        lastLocationMode = TrackerMode.STOPPED

        val failed = authFailed
        val db = queueDb
        TrackingState.update {
            it.copy(
                mode = if (failed) TrackerMode.AUTH_ERROR else TrackerMode.STOPPED,
                isRunning = false,
            )
        }
        refreshBufferedCountAsync(db)
    }

    private fun startForegroundCompat(): Boolean {
        val notification = buildNotification(TrackingState.status.value)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (_: SecurityException) {
            TrackingState.update { it.copy(mode = TrackerMode.NO_PERMISSION, isRunning = false) }
            stopSelf()
            false
        } catch (_: IllegalStateException) {
            TrackingState.update { it.copy(mode = TrackerMode.STOPPED, isRunning = false) }
            stopSelf()
            false
        }
    }

    private fun startFixConsumer() {
        if (fixConsumerJob?.isActive == true && fixChannel != null) return
        fixConsumerJob?.cancel()
        fixChannel?.close()

        val channel = Channel<PendingFix>(Channel.BUFFERED)
        fixChannel = channel
        fixConsumerJob = scope.launch {
            val policy = SamplingPolicy()
            for (pending in channel) {
                ensureActive()
                val raw = pending.point
                val decision = policy.evaluate(
                    LocationSample(
                        latitude = raw.latitude,
                        longitude = raw.longitude,
                        timestampMs = raw.timestampMs,
                        speedMps = raw.speedMps,
                        accuracyM = raw.horizontalAccuracyM,
                        isFallbackProvider = pending.isFallbackProvider,
                    ),
                )
                if (!decision.accept) continue

                val (batteryLevel, batteryState) = readBatteryInfo()
                val point = raw.copy(
                    batteryLevel = batteryLevel,
                    batteryState = batteryState,
                    isMoving = decision.isMoving,
                )
                val featureJson = OverlandSerializer.toFeatureJson(point)
                val locMode = when {
                    decision.isFallback -> TrackerMode.FALLBACK_LOCATION
                    decision.isMoving -> TrackerMode.ACTIVE_MOVING
                    else -> TrackerMode.STATIONARY
                }
                val queueSize = queueDb.enqueue(featureJson, point.timestampMs)
                if (!isActive) break

                lastLocationMode = locMode
                val currentMode = when {
                    authFailed -> TrackerMode.AUTH_ERROR
                    !isOnline() || serverUnreachable -> TrackerMode.OFFLINE_BUFFERING
                    else -> locMode
                }
                TrackingState.update { state ->
                    if (!state.isRunning) {
                        state
                    } else {
                        state.copy(
                            mode = currentMode,
                            bufferedPoints = queueSize,
                            lastFixTimeMs = point.timestampMs,
                            lastSpeedKmh = (point.speedMps ?: 0f) * 3.6f,
                            lastAccuracyM = point.horizontalAccuracyM ?: -1f,
                        )
                    }
                }
                if (queueSize >= IMMEDIATE_FLUSH_THRESHOLD) {
                    flushTrigger.trySend(Unit)
                }
                updateNotificationIfNeeded(force = false)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        val availableProviders = runCatching { locationManager.allProviders }.getOrDefault(emptyList())
        try {
            if (!gpsRegistered &&
                LocationManager.GPS_PROVIDER in availableProviders &&
                locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
            ) {
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    GPS_MIN_TIME_MS,
                    0f,
                    gpsListener,
                    Looper.getMainLooper(),
                )
                gpsRegistered = true
            }

            if (!fallbackRegistered) {
                if (LocationManager.NETWORK_PROVIDER in availableProviders &&
                    locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
                ) {
                    locationManager.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        FALLBACK_MIN_TIME_MS,
                        0f,
                        fallbackListener,
                        Looper.getMainLooper(),
                    )
                    fallbackRegistered = true
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    LocationManager.FUSED_PROVIDER in availableProviders &&
                    locationManager.isProviderEnabled(LocationManager.FUSED_PROVIDER)
                ) {
                    locationManager.requestLocationUpdates(
                        LocationManager.FUSED_PROVIDER,
                        FALLBACK_MIN_TIME_MS,
                        0f,
                        fallbackListener,
                        Looper.getMainLooper(),
                    )
                    fallbackRegistered = true
                }
            }

            if (!gpsRegistered && !fallbackRegistered && LocationManager.PASSIVE_PROVIDER in availableProviders) {
                locationManager.requestLocationUpdates(
                    LocationManager.PASSIVE_PROVIDER,
                    FALLBACK_MIN_TIME_MS,
                    0f,
                    fallbackListener,
                    Looper.getMainLooper(),
                )
                fallbackRegistered = true
            }

            seedJob?.cancel()
            seedJob = scope.launch {
                seedFromLastKnownLocation(availableProviders)
            }
        } catch (_: SecurityException) {
            TrackingState.update { it.copy(mode = TrackerMode.NO_PERMISSION, isRunning = false) }
            stopSelf()
        } catch (_: IllegalArgumentException) {
            if (!authFailed && isOnline() && !serverUnreachable) {
                TrackingState.update { state ->
                    if (state.isRunning) state.copy(mode = TrackerMode.SEARCHING_GPS) else state
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun seedFromLastKnownLocation(availableProviders: List<String>) {
        val candidates = ArrayList<String>()
        if (LocationManager.GPS_PROVIDER in availableProviders) {
            candidates.add(LocationManager.GPS_PROVIDER)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocationManager.FUSED_PROVIDER in availableProviders) {
            candidates.add(LocationManager.FUSED_PROVIDER)
        }
        if (LocationManager.NETWORK_PROVIDER in availableProviders) {
            candidates.add(LocationManager.NETWORK_PROVIDER)
        }

        val now = System.currentTimeMillis()
        var bestProvider: String? = null
        var bestLocation: Location? = null
        for (provider in candidates) {
            val loc = runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull() ?: continue
            val age = now - loc.time
            if (age !in 0L..LAST_KNOWN_MAX_AGE_MS) continue
            if (bestLocation == null || loc.time > bestLocation.time) {
                bestLocation = loc
                bestProvider = provider
            }
        }

        if (bestLocation != null && bestProvider != null) {
            val age = now - bestLocation.time
            val treatAsFallback = bestProvider != LocationManager.GPS_PROVIDER ||
                age > SamplingPolicy.GPS_PRIORITY_WINDOW_MS
            handleLocation(bestLocation, isFallbackProvider = treatAsFallback)
        }
    }

    private fun probeServerReachability() {
        val serverUrl = Prefs.getServerUrl(this)
        val apiKey = Prefs.getApiKey(this)
        if (serverUrl.isBlank() || apiKey.isBlank()) return

        probeJob?.cancel()
        probeJob = scope.launch {
            val result = DawarichApiClient.verifyApiKey(serverUrl, apiKey)
            if (!isActive) return@launch
            when (result) {
                is LoginResult.Success -> {
                    serverUnreachable = false
                    if (!authFailed) {
                        TrackingState.update { state ->
                            if (!state.isRunning) {
                                state
                            } else if (state.mode == TrackerMode.OFFLINE_BUFFERING) {
                                state.copy(mode = lastLocationMode, lastUploadError = "")
                            } else {
                                state.copy(lastUploadError = "")
                            }
                        }
                        updateNotificationIfNeeded(force = true)
                    }
                }
                is LoginResult.Error -> {
                    if (result.code == 401 || result.code == 403) {
                        authFailed = true
                        TrackingState.update { state ->
                            if (!state.isRunning) {
                                state
                            } else {
                                state.copy(
                                    mode = TrackerMode.AUTH_ERROR,
                                    lastUploadError = "HTTP ${result.code}",
                                )
                            }
                        }
                    } else {
                        serverUnreachable = true
                        TrackingState.update { state ->
                            if (!state.isRunning) {
                                state
                            } else {
                                state.copy(
                                    mode = TrackerMode.OFFLINE_BUFFERING,
                                    lastUploadError = result.message,
                                )
                            }
                        }
                    }
                    updateNotificationIfNeeded(force = true)
                }
                is LoginResult.OtpRequired -> {
                    // Not expected for bearer API key checks.
                }
            }
        }
    }

    private fun registerNetworkCallback() {
        if (networkRegistered) return
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, networkCallback)
            networkRegistered = true
        }
    }

    private fun handleLocation(location: Location, isFallbackProvider: Boolean) {
        val speedMps = if (location.hasSpeed()) location.speed else null
        val accuracyM = if (location.hasAccuracy()) location.accuracy else null
        val timestampMs = if (location.time > 0L) location.time else System.currentTimeMillis()
        val verticalAccuracy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && location.hasVerticalAccuracy()) {
            location.verticalAccuracyMeters
        } else {
            null
        }
        val rawPoint = GpsPoint(
            latitude = location.latitude,
            longitude = location.longitude,
            timestampMs = timestampMs,
            altitude = if (location.hasAltitude()) location.altitude else null,
            speedMps = speedMps,
            horizontalAccuracyM = accuracyM,
            verticalAccuracyM = verticalAccuracy,
            courseDeg = if (location.hasBearing()) location.bearing else null,
            deviceId = Prefs.getDeviceId(this),
            batteryLevel = null,
            batteryState = null,
            isMoving = false,
        )
        fixChannel?.trySend(PendingFix(rawPoint, isFallbackProvider))
    }

    private fun startUploadLoop() {
        if (uploadJob?.isActive == true) return
        uploadJob = scope.launch {
            var backoffMs = BASE_FLUSH_INTERVAL_MS
            while (isActive) {
                if (authFailed) {
                    delay(AUTH_ERROR_PAUSE_MS)
                    continue
                }

                val uploadedAny = flushQueueOnce()
                backoffMs = if (uploadedAny == null) {
                    // Queue empty or offline
                    BASE_FLUSH_INTERVAL_MS
                } else if (uploadedAny) {
                    BASE_FLUSH_INTERVAL_MS
                } else {
                    (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
                }

                withTimeoutOrNull(backoffMs) {
                    flushTrigger.receive()
                }
            }
        }
    }

    /**
     * Returns:
     * - null when queue is empty or no network
     * - true when at least one batch uploaded successfully
     * - false when upload failed with a retryable error
     */
    private suspend fun flushQueueOnce(): Boolean? {
        if (!isOnline()) {
            val pending = queueDb.count()
            if (!authFailed) {
                TrackingState.update { state ->
                    if (state.isRunning) state.copy(mode = TrackerMode.OFFLINE_BUFFERING, bufferedPoints = pending) else state
                }
                updateNotificationIfNeeded(force = false)
            }
            return null
        }

        val serverUrl = Prefs.getServerUrl(this)
        val apiKey = Prefs.getApiKey(this)
        if (serverUrl.isBlank() || apiKey.isBlank()) return null

        var uploadedAny = false
        while (true) {
            currentCoroutineContext().ensureActive()
            val batch = queueDb.peekBatch(MAX_BATCH_SIZE)
            if (batch.isEmpty()) {
                return if (uploadedAny) true else null
            }

            val batchJson = OverlandSerializer.wrapBatch(batch.map { it.payloadJson })
            when (val result = DawarichApiClient.sendBatch(serverUrl, apiKey, batchJson)) {
                is UploadResult.Success -> {
                    serverUnreachable = false
                    queueDb.deleteByIds(batch.map { it.id })
                    InAppReviewManager.recordUploadedPoints(applicationContext, batch.size)
                    val remaining = queueDb.count()
                    TrackingState.update { state ->
                        if (!state.isRunning) {
                            state.copy(bufferedPoints = remaining, uploadedCount = state.uploadedCount + batch.size)
                        } else {
                            state.copy(
                                mode = lastLocationMode,
                                bufferedPoints = remaining,
                                uploadedCount = state.uploadedCount + batch.size,
                                lastUploadTimeMs = System.currentTimeMillis(),
                                lastUploadError = "",
                            )
                        }
                    }
                    uploadedAny = true
                    updateNotificationIfNeeded(force = false)
                }
                is UploadResult.Unauthorized -> {
                    authFailed = true
                    val remaining = queueDb.count()
                    TrackingState.update { state ->
                        if (!state.isRunning) {
                            state.copy(bufferedPoints = remaining)
                        } else {
                            state.copy(
                                mode = TrackerMode.AUTH_ERROR,
                                lastUploadError = "HTTP ${result.code}",
                                bufferedPoints = remaining,
                            )
                        }
                    }
                    updateNotificationIfNeeded(force = true)
                    return false
                }
                is UploadResult.RetryableError -> {
                    serverUnreachable = true
                    val remaining = queueDb.count()
                    TrackingState.update { state ->
                        if (!state.isRunning) {
                            state.copy(bufferedPoints = remaining)
                        } else {
                            state.copy(
                                mode = TrackerMode.OFFLINE_BUFFERING,
                                lastUploadError = result.message,
                                bufferedPoints = remaining,
                            )
                        }
                    }
                    updateNotificationIfNeeded(force = false)
                    return false
                }
            }
        }
    }

    private fun readBatteryInfo(): Pair<Float?, String?> {
        val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return null to null
        val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val fraction = if (level >= 0 && scale > 0) level.toFloat() / scale.toFloat() else null
        val state = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
            BatteryManager.BATTERY_STATUS_FULL -> "full"
            BatteryManager.BATTERY_STATUS_DISCHARGING,
            BatteryManager.BATTERY_STATUS_NOT_CHARGING,
            -> "unplugged"
            else -> null
        }
        return fraction to state
    }

    private fun isOnline(): Boolean {
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun updateNotificationIfNeeded(force: Boolean) {
        val state = TrackingState.status.value
        if (!state.isRunning) return
        val shouldNotify = synchronized(notificationLock) {
            val now = System.currentTimeMillis()
            if (!force && state.mode == lastNotifiedMode && now - lastNotificationUpdateMs < NOTIF_UPDATE_MIN_MS) {
                false
            } else {
                lastNotifiedMode = state.mode
                lastNotificationUpdateMs = now
                true
            }
        }
        if (shouldNotify) {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(state))
        }
    }

    private fun buildNotification(state: TrackingStatus): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val statusLabel = when (state.mode) {
            TrackerMode.ACTIVE_MOVING -> getString(R.string.status_active_moving)
            TrackerMode.STATIONARY -> getString(R.string.status_stationary)
            TrackerMode.FALLBACK_LOCATION -> getString(R.string.status_fallback_location)
            TrackerMode.OFFLINE_BUFFERING -> getString(R.string.status_offline_buffering)
            TrackerMode.AUTH_ERROR -> getString(R.string.status_auth_error)
            TrackerMode.NO_PERMISSION -> getString(R.string.status_no_permission)
            TrackerMode.SEARCHING_GPS -> getString(R.string.status_searching_gps)
            TrackerMode.STOPPED -> getString(R.string.status_stopped)
        }

        val text = getString(
            R.string.notification_text_format,
            statusLabel,
            state.bufferedPoints,
            state.lastSpeedKmh.toInt(),
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_tracker)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.btn_stop), stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "dawarich_tracking_channel"
        private const val NOTIFICATION_ID = 1001
        private const val GPS_MIN_TIME_MS = 1_000L
        private const val FALLBACK_MIN_TIME_MS = 5_000L
        private const val LAST_KNOWN_MAX_AGE_MS = 120_000L
        private const val BASE_FLUSH_INTERVAL_MS = 5_000L
        private const val MAX_BACKOFF_MS = 30_000L
        private const val AUTH_ERROR_PAUSE_MS = 60_000L
        private const val MAX_BATCH_SIZE = 100
        private const val IMMEDIATE_FLUSH_THRESHOLD = 50
        private const val NOTIF_UPDATE_MIN_MS = 10_000L

        const val ACTION_START = "com.mobulum.dawarichcartracker.action.START"
        const val ACTION_STOP = "com.mobulum.dawarichcartracker.action.STOP"

        private val ioRefreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private fun refreshBufferedCountAsync(db: PointQueueDb) {
            ioRefreshScope.launch {
                val remaining = runCatching { db.count() }.getOrDefault(0)
                TrackingState.update { it.copy(bufferedPoints = remaining) }
            }
        }

        fun hasLocationPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED

        fun hasBackgroundLocationPermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun start(context: Context) {
            val intent = Intent(context, TrackingService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            Prefs.setTrackingEnabled(context, false)
            context.stopService(Intent(context, TrackingService::class.java))
        }
    }
}
