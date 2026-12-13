package com.familyhealth.app.integration.drive

import android.content.Context
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.tasks.await

/**
 * Performs only silent/cached authorization. User-consent resolution remains an Activity responsibility. When an
 * account is pinned ([DriveAccountStore]) the request is made for that account only.
 */
class GoogleIdentityDriveAuthorizationRefresher(
    context: Context,
    private val tokenProvider: KeystoreDriveTokenProvider,
    private val accounts: DriveAccountStore = DriveAccountStore(context),
) : DriveAuthorizationRefresher {
    private val client = Identity.getAuthorizationClient(context.applicationContext)

    override suspend fun refreshWithoutUserInteraction(): Boolean = runCatching {
        val request = DriveAuthorizationRequests.build(accounts.email())
        val result = client.authorize(request).await()
        if (result.hasResolution()) return false
        val token = result.accessToken ?: return false
        tokenProvider.update(token.toCharArray(), System.currentTimeMillis() + CONSERVATIVE_TOKEN_LIFETIME_MS)
        true
    }.getOrDefault(false)

    private companion object {
        const val CONSERVATIVE_TOKEN_LIFETIME_MS = 50 * 60_000L
    }
}
