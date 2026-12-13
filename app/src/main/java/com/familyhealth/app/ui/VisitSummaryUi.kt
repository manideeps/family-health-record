package com.familyhealth.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.LabAxis
import com.familyhealth.app.domain.logic.LabNumbers
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.integration.drive.DriveUploadRuntime
import com.familyhealth.app.integration.export.VisitSummaryBuilder
import com.familyhealth.app.integration.export.VisitSummaryDriveExport
import com.familyhealth.app.integration.export.VisitSummaryLabChart
import com.familyhealth.app.integration.export.VisitSummaryPdf
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.MetaLines
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.scaled
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The visit summary on the v3 kit (DESIGN-V3 slice 8): a header card with the person, the share actions (Share is the one
 * filled action, Drive is tonal), lab trend charts stacked one per line (VIS-12), then one card per section. The sample-preview
 * marker is the app-level one in the top bar, not a chip in the card.
 */
@Composable
internal fun VisitSummaryScreen(state: HealthState, onBack: () -> Unit, appointmentId: String? = null, scopedPersonId: String? = null) {
    val context = LocalContext.current
    val colors = LocalHealthColors.current
    val scope = rememberCoroutineScope()
    val appointment = (state.appointments + state.upcomingAppointments).firstOrNull { it.id == appointmentId }
    val personId = if (appointmentId == null) scopedPersonId else appointment?.personId
    val summary = remember(state, personId, appointmentId) {
        personId?.let { runCatching { VisitSummaryBuilder.build(state, it, appointmentId) }.getOrNull() }
    }
    var largeText by rememberSaveable { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var savingDrive by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var driveMessage by remember { mutableStateOf<String?>(null) }
    val driveAvailable = remember { runCatching { DriveUploadRuntime.require() }.isSuccess }
    val pdfError = stringResource(R.string.visit_summary_pdf_error)
    val driveError = stringResource(R.string.visit_summary_drive_error)
    val notRecorded = stringResource(R.string.visit_summary_not_recorded)

    Column(Modifier.fillMaxSize()) {
        HealthTopBar(
            title = stringResource(R.string.visit_summary_title),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            if (summary == null) {
                item(key = "unavailable") { EmptyState(Icons.Outlined.Description, stringResource(R.string.visit_summary_unavailable)) }
            } else {
                item(key = "header") {
                    HealthCard(Modifier.testTag("visit_summary")) {
                        Text(summary.personName, style = HealthType.cardTitle.scaled(), color = colors.t1)
                        MetaLines(
                            listOfNotNull(
                                stringResource(R.string.visit_summary_dob, summary.dateOfBirth.asReadableDate()),
                                summary.appointmentDate?.let { stringResource(R.string.visit_summary_appointment, formatDate(it)) },
                                summary.doctorName?.let { stringResource(R.string.visit_summary_doctor, it) },
                                summary.period,
                            ),
                        )
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(largeText, { largeText = it }, Modifier.testTag("visit_summary_large_text"))
                            Text(stringResource(R.string.visit_summary_large_text), Modifier.weight(1f), style = HealthType.body.scaled(), color = colors.t1)
                        }
                        PrimaryButton(
                            text = stringResource(if (preparing) R.string.visit_summary_pdf_busy else R.string.visit_summary_pdf),
                            modifier = Modifier.testTag("visit_summary_pdf"),
                            enabled = !preparing && !savingDrive,
                            onClick = {
                                preparing = true; error = null; driveMessage = null
                                scope.launch {
                                    try {
                                        val exporter = VisitSummaryPdf(context)
                                        val export = withContext(Dispatchers.IO) { exporter.create(summary) }
                                        context.startActivity(exporter.shareIntent(export.file))
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
                                    } catch (_: Exception) { error = pdfError }
                                    finally { preparing = false }
                                }
                            },
                        )
                        if (driveAvailable) {
                            SecondaryButton(
                                stringResource(if (savingDrive) R.string.visit_summary_drive_busy else R.string.visit_summary_drive),
                                modifier = Modifier.fillMaxWidth().testTag("visit_summary_drive"),
                                enabled = !preparing && !savingDrive,
                                onClick = {
                                    savingDrive = true; error = null; driveMessage = null
                                    scope.launch {
                                        try {
                                            val exporter = VisitSummaryPdf(context)
                                            val export = withContext(Dispatchers.IO) { exporter.create(summary) }
                                            VisitSummaryDriveExport.upload(export.file, summary, export.exportKey)
                                                .onSuccess { path -> driveMessage = context.getString(R.string.visit_summary_drive_saved, path) }
                                                .onFailure { failure -> error = failure.message }
                                        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
                                        } catch (_: Exception) { error = driveError }
                                        finally { savingDrive = false }
                                    }
                                },
                            )
                        } else {
                            Text(stringResource(R.string.visit_summary_drive_hint), style = HealthType.meta.scaled(), color = colors.t2)
                        }
                        error?.let { Text(it, style = HealthType.meta.scaled(), color = colors.crit) }
                        driveMessage?.let { Text(it, style = HealthType.meta.scaled(), color = colors.t2) }
                    }
                }
                if (summary.labTrendCharts.isNotEmpty()) item(key = "charts") {
                    HealthCard(Modifier.testTag("visit_summary_charts")) {
                        Text(stringResource(R.string.visit_summary_charts_title), style = HealthType.cardTitle.scaled(), color = colors.t1)
                        Text(stringResource(R.string.visit_summary_charts_hint), style = HealthType.meta.scaled(), color = colors.t2)
                        summary.labTrendCharts.forEach { chart ->
                            VisitSummaryMiniChart(chart, Modifier.fillMaxWidth().testTag("visit_summary_chart_${chart.code}"))
                        }
                    }
                }
                summary.sections().forEach { (title, values) ->
                    item(key = "section-$title") {
                        HealthCard {
                            Text(title.uppercase(), style = HealthType.label.scaled(), color = colors.t3)
                            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                                values.ifEmpty { listOf(notRecorded) }.forEach { line ->
                                    Text(
                                        line,
                                        style = (if (largeText) HealthType.cardTitle else HealthType.body).scaled(),
                                        color = colors.t1,
                                        fontWeight = if (title == "Allergies" && values.isNotEmpty()) FontWeight.Bold else null,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** An ISO date of birth in the app's date format; anything that is not an ISO date is shown as written (P-2). */
private fun String.asReadableDate(): String =
    runCatching { Formatters.date(LocalDate.parse(trim())) }.getOrDefault(this)

@Composable
private fun VisitSummaryMiniChart(chart: VisitSummaryLabChart, modifier: Modifier = Modifier) {
    val colors = LocalHealthColors.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("${chart.code} · ${chart.unit}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.t1)
        val dates = chart.points.mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }
        val firstDate = dates.firstOrNull() ?: return@Column
        val lastDate = dates.lastOrNull() ?: firstDate
        val daySpan = (lastDate.toEpochDay() - firstDate.toEpochDay()).coerceAtLeast(1)
        val axis = LabAxis.of(chart.points.flatMap { listOfNotNull(it.value, it.low, it.high) })
        val latest = chart.points.last()
        val chartDescription = stringResource(
            if (chart.medicationMarkers.isEmpty()) R.string.visits_chart_description else R.string.visits_chart_description_marked,
            chart.code, chart.points.size, LabNumbers.format(latest.value), chart.unit, latest.date,
        )
        Canvas(Modifier.fillMaxWidth().height(72.dp).semantics { contentDescription = chartDescription }) {
            val left = 4.dp.toPx()
            val right = size.width - 4.dp.toPx()
            val top = 6.dp.toPx()
            val bottom = size.height - 6.dp.toPx()
            fun x(date: LocalDate) = left + ((date.toEpochDay() - firstDate.toEpochDay()).toFloat() / daySpan) * (right - left)
            fun y(value: Double) = bottom - axis.fraction(value) * (bottom - top)
            chart.points.firstNotNullOfOrNull { point -> point.low?.let { low -> point.high?.let { high -> low to high } } }?.let { (low, high) ->
                drawRect(colors.okBg,topLeft = Offset(left, y(high)), size = androidx.compose.ui.geometry.Size(right - left, y(low) - y(high)))
            }
            chart.medicationMarkers.map { it.date }.distinct().forEach { dateText ->
                val markerDate = runCatching { LocalDate.parse(dateText) }.getOrNull() ?: return@forEach
                drawLine(
                    colors.t3,
                    Offset(x(markerDate), top),
                    Offset(x(markerDate), bottom),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 3f)),
                )
            }
            chart.points.zipWithNext { a, b ->
                val dateA = runCatching { LocalDate.parse(a.date) }.getOrNull() ?: return@zipWithNext
                val dateB = runCatching { LocalDate.parse(b.date) }.getOrNull() ?: return@zipWithNext
                drawLine(colors.t1,Offset(x(dateA), y(a.value)), Offset(x(dateB), y(b.value)), strokeWidth = 2.dp.toPx())
            }
            chart.points.forEach { point ->
                val date = runCatching { LocalDate.parse(point.date) }.getOrNull() ?: return@forEach
                drawCircle(colors.t1,3.dp.toPx(), center = Offset(x(date), y(point.value)))
            }
        }
        Text(
            "${LabNumbers.format(chart.points.last().value)} ${chart.unit} · ${chart.points.last().date}",
            fontSize = 11.sp,
            color = colors.t2,
        )
    }
}
