package com.mobulum.dawarichcartracker.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.mobulum.dawarichcartracker.BuildConfig
import com.mobulum.dawarichcartracker.R
import com.mobulum.dawarichcartracker.data.PointQueueDb
import com.mobulum.dawarichcartracker.data.Prefs
import com.mobulum.dawarichcartracker.network.DawarichApiClient
import com.mobulum.dawarichcartracker.network.LoginResult
import com.mobulum.dawarichcartracker.review.InAppReviewManager
import com.mobulum.dawarichcartracker.service.TrackerMode
import com.mobulum.dawarichcartracker.service.TrackingService
import com.mobulum.dawarichcartracker.service.TrackingState
import com.mobulum.dawarichcartracker.service.TrackingStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

class MainActivity : AppCompatActivity() {

    private lateinit var contentContainer: LinearLayout
    private lateinit var loginContainer: LinearLayout
    private lateinit var statusContainer: LinearLayout

    private lateinit var inputServerUrl: EditText
    private lateinit var textHttpWarning: TextView
    private lateinit var inputDeviceId: EditText
    private lateinit var inputEmail: EditText
    private lateinit var inputPassword: EditText
    private lateinit var inputApiKey: EditText
    private lateinit var inputOtp: EditText
    private lateinit var emailFieldsGroup: LinearLayout
    private lateinit var btnToggleAuthMode: Button
    private lateinit var btnSignIn: Button
    private lateinit var textLoginError: TextView

    private lateinit var textStatusBadge: TextView
    private lateinit var textServerInfo: TextView
    private lateinit var textAccountInfo: TextView
    private lateinit var textStatusHttpWarning: TextView
    private lateinit var textGpsInfo: TextView
    private lateinit var textBufferInfo: TextView
    private lateinit var textUploadInfo: TextView
    private lateinit var textOfflineNotice: TextView
    private lateinit var textUploadError: TextView
    private lateinit var permissionBanner: LinearLayout
    private lateinit var btnGrantBackground: Button
    private lateinit var btnBatteryOpt: Button
    private lateinit var btnToggleTracking: Button
    private lateinit var btnSignOut: Button
    private lateinit var btnRateApp: Button

    private var useApiKeyMode = false
    private var pendingOtpChallengeToken: String? = null
    private var pendingLoginStart = false
    private var activeDemoMode: String? = null

    private val foregroundPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val fineGranted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            TrackingService.hasLocationPermission(this)
        if (fineGranted) {
            if (pendingLoginStart || Prefs.isConfiguredAndEnabled(this)) {
                pendingLoginStart = false
                startTrackingNow()
            }
            maybePromptBackgroundLocation()
        } else {
            pendingLoginStart = false
            showLoginError(getString(R.string.error_location_permission_required))
            if (!shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)) {
                showPermissionSettingsDialog(
                    titleRes = R.string.dialog_location_perm_title,
                    messageRes = R.string.dialog_location_perm_settings_msg,
                )
            }
        }
        updatePermissionBanner()
    }

    private val backgroundPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        updatePermissionBanner()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            !granted &&
            !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        ) {
            showPermissionSettingsDialog(
                titleRes = R.string.bg_location_disclosure_title,
                messageRes = R.string.dialog_bg_perm_settings_msg,
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContentView(R.layout.activity_main)

        if (savedInstanceState != null) {
            useApiKeyMode = savedInstanceState.getBoolean(KEY_USE_API_KEY_MODE, false)
            pendingOtpChallengeToken = savedInstanceState.getString(KEY_PENDING_OTP_TOKEN)
            pendingLoginStart = savedInstanceState.getBoolean(KEY_PENDING_LOGIN_START, false)
        }

        val rootScroll = findViewById<View>(R.id.root_scroll)
        ViewCompat.setOnApplyWindowInsetsListener(rootScroll) { view, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            WindowInsetsCompat.CONSUMED
        }
        bindViews()
        applyResponsiveWidthCap(rootScroll)
        applyAuthModeUi()
        setupListeners()
        InAppReviewManager.recordAppLaunch(this)
        if (!applyDebugDemoIntent(intent)) {
            refreshUiMode()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                TrackingState.status.collect { status ->
                    renderStatus(status)
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_USE_API_KEY_MODE, useApiKeyMode)
        outState.putString(KEY_PENDING_OTP_TOKEN, pendingOtpChallengeToken)
        outState.putBoolean(KEY_PENDING_LOGIN_START, pendingLoginStart)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!applyDebugDemoIntent(intent)) {
            refreshUiMode()
        }
    }

    override fun onResume() {
        super.onResume()
        if (activeDemoMode != null) return
        refreshUiMode()
        updatePermissionBanner()
        if (Prefs.isConfiguredAndEnabled(this) &&
            TrackingService.hasLocationPermission(this) &&
            !TrackingState.status.value.isRunning
        ) {
            startTrackingNow()
        }
        InAppReviewManager.maybeRequestReview(
            activity = this,
            status = TrackingState.status.value,
            isDemoMode = activeDemoMode != null,
            hasBlockingBanner = permissionBanner.visibility == View.VISIBLE,
        )
    }

    private fun applyDebugDemoIntent(intent: Intent?): Boolean {
        if (!BuildConfig.DEBUG || intent == null) return false

        val localeTag = intent.getStringExtra("demo_locale")?.trim()
        if (!localeTag.isNullOrEmpty()) {
            val targetLocales = LocaleListCompat.forLanguageTags(localeTag)
            if (AppCompatDelegate.getApplicationLocales().toLanguageTags() != targetLocales.toLanguageTags()) {
                AppCompatDelegate.setApplicationLocales(targetLocales)
            }
        }

        val demoMode = intent.getStringExtra("demo_mode")?.trim() ?: return false
        activeDemoMode = demoMode

        when (demoMode) {
            "login" -> {
                loginContainer.visibility = View.VISIBLE
                statusContainer.visibility = View.GONE
                textLoginError.visibility = View.GONE
                inputServerUrl.setText("")
                inputDeviceId.setText("car-tablet")
                inputEmail.setText("")
                inputPassword.setText("")
            }
            "active" -> {
                loginContainer.visibility = View.GONE
                statusContainer.visibility = View.VISIBLE
                permissionBanner.visibility = View.GONE
                textStatusHttpWarning.visibility = View.GONE
                textServerInfo.text = "https://dawarich.example.com"
                textAccountInfo.text = "driver@example.com  •  car-tablet"
                TrackingState.update {
                    TrackingStatus(
                        mode = TrackerMode.ACTIVE_MOVING,
                        isRunning = true,
                        bufferedPoints = 0,
                        uploadedCount = 1482L,
                        lastFixTimeMs = System.currentTimeMillis(),
                        lastUploadTimeMs = System.currentTimeMillis() - 3_000L,
                        lastUploadError = "",
                        lastSpeedKmh = 84f,
                        lastAccuracyM = 3.4f,
                    )
                }
            }
            "offline" -> {
                loginContainer.visibility = View.GONE
                statusContainer.visibility = View.VISIBLE
                permissionBanner.visibility = View.GONE
                textStatusHttpWarning.visibility = View.GONE
                textServerInfo.text = "https://dawarich.example.com"
                textAccountInfo.text = "driver@example.com  •  car-tablet"
                TrackingState.update {
                    TrackingStatus(
                        mode = TrackerMode.OFFLINE_BUFFERING,
                        isRunning = true,
                        bufferedPoints = 42,
                        uploadedCount = 1482L,
                        lastFixTimeMs = System.currentTimeMillis(),
                        lastUploadTimeMs = System.currentTimeMillis() - 48_000L,
                        lastUploadError = "",
                        lastSpeedKmh = 68f,
                        lastAccuracyM = 4.1f,
                    )
                }
            }
            else -> {
                activeDemoMode = null
                return false
            }
        }
        return true
    }

    private fun bindViews() {
        contentContainer = findViewById(R.id.content_container)
        loginContainer = findViewById(R.id.login_container)
        statusContainer = findViewById(R.id.status_container)

        inputServerUrl = findViewById(R.id.input_server_url)
        textHttpWarning = findViewById(R.id.text_http_warning)
        inputDeviceId = findViewById(R.id.input_device_id)
        inputEmail = findViewById(R.id.input_email)
        inputPassword = findViewById(R.id.input_password)
        inputApiKey = findViewById(R.id.input_api_key)
        inputOtp = findViewById(R.id.input_otp)
        emailFieldsGroup = findViewById(R.id.email_fields_group)
        btnToggleAuthMode = findViewById(R.id.btn_toggle_auth_mode)
        btnSignIn = findViewById(R.id.btn_sign_in)
        textLoginError = findViewById(R.id.text_login_error)

        textStatusBadge = findViewById(R.id.text_status_badge)
        textServerInfo = findViewById(R.id.text_server_info)
        textAccountInfo = findViewById(R.id.text_account_info)
        textStatusHttpWarning = findViewById(R.id.text_status_http_warning)
        textGpsInfo = findViewById(R.id.text_gps_info)
        textBufferInfo = findViewById(R.id.text_buffer_info)
        textUploadInfo = findViewById(R.id.text_upload_info)
        textOfflineNotice = findViewById(R.id.text_offline_notice)
        textUploadError = findViewById(R.id.text_upload_error)
        permissionBanner = findViewById(R.id.permission_banner)
        btnGrantBackground = findViewById(R.id.btn_grant_background)
        btnBatteryOpt = findViewById(R.id.btn_battery_opt)
        btnToggleTracking = findViewById(R.id.btn_toggle_tracking)
        btnSignOut = findViewById(R.id.btn_sign_out)
        btnRateApp = findViewById(R.id.btn_rate_app)

        inputServerUrl.setText(Prefs.getServerUrl(this))
        inputDeviceId.setText(Prefs.getDeviceId(this))
        updateHttpWarning()
    }

    private fun applyResponsiveWidthCap(rootScroll: View) {
        val maxContentWidthPx = resources.getDimensionPixelSize(R.dimen.content_max_width)
        rootScroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val availableWidth = rootScroll.width - rootScroll.paddingLeft - rootScroll.paddingRight
            if (availableWidth <= 0) return@addOnLayoutChangeListener
            val desiredWidth = maxContentWidthPx + contentContainer.paddingLeft + contentContainer.paddingRight
            val targetWidth = if (availableWidth > desiredWidth) desiredWidth else ViewGroup.LayoutParams.MATCH_PARENT
            if (contentContainer.layoutParams.width != targetWidth) {
                contentContainer.post {
                    val lp = contentContainer.layoutParams
                    if (lp.width != targetWidth) {
                        lp.width = targetWidth
                        contentContainer.layoutParams = lp
                    }
                }
            }
        }
    }

    private fun applyAuthModeUi() {
        if (useApiKeyMode) {
            emailFieldsGroup.visibility = View.GONE
            inputApiKey.visibility = View.VISIBLE
            btnToggleAuthMode.text = getString(R.string.btn_use_email_password)
        } else {
            emailFieldsGroup.visibility = View.VISIBLE
            inputApiKey.visibility = View.GONE
            btnToggleAuthMode.text = getString(R.string.btn_use_api_key)
        }
        inputOtp.visibility = if (pendingOtpChallengeToken != null) View.VISIBLE else View.GONE
    }

    private fun updateHttpWarning() {
        val normalized = Prefs.normalizeServerUrl(inputServerUrl.text.toString())
        textHttpWarning.visibility = if (normalized.startsWith("http://", ignoreCase = true)) {
            View.VISIBLE
        } else {
            View.GONE
        }
    }

    private fun setupListeners() {
        inputServerUrl.doAfterTextChanged { updateHttpWarning() }

        btnToggleAuthMode.setOnClickListener {
            useApiKeyMode = !useApiKeyMode
            pendingOtpChallengeToken = null
            inputOtp.setText("")
            applyAuthModeUi()
            textLoginError.visibility = View.GONE
        }

        btnSignIn.setOnClickListener { submitSignIn() }

        btnToggleTracking.setOnClickListener {
            if (TrackingState.status.value.isRunning || Prefs.isTrackingEnabled(this)) {
                TrackingService.stop(this)
                InAppReviewManager.maybeRequestReview(
                    activity = this,
                    status = TrackingState.status.value,
                    isDemoMode = activeDemoMode != null,
                    hasBlockingBanner = permissionBanner.visibility == View.VISIBLE,
                )
            } else {
                Prefs.setTrackingEnabled(this, true)
                ensurePermissionsAndStart()
            }
        }

        btnGrantBackground.setOnClickListener {
            if (!TrackingService.hasLocationPermission(this)) {
                ensurePermissionsAndStart()
            } else {
                showBackgroundDisclosureDialog()
            }
        }

        btnBatteryOpt.setOnClickListener { openBatteryOptimizationSettings() }

        btnSignOut.setOnClickListener {
            TrackingService.stop(this)
            Prefs.clearSession(this)
            pendingOtpChallengeToken = null
            inputOtp.visibility = View.GONE
            inputOtp.setText("")
            inputPassword.setText("")
            inputApiKey.setText("")
            refreshUiMode()
            lifecycleScope.launch {
                withContext(Dispatchers.IO) {
                    PointQueueDb.getInstance(this@MainActivity).clear()
                }
                TrackingState.reset(bufferedPoints = 0)
            }
        }

        btnRateApp.setOnClickListener {
            InAppReviewManager.openStoreListing(this)
        }
    }

    private fun submitSignIn() {
        val rawServer = inputServerUrl.text.toString().trim()
        val serverUrl = Prefs.normalizeServerUrl(rawServer)
        val deviceId = inputDeviceId.text.toString().trim().ifBlank { Prefs.defaultDeviceId() }

        if (serverUrl.isBlank()) {
            showLoginError(getString(R.string.error_server_required))
            return
        }

        val challengeToken = pendingOtpChallengeToken
        if (challengeToken != null) {
            val otp = inputOtp.text.toString().trim()
            if (otp.isBlank()) {
                showLoginError(getString(R.string.error_otp_required))
                return
            }
            setLoginLoading(true)
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    DawarichApiClient.verifyOtp(serverUrl, challengeToken, otp)
                }
                handleLoginResult(serverUrl, deviceId, result)
            }
            return
        }

        if (useApiKeyMode) {
            val apiKey = inputApiKey.text.toString().trim()
            if (apiKey.isBlank()) {
                showLoginError(getString(R.string.error_api_key_required))
                return
            }
            setLoginLoading(true)
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    DawarichApiClient.verifyApiKey(serverUrl, apiKey)
                }
                handleLoginResult(serverUrl, deviceId, result)
            }
        } else {
            val email = inputEmail.text.toString().trim()
            val password = inputPassword.text.toString()
            if (email.isBlank() || password.isBlank()) {
                showLoginError(getString(R.string.error_credentials_required))
                return
            }
            setLoginLoading(true)
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    DawarichApiClient.login(serverUrl, email, password)
                }
                handleLoginResult(serverUrl, deviceId, result)
            }
        }
    }

    private fun handleLoginResult(serverUrl: String, deviceId: String, result: LoginResult) {
        setLoginLoading(false)
        when (result) {
            is LoginResult.Success -> {
                pendingOtpChallengeToken = null
                textLoginError.visibility = View.GONE
                Prefs.saveSession(
                    context = this,
                    serverUrl = serverUrl,
                    apiKey = result.apiKey,
                    email = result.email.ifBlank { inputEmail.text.toString().trim() },
                    deviceId = deviceId,
                    trackingEnabled = true,
                )
                refreshUiMode()
                ensurePermissionsAndStart()
            }
            is LoginResult.OtpRequired -> {
                pendingOtpChallengeToken = result.challengeToken
                inputOtp.visibility = View.VISIBLE
                inputOtp.requestFocus()
                showLoginError(getString(R.string.msg_otp_required))
            }
            is LoginResult.Error -> {
                showLoginError(result.message)
            }
        }
    }

    private fun setLoginLoading(loading: Boolean) {
        btnSignIn.isEnabled = !loading
        btnSignIn.text = if (loading) getString(R.string.btn_signing_in) else getString(R.string.btn_sign_in_start)
    }

    private fun showLoginError(message: String) {
        textLoginError.text = message
        textLoginError.visibility = View.VISIBLE
    }

    private fun refreshUiMode() {
        val configured = Prefs.isConfigured(this)
        if (configured) {
            val serverUrl = Prefs.getServerUrl(this)
            loginContainer.visibility = View.GONE
            statusContainer.visibility = View.VISIBLE
            textServerInfo.text = serverUrl
            val email = Prefs.getEmail(this).ifBlank { getString(R.string.label_api_key_auth) }
            textAccountInfo.text = "$email  •  ${Prefs.getDeviceId(this)}"
            textStatusHttpWarning.visibility = if (serverUrl.startsWith("http://", ignoreCase = true)) {
                View.VISIBLE
            } else {
                View.GONE
            }
            updatePermissionBanner()
            renderStatus(TrackingState.status.value)
        } else {
            loginContainer.visibility = View.VISIBLE
            statusContainer.visibility = View.GONE
            updateHttpWarning()
        }
    }

    private fun renderStatus(status: TrackingStatus) {
        val (labelRes, colorRes) = when (status.mode) {
            TrackerMode.ACTIVE_MOVING -> R.string.status_active_moving to R.color.status_active
            TrackerMode.STATIONARY -> R.string.status_stationary to R.color.status_stationary
            TrackerMode.FALLBACK_LOCATION -> R.string.status_fallback_location to R.color.status_info
            TrackerMode.OFFLINE_BUFFERING -> R.string.status_offline_buffering to R.color.status_warn
            TrackerMode.AUTH_ERROR -> R.string.status_auth_error to R.color.status_error
            TrackerMode.NO_PERMISSION -> R.string.status_no_permission to R.color.status_error
            TrackerMode.SEARCHING_GPS -> R.string.status_searching_gps to R.color.status_info
            TrackerMode.STOPPED -> R.string.status_stopped to R.color.status_muted
        }
        textStatusBadge.text = getString(labelRes)
        textStatusBadge.setTextColor(ContextCompat.getColor(this, colorRes))

        val accText = if (status.lastAccuracyM >= 0f) {
            String.format("%.1f m", status.lastAccuracyM)
        } else {
            "—"
        }
        textGpsInfo.text = getString(R.string.fmt_gps_info, status.lastSpeedKmh.toInt(), accText)
        textBufferInfo.text = getString(R.string.fmt_buffer_info, status.bufferedPoints, status.uploadedCount)

        val timeStr = if (status.lastUploadTimeMs > 0L) {
            DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(status.lastUploadTimeMs))
        } else {
            "—"
        }
        textUploadInfo.text = getString(R.string.fmt_last_upload, timeStr)

        textOfflineNotice.visibility = if (status.mode == TrackerMode.OFFLINE_BUFFERING) View.VISIBLE else View.GONE

        if (status.lastUploadError.isNotBlank()) {
            val errorColorRes = when (status.mode) {
                TrackerMode.OFFLINE_BUFFERING -> R.color.text_secondary
                TrackerMode.AUTH_ERROR -> R.color.status_error
                else -> R.color.status_warn
            }
            textUploadError.setTextColor(ContextCompat.getColor(this, errorColorRes))
            textUploadError.text = status.lastUploadError
            textUploadError.visibility = View.VISIBLE
        } else {
            textUploadError.visibility = View.GONE
        }

        val running = status.isRunning || Prefs.isTrackingEnabled(this)
        btnToggleTracking.text = if (running) getString(R.string.btn_stop) else getString(R.string.btn_start)
    }

    private fun ensurePermissionsAndStart() {
        val permsToRequest = ArrayList<String>()
        val needsLocation = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) != PackageManager.PERMISSION_GRANTED
        if (needsLocation) {
            permsToRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
            permsToRequest.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (permsToRequest.isNotEmpty()) {
            pendingLoginStart = true
            if (needsLocation && shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)) {
                AlertDialog.Builder(this)
                    .setTitle(R.string.dialog_location_perm_title)
                    .setMessage(R.string.dialog_location_perm_rationale_msg)
                    .setPositiveButton(R.string.btn_continue) { _, _ ->
                        foregroundPermissionLauncher.launch(permsToRequest.toTypedArray())
                    }
                    .setNegativeButton(android.R.string.cancel) { _, _ ->
                        pendingLoginStart = false
                    }
                    .show()
            } else {
                foregroundPermissionLauncher.launch(permsToRequest.toTypedArray())
            }
        } else {
            startTrackingNow()
            maybePromptBackgroundLocation()
        }
    }

    private fun showPermissionSettingsDialog(titleRes: Int, messageRes: Int) {
        AlertDialog.Builder(this)
            .setTitle(titleRes)
            .setMessage(messageRes)
            .setPositiveButton(R.string.btn_open_settings) { _, _ ->
                openAppSettings()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        runCatching { startActivity(intent) }
    }

    private fun startTrackingNow() {
        Prefs.setTrackingEnabled(this, true)
        TrackingService.start(this)
    }

    private fun hasBackgroundLocation(): Boolean =
        TrackingService.hasBackgroundLocationPermission(this)

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun updatePermissionBanner() {
        val needsBg = !TrackingService.hasLocationPermission(this) || !hasBackgroundLocation()
        val needsBattery = !isIgnoringBatteryOptimizations()
        btnGrantBackground.visibility = if (needsBg) View.VISIBLE else View.GONE
        btnBatteryOpt.visibility = if (needsBattery) View.VISIBLE else View.GONE
        permissionBanner.visibility = if (needsBg || needsBattery) View.VISIBLE else View.GONE
    }

    private fun maybePromptBackgroundLocation() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !hasBackgroundLocation()) {
            showBackgroundDisclosureDialog()
        }
    }

    private fun showBackgroundDisclosureDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.bg_location_disclosure_title)
            .setMessage(R.string.bg_location_disclosure_message)
            .setPositiveButton(R.string.btn_continue) { _, _ ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    backgroundPermissionLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openBatteryOptimizationSettings() {
        try {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: Exception) {
            openAppSettings()
        }
    }

    companion object {
        private const val KEY_USE_API_KEY_MODE = "state_use_api_key_mode"
        private const val KEY_PENDING_OTP_TOKEN = "state_pending_otp_token"
        private const val KEY_PENDING_LOGIN_START = "state_pending_login_start"
    }
}
