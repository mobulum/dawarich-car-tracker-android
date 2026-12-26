package com.mobulum.dawarichcartracker.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SamplingPolicyTest {

    @Test
    fun acceptsFirstValidFix() {
        val policy = SamplingPolicy()
        val decision = policy.evaluate(
            LocationSample(52.2297, 21.0122, 1_000L, speedMps = 10f, accuracyM = 5f),
        )
        assertTrue(decision.accept)
        assertTrue(decision.isMoving)
        assertEquals("first_fix", decision.reason)
    }

    @Test
    fun rejectsInvalidCoordinates() {
        val policy = SamplingPolicy()
        assertFalse(policy.evaluate(LocationSample(0.0, 0.0, 1_000L, 0f, 5f)).accept)
        assertFalse(policy.evaluate(LocationSample(Double.NaN, 21.0, 1_000L, 0f, 5f)).accept)
        assertFalse(policy.evaluate(LocationSample(95.0, 21.0, 1_000L, 0f, 5f)).accept)
        assertFalse(policy.evaluate(LocationSample(52.0, 190.0, 1_000L, 0f, 5f)).accept)
    }

    @Test
    fun rejectsPoorAccuracyAfterFix() {
        val policy = SamplingPolicy()
        assertTrue(policy.evaluate(LocationSample(52.2297, 21.0122, 1_000L, 5f, 8f)).accept)
        val poor = policy.evaluate(LocationSample(52.2298, 21.0123, 2_000L, 5f, 150f))
        assertFalse(poor.accept)
        assertEquals("low_accuracy", poor.reason)
    }

    @Test
    fun enforcesOneHertzWhileMovingWithJitterTolerance() {
        val policy = SamplingPolicy()
        assertTrue(policy.evaluate(LocationSample(52.2297, 21.0122, 1_000L, 12f, 4f)).accept)
        // Too soon (500ms)
        val tooSoon = policy.evaluate(LocationSample(52.22975, 21.01225, 1_500L, 12f, 4f))
        assertFalse(tooSoon.accept)
        assertEquals("moving_throttled", tooSoon.reason)
        // 900ms jitter tolerance accepted
        val jitterOk = policy.evaluate(LocationSample(52.2298, 21.0123, 1_900L, 12f, 4f))
        assertTrue(jitterOk.accept)
        assertTrue(jitterOk.isMoving)
    }

    @Test
    fun throttlesStationaryToThirtySecondsAndResumesOnMovement() {
        val policy = SamplingPolicy()
        assertTrue(policy.evaluate(LocationSample(52.2297, 21.0122, 1_000L, 0f, 4f)).accept)

        // Still stationary after 10s -> dropped
        val s10 = policy.evaluate(LocationSample(52.229705, 21.012205, 11_000L, 0f, 4f))
        assertFalse(s10.accept)
        assertFalse(s10.isMoving)

        // Stationary after 30s -> accepted
        val s30 = policy.evaluate(LocationSample(52.229705, 21.012205, 31_000L, 0f, 4f))
        assertTrue(s30.accept)
        assertFalse(s30.isMoving)
        assertEquals("stationary_30s", s30.reason)

        // Moved > 5m even when GPS omits speed -> immediately resumes 1 Hz
        val moved = policy.evaluate(LocationSample(52.22985, 21.012205, 32_000L, null, 4f))
        assertTrue(moved.accept)
        assertTrue(moved.isMoving)
        assertEquals("moving_1hz", moved.reason)
    }
}
