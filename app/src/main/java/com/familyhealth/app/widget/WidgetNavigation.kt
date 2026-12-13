package com.familyhealth.app.widget

/** A launch request from a widget, notification or the like. [planId] and [scheduledAt] only matter for [WidgetActions.TARGET_DOSE]. */
data class WidgetNavigation(
    val target: String,
    val personId: String?,
    val backfill: Boolean = false,
    val planId: String? = null,
    val scheduledAt: Long? = null,
)
