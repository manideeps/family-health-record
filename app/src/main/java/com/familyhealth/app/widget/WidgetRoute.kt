package com.familyhealth.app.widget

/** One scheduled dose slot: the plan and the slot's epoch millis, exactly as a dose event's `scheduledAt` records it. */
data class DoseKey(val planId: String, val scheduledAt: Long)

/**
 * Where a [WidgetNavigation] leads. Pure, so the mapping is unit-testable without an activity. Anything unknown or
 * malformed degrades to plain Today (a dose request) or [Ignore] (an unknown target); it never throws.
 */
sealed interface WidgetRoute {
    /** The Today tab; [focusDose] asks it to scroll to and highlight one dose. */
    data class Today(val focusDose: DoseKey? = null) : WidgetRoute
    data class Capture(val personId: String?, val backfill: Boolean) : WidgetRoute
    data class Emergency(val personId: String?) : WidgetRoute
    /** The Vaccines screen for [personId] (null: the resolved person); the household scope is never changed. */
    data class Vaccines(val personId: String?) : WidgetRoute
    data object Ignore : WidgetRoute

    companion object {
        /** Plan ids are UUID-like; a longer value is not one of ours. */
        private const val MAX_PLAN_ID_LENGTH = 128

        fun from(navigation: WidgetNavigation): WidgetRoute = when (navigation.target) {
            WidgetActions.TARGET_TODAY -> Today()
            WidgetActions.TARGET_CAPTURE -> Capture(navigation.personId, navigation.backfill)
            WidgetActions.TARGET_EMERGENCY -> Emergency(navigation.personId)
            WidgetActions.TARGET_VACCINES -> Vaccines(navigation.personId)
            WidgetActions.TARGET_DOSE -> Today(doseKey(navigation))
            else -> Ignore
        }

        private fun doseKey(navigation: WidgetNavigation): DoseKey? {
            val planId = navigation.planId?.takeIf { it.isNotBlank() && it.length <= MAX_PLAN_ID_LENGTH } ?: return null
            val scheduledAt = navigation.scheduledAt?.takeIf { it > 0L } ?: return null
            return DoseKey(planId, scheduledAt)
        }
    }
}
