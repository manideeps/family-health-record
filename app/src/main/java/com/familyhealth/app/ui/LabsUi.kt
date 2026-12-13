package com.familyhealth.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Biotech
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.ChartExclusion
import com.familyhealth.app.domain.logic.FlarePeriod
import com.familyhealth.app.domain.logic.LabAxis
import com.familyhealth.app.domain.logic.LabNumbers
import com.familyhealth.app.domain.logic.LabTrendSeries
import com.familyhealth.app.domain.logic.LabTrends
import com.familyhealth.app.domain.logic.MedicationTimeline
import com.familyhealth.app.domain.logic.MedicationTimelineMarker
import com.familyhealth.app.domain.logic.MedicationTimelineSegment
import com.familyhealth.app.domain.logic.PainScoreTrends
import com.familyhealth.app.domain.logic.Rapid3Band
import com.familyhealth.app.domain.logic.Rapid3TrendPoint
import com.familyhealth.app.domain.logic.Rapid3Trends
import com.familyhealth.app.domain.logic.SymptomDiaryRules
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.LabFlag
import com.familyhealth.app.domain.model.LabResult
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthColors
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.MetaLines
import com.familyhealth.app.ui.design.PersonChips
import com.familyhealth.app.ui.design.PersonChoice
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.RangeBar
import com.familyhealth.app.ui.design.RowDivider
import com.familyhealth.app.ui.design.RowHeader
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.defaultIcon
import com.familyhealth.app.ui.design.scaled
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * Labs on the v3 kit (DESIGN-V3 slice 6): a wrapping test picker (R-9, VIS-12), a range bar and a worded
 * badge for each result (P-4), and charts drawn only with kit tokens.
 */
@Composable
internal fun LabsScreen(state: HealthState, personId: String?, onBack: () -> Unit, onOpenDocument: (HealthDocument) -> Unit, onSelectPerson: (String) -> Unit) {
    val colors = LocalHealthColors.current
    val person = state.people.firstOrNull { it.id == personId }
    val results = state.recentLabs.filter { it.personId == person?.id && it.verified && it.audit.deletedAt == null }.sortedByDescending { it.sampleDate }
    val series = remember(results, state.labCatalog, person?.id) { LabTrends.series(results, person?.id.orEmpty(), state.labCatalog) }
    val rapid3Series = remember(state.symptoms, person?.id) { Rapid3Trends.series(state.symptoms, person?.id.orEmpty()) }
    val painSeries = remember(state.symptoms, person?.id) { PainScoreTrends.series(state.symptoms, person?.id.orEmpty()) }
    val painLabSeries = remember(painSeries, person?.id) { PainScoreTrends.asLabTrendSeries(painSeries, person?.id.orEmpty()) }
    val flarePeriods = remember(state.symptoms, person?.id) { Rapid3Trends.groupFlares(state.symptoms, person?.id.orEmpty()) }
    val medicationMarkers = remember(state.allPlans, state.medicines, person?.id) {
        MedicationTimeline.markers(state.allPlans, state.medicines, person?.id.orEmpty())
    }
    val medicationSegments = remember(state.allPlans, state.medicines, person?.id) {
        MedicationTimeline.segments(state.allPlans, state.medicines, person?.id.orEmpty())
    }
    var selectedCode by remember(person?.id) { mutableStateOf<String?>(null) }
    var pointIds by rememberSaveable(person?.id) { mutableStateOf("") }
    var compare by remember(person?.id) { mutableStateOf(false) }
    var showRapid3 by remember(person?.id) { mutableStateOf(false) }
    var comparedCodes by remember(person?.id) { mutableStateOf<Set<String>>(emptySet()) }
    var historyResult by remember(person?.id) { mutableStateOf<LabResult?>(null) }
    val code =selectedCode?.takeIf { chosen -> results.any { it.code == chosen } } ?: results.firstOrNull()?.code
    val chosenCodes = comparedCodes.intersect(series.map { it.code }.toSet()).ifEmpty { series.take(2).map { it.code }.toSet() }
    val displayedSeries = buildList {
        if (compare) {
            addAll(series.filter { it.code in chosenCodes })
            if (PainScoreTrends.CODE in comparedCodes) painLabSeries?.let(::add)
        } else {
            series.filter { it.code == code }.forEach(::add)
        }
    }
    val allDates = displayedSeries.flatMap { it.points }.map { it.date }
    val firstDate = allDates.minOrNull(); val lastDate = allDates.maxOrNull()
    fun source(result: LabResult): HealthDocument? = state.labReports.firstOrNull { it.id == result.labReportId && it.personId == person?.id }
        ?.let { report -> state.documents.firstOrNull { it.id == report.documentId && it.personId == person?.id } }
    fun testName(testCode: String): String =
        series.firstOrNull { it.code == testCode }?.name ?: state.labCatalog.firstOrNull { it.code == testCode }?.displayName ?: testCode

    val pointOptions = if (pointIds.isBlank()) emptyList() else pointIds.split('\n').let { ids -> results.filter { it.id in ids } }
    if (pointOptions.isNotEmpty()) {
        FormSheet(stringResource(R.string.labs_choose_report), onDismiss = { pointIds = "" }) {
            LabNote(stringResource(R.string.labs_choose_report_hint))
            pointOptions.forEachIndexed { index, result ->
                if (index > 0) RowDivider()
                val document = source(result)
                ListRow(
                    title = document?.title ?: stringResource(R.string.labs_original_missing),
                    meta = labDate(result.sampleDate),
                    modifier = Modifier.testTag("labs_choose_report_row"),
                    onClick = document?.let { doc -> { pointIds = ""; onOpenDocument(doc) } },
                )
            }
            TextAction(stringResource(R.string.labs_close), { pointIds = "" })
        }
    }

    historyResult?.let { result ->
        AuditHistoryEntitySheet(
            AuditHistoryTarget("LabResult", result.id, "${testName(result.code)} · ${labDate(result.sampleDate)}"),
            state.auditEntries,
            { historyResult = null },
        )
    }

    val personColors = PersonColors.forPeople(state.people)
    Column(Modifier.fillMaxSize()) {
        HealthTopBar(
            title = stringResource(R.string.labs_title),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            if (state.people.isNotEmpty()) {
                item(key = "people") {
                    PersonChips(
                        people = state.people.map { PersonChoice(it.id, it.name, personColors[it.id] ?: colors.acc) },
                        selectedId = person?.id,
                        onSelect = onSelectPerson,
                    )
                }
            }
            item(key = "subtitle") { LabNote(stringResource(R.string.labs_subtitle)) }
            if (results.isEmpty() && rapid3Series.isEmpty()) {
                item(key = "empty") { EmptyState(Icons.Outlined.Biotech, stringResource(R.string.labs_empty)) }
            } else {
                item(key = "picker") {
                    BadgeRow(Modifier.testTag("labs_test_picker")) {
                        if (rapid3Series.isNotEmpty()) {
                            ChoiceChip(stringResource(R.string.labs_rapid3), showRapid3, { showRapid3 = true; compare = false }, Modifier.testTag("labs_test_rapid3"))
                        }
                        if (!showRapid3) {
                            results.map { it.code }.distinct().forEach { value ->
                                ChoiceChip(
                                    testName(value), !compare && code == value,
                                    { selectedCode = value; compare = false; showRapid3 = false },
                                    Modifier.testTag("labs_test_$value"),
                                )
                            }
                            if (series.size > 1) {
                                ChoiceChip(stringResource(R.string.labs_compare), compare, { compare = !compare; showRapid3 = false }, Modifier.testTag("labs_test_compare"))
                            }
                        }
                    }
                }
                if (showRapid3) {
                    val rapidFirst = rapid3Series.first().date
                    val rapidLast = rapid3Series.last().date
                    val visibleFlares = Rapid3Trends.periodsInRange(flarePeriods, rapidFirst, rapidLast)
                    val visibleMedication = MedicationTimeline.markersInRange(medicationMarkers, rapidFirst, rapidLast)
                    item(key = "rapid3-chart") {
                        HealthCard(Modifier.testTag("labs_rapid3_chart")) {
                            val latest = rapid3Series.last()
                            Text(stringResource(R.string.labs_rapid3_title), style = HealthType.rowTitle.scaled(), color = colors.t2)
                            Text(
                                stringResource(R.string.labs_rapid3_score, LabNumbers.format(latest.score)),
                                style = HealthType.cardTitle.scaled(), color = colors.t1,
                            )
                            Text(labDate(latest.date.toString()), style = HealthType.meta.scaled(), color = colors.t2)
                            BadgeRow { StatusBadge(rapidBandRole(latest.band), SymptomDiaryRules.bandLabel(latest.band)) }
                            Rapid3TrendCanvas(rapid3Series, visibleFlares, visibleMedication)
                            LabNote(stringResource(R.string.labs_rapid3_bands))
                            flareLines(visibleFlares)
                            if (visibleFlares.isNotEmpty()) LabNote(stringResource(R.string.labs_flare_note))
                            visibleMedication.forEach { marker -> LabMeta(markerLine(marker)) }
                            if (visibleMedication.isNotEmpty()) LabNote(stringResource(R.string.labs_medication_markers_note))
                        }
                    }
                    item(key = "rapid3-header") { SectionHeader(stringResource(R.string.labs_rapid3_entries, rapid3Series.size)) }
                    if (medicationSegments.isNotEmpty()) {
                        item(key = "medication-timeline") {
                            MedicationTimelineCard(MedicationTimeline.segmentsInRange(medicationSegments, rapidFirst, rapidLast), rapidFirst, rapidLast)
                        }
                    }
                    items(rapid3Series.asReversed(), key = { "rapid3:${it.entry.id}" }) { point ->
                        HealthCard {
                            Text(labDate(point.date.toString()), style = HealthType.rowTitle.scaled(), color = colors.t1)
                            LabMeta(
                                stringResource(R.string.labs_rapid3_entry, LabNumbers.format(point.score)) + " · " + SymptomDiaryRules.bandLabel(point.band),
                            )
                            if (point.entry.flare) BadgeRow { StatusBadge(StatusRole.Warn, stringResource(R.string.labs_flare_day)) }
                        }
                    }
                } else {
                    if (compare) item(key = "compare-picker") {
                        Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                            LabMeta(stringResource(R.string.labs_compare_hint))
                            BadgeRow {
                                series.forEach { s ->
                                    ChoiceChip(
                                        s.name, s.code in chosenCodes,
                                        {
                                            comparedCodes = if (s.code in chosenCodes && chosenCodes.size > 1) comparedCodes - s.code
                                            else if (s.code !in chosenCodes && chosenCodes.size < 3) comparedCodes + s.code else comparedCodes
                                        },
                                        Modifier.testTag("labs_compare_${s.code}"),
                                    )
                                }
                                if (painLabSeries != null) {
                                    ChoiceChip(
                                        stringResource(R.string.labs_pain), PainScoreTrends.CODE in comparedCodes,
                                        {
                                            comparedCodes = if (PainScoreTrends.CODE in comparedCodes && comparedCodes.size > 1) {
                                                comparedCodes - PainScoreTrends.CODE
                                            } else if (PainScoreTrends.CODE !in comparedCodes && comparedCodes.size < 3) {
                                                comparedCodes + PainScoreTrends.CODE
                                            } else {
                                                comparedCodes
                                            }
                                        },
                                        Modifier.testTag("labs_compare_pain"),
                                    )
                                }
                            }
                        }
                    }
                    items(displayedSeries, key = { "chart:${it.code}" }) { s ->
                        val latest = s.points.last()
                        val chartFirst = firstDate ?: return@items
                        val chartLast = lastDate ?: return@items
                        val markersOnChart = MedicationTimeline.markersInRange(medicationMarkers, chartFirst, chartLast)
                        val flarePeriodsOnChart = Rapid3Trends.periodsInRange(flarePeriods, chartFirst, chartLast)
                        val latestFlag = flagStyle(latest.result.flag)
                        HealthCard(Modifier.testTag("labs_chart_${s.code}")) {
                            RowHeader(
                                "${s.name} · ${labDate(latest.date.toString())}",
                                trailing = latestFlag?.let { flag ->
                                    { StatusBadge(flag.role, stringResource(flag.textRes), icon = flag.icon ?: flag.role.defaultIcon()) }
                                },
                            )
                            Text(
                                "${LabNumbers.format(latest.value)} ${s.unit}".trim(),
                                style = HealthType.screenTitle.scaled(), color = colors.t1,
                            )
                            TrendCanvas(s, chartFirst, chartLast, markersOnChart, flarePeriodsOnChart) { candidates ->
                                val only = candidates.singleOrNull()?.let(::source)
                                if (only != null) onOpenDocument(only) else pointIds = candidates.joinToString("\n") { it.id }
                            }
                            LabNote(stringResource(R.string.labs_chart_hint))
                            if (s.points.any { it.low != null && it.high != null }) LabNote(stringResource(R.string.labs_shading_printed))
                            if (s.points.any { (it.low == null) != (it.high == null) }) LabNote(stringResource(R.string.labs_shading_one_sided))
                            if (s.points.any { it.low == null && it.high == null }) LabNote(stringResource(R.string.labs_shading_none))
                            markersOnChart.forEach { marker -> LabMeta(markerLine(marker)) }
                            flareLines(flarePeriodsOnChart)
                            if (markersOnChart.isNotEmpty() || flarePeriodsOnChart.isNotEmpty()) LabNote(stringResource(R.string.labs_markers_note))
                        }
                    }
                    if (medicationSegments.isNotEmpty() && firstDate != null && lastDate != null) {
                        item(key = "medication-timeline") {
                            MedicationTimelineCard(MedicationTimeline.segmentsInRange(medicationSegments, firstDate, lastDate), firstDate, lastDate)
                        }
                    }
                    val shownResults = results.filter { if (compare) it.code in chosenCodes else it.code == code }
                    val chartedIds = displayedSeries.flatMap { it.points }.map { it.result.id }.toSet()
                    if (shownResults.any { it.id !in chartedIds }) item(key = "no-chart-note") { LabNote(stringResource(R.string.labs_no_chart_note)) }
                    item(key = "results-header") { SectionHeader(stringResource(R.string.labs_results_header, shownResults.size)) }
                    items(shownResults, key = { "result:${it.id}" }) { result ->
                        val document = source(result)
                        val unknownUnit = result.unitAsPrinted.orEmpty().trim().takeIf { LabTrends.chartExclusion(result, state.labCatalog.firstOrNull { it.code == result.code }) == ChartExclusion.UNKNOWN_UNIT }
                        ResultCard(result, title = if (compare) testName(result.code) else null, hasDocument = document != null, onHistory = { historyResult = result }, unknownUnit = unknownUnit?.let { it to testName(result.code) }) {
                            document?.let(onOpenDocument)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun flareLines(periods: List<FlarePeriod>) {
    val resources = LocalContext.current.resources
    periods.forEach { period ->
        val range = if (period.start == period.end) labDate(period.start.toString())
        else stringResource(R.string.labs_date_span, labDate(period.start.toString()), labDate(period.end.toString()))
        MetaLines(listOf(range, resources.getQuantityString(R.plurals.labs_flare_period, period.dayCount, period.dayCount)))
    }
}

@Composable
private fun markerLine(marker: MedicationTimelineMarker): String =
    stringResource(R.string.labs_marker_line, labDate(marker.date.toString()), marker.label)

@Composable
private fun LabMeta(text: String) = Text(text, style = HealthType.meta.scaled(), color = LocalHealthColors.current.t2)

@Composable
private fun LabNote(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = HealthType.meta.scaled(), color = LocalHealthColors.current.t3)

private fun labDate(iso: String): String = runCatching { Formatters.date(LocalDate.parse(iso)) }.getOrDefault(iso)

/** Badge words, role and icon for a printed flag. UNKNOWN has no badge: nothing to claim (P-2). */
private class FlagStyle(val role: StatusRole, val textRes: Int, val icon: ImageVector?)

private fun flagStyle(flag: LabFlag): FlagStyle? = when (flag) {
    LabFlag.HIGH -> FlagStyle(StatusRole.Critical, R.string.labs_flag_high, Icons.Outlined.ArrowUpward)
    LabFlag.LOW -> FlagStyle(StatusRole.Critical, R.string.labs_flag_low, Icons.Outlined.ArrowDownward)
    LabFlag.ABNORMAL_TEXT -> FlagStyle(StatusRole.Critical, R.string.labs_flag_abnormal, null)
    LabFlag.NORMAL -> FlagStyle(StatusRole.Ok, R.string.labs_flag_normal, null)
    LabFlag.UNKNOWN -> null
}

private fun rapidBandRole(band: Rapid3Band): StatusRole = when (band) {
    Rapid3Band.NEAR_REMISSION -> StatusRole.Ok
    Rapid3Band.LOW -> StatusRole.Info
    Rapid3Band.MODERATE -> StatusRole.Warn
    Rapid3Band.HIGH -> StatusRole.Critical
}

@Composable
private fun ResultCard(result: LabResult, title: String?, hasDocument: Boolean, onHistory: () -> Unit, unknownUnit: Pair<String, String>? = null, onOpen: () -> Unit) {
    val colors = LocalHealthColors.current
    val numeric = result.valueNumber?.takeIf { it.isFinite() }
    val valueText = numeric?.let(LabNumbers::format) ?: result.valueText.orEmpty().ifBlank { stringResource(R.string.labs_not_recorded) }
    val unit = result.unitAsPrinted.orEmpty().trim()
    val valueWithUnit = listOf(valueText, unit).filter { it.isNotBlank() }.joinToString(" ")
    val flag = flagStyle(result.flag)
    val low = result.referenceLow?.takeIf { it.isFinite() }
    val high = result.referenceHigh?.takeIf { it.isFinite() }
    HealthCard(Modifier.testTag("labs_result_${result.id}")) {
        val date = labDate(result.sampleDate)
        RowHeader(
            if (title != null) "$title · $date" else date,
            trailing = flag?.let { styled ->
                { StatusBadge(styled.role, stringResource(styled.textRes), icon = styled.icon ?: styled.role.defaultIcon()) }
            },
        )
        if (flag == null) LabMeta(stringResource(R.string.labs_flag_unknown))
        Text(valueWithUnit, style = HealthType.cardTitle.scaled(), color = colors.t1)
        // The bar needs a number and both printed limits, and a 0-based scale that can hold them (a negative or
        // inverted range would draw nonsense, so it is left to the printed-range text).
        if (numeric != null && low != null && high != null && numeric >= 0.0 && low >= 0.0 && high > low) {
            val max = maxOf(numeric, high) * 1.25
            val position = when {
                numeric > high -> R.string.labs_range_above
                numeric < low -> R.string.labs_range_below
                else -> R.string.labs_range_within
            }
            RangeBar(
                value = numeric, low = low, high = high, max = max,
                role = flag?.role ?: StatusRole.Info,
                description = stringResource(position, valueWithUnit, LabNumbers.format(low), LabNumbers.format(high)),
                modifier = Modifier.testTag("labs_range_bar"),
            )
        }
        val range = when {
            low != null && high != null -> stringResource(R.string.labs_range_pair, LabNumbers.format(low), LabNumbers.format(high))
            high != null -> stringResource(R.string.labs_upper_limit, LabNumbers.format(high))
            low != null -> stringResource(R.string.labs_lower_limit, LabNumbers.format(low))
            else -> result.referenceText.orEmpty()
        }
        if (range.isNotBlank()) LabMeta(stringResource(R.string.labs_printed_range, listOf(range, unit).filter { it.isNotBlank() }.joinToString(" ")))
        // Printed unit (as written) and test name: the one chart exclusion the person can act on, so say it.
        if (unknownUnit != null) LabNote(stringResource(R.string.labs_result_unit_unknown, unknownUnit.first, unknownUnit.second), Modifier.testTag("labs_result_unit_unknown_${result.id}"))
        if (hasDocument) TextAction(stringResource(R.string.labs_open_original), onOpen, Modifier.testTag("labs_open_original"))
        else LabNote(stringResource(R.string.labs_original_missing))
        AuditHistoryLink(onClick = onHistory)
    }
}

/** Space the axis labels need, measured at the current text scale so large text never overlaps the plot. */
private class ChartInsets(val left: Float, val right: Float, val top: Float, val bottom: Float)

@Composable
private fun rememberChartInsets(tickTexts: List<String>, dateTexts: List<String>, style: TextStyle): ChartInsets {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(tickTexts, dateTexts, style, density) {
        val tickWidth = tickTexts.maxOfOrNull { measurer.measure(it, style).size.width } ?: 0
        val dateHeight = dateTexts.maxOfOrNull { measurer.measure(it, style).size.height } ?: 0
        with(density) {
            ChartInsets(maxOf(42.dp.toPx(), tickWidth + 12.dp.toPx()), 12.dp.toPx(), 12.dp.toPx(), dateHeight + 14.dp.toPx())
        }
    }
}

@Composable
private fun axisStyle(colors: HealthColors): TextStyle = HealthType.axis.scaled().copy(color = colors.t3, fontWeight = FontWeight.Medium)

private val axisDateFormat: DateTimeFormatter get() = DateTimeFormatter.ofPattern("d MMM yy")

private fun DrawScope.drawAxisDates(
    textMeasurer: androidx.compose.ui.text.TextMeasurer,
    style: TextStyle,
    days: List<LocalDate>,
    xFor: (LocalDate) -> Float,
    bottom: Float,
) {
    days.distinct().forEach { day ->
        val label = textMeasurer.measure(day.format(axisDateFormat), style)
        drawText(label, topLeft = Offset((xFor(day) - label.size.width / 2).coerceIn(0f, (size.width - label.size.width).coerceAtLeast(0f)), bottom + 6.dp.toPx()))
    }
}

@Composable
private fun Rapid3TrendCanvas(
    points: List<Rapid3TrendPoint>,
    flares: List<FlarePeriod>,
    medicationMarkers: List<MedicationTimelineMarker> = emptyList(),
) {
    if (points.isEmpty()) return
    val colors = LocalHealthColors.current
    val textMeasurer = rememberTextMeasurer()
    val style = axisStyle(colors)
    val firstDate = points.first().date
    val lastDate = points.last().date
    val minDay = firstDate.toEpochDay().toDouble()
    val span = (lastDate.toEpochDay() - firstDate.toEpochDay()).coerceAtLeast(1).toDouble()
    val axis = LabAxis.of(listOf(0.0, Rapid3Trends.MAX_SCORE))
    val tickTexts = remember(axis) { (0..4).map { LabNumbers.format(axis.tick(it / 4.0)) } }
    val insets = rememberChartInsets(tickTexts, listOf(firstDate.format(axisDateFormat), lastDate.format(axisDateFormat)), style)
    val description = stringResource(R.string.labs_rapid3_desc, points.joinToString { "${it.date}: ${LabNumbers.format(it.score)}" })
    Canvas(Modifier.fillMaxWidth().height(215.dp).semantics { contentDescription = description }) {
        val left = insets.left; val right = size.width - insets.right; val top = insets.top; val bottom = size.height - insets.bottom
        fun x(date: LocalDate) = if (firstDate == lastDate) (left + right) / 2 else left + ((date.toEpochDay() - minDay) / span).toFloat() * (right - left)
        fun y(score: Double) = bottom - axis.fraction(score) * (bottom - top)
        Rapid3Trends.bandRegions.forEach { region ->
            val topY = y(region.highInclusive.coerceAtMost(Rapid3Trends.MAX_SCORE))
            val bottomY = y(region.lowInclusive)
            drawRect(rapidBandRole(region.band).container(colors), Offset(left, topY), Size(right - left, bottomY - topY))
        }
        flares.forEach { period ->
            val startX = x(period.start.coerceAtLeast(firstDate))
            val endX = x(period.end.coerceAtMost(lastDate))
            drawRect(colors.att.copy(alpha = 0.22f), Offset(startX.coerceAtLeast(left), top), Size((endX - startX).coerceAtLeast(8.dp.toPx()), bottom - top))
        }
        drawMedicationMarkers(medicationMarkers, colors.t3, left, top, bottom) { day -> x(day) }
        for (i in 0..4) {
            val value = axis.tick(i / 4.0)
            drawLine(colors.line, Offset(left, y(value)), Offset(right, y(value)), 1.dp.toPx())
            val label = textMeasurer.measure(tickTexts[i], style)
            drawText(label, topLeft = Offset((left - label.size.width - 6.dp.toPx()).coerceAtLeast(0f), y(value) - label.size.height / 2))
        }
        val path = Path()
        points.forEachIndexed { index, point ->
            if (index == 0) path.moveTo(x(point.date), y(point.score)) else path.lineTo(x(point.date), y(point.score))
        }
        drawPath(path, colors.acc, style = Stroke(2.dp.toPx()))
        points.forEach { point ->
            drawCircle(colors.s1, 5.dp.toPx(), Offset(x(point.date), y(point.score)))
            drawCircle(colors.acc, 3.5.dp.toPx(), Offset(x(point.date), y(point.score)))
        }
        drawAxisDates(textMeasurer, style, listOf(firstDate, lastDate), { x(it) }, bottom)
    }
}

@Composable
private fun MedicationTimelineCard(
    segments: List<MedicationTimelineSegment>,
    firstDate: LocalDate,
    lastDate: LocalDate,
) {
    if (segments.isEmpty()) return
    val colors = LocalHealthColors.current
    val grouped = segments.groupBy { it.saltKey }.entries.sortedBy { it.key }
    fun segmentRange(segment: MedicationTimelineSegment) =
        if (segment.start == segment.end) labDate(segment.start.toString()) else "${labDate(segment.start.toString())} – ${labDate(segment.end.toString())}"
    val resources = LocalContext.current.resources
    val description = resources.getString(
        R.string.labs_med_desc,
        grouped.flatMap { (_, rows) -> rows.sortedBy { it.start } }
            .joinToString("; ") { resources.getString(R.string.labs_med_segment_desc, it.displayName, it.doseLabel, segmentRange(it)) },
    )
    HealthCard(Modifier.testTag("labs_medication_timeline")) {
        Text(stringResource(R.string.labs_med_title), style = HealthType.rowTitle.scaled(), color = colors.t1)
        LabNote(stringResource(R.string.labs_med_hint))
        val rowHeight = 30.dp
        Canvas(Modifier.fillMaxWidth().height(rowHeight * grouped.size.coerceAtLeast(1) + 8.dp).semantics { contentDescription = description }) {
            val left = 42.dp.toPx()
            val right = size.width - 12.dp.toPx()
            val minDay = firstDate.toEpochDay().toDouble()
            val span = (lastDate.toEpochDay() - firstDate.toEpochDay()).coerceAtLeast(1).toDouble()
            fun x(date: LocalDate): Float =
                if (firstDate == lastDate) (left + right) / 2f
                else left + ((date.toEpochDay().coerceIn(firstDate.toEpochDay(), lastDate.toEpochDay()) - minDay) / span).toFloat() * (right - left)
            grouped.forEachIndexed { rowIndex, (_, rowSegments) ->
                val top = rowIndex * rowHeight.toPx() + 4.dp.toPx()
                val bottom = top + rowHeight.toPx() - 8.dp.toPx()
                rowSegments.sortedBy { it.start }.forEach { segment ->
                    val start = x(segment.start.coerceAtLeast(firstDate))
                    val end = x(segment.end.coerceAtMost(lastDate))
                    drawRect(
                        colors.acc.copy(alpha = 0.85f),
                        Offset(start.coerceAtLeast(left), top),
                        Size((end - start).coerceAtLeast(10.dp.toPx()), bottom - top),
                    )
                }
            }
        }
        grouped.forEach { (_, rowSegments) ->
            rowSegments.sortedBy { it.start }.forEach { segment ->
                MetaLines(listOf(stringResource(R.string.labs_med_segment_what, segment.displayName, segment.doseLabel), segmentRange(segment)))
            }
        }
    }
}

private fun DrawScope.drawMedicationMarkers(
    markers: List<MedicationTimelineMarker>,
    color: Color,
    left: Float,
    top: Float,
    bottom: Float,
    xFor: (LocalDate) -> Float,
) {
    markers.map { it.date }.distinct().forEach { day ->
        val x = xFor(day)
        drawLine(
            color,
            Offset(x.coerceIn(left, size.width), top),
            Offset(x.coerceIn(left, size.width), bottom),
            1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
        )
    }
}

@Composable
private fun TrendCanvas(
    series: LabTrendSeries,
    firstDate: LocalDate,
    lastDate: LocalDate,
    medicationMarkers: List<MedicationTimelineMarker>,
    flares: List<FlarePeriod>,
    onPoints: (List<LabResult>) -> Unit,
) {
    val colors = LocalHealthColors.current
    val textMeasurer = rememberTextMeasurer()
    val style = axisStyle(colors)
    val minDay = firstDate.toEpochDay().toDouble(); val span = (lastDate.toEpochDay() - firstDate.toEpochDay()).coerceAtLeast(1).toDouble()
    val values = series.points.flatMap { listOfNotNull(it.value, it.low, it.high) }
    val axis = LabAxis.nice(values)
    val tickTexts = remember(axis) {
        (0..4).map { java.math.BigDecimal.valueOf(axis.tick(it / 4.0)).round(java.math.MathContext(3)).stripTrailingZeros().toPlainString() }
    }
    val insets = rememberChartInsets(tickTexts, listOf(firstDate.format(axisDateFormat), lastDate.format(axisDateFormat)), style)
    val description = stringResource(
        R.string.labs_chart_desc, series.name, series.unit,
        series.points.joinToString { "${it.date}: ${LabNumbers.format(it.value)}" },
    )
    Canvas(Modifier.fillMaxWidth().height(215.dp).semantics { contentDescription = description }
        .pointerInput(series, firstDate, lastDate, insets) { detectTapGestures { tap ->
            val left = insets.left; val right = size.width - insets.right; val top = insets.top; val bottom = size.height - insets.bottom
            val distances = series.points.map { point ->
                val px = if (firstDate == lastDate) (left + right) / 2 else left + ((point.date.toEpochDay() - minDay) / span).toFloat() * (right - left)
                val py = bottom - axis.fraction(point.value) * (bottom - top)
                point to ((tap.x - px) * (tap.x - px) + (tap.y - py) * (tap.y - py))
            }
            val nearest = distances.minOfOrNull { it.second }
            if (nearest != null && nearest <= 24.dp.toPx() * 24.dp.toPx()) {
                onPoints(distances.filter { abs(it.second - nearest) < 1f }.map { it.first.result })
            }
        } }) {
        val left = insets.left; val right = size.width - insets.right; val top = insets.top; val bottom = size.height - insets.bottom
        fun x(date: LocalDate) = if (firstDate == lastDate) (left + right) / 2 else left + ((date.toEpochDay() - minDay) / span).toFloat() * (right - left)
        fun y(value: Double) = bottom - axis.fraction(value) * (bottom - top)
        flares.forEach { period ->
            val startX = x(period.start.coerceAtLeast(firstDate))
            val endX = x(period.end.coerceAtMost(lastDate))
            drawRect(colors.att.copy(alpha = 0.22f), Offset(startX.coerceAtLeast(left), top), Size((endX - startX).coerceAtLeast(8.dp.toPx()), bottom - top))
        }
        series.points.forEachIndexed { index, point ->
            val previous = series.points.getOrNull(index - 1)?.let { x(it.date) } ?: left
            val next = series.points.getOrNull(index + 1)?.let { x(it.date) } ?: right
            val start = if (index == 0) left else (previous + x(point.date)) / 2
            val end = if (index == series.points.lastIndex) right else (next + x(point.date)) / 2
            if (point.low != null && point.high != null) drawRect(colors.okBg, Offset(start, y(point.high)), Size((end - start).coerceAtLeast(1f), y(point.low) - y(point.high)))
            else (point.low ?: point.high)?.let { bound -> drawLine(colors.t3, Offset(x(point.date) - 7.dp.toPx(), y(bound)), Offset(x(point.date) + 7.dp.toPx(), y(bound)), 1.dp.toPx()) }
        }
        for (i in 0..4) {
            val value = axis.tick(i / 4.0)
            drawLine(colors.line, Offset(left, y(value)), Offset(right, y(value)), 1.dp.toPx())
            val label = textMeasurer.measure(tickTexts[i], style)
            drawText(label, topLeft = Offset((left - label.size.width - 6.dp.toPx()).coerceAtLeast(0f), y(value) - label.size.height / 2))
        }
        drawMedicationMarkers(medicationMarkers, colors.t3, left, top, bottom) { day -> x(day) }
        val path = Path()
        series.points.forEachIndexed { index, point -> if (index == 0) path.moveTo(x(point.date), y(point.value)) else path.lineTo(x(point.date), y(point.value)) }
        drawPath(path, colors.acc, style = Stroke(2.dp.toPx()))
        series.points.forEach { point -> drawCircle(colors.s1, 5.dp.toPx(), Offset(x(point.date), y(point.value))); drawCircle(colors.acc, 3.5.dp.toPx(), Offset(x(point.date), y(point.value))) }
        drawAxisDates(textMeasurer, style, listOf(firstDate, lastDate), { x(it) }, bottom)
    }
}
