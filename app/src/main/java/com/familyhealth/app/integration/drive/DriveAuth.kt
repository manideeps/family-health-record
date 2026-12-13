package com.familyhealth.app.integration.drive

import android.content.Context
import com.familyhealth.app.integration.security.KeystoreSecretStore

object DriveScopes {
    const val FILE = "https://www.googleapis.com/auth/drive.file"
    const val APP_DATA = "https://www.googleapis.com/auth/drive.appdata"
    val REQUIRED = listOf(FILE, APP_DATA)
}

fun interface DriveAccessTokenProvider {
    suspend fun accessToken(): String
}

/**
 * AuthorizationClient is owned by the Activity. It can place the short-lived result here and
 * replace it whenever Google Identity refreshes/re-authorizes. Expired tokens are never returned.
 */
class KeystoreDriveTokenProvider(context: Context) : DriveAccessTokenProvider {
    private val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val secrets = KeystoreSecretStore(context)

    fun update(accessToken: CharArray, expiresAtEpochMillis: Long) {
        require(expiresAtEpochMillis > System.currentTimeMillis())
        secrets.put(TOKEN, accessToken)
        preferences.edit().putLong(EXPIRES_AT, expiresAtEpochMillis).apply()
    }

    fun clear() {
        secrets.remove(TOKEN)
        preferences.edit().remove(EXPIRES_AT).apply()
    }

    override suspend fun accessToken(): String {
        val expiresAt = preferences.getLong(EXPIRES_AT, 0L)
        if (expiresAt <= System.currentTimeMillis() + EXPIRY_SKEW_MS) {
            clear()
            throw DriveFailure.AuthorizationRequired
        }
        val token = secrets.get(TOKEN) ?: throw DriveFailure.AuthorizationRequired
        return try {
            token.concatToString()
        } finally {
            token.fill('\u0000')
        }
    }

    private companion object {
        const val PREFS = "drive_authorization"
        const val TOKEN = "drive_access_token"
        const val EXPIRES_AT = "expires_at"
        const val EXPIRY_SKEW_MS = 60_000L
    }
}

sealed class DriveFailure(message: String, cause: Throwable? = null) : Exception(message, cause) {
    data object AuthorizationRequired : DriveFailure("Google Drive authorization is required")
    open class Api(val status: Int, message: String) : DriveFailure(message)

    /**
     * HTTP 429, or a 403 whose reason is `rateLimitExceeded`/`userRateLimitExceeded`: retry later, the credentials are fine.
     * A subclass of [Api] with `status` 429 so existing callers keep retrying it; [httpStatus] is what Drive sent.
     */
    class RateLimited(val httpStatus: Int, message: String) : Api(429, message)
    class Network(cause: Throwable) : DriveFailure("Google Drive could not be reached", cause)
    class InvalidResponse(message: String) : DriveFailure(message)
}
