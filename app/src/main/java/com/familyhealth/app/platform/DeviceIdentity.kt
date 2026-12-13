package com.familyhealth.app.platform

import android.content.SharedPreferences
import java.util.UUID

/**
 * This install's device id: the origin of its change log and the name of its folders in the family's Drive. It is minted
 * once per install and kept in the `device` preferences. [LocalDataWiper] drops it when everything is wiped, so the next start
 * mints a new one (a wiped phone restarts its change log at sequence 1 and must not reuse the old origin).
 */
object DeviceIdentity {
    const val PREFS = "device"
    const val ID_KEY = "id"

    /** The stored id, or a new random one that is committed before it is returned. */
    fun idOrMint(preferences: SharedPreferences, newId: () -> String = { UUID.randomUUID().toString() }): String =
        preferences.getString(ID_KEY, null)?.takeIf { it.isNotBlank() }
            ?: newId().also { preferences.edit().putString(ID_KEY, it).commit() }
}
