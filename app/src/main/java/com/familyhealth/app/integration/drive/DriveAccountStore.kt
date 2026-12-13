package com.familyhealth.app.integration.drive

import android.accounts.Account
import android.content.Context
import android.content.SharedPreferences
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.common.api.Scope

/** The Google account the app is authorized for. Kept behind an interface so the pinning rules are JVM-testable. */
interface PinnedAccountStore {
    /** The pinned account's email, or null if none has been pinned yet. */
    fun email(): String?

    /** Pins [email]. Callers pin only when [email] returns null; changing the account is an explicit, separate step. */
    fun pin(email: String)
}

/**
 * Stores the email of the Google account behind the Drive authorization (prefs `drive`, key `account_email`, next to
 * `root_id`). Every later authorization request passes it to Google Identity with `setAccount`, and sync checks it
 * against `about.get` before every write, so a phone that holds two Google accounts never writes to the wrong Drive.
 *
 * The email is an identifier, not a secret, so it lives in plain preferences like `root_id`.
 */
class DriveAccountStore(private val preferences: SharedPreferences) : PinnedAccountStore {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    override fun email(): String? = preferences.getString(KEY_EMAIL, null)?.trim()?.takeIf { it.isNotEmpty() }

    override fun pin(email: String) {
        require(email.isNotBlank()) { "Account email must not be blank" }
        check(preferences.edit().putString(KEY_EMAIL, email.trim()).commit()) { "Account email could not be persisted" }
    }

    /** Forgets the pinned account. Only for an explicit "use a different account" action. */
    fun clear() {
        preferences.edit().remove(KEY_EMAIL).apply()
    }

    /** The pinned account as an Android [Account], for `AuthorizationRequest.Builder.setAccount`. */
    fun account(): Account? = email()?.let { Account(it, GOOGLE_ACCOUNT_TYPE) }

    companion object {
        const val PREFS = "drive"
        const val KEY_EMAIL = "account_email"
        const val GOOGLE_ACCOUNT_TYPE = "com.google"
    }
}

/** What pinning found out. [email] is always the pinned account. */
sealed interface PinOutcome {
    val email: String

    /** There was no pinned account; [email] has just been stored. */
    data class NewlyPinned(override val email: String) : PinOutcome

    /** An account was already pinned and nothing was changed. */
    data class AlreadyPinned(override val email: String) : PinOutcome

    /** The signed-in account [actual] is not the pinned [email]. Nothing was changed. */
    data class Different(override val email: String, val actual: String) : PinOutcome
}

object AccountPinning {
    /**
     * Pins the account behind the current token if none is pinned. When one is already pinned, [fetchEmail] is not
     * called. Throws whatever [fetchEmail] throws and then pins nothing.
     */
    suspend fun pinIfAbsent(store: PinnedAccountStore, fetchEmail: suspend () -> String): PinOutcome {
        store.email()?.let { return PinOutcome.AlreadyPinned(it) }
        val fetched = fetchEmail().trim()
        store.pin(fetched)
        return PinOutcome.NewlyPinned(fetched)
    }

    /** Like [pinIfAbsent], but when an account is pinned it also fetches the current email and reports a difference. */
    suspend fun pinOrCompare(store: PinnedAccountStore, fetchEmail: suspend () -> String): PinOutcome {
        val pinned = store.email() ?: return pinIfAbsent(store, fetchEmail)
        val actual = fetchEmail().trim()
        return if (sameAccount(pinned, actual)) PinOutcome.AlreadyPinned(pinned) else PinOutcome.Different(pinned, actual)
    }

    fun sameAccount(a: String, b: String): Boolean = a.trim().equals(b.trim(), ignoreCase = true)
}

object DriveAuthorizationRequests {
    /**
     * The Drive authorization request. With [accountEmail] it is pinned to that Google account using
     * `AuthorizationRequest.Builder.setAccount` (play-services-auth 21.x), so Google never offers or silently picks
     * another account on the phone.
     */
    fun build(accountEmail: String?): AuthorizationRequest {
        val builder = AuthorizationRequest.builder().setRequestedScopes(DriveScopes.REQUIRED.map(::Scope))
        if (!accountEmail.isNullOrBlank()) {
            builder.setAccount(Account(accountEmail.trim(), DriveAccountStore.GOOGLE_ACCOUNT_TYPE))
        }
        return builder.build()
    }
}
