package com.familyhealth.app.integration.export

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.familyhealth.app.domain.logic.MedicationAdherence
import com.familyhealth.app.domain.model.HealthState
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** Recorded dose history and schedule-derived counts; absence of a log is not proof of a missed dose. */
object AdherenceCsvContent {
    fun build(state: HealthState, personId: String, days: Int, now: Instant = Instant.now(), zoneId: ZoneId = ZoneId.systemDefault()): String {
        require(days in setOf(7, 30, 90)) { "Choose 7, 30 or 90 days." }
        val person = requireNotNull(state.people.firstOrNull { it.id == personId && it.audit.deletedAt == null }) { "This person is no longer available." }
        val rows = mutableListOf<List<Any?>>()
        rows += listOf("row_type", "person_id", "person", "plan_id", "medicine", "period_start", "period_end", "schedule", "date", "scheduled_doses", "taken", "skipped", "not_logged", "logged_at", "scheduled_at", "action", "amount", "unit", "note", "sample_data", "time_zone")
        state.allPlans.filter { it.personId == person.id && it.audit.deletedAt == null }.sortedWith(compareBy({ it.startDate }, { it.id })).forEach { plan ->
            val report = MedicationAdherence.report(plan, state.recentDoseEvents, days, now, zoneId)
            val prefix = listOf(person.id, person.name, plan.id, plan.label, report.windowStart, report.windowEnd, plan.scheduleType.name)
            val suffix = listOf(if (state.isDemoDataVisible) "SAMPLE" else "", zoneId.id)
            rows += listOf("PLAN") + prefix + listOf(null, report.scheduledTotal, report.taken, report.skipped, report.missed, null, null, null, null, plan.doseUnit,
                "Not logged means no taken or skipped record for a scheduled dose by export time. Unscheduled logs are listed separately.") + suffix
            report.daily.forEach { day ->
                rows += listOf("DAY") + prefix + listOf(day.date, day.scheduled, day.taken, day.skipped, day.missed, null, null, null, null, plan.doseUnit, null) + suffix
            }
            report.recentLogs.forEach { log ->
                val event = log.event
                rows += listOf(if (log.scheduled) "SCHEDULED_LOG" else "UNSCHEDULED_LOG") + prefix + listOf(null, null, null, null, null,
                    Instant.ofEpochMilli(event.loggedAt).atZone(zoneId), event.scheduledAt?.let { Instant.ofEpochMilli(it).atZone(zoneId) },
                    event.action.name, event.amount, plan.doseUnit, event.note) + suffix
            }
        }
        return rows.joinToString("\r\n", postfix = "\r\n") { row -> row.joinToString(",") { cell(it) } }
    }

    private fun cell(value: Any?): String {
        val text = value?.toString().orEmpty()
        // Quoting alone does not stop spreadsheet formula evaluation in a user-entered label/note.
        val safe = if (value is String && (text.trimStart().firstOrNull() in setOf('=', '+', '-', '@') || text.startsWith('\t') || text.startsWith('\r'))) "'$text" else text
        return "\"${safe.replace("\"", "\"\"")}\""
    }
}

class AdherenceCsv(private val context: Context) {
    fun create(contents: String): File = File(context.cacheDir, "exports").apply { mkdirs() }
        .let { File(it, "medicine-adherence-${UUID.randomUUID()}.csv") }
        .also { it.writeText(contents, Charsets.UTF_8) }

    fun shareIntent(file: File): Intent {
        require(file.canonicalPath.startsWith(File(context.cacheDir, "exports").canonicalPath + File.separator))
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        return Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri("Medicine adherence", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Share medicine adherence")
    }
}
