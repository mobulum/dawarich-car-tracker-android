package com.mobulum.dawarichcartracker.review

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.android.play.core.review.ReviewManagerFactory
import com.mobulum.dawarichcartracker.data.Prefs
import com.mobulum.dawarichcartracker.service.TrackerMode
import com.mobulum.dawarichcartracker.service.TrackingStatus

object InAppReviewManager {
    private const val PREFS_NAME = "dawarich_review_prefs"
    private const val KEY_FIRST_SEEN_AT_MS = "review_first_seen_at_ms"
    private const val KEY_ENGAGEMENT_COUNT = "review_engagement_count"
    private const val KEY_LAST_PROMPTED_AT_MS = "review_last_prompted_at_ms"
    private const val KEY_PROMPT_COUNT = "review_prompt_count"
    private const val MAX_ENGAGEMENT_CAP = 1_000_000

    private val policy = ReviewPromptPolicy()

    @Volatile
    private var hasAttemptedThisSession = false

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun recordAppLaunch(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val p = prefs(context)
        if (p.getLong(KEY_FIRST_SEEN_AT_MS, 0L) <= 0L) {
            p.edit().putLong(KEY_FIRST_SEEN_AT_MS, nowMs).apply()
        }
    }

    fun recordUploadedPoints(context: Context, count: Int) {
        if (count <= 0) return
        val p = prefs(context)
        val current = p.getInt(KEY_ENGAGEMENT_COUNT, 0)
        if (current >= MAX_ENGAGEMENT_CAP) return
        val next = (current.toLong() + count.toLong()).coerceAtMost(MAX_ENGAGEMENT_CAP.toLong()).toInt()
        p.edit().putInt(KEY_ENGAGEMENT_COUNT, next).apply()
    }

    fun getState(context: Context): ReviewPromptState {
        val p = prefs(context)
        return ReviewPromptState(
            firstSeenAtMs = p.getLong(KEY_FIRST_SEEN_AT_MS, 0L),
            engagementCount = p.getInt(KEY_ENGAGEMENT_COUNT, 0),
            lastPromptedAtMs = p.getLong(KEY_LAST_PROMPTED_AT_MS, 0L),
            promptCount = p.getInt(KEY_PROMPT_COUNT, 0),
        )
    }

    private fun recordPrompted(context: Context, nowMs: Long) {
        val p = prefs(context)
        val nextPromptCount = p.getInt(KEY_PROMPT_COUNT, 0) + 1
        p.edit()
            .putLong(KEY_LAST_PROMPTED_AT_MS, nowMs)
            .putInt(KEY_PROMPT_COUNT, nextPromptCount)
            .apply()
    }

    fun maybeRequestReview(
        activity: Activity,
        status: TrackingStatus,
        isDemoMode: Boolean,
        hasBlockingBanner: Boolean,
    ) {
        if (hasAttemptedThisSession || activity.isFinishing || activity.isDestroyed) return
        if (status.mode == TrackerMode.AUTH_ERROR || status.mode == TrackerMode.NO_PERMISSION) return

        val nowMs = System.currentTimeMillis()
        val state = getState(activity)
        val isStationary = status.lastSpeedKmh < ReviewPromptPolicy.MAX_STATIONARY_SPEED_KMH
        val isConfigured = Prefs.isConfigured(activity)

        if (!policy.canPromptInDawarich(state, nowMs, isStationary, isConfigured, hasBlockingBanner, isDemoMode)) {
            return
        }

        hasAttemptedThisSession = true
        try {
            val reviewManager = ReviewManagerFactory.create(activity)
            reviewManager.requestReviewFlow().addOnCompleteListener { requestTask ->
                if (!requestTask.isSuccessful || activity.isFinishing || activity.isDestroyed) return@addOnCompleteListener
                val reviewInfo = requestTask.result
                reviewManager.launchReviewFlow(activity, reviewInfo).addOnCompleteListener {
                    recordPrompted(activity, System.currentTimeMillis())
                }
            }
        } catch (_: Throwable) {
            // Safe no-op when Play Store services are unavailable.
        }
    }

    fun openStoreListing(context: Context) {
        val packageName = context.packageName
        val addNewTask = context !is Activity
        try {
            val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).apply {
                if (addNewTask) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(marketIntent)
        } catch (_: Throwable) {
            try {
                val webIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=$packageName"),
                ).apply {
                    if (addNewTask) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(webIntent)
            } catch (_: Throwable) {
                // Ignore if no Play Store or browser is installed.
            }
        }
    }
}
