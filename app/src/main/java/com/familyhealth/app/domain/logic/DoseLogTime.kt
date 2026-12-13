package com.familyhealth.app.domain.logic

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** "Taken at a different time" (DESIGN-V3 R-3): the clock time a person picks, turned into the instant to log. */
object DoseLogTime {
    /**
     * [hour]:[minute] on [day] in [zone], or null when that moment is still ahead of [now]: a dose cannot be
     * logged as taken in the future. The picked minute starts at :00, so the current minute is always allowed.
     */
    fun chosen(day: LocalDate, hour: Int, minute: Int, zone: ZoneId, now: Instant): Instant? =
        day.atTime(hour, minute).atZone(zone).toInstant().takeUnless { it.isAfter(now) }
}
