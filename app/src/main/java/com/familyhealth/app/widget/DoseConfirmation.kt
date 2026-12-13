package com.familyhealth.app.widget

import android.content.Context
import com.familyhealth.app.domain.repository.UNDO_DOSE_WINDOW_MILLIS

/**
 * The widget's "last logged" fact for one person (DESIGN-V3 R-1): which dose the Taken button just logged, the event
 * to undo, and when. [writtenAt] is when the button was tapped; [loggedAt] is the time shown ("marked taken, 8:05 am").
 */
data class DoseConfirmation(
    val planId: String,
    val scheduledAt: Long,
    val eventId: String,
    val loggedAt: Long,
    val writtenAt: Long,
) {
    /**
     * The row (and its Undo) stays up for the repository's undo window minus a safety margin, so a visible Undo
     * cannot be refused for being a few seconds too late. After that the next update drops it.
     */
    fun isLive(now: Long): Boolean = now - writtenAt in 0..LIVE_MILLIS

    fun encode(): String = listOf(planId, scheduledAt, eventId, loggedAt, writtenAt).joinToString(SEPARATOR)

    companion object {
        const val LIVE_MILLIS: Long = UNDO_DOSE_WINDOW_MILLIS - 15_000L
        private const val SEPARATOR = "|"

        /** Null for anything that is not exactly what [encode] writes. Ids are UUIDs, so they never contain the separator. */
        fun decode(raw: String?): DoseConfirmation? {
            val parts = raw?.split(SEPARATOR) ?: return null
            if (parts.size != 5 || parts[0].isBlank() || parts[2].isBlank()) return null
            return DoseConfirmation(
                planId = parts[0],
                scheduledAt = parts[1].toLongOrNull() ?: return null,
                eventId = parts[2],
                loggedAt = parts[3].toLongOrNull() ?: return null,
                writtenAt = parts[4].toLongOrNull() ?: return null,
            )
        }
    }
}

/** Keeps one [DoseConfirmation] per person, so every Today's doses widget showing that person shows the same row. */
class DoseConfirmationStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(personId: String): DoseConfirmation? = DoseConfirmation.decode(prefs.getString(key(personId), null))

    fun put(personId: String, confirmation: DoseConfirmation) {
        prefs.edit().putString(key(personId), confirmation.encode()).commit()
    }

    fun clear(personId: String) {
        prefs.edit().remove(key(personId)).commit()
    }

    private fun key(personId: String) = "last_logged_$personId"

    private companion object {
        const val PREFS = "widget_dose_confirmations"
    }
}
