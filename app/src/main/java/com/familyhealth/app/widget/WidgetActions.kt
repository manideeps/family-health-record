package com.familyhealth.app.widget

import android.content.Context
import android.content.Intent
import com.familyhealth.app.MainActivity
import com.familyhealth.app.domain.model.CaptureMode

object WidgetActions {
    const val EXTRA_WIDGET_TARGET = "widget_target"
    const val EXTRA_PERSON_ID = "person_id"
    const val EXTRA_BACKFILL = "backfill"
    const val EXTRA_PLAN_ID = "plan_id"
    /** Epoch millis of the dose slot, as a Long extra. */
    const val EXTRA_SCHEDULED_AT = "scheduled_at"

    const val TARGET_TODAY = "today"
    const val TARGET_CAPTURE = "capture"
    const val TARGET_EMERGENCY = "emergency"
    const val TARGET_DOSE = "dose"
    const val TARGET_VACCINES = "vaccines"

    fun openToday(context: Context, personId: String?): Intent =
        baseIntent(context, TARGET_TODAY, personId)

    fun openCapture(context: Context, mode: CaptureMode): Intent =
        baseIntent(context, TARGET_CAPTURE, mode.personId)
            .putExtra(EXTRA_BACKFILL, mode.isBackfill)

    fun openEmergency(context: Context, personId: String?): Intent =
        baseIntent(context, TARGET_EMERGENCY, personId)

    /** Opens the Vaccines screen for [personId] (vaccine-due notification tap). Explicit MainActivity intent, safe in an immutable PendingIntent. */
    fun openVaccines(context: Context, personId: String?): Intent =
        baseIntent(context, TARGET_VACCINES, personId)

    /**
     * Opens Today on one dose (notification tap, widget row). Explicit MainActivity intent, so it is safe in an
     * immutable PendingIntent; callers pass a per-reminder request code so two doses never share a PendingIntent.
     */
    fun doseIntent(context: Context, personId: String?, planId: String, scheduledAt: Long): Intent =
        baseIntent(context, TARGET_DOSE, personId)
            .putExtra(EXTRA_PLAN_ID, planId)
            .putExtra(EXTRA_SCHEDULED_AT, scheduledAt)

    private fun baseIntent(context: Context, target: String, personId: String?): Intent =
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_WIDGET_TARGET, target)
            .putExtra(EXTRA_PERSON_ID, personId)
}
