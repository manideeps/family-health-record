package com.familyhealth.app.integration.sync.checkpoint

import com.familyhealth.app.integration.sync.transport.CheckpointRef
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/** Checkpoint names are `yyyyMMdd-HHmmss` in UTC, so the name alone orders and dates a checkpoint. */
object CheckpointNames {
    private val FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)

    fun format(epochMillis: Long): String =
        FORMAT.format(LocalDateTime.ofEpochSecond(Math.floorDiv(epochMillis, 1000L), 0, ZoneOffset.UTC))

    /** Epoch millis of a name written by [format], or null if it is not a valid date and time. */
    fun parse(name: String): Long? = try {
        LocalDateTime.parse(name, FORMAT).toInstant(ZoneOffset.UTC).toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }
}

/**
 * How many checkpoints a device keeps and when it writes another. Only this device's own checkpoints are ever
 * considered: a phone never trashes another phone's file.
 */
object CheckpointRetention {
    const val KEEP = 14
    const val DUE_AFTER_MILLIS = 24L * 60 * 60 * 1000

    /** The refs to trash so that only the newest [keep] of [deviceId]'s checkpoints remain, oldest first. */
    fun toTrash(refs: List<CheckpointRef>, deviceId: String, keep: Int = KEEP): List<CheckpointRef> {
        require(keep >= 1) { "Keep at least one checkpoint" }
        val own = refs.mapNotNull { ref ->
            if (ref.deviceId != deviceId) null else CheckpointNames.parse(ref.name)?.let { it to ref }
        }.sortedWith(compareBy({ it.first }, { it.second.name }))
        return own.dropLast(keep).map { it.second }
    }

    /** True if [deviceId] has no checkpoint, or its newest one is more than [dueAfterMillis] older than [nowMillis]. */
    fun isDue(refs: List<CheckpointRef>, deviceId: String, nowMillis: Long, dueAfterMillis: Long = DUE_AFTER_MILLIS): Boolean {
        val newest = refs.filter { it.deviceId == deviceId }.mapNotNull { CheckpointNames.parse(it.name) }.maxOrNull()
            ?: return true
        return nowMillis - newest > dueAfterMillis
    }
}
