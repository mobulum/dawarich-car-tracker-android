package com.mobulum.dawarichcartracker.network

import com.mobulum.dawarichcartracker.BuildConfig
import com.mobulum.dawarichcartracker.data.Prefs
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

sealed class LoginResult {
    data class Success(val apiKey: String, val email: String) : LoginResult()
    data class OtpRequired(val challengeToken: String) : LoginResult()
    data class Error(val code: Int, val message: String) : LoginResult()
}

sealed class UploadResult {
    data object Success : UploadResult()
    data class Unauthorized(val code: Int) : UploadResult()
    data class RetryableError(val code: Int, val message: String) : UploadResult()
}

object DawarichApiClient {
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val USER_AGENT = "DawarichCarTracker/${BuildConfig.APP_VERSION}"

    fun login(serverUrl: String, email: String, password: String): LoginResult {
        val base = Prefs.normalizeServerUrl(serverUrl)
        val payload = JSONObject()
            .put("email", email.trim())
            .put("password", password)
            .toString()
        return executeJsonRequest(
            urlString = "$base/api/v1/auth/login",
            method = "POST",
            body = payload,
            bearerToken = null,
        ) { code, text -> parseLoginResponse(code, text) }
    }

    fun verifyOtp(serverUrl: String, challengeToken: String, code: String): LoginResult {
        val base = Prefs.normalizeServerUrl(serverUrl)
        val payload = JSONObject()
            .put("challenge_token", challengeToken.trim())
            .put("code", code.trim())
            .toString()
        return executeJsonRequest(
            urlString = "$base/api/v1/auth/otp_challenge",
            method = "POST",
            body = payload,
            bearerToken = null,
        ) { httpCode, text -> parseLoginResponse(httpCode, text) }
    }

    fun verifyApiKey(serverUrl: String, apiKey: String): LoginResult {
        val base = Prefs.normalizeServerUrl(serverUrl)
        val trimmedKey = apiKey.trim()
        return executeJsonRequest(
            urlString = "$base/api/v1/users/me",
            method = "GET",
            body = null,
            bearerToken = trimmedKey,
        ) { code, text -> parseMeResponse(code, text, trimmedKey) }
    }

    fun sendBatch(serverUrl: String, apiKey: String, batchJson: String): UploadResult {
        val base = Prefs.normalizeServerUrl(serverUrl)
        var conn: HttpURLConnection? = null
        return try {
            conn = openConnection("$base/api/v1/overland/batches", "POST", apiKey)
            conn.doOutput = true
            conn.outputStream.use { it.write(batchJson.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            stream?.use { it.close() }
            when (code) {
                200, 201 -> UploadResult.Success
                401, 403 -> UploadResult.Unauthorized(code)
                else -> UploadResult.RetryableError(code, "HTTP $code")
            }
        } catch (e: Exception) {
            UploadResult.RetryableError(0, e.message ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    internal fun parseLoginResponse(statusCode: Int, body: String): LoginResult {
        val json = runCatching { JSONObject(body) }.getOrNull()
        return when (statusCode) {
            200, 201 -> {
                val apiKey = json?.optString("api_key").orEmpty()
                val email = json?.optString("email").orEmpty()
                if (apiKey.isNotBlank()) {
                    LoginResult.Success(apiKey = apiKey, email = email)
                } else {
                    LoginResult.Error(statusCode, "Missing api_key in response")
                }
            }
            202 -> {
                val token = json?.optString("challenge_token").orEmpty()
                if (json?.optBoolean("two_factor_required") == true && token.isNotBlank()) {
                    LoginResult.OtpRequired(challengeToken = token)
                } else {
                    LoginResult.Error(statusCode, "2FA challenge missing token")
                }
            }
            else -> {
                val msg = json?.optString("message").orEmpty()
                    .ifBlank { json?.optString("error").orEmpty() }
                    .ifBlank { "HTTP $statusCode" }
                LoginResult.Error(statusCode, msg)
            }
        }
    }

    internal fun parseMeResponse(statusCode: Int, body: String, fallbackApiKey: String): LoginResult {
        val json = runCatching { JSONObject(body) }.getOrNull()
        return if (statusCode in 200..299) {
            val email = json?.optString("email").orEmpty()
                .ifBlank { json?.optJSONObject("user")?.optString("email").orEmpty() }
            LoginResult.Success(apiKey = fallbackApiKey, email = email)
        } else {
            val msg = json?.optString("message").orEmpty()
                .ifBlank { json?.optString("error").orEmpty() }
                .ifBlank { "HTTP $statusCode" }
            LoginResult.Error(statusCode, msg)
        }
    }

    private fun executeJsonRequest(
        urlString: String,
        method: String,
        body: String?,
        bearerToken: String?,
        parser: (Int, String) -> LoginResult,
    ): LoginResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = openConnection(urlString, method, bearerToken)
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use(BufferedReader::readText)
            }.orEmpty()
            parser(code, text)
        } catch (e: Exception) {
            LoginResult.Error(0, e.message ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    private fun openConnection(urlString: String, method: String, bearerToken: String?): HttpURLConnection {
        val conn = URL(urlString).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = CONNECT_TIMEOUT_MS
        conn.readTimeout = READ_TIMEOUT_MS
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("User-Agent", USER_AGENT)
        if (method == "POST") {
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        if (!bearerToken.isNullOrBlank()) {
            conn.setRequestProperty("Authorization", "Bearer $bearerToken")
        }
        return conn
    }
}
