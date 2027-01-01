package com.mobulum.dawarichcartracker.review

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewPromptPolicyTest {
    private val policy = ReviewPromptPolicy()
    private val hourMs = 60L * 60L * 1000L
    private val dayMs = 24L * hourMs

    @Test
    fun freshInstallIsBlocked() {
        val state = ReviewPromptState(firstSeenAtMs = 0L, engagementCount = 500)
        assertFalse(policy.shouldPrompt(state, nowMs = 100 * dayMs))
    }

    @Test
    fun youngerThan48HoursIsBlocked() {
        val firstSeen = 1_000_000L
        val state = ReviewPromptState(firstSeenAtMs = firstSeen, engagementCount = 150)
        assertFalse(policy.shouldPrompt(state, nowMs = firstSeen + 47 * hourMs))
    }

    @Test
    fun insufficientUploadedPointsIsBlocked() {
        val firstSeen = 1_000_000L
        val state = ReviewPromptState(firstSeenAtMs = firstSeen, engagementCount = 99)
        assertFalse(policy.shouldPrompt(state, nowMs = firstSeen + 72 * hourMs))
    }

    @Test
    fun eligibleAfter48HoursAnd100PointsWhenStationary() {
        val firstSeen = 1_000_000L
        val state = ReviewPromptState(firstSeenAtMs = firstSeen, engagementCount = 100)
        assertTrue(
            policy.canPromptInDawarich(
                state = state,
                nowMs = firstSeen + 48 * hourMs,
                isStationary = true,
                isConfigured = true,
                hasBlockingBanner = false,
                isDemoMode = false,
            ),
        )
    }

    @Test
    fun movingVehicleIsBlocked() {
        val firstSeen = 1_000_000L
        val state = ReviewPromptState(firstSeenAtMs = firstSeen, engagementCount = 200)
        assertFalse(
            policy.canPromptInDawarich(
                state = state,
                nowMs = firstSeen + 72 * hourMs,
                isStationary = false,
                isConfigured = true,
                hasBlockingBanner = false,
                isDemoMode = false,
            ),
        )
    }

    @Test
    fun demoModeOrBlockingBannerIsBlocked() {
        val firstSeen = 1_000_000L
        val state = ReviewPromptState(firstSeenAtMs = firstSeen, engagementCount = 200)
        assertFalse(policy.canPromptInDawarich(state, firstSeen + 72 * hourMs, true, true, true, false))
        assertFalse(policy.canPromptInDawarich(state, firstSeen + 72 * hourMs, true, true, false, true))
        assertFalse(policy.canPromptInDawarich(state, firstSeen + 72 * hourMs, true, false, false, false))
    }

    @Test
    fun cooldownAndMaxPromptsAreEnforced() {
        val firstSeen = 1_000_000L
        val promptedAt = firstSeen + 5 * dayMs
        val cooling = ReviewPromptState(
            firstSeenAtMs = firstSeen,
            engagementCount = 250,
            lastPromptedAtMs = promptedAt,
            promptCount = 1,
        )
        assertFalse(policy.shouldPrompt(cooling, nowMs = promptedAt + 59 * dayMs))
        assertTrue(policy.shouldPrompt(cooling, nowMs = promptedAt + 60 * dayMs))

        val exhausted = cooling.copy(promptCount = 3, lastPromptedAtMs = promptedAt)
        assertFalse(policy.shouldPrompt(exhausted, nowMs = promptedAt + 365 * dayMs))
    }
}
