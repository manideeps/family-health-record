package com.familyhealth.app.platform

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A wiped phone restarts its change log at sequence 1, so it must come back as a new device. The wipe drops the device id
 * (the next start mints a new one) and keeps the display name.
 */
class LocalDataWiperDeviceIdTest {
    private class FakePrefs(initial: Map<String, String>) : SharedPreferences {
        val values = initial.toMutableMap()
        var commits = 0
        var applies = 0

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String, defValue: String?): String? = values[key] ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String, defValue: Int) = defValue
        override fun getLong(key: String, defValue: Long) = defValue
        override fun getFloat(key: String, defValue: Float) = defValue
        override fun getBoolean(key: String, defValue: Boolean) = defValue
        override fun contains(key: String) = key in values
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val removals = mutableListOf<String>()
            private val puts = mutableMapOf<String, String>()
            override fun putString(key: String, value: String?) = also { if (value == null) removals += key else puts[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = this
            override fun putInt(key: String, value: Int) = this
            override fun putLong(key: String, value: Long) = this
            override fun putFloat(key: String, value: Float) = this
            override fun putBoolean(key: String, value: Boolean) = this
            override fun remove(key: String) = also { removals += key }
            override fun clear() = also { removals += values.keys }
            override fun commit(): Boolean {
                removals.forEach(values::remove)
                values += puts
                commits++
                return true
            }
            override fun apply() {
                commit()
                commits--
                applies++
            }
        }
    }

    @Test fun theDeviceIdIsDroppedAndTheOldOneReturned() {
        val prefs = FakePrefs(mapOf("id" to "old-device-id", "name" to "Owner phone"))

        val dropped = LocalDataWiper.dropDeviceId(prefs)

        assertEquals("old-device-id", dropped)
        assertNull("the next start must mint a new id", prefs.getString("id", null))
        assertFalse(prefs.contains("id"))
    }

    @Test fun theDisplayNameSurvivesTheWipe() {
        val prefs = FakePrefs(mapOf("id" to "old-device-id", "name" to "Owner phone"))

        LocalDataWiper.dropDeviceId(prefs)

        assertEquals("Owner phone", prefs.getString("name", null))
    }

    @Test fun theEditIsCommittedNotAppliedBecauseTheProcessExitsRightAfterTheWipe() {
        val prefs = FakePrefs(mapOf("id" to "old-device-id"))

        LocalDataWiper.dropDeviceId(prefs)

        assertEquals(1, prefs.commits)
        assertEquals(0, prefs.applies)
    }

    @Test fun theNextStartMintsANewIdAndThenKeepsIt() {
        val prefs = FakePrefs(mapOf("id" to "old-device-id", "name" to "Owner phone"))
        assertEquals("an install keeps its id between starts", "old-device-id", DeviceIdentity.idOrMint(prefs) { "unused" })

        LocalDataWiper.dropDeviceId(prefs)
        val minted = DeviceIdentity.idOrMint(prefs) { "new-device-id" }

        assertEquals("new-device-id", minted)
        assertEquals("the new id is stored", "new-device-id", prefs.getString("id", null))
        assertEquals("and kept at the start after", "new-device-id", DeviceIdentity.idOrMint(prefs) { "unused" })
        assertEquals("Owner phone", prefs.getString("name", null))
    }

    @Test fun aBlankStoredIdIsReplaced() {
        val prefs = FakePrefs(mapOf("id" to " "))

        assertEquals("fresh", DeviceIdentity.idOrMint(prefs) { "fresh" })
    }

    @Test fun aPhoneWithoutAnIdIsLeftAlone() {
        val prefs = FakePrefs(mapOf("name" to "Owner phone"))

        assertNull(LocalDataWiper.dropDeviceId(prefs))

        assertEquals("Owner phone", prefs.getString("name", null))
        assertTrue(prefs.values.keys == setOf("name"))
    }
}
