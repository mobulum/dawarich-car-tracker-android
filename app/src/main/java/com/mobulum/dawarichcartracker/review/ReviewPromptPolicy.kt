package com.mobulum.dawarichcartracker.review

data class ReviewPromptState(
    val firstSeenAtMs: Long = 0L,
    val engagementCount: Int = 0,
    val lastPromptedAtMs: Long = 0L,
    val promptCount: Int = 0,
)

class ReviewPromptPolicy(
    private val minInstallAgeMs: Long = DEFAULT_MIN_INSTALL_AGE_MS,
    private val minEngagementCount: Int = DEFAULT_MIN_ENGAGEMENT_POINTS,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val maxPrompts: Int = DEFAULT_MAX_PROMPTS,
) {
    fun shouldPrompt(state: ReviewPromptState, nowMs: Long): Boolean {
        if (state.firstSeenAtMs <= 0L) return false
        if (nowMs - state.firstSeenAtMs < minInstallAgeMs) return false
        if (state.engagementCount < minEngagementCount) return false
        if (state.promptCount >= maxPrompts) return false
        if (state.lastPromptedAtMs > 0L && nowMs - state.lastPromptedAtMs < cooldownMs) return false
        return true
    }

    fun canPromptInDawarich(
        state: ReviewPromptState,
        nowMs: Long,
        isStationary: Boolean,
        isConfigured: Boolean,
        hasBlockingBanner: Boolean,
        isDemoMode: Boolean,
    ): Boolean {
        if (isDemoMode || hasBlockingBanner || !isConfigured || !isStationary) return false
        return shouldPrompt(state, nowMs)
    }

    companion object {
        const val DEFAULT_MIN_INSTALL_AGE_MS = 48L * 60L * 60L * 1000L
        const val DEFAULT_MIN_ENGAGEMENT_POINTS = 100
        const val DEFAULT_COOLDOWN_MS = 60L * 24L * 60L * 60L * 1000L
        const val DEFAULT_MAX_PROMPTS = 3
        const val MAX_STATIONARY_SPEED_KMH = 5f
    }
}
