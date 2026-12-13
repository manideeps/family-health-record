package com.familyhealth.app.integration.sync.setup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Best-effort bookkeeping when this phone leaves the family: mark its device id retired in `family.json`, using the key the
 * phone is about to forget. Leaving must always succeed locally, so a failure of any kind (offline, Drive error, wrong key,
 * no family file, a timeout) is swallowed and reported as `false`; nothing is retried and nothing is logged.
 *
 * The caller passes its own copy of the key; it is wiped here whatever happens.
 */
object FamilyLeaveRetirement {
    const val DEFAULT_TIMEOUT_MS = 20_000L

    /** True only when the device is now marked retired (including "already retired"). */
    suspend fun retireBestEffort(
        setup: FamilySyncSetup,
        key: ByteArray,
        deviceId: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Boolean = retireBestEffort(key, deviceId, timeoutMs) { copy, id -> setup.retireDevice(copy, id) }

    internal suspend fun retireBestEffort(
        key: ByteArray,
        deviceId: String,
        timeoutMs: Long,
        retire: suspend (ByteArray, String) -> RemoveDeviceResult,
    ): Boolean {
        try {
            val result = withTimeoutOrNull(timeoutMs) { retire(key, deviceId) }
            return result == RemoveDeviceResult.Retired || result == RemoveDeviceResult.AlreadyRetired
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        } finally {
            key.fill(0)
        }
    }
}
