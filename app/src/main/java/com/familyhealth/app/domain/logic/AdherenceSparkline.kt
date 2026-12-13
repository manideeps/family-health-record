package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.DoseEvent
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.ScheduleType
import java.time.Instant
import java.time.ZoneId

/** Visual state for one day in a 30-day adherence sparkline. */
enum class SparklineDayState {
    NONE,
    COMPLETE,
    PARTIAL,
    SKIPPED,
    MISSED,
    /** PRN/as-needed: at least one explicit actual dose was logged that day. */
    LOGGED,
}

data class SparklineDay(
    val state: SparklineDayState,
)

data class PlanAdherenceSparkline(
    val days: List<SparklineDay>,
    /** Primary card line, e.g. "26 of 26 taken in the last 30 days". */
    val summaryLine: String,
    /** Secondary detail; empty when nothing further to say. */
    val detailLine: String,
)

/** Derives plan-card sparklines only from explicit dose events; review/backfill never create sparkline inputs. */
object AdherenceSparkline {
    const val DEFAULT_DAYS = 30

    fun build(
        plan: MedicationPlan,
        events: List<DoseEvent>,
        days: Int = DEFAULT_DAYS,
        now: Instant,
        zoneId: ZoneId,
    ): PlanAdherenceSparkline {
        require(days > 0) { "Sparkline window must contain at least one day" }
        if (plan.scheduleType == ScheduleType.AS_NEEDED) {
            return prnSparkline(plan, events, days, now, zoneId)
        }
        val report = MedicationAdherence.report(plan, events, days, now, zoneId)
        val segments = report.daily.map { day ->
            SparklineDay(
                when {
                    day.scheduled == 0 -> SparklineDayState.NONE
                    day.taken == day.scheduled -> SparklineDayState.COMPLETE
                    day.skipped > 0 && day.taken == 0 && day.skipped == day.scheduled -> SparklineDayState.SKIPPED
                    day.taken > 0 && day.taken < day.scheduled -> SparklineDayState.PARTIAL
                    day.taken == 0 && day.skipped == 0 -> SparklineDayState.MISSED
                    else -> SparklineDayState.PARTIAL
                },
            )
        }
        val summary = if (report.scheduledTotal == 0) {
            "No scheduled doses in the last $days days"
        } else {
            "${report.taken} of ${report.scheduledTotal} taken in the last $days days"
        }
        val detail = buildString {
            if (report.skipped > 0) append("${report.skipped} skipped")
            if (report.missed > 0) {
                if (isNotEmpty()) append(" · ")
                append("${report.missed} not logged")
            }
        }
        return PlanAdherenceSparkline(segments, summary, detail)
    }

    private fun prnSparkline(
        plan: MedicationPlan,
        events: List<DoseEvent>,
        days: Int,
        now: Instant,
        zoneId: ZoneId,
    ): PlanAdherenceSparkline {
        val endDate = now.atZone(zoneId).toLocalDate()
        val startDate = endDate.minusDays(days.toLong() - 1)
        val report = MedicationAdherence.report(plan, events, days, now, zoneId)
        val loggedDays = report.recentLogs
            .asSequence()
            .filter { !it.scheduled && it.event.action == DoseAction.TAKEN }
            .map { Instant.ofEpochMilli(it.event.loggedAt).atZone(zoneId).toLocalDate() }
            .filter { !it.isBefore(startDate) && !it.isAfter(endDate) }
            .toSet()
        val doseCount = report.recentLogs.count { !it.scheduled && it.event.action == DoseAction.TAKEN }
        val segments = (0 until days).map { offset ->
            val date = startDate.plusDays(offset.toLong())
            SparklineDay(if (date in loggedDays) SparklineDayState.LOGGED else SparklineDayState.NONE)
        }
        val summary = if (doseCount == 1) "1 dose logged in the last $days days"
        else "$doseCount doses logged in the last $days days"
        return PlanAdherenceSparkline(segments, summary, detailLine = "")
    }
}
