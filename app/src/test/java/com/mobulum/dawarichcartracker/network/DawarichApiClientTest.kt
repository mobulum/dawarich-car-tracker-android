package com.mobulum.dawarichcartracker.network

import com.mobulum.dawarichcartracker.data.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DawarichApiClientTest {

    @Test
    fun normalizesServerUrl() {
        assertEquals("https://dawarich.example.com", Prefs.normalizeServerUrl("dawarich.example.com"))
        assertEquals("https://dawarich.example.com", Prefs.normalizeServerUrl("  https://dawarich.example.com///  "))
        assertEquals("http://192.168.1.10:3000", Prefs.normalizeServerUrl("http://192.168.1.10:3000/"))
        assertEquals("", Prefs.normalizeServerUrl("   "))
    }

    @Test
    fun parsesSuccessfulLoginResponse() {
        val result = DawarichApiClient.parseLoginResponse(
            200,
            """{"api_key":"abc123","email":"driver@example.com"}""",
        )
        assertTrue(result is LoginResult.Success)
        val ok = result as LoginResult.Success
        assertEquals("abc123", ok.apiKey)
        assertEquals("driver@example.com", ok.email)
    }

    @Test
    fun parsesOtpChallengeResponse() {
        val result = DawarichApiClient.parseLoginResponse(
            202,
            """{"two_factor_required":true,"challenge_token":"tok-xyz","ttl":300}""",
        )
        assertTrue(result is LoginResult.OtpRequired)
        assertEquals("tok-xyz", (result as LoginResult.OtpRequired).challengeToken)
    }

    @Test
    fun parsesUnauthorizedLoginError() {
        val result = DawarichApiClient.parseLoginResponse(
            401,
            """{"error":"auth_failed","message":"Invalid email or password"}""",
        )
        assertTrue(result is LoginResult.Error)
        val err = result as LoginResult.Error
        assertEquals(401, err.code)
        assertEquals("Invalid email or password", err.message)
    }

    @Test
    fun parsesMeResponseWithFallbackKey() {
        val result = DawarichApiClient.parseMeResponse(
            200,
            """{"email":"driver@example.com"}""",
            fallbackApiKey = "my-key",
        )
        assertTrue(result is LoginResult.Success)
        val ok = result as LoginResult.Success
        assertEquals("my-key", ok.apiKey)
        assertEquals("driver@example.com", ok.email)
    }
}
