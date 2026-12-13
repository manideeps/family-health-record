package com.familyhealth.app.integration.sync.setup

import com.familyhealth.app.domain.sync.SyncFormat
import com.familyhealth.app.integration.sync.crypto.FamilyFile
import com.familyhealth.app.integration.sync.crypto.FamilyFileCodec
import com.familyhealth.app.integration.sync.crypto.FamilyFileException
import com.familyhealth.app.integration.sync.crypto.FamilyKey
import com.familyhealth.app.integration.sync.crypto.FamilyMember
import com.familyhealth.app.integration.sync.transport.SyncPaths
import com.familyhealth.app.integration.sync.transport.SyncTransport
import com.familyhealth.app.integration.sync.transport.SyncTransportFailure
import java.security.SecureRandom

/** This phone as the family sees it. [deviceId] becomes a Drive folder name, so it must be a safe path segment. */
data class FamilyDevice(val deviceId: String, val displayName: String)

enum class FamilySetupOutcome {
    /** No `family.json` existed; this phone created the family. */
    CREATED,

    /** `family.json` existed and this phone was added or refreshed in its member list. */
    JOINED,
}

sealed interface FamilySetupFailure {
    /** `join` found no `family.json` in this Drive. */
    data object NoFamily : FamilySetupFailure

    /** `createFamily` found a `family.json` already in this Drive. Nothing was written and no key was kept. */
    data object FamilyExists : FamilySetupFailure

    /** The passphrase does not open this family. Nothing was written. */
    data object WrongPassphrase : FamilySetupFailure

    /** The key given to [FamilySyncSetup.retireDevice] does not open this family. Nothing was written. */
    data object WrongKey : FamilySetupFailure

    /** The family requires a newer build ([minSchemaVersion]) than this one. Nothing was written. */
    data class UpdateNeeded(val minSchemaVersion: Int) : FamilySetupFailure

    /** `family.json` could not be read or its member list failed authentication. */
    data class Unreadable(val reason: String) : FamilySetupFailure

    /** Another phone kept overwriting `family.json`; the member list change could not be confirmed. Try again. */
    data object Conflict : FamilySetupFailure

    data class Transport(val failure: SyncTransportFailure) : FamilySetupFailure
}

sealed interface FamilySetupResult {
    /**
     * This phone is a member of the family. [key] is the family key for `FamilyKeyStore`; the caller owns it and wipes
     * it afterwards. [toString] redacts it.
     */
    class Joined(val familyId: String, val key: ByteArray, val outcome: FamilySetupOutcome) : FamilySetupResult {
        fun wipeKey() = key.fill(0)

        override fun toString(): String = "Joined(familyId=$familyId, outcome=$outcome, key=<redacted>)"
    }

    data class Failed(val failure: FamilySetupFailure) : FamilySetupResult
}

sealed interface RemoveDeviceResult {
    data object Retired : RemoveDeviceResult
    data object AlreadyRetired : RemoveDeviceResult
    data object UnknownDevice : RemoveDeviceResult
    data class Failed(val failure: FamilySetupFailure) : RemoveDeviceResult
}

/**
 * Creating a family, joining it, and retiring a device, over a [SyncTransport]. Pure Kotlin: no Android types, no
 * storage. The caller stores the returned key with `FamilyKeyStore` and passes a fresh [SyncTransport] per call.
 *
 * **Passphrases are consumed.** [FamilyKey.derive] wipes the `CharArray` it is given, so the arrays passed to
 * [createFamily] and [joinFamily] are zeroed when these return. Callers must not read them afterwards.
 *
 * `family.json` has no compare-and-swap, so two phones joining at once can overwrite each other's member entry. Every
 * member-list write is therefore read back and repeated until this phone's change is visible, up to [MAX_WRITE_ATTEMPTS].
 */
class FamilySyncSetup(
    private val transport: SyncTransport,
    private val random: SecureRandom = SecureRandom(),
    private val codec: FamilyFileCodec = FamilyFileCodec(random),
    private val clock: () -> Long = System::currentTimeMillis,
    private val localSchemaVersion: Int = SyncFormat.CURRENT_SCHEMA_VERSION,
) {
    /**
     * Creates the family: a fresh salt and family id, the key derived from [passphrase], and `family.json` with
     * [device] as the first member. If a `family.json` already exists (found up front, or written by another phone
     * while this one was deriving its key) this returns [FamilySetupFailure.FamilyExists] and writes nothing: "Set up"
     * never silently joins, because joining restores that family's checkpoint over this phone's vault. Only
     * [joinFamily] adds a phone to an existing family.
     */
    suspend fun createFamily(passphrase: CharArray, device: FamilyDevice): FamilySetupResult {
        try {
            checkDevice(device)
            return try {
                if (transport.readFamilyFile() != null) {
                    FamilySetupResult.Failed(FamilySetupFailure.FamilyExists)
                } else {
                    val salt = codec.newSalt()
                    val key = FamilyKey.derive(passphrase, salt)
                    val familyId = newFamilyId()
                    val file = codec.create(familyId, salt, key, localSchemaVersion, listOf(newMember(device)))
                    if (transport.createFamilyFileIfAbsent(codec.encode(file))) {
                        FamilySetupResult.Joined(familyId, key, FamilySetupOutcome.CREATED)
                    } else {
                        // Another phone created it while the key was being derived; this phone's file was not written.
                        key.fill(0)
                        FamilySetupResult.Failed(FamilySetupFailure.FamilyExists)
                    }
                }
            } catch (failure: SyncTransportFailure) {
                FamilySetupResult.Failed(FamilySetupFailure.Transport(failure))
            }
        } finally {
            passphrase.fill('\u0000')
        }
    }

    /**
     * Joins the family stored in this Drive: reads `family.json`, derives the key with its salt and checks it. A wrong
     * passphrase returns [FamilySetupFailure.WrongPassphrase] and writes nothing. Otherwise [device] is added to the
     * member list, or refreshed (new display name, retirement cleared) if it is already there.
     */
    suspend fun joinFamily(passphrase: CharArray, device: FamilyDevice): FamilySetupResult {
        try {
            checkDevice(device)
            return try {
                join(passphrase, device, FamilySetupOutcome.JOINED)
            } catch (failure: SyncTransportFailure) {
                FamilySetupResult.Failed(FamilySetupFailure.Transport(failure))
            }
        } finally {
            passphrase.fill('\u0000')
        }
    }

    /**
     * Marks [deviceId] retired in the member list, using [key] (the caller's own family key, which is not wiped here).
     * This is bookkeeping, not revocation: the family key cannot be taken back from a phone that has it.
     */
    suspend fun retireDevice(key: ByteArray, deviceId: String): RemoveDeviceResult {
        return try {
            val file = readFile() ?: return RemoveDeviceResult.Failed(FamilySetupFailure.NoFamily)
            val members = try {
                if (!codec.verifyKey(file, key)) return RemoveDeviceResult.Failed(FamilySetupFailure.WrongKey)
                codec.members(file, key)
            } catch (error: FamilyFileException) {
                return RemoveDeviceResult.Failed(FamilySetupFailure.Unreadable(error.message.orEmpty()))
            }
            val target = members.firstOrNull { it.deviceId == deviceId } ?: return RemoveDeviceResult.UnknownDevice
            if (target.retiredAt != null) return RemoveDeviceResult.AlreadyRetired
            val now = clock()
            val failure = updateMembers(
                key = key,
                initial = file,
                isDone = { list -> list.firstOrNull { it.deviceId == deviceId }?.retiredAt != null },
                change = { list -> list.map { if (it.deviceId == deviceId && it.retiredAt == null) it.copy(retiredAt = now) else it } },
            )
            if (failure == null) RemoveDeviceResult.Retired else RemoveDeviceResult.Failed(failure)
        } catch (failure: FamilySetupFailureException) {
            RemoveDeviceResult.Failed(failure.failure)
        } catch (failure: SyncTransportFailure) {
            RemoveDeviceResult.Failed(FamilySetupFailure.Transport(failure))
        }
    }

    /** Consumes [passphrase]. Transport failures propagate to the public callers. */
    private suspend fun join(passphrase: CharArray, device: FamilyDevice, outcome: FamilySetupOutcome): FamilySetupResult {
        val file = try {
            readFile()
        } catch (failure: FamilySetupFailureException) {
            passphrase.fill('\u0000')
            return FamilySetupResult.Failed(failure.failure)
        } ?: run {
            passphrase.fill('\u0000')
            return FamilySetupResult.Failed(FamilySetupFailure.NoFamily)
        }
        if (file.minSchemaVersion > localSchemaVersion) {
            passphrase.fill('\u0000')
            return FamilySetupResult.Failed(FamilySetupFailure.UpdateNeeded(file.minSchemaVersion))
        }
        val key = try {
            codec.unlock(file, passphrase)
        } catch (error: FamilyFileException) {
            passphrase.fill('\u0000')
            return FamilySetupResult.Failed(FamilySetupFailure.Unreadable(error.message.orEmpty()))
        } ?: return FamilySetupResult.Failed(FamilySetupFailure.WrongPassphrase)

        val failure = try {
            updateMembers(
                key = key,
                initial = file,
                isDone = { list -> list.any { it.deviceId == device.deviceId && it.retiredAt == null && it.displayName == device.displayName } },
                change = { list ->
                    // Clearing retiredAt is only right for the same install coming back (leave, then join again: its change
                    // log was never reset). A wiped or reinstalled phone has a new device id (LocalDataWiper.dropDeviceId), so
                    // it never matches a retired entry and this cannot resurrect another install's id.
                    val existing = list.firstOrNull { it.deviceId == device.deviceId }
                    list.filterNot { it.deviceId == device.deviceId } +
                        FamilyMember(device.deviceId, device.displayName, existing?.joinedAt ?: clock(), retiredAt = null)
                },
            )
        } catch (error: Exception) {
            key.fill(0)
            throw error
        }
        if (failure != null) {
            key.fill(0)
            return FamilySetupResult.Failed(failure)
        }
        return FamilySetupResult.Joined(file.familyId, key, outcome)
    }

    /**
     * Applies [change] to the member list until [isDone] holds on a re-read copy of `family.json`. Returns null on
     * success. Never writes when [isDone] already holds, which keeps a re-join with the same name read-only.
     */
    private suspend fun updateMembers(
        key: ByteArray,
        initial: FamilyFile,
        isDone: (List<FamilyMember>) -> Boolean,
        change: (List<FamilyMember>) -> List<FamilyMember>,
    ): FamilySetupFailure? {
        var current = initial
        var writes = 0
        while (true) {
            val members = try {
                codec.members(current, key)
            } catch (error: FamilyFileException) {
                return FamilySetupFailure.Unreadable(error.message.orEmpty())
            }
            if (isDone(members)) return null
            if (writes >= MAX_WRITE_ATTEMPTS) return FamilySetupFailure.Conflict
            transport.updateFamilyFile(codec.encode(codec.withMembers(current, key, change(members))))
            writes++
            current = readFile() ?: return FamilySetupFailure.NoFamily
        }
    }

    /** The decoded `family.json`, or null when there is none. */
    private suspend fun readFile(): FamilyFile? {
        val bytes = transport.readFamilyFile() ?: return null
        return try {
            codec.decode(bytes)
        } catch (error: FamilyFileException) {
            throw FamilySetupFailureException(FamilySetupFailure.Unreadable(error.message.orEmpty()))
        }
    }

    private fun checkDevice(device: FamilyDevice) {
        SyncPaths.requireSegment(device.deviceId)
        require(device.displayName.isNotBlank()) { "Device name must not be blank" }
    }

    private fun newMember(device: FamilyDevice) = FamilyMember(device.deviceId, device.displayName, joinedAt = clock())

    private fun newFamilyId(): String = ByteArray(FAMILY_ID_BYTES).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    private class FamilySetupFailureException(val failure: FamilySetupFailure) : Exception()

    companion object {
        const val MAX_WRITE_ATTEMPTS = 3
        private const val FAMILY_ID_BYTES = 16
    }
}
