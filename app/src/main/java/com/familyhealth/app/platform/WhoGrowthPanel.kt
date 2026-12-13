package com.familyhealth.app.platform

import com.familyhealth.app.domain.logic.LabAxis
import android.content.res.Resources
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import com.familyhealth.app.R
import com.familyhealth.app.domain.growth.WhoGrowthMath
import com.familyhealth.app.domain.growth.WhoGrowthTable
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.LengthHeightPosture
import com.familyhealth.app.domain.model.Sex
import com.familyhealth.app.domain.model.Vital
import com.familyhealth.app.domain.model.VitalType
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.ChoiceChip
import com.familyhealth.app.ui.SheetErrorLine
import com.familyhealth.app.ui.label
import com.familyhealth.app.ui.number
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.ListRow
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PersonChips
import com.familyhealth.app.ui.design.PersonChoice
import com.familyhealth.app.ui.design.PersonColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.RowDivider
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToLong

private enum class GrowthChartKind(val labelRes: Int, val tag: String) {
    WEIGHT_AGE(R.string.growth_kind_weight, "weight_age"),
    LENGTH_AGE(R.string.growth_kind_length, "length_age"),
    HEAD_AGE(R.string.growth_kind_head, "head_age"),
    WEIGHT_FOR_LENGTH(R.string.growth_kind_wfl, "weight_for_length"),
    BMI(R.string.growth_kind_bmi, "bmi"),
}

// ---------- Pure helpers (no Compose) ----------

/** Which two chart curves a percentile falls between; a null side means it is beyond that curve. */
internal data class PercentileBand(val lower: Int?, val upper: Int?)

internal fun percentileBand(percentile: Double): PercentileBand {
    val curves = WhoGrowthTable.chartPercentiles.map { it.first }
    return PercentileBand(curves.lastOrNull { it <= percentile }, curves.firstOrNull { it > percentile })
}

internal enum class MeasurementError { NOT_A_NUMBER, NOT_POSITIVE, BAD_DATE, FUTURE, BEFORE_BIRTH }

internal sealed interface MeasurementCheck {
    data class Valid(val value: Double, val date: LocalDate) : MeasurementCheck
    data class Invalid(val error: MeasurementError) : MeasurementCheck
}

internal fun checkMeasurement(valueText: String, dateText: String, birth: LocalDate?, today: LocalDate): MeasurementCheck {
    val number = valueText.trim().replace(',', '.').toDoubleOrNull() ?: return MeasurementCheck.Invalid(MeasurementError.NOT_A_NUMBER)
    if (!(number > 0 && number.isFinite())) return MeasurementCheck.Invalid(MeasurementError.NOT_POSITIVE)
    val measured = runCatching { LocalDate.parse(dateText.trim()) }.getOrNull() ?: return MeasurementCheck.Invalid(MeasurementError.BAD_DATE)
    if (measured.isAfter(today)) return MeasurementCheck.Invalid(MeasurementError.FUTURE)
    if (birth != null && measured.isBefore(birth)) return MeasurementCheck.Invalid(MeasurementError.BEFORE_BIRTH)
    return MeasurementCheck.Valid(number, measured)
}

private fun Resources.percentileName(curve: Int): String = getString(
    when (curve) {
        3 -> R.string.growth_pct_3
        15 -> R.string.growth_pct_15
        50 -> R.string.growth_pct_50
        85 -> R.string.growth_pct_85
        else -> R.string.growth_pct_97
    },
)

private fun Resources.bandText(percentile: Double): String {
    val band = percentileBand(percentile)
    return when {
        band.lower == null -> getString(R.string.growth_band_below, percentileName(band.upper ?: 3))
        band.upper == null -> getString(R.string.growth_band_above, percentileName(band.lower))
        else -> getString(R.string.growth_band_between, percentileName(band.lower), percentileName(band.upper))
    }
}

/** "9 days", "5 months", "2 years", "2 years 3 months". */
private fun Resources.ageText(ageDays: Double): String {
    val days = ageDays.roundToLong().coerceAtLeast(0).toInt()
    if (days < 31) return getQuantityString(R.plurals.growth_age_days, days, days)
    val months = (days / 30.4375).toInt()
    val years = months / 12
    val rest = months % 12
    return when {
        years == 0 -> getQuantityString(R.plurals.growth_age_months, months, months)
        rest == 0 -> getQuantityString(R.plurals.growth_age_years, years, years)
        else -> getString(
            R.string.growth_age_combo,
            getQuantityString(R.plurals.growth_age_years, years, years),
            getQuantityString(R.plurals.growth_age_months, rest, rest),
        )
    }
}

// ---------- Panel ----------

/**
 * Growth content (DESIGN-V3 slice 6): person chips, a wrapping chart picker, the WHO chart card with a spoken
 * summary, one primary "Add measurement" action and the recent measurements. Nothing scrolls sideways (VIS-12).
 */
@Composable
fun WhoGrowthPanel(state: HealthState, repository: HealthRepository, scopedPersonId: String? = null, onSelectPerson: (String) -> Unit = {}) {
    val context = LocalContext.current
    val resources = context.resources
    val colors = LocalHealthColors.current
    var chartKind by rememberSaveable { mutableStateOf(GrowthChartKind.WEIGHT_AGE) }
    var personId by rememberSaveable(scopedPersonId) { mutableStateOf(scopedPersonId ?: state.people.firstOrNull { it.isChildOverride == true }?.id) }
    val person = state.people.firstOrNull { it.id == personId }
    val sex = when (person?.sex) { Sex.FEMALE -> "girls"; Sex.MALE -> "boys"; else -> null }
    val birth = runCatching { LocalDate.parse(person?.dateOfBirth) }.getOrNull()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now()
    val personVitals = state.recentVitals.filter { it.personId == personId }
    val ageDaysToday = if (birth != null) ChronoUnit.DAYS.between(birth, today) else 0L
    val resolvedPosture = person?.let { WhoGrowthMath.resolvedPosture(it.lengthHeightPosture, ageDaysToday) } ?: LengthHeightPosture.LENGTH
    val tableAsset = when (chartKind) {
        GrowthChartKind.WEIGHT_AGE -> "wfa"
        GrowthChartKind.LENGTH_AGE -> "lhfa"
        GrowthChartKind.HEAD_AGE -> "hcfa"
        GrowthChartKind.WEIGHT_FOR_LENGTH -> WhoGrowthMath.weightForLengthTablePrefix(resolvedPosture)
        GrowthChartKind.BMI -> "bfa"
    }
    val table by produceState<WhoGrowthTable?>(null, tableAsset, sex) {
        value = null
        if (sex != null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    context.assets.open("who/$tableAsset-$sex.csv").bufferedReader().use {
                        WhoGrowthTable.parse(it.lineSequence())
                    }
                }.getOrNull()
            }
        }
    }
    var adding by rememberSaveable { mutableStateOf(false) }
    var addTypeName by rememberSaveable { mutableStateOf(VitalType.WEIGHT.name) }
    val agePoints = if (birth != null) {
        val vitalType = when (chartKind) {
            GrowthChartKind.WEIGHT_AGE -> VitalType.WEIGHT
            GrowthChartKind.LENGTH_AGE -> VitalType.HEIGHT
            GrowthChartKind.HEAD_AGE -> VitalType.HEAD_CIRC
            GrowthChartKind.BMI -> null
            GrowthChartKind.WEIGHT_FOR_LENGTH -> null
        }
        if (vitalType != null) {
            personVitals.filter { it.type == vitalType }.sortedBy { it.at }.map { vital ->
                ChronoUnit.DAYS.between(birth, Instant.ofEpochMilli(vital.at).atZone(zone).toLocalDate()).toDouble() to vital.value1
            }
        } else emptyList()
    } else emptyList()
    val wflPoints = remember(personVitals, chartKind) {
        if (chartKind == GrowthChartKind.WEIGHT_FOR_LENGTH) {
            WhoGrowthMath.pairSameDayWeightLength(personVitals, zone).map { it.lengthCm to it.weightKg }
        } else emptyList()
    }
    val bmiPoints = remember(personVitals, birth, chartKind) {
        if (birth != null && chartKind == GrowthChartKind.BMI) {
            WhoGrowthMath.bmiSeries(personVitals, birth, zone).map { it.ageDays to it.bmi }
        } else emptyList()
    }
    val personColors = PersonColors.forPeople(state.people)

    Column(Modifier.testTag("growth_panel"), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        if (state.people.isEmpty()) {
            EmptyState(Icons.Outlined.ShowChart, stringResource(R.string.growth_no_person))
            return@Column
        }
        PersonChips(
            people = state.people.map { PersonChoice(it.id, it.name, personColors[it.id] ?: colors.acc) },
            selectedId = personId,
            onSelect = { picked -> personId = picked; onSelectPerson(picked) },
        )
        BadgeRow {
            GrowthChartKind.entries.forEach { kind ->
                ChoiceChip(
                    stringResource(kind.labelRes), chartKind == kind, { chartKind = kind },
                    Modifier.testTag("growth_kind_${kind.tag}"),
                )
            }
        }
        val reference = table
        if (reference != null && birth != null && sex != null) {
            val latestPair = when (chartKind) {
                GrowthChartKind.WEIGHT_FOR_LENGTH -> wflPoints.lastOrNull()
                GrowthChartKind.BMI -> bmiPoints.lastOrNull()
                else -> agePoints.lastOrNull()
            }
            val percentile = latestPair?.let { (x, y) -> reference.at(x)?.percentile(y) }
            val isHeight = resolvedPosture == LengthHeightPosture.HEIGHT
            val chartName = stringResource(
                when (chartKind) {
                    GrowthChartKind.WEIGHT_AGE -> R.string.growth_chart_weight
                    GrowthChartKind.LENGTH_AGE -> if (isHeight) R.string.growth_chart_height else R.string.growth_chart_length
                    GrowthChartKind.HEAD_AGE -> R.string.growth_chart_head
                    GrowthChartKind.WEIGHT_FOR_LENGTH -> if (isHeight) R.string.growth_chart_wfh else R.string.growth_chart_wfl
                    GrowthChartKind.BMI -> R.string.growth_chart_bmi
                },
            )
            val latestLabel = latestPair?.let { (x, y) ->
                when (chartKind) {
                    GrowthChartKind.WEIGHT_AGE -> resources.getString(R.string.growth_latest_weight, number(y))
                    GrowthChartKind.LENGTH_AGE -> resources.getString(
                        R.string.growth_latest_length, number(y),
                        resources.getString(if (isHeight) R.string.growth_word_height else R.string.growth_word_length),
                    )
                    GrowthChartKind.HEAD_AGE -> resources.getString(R.string.growth_latest_head, number(y))
                    GrowthChartKind.WEIGHT_FOR_LENGTH -> resources.getString(R.string.growth_latest_wfl, number(y), number(x))
                    GrowthChartKind.BMI -> resources.getString(R.string.growth_latest_bmi, String.format(Locale.US, "%.1f", y))
                }
            }
            val band = percentile?.let { resources.bandText(it) }
            val description = buildString {
                append(
                    when {
                        latestLabel == null -> resources.getString(R.string.growth_desc_empty, chartName)
                        chartKind == GrowthChartKind.WEIGHT_FOR_LENGTH ->
                            if (band != null) resources.getString(R.string.growth_desc_point, chartName, latestLabel, band)
                            else resources.getString(R.string.growth_desc_point_no_band, chartName, latestLabel)
                        else -> {
                            val age = resources.ageText(latestPair!!.first)
                            if (band != null) resources.getString(R.string.growth_desc_point_age, chartName, latestLabel, age, band)
                            else resources.getString(R.string.growth_desc_point_age_no_band, chartName, latestLabel, age)
                        }
                    },
                )
                append(' ')
                append(resources.getString(R.string.growth_desc_curves))
            }
            val curveNames = WhoGrowthTable.chartPercentiles.associate { (curve, _) -> curve to resources.percentileName(curve) }
            HealthCard {
                Text(
                    latestLabel ?: stringResource(R.string.growth_card_default),
                    Modifier.testTag("growth_latest"), style = HealthType.cardTitle.scaled(), color = colors.t1,
                )
                if (percentile != null) {
                    Text(
                        stringResource(R.string.growth_percentile_line, String.format(Locale.US, "%.1f", percentile), band.orEmpty()),
                        Modifier.testTag("growth_percentile"), style = HealthType.body.scaled(), color = colors.t1,
                    )
                }
                when (chartKind) {
                    GrowthChartKind.WEIGHT_FOR_LENGTH -> WflCanvas(reference, wflPoints, description, curveNames)
                    else -> {
                        val unit = when (chartKind) {
                            GrowthChartKind.WEIGHT_AGE -> "kg"
                            GrowthChartKind.BMI -> "BMI"
                            else -> "cm"
                        }
                        GrowthCanvas(reference, if (chartKind == GrowthChartKind.BMI) bmiPoints else agePoints, unit, description, curveNames)
                    }
                }
                Text(stringResource(R.string.growth_legend), style = HealthType.meta.scaled(), color = colors.t2)
                Text(stringResource(R.string.growth_disclaimer), style = HealthType.meta.scaled(), color = colors.t2)
            }
        } else if (birth == null || sex == null) {
            HealthCard { Text(stringResource(R.string.growth_need_profile), style = HealthType.body.scaled(), color = colors.t2) }
        } else {
            HealthCard { Text(stringResource(R.string.growth_loading), style = HealthType.body.scaled(), color = colors.t2) }
        }
        when (chartKind) {
            GrowthChartKind.LENGTH_AGE -> Text(
                stringResource(
                    R.string.growth_posture_note,
                    stringResource(if (resolvedPosture == LengthHeightPosture.HEIGHT) R.string.growth_posture_standing else R.string.growth_posture_recumbent),
                    stringResource(
                        when (person?.lengthHeightPosture) {
                            LengthHeightPosture.LENGTH -> R.string.growth_posture_manual_length
                            LengthHeightPosture.HEIGHT -> R.string.growth_posture_manual_height
                            else -> R.string.growth_posture_auto
                        },
                    ),
                ),
                style = HealthType.meta.scaled(), color = colors.t2,
            )
            GrowthChartKind.WEIGHT_FOR_LENGTH, GrowthChartKind.BMI ->
                Text(stringResource(R.string.growth_pair_note), style = HealthType.meta.scaled(), color = colors.t2)
            else -> Unit
        }
        PrimaryButton(
            stringResource(R.string.growth_add),
            {
                addTypeName = when (chartKind) {
                    GrowthChartKind.LENGTH_AGE -> VitalType.HEIGHT
                    GrowthChartKind.HEAD_AGE -> VitalType.HEAD_CIRC
                    else -> VitalType.WEIGHT
                }.name
                adding = true
            },
            Modifier.fillMaxWidth().testTag("growth_add"),
            enabled = person != null,
        )
        SectionHeader(stringResource(R.string.growth_recent_header))
        if (personVitals.isEmpty()) {
            Text(stringResource(R.string.growth_recent_empty), style = HealthType.body.scaled(), color = colors.t2)
        } else {
            HealthCard(contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
                val recent = personVitals.sortedByDescending { it.at }.take(12)
                recent.forEachIndexed { index, vital ->
                    if (index > 0) RowDivider()
                    ListRow(
                        title = "${Formatters.amount(vital.value1)} ${vital.unit}",
                        metaLines = listOf(
                            Formatters.day(Instant.ofEpochMilli(vital.at).atZone(zone).toLocalDate(), today),
                            when (vital.type) {
                                VitalType.WEIGHT -> stringResource(R.string.growth_type_weight)
                                VitalType.HEIGHT -> stringResource(R.string.growth_type_height)
                                VitalType.HEAD_CIRC -> stringResource(R.string.growth_type_head)
                                else -> vital.type.label()
                            },
                        ),
                    )
                }
            }
        }
    }
    if (adding && person != null) {
        AddMeasurementSheet(
            personId = person.id,
            birth = birth,
            initialType = runCatching { VitalType.valueOf(addTypeName) }.getOrDefault(VitalType.WEIGHT),
            repository = repository,
            onDismiss = { adding = false },
            onSaved = { adding = false },
        )
    }
}

// ---------- Add measurement ----------

/** Save one weight, length/height or head reading. Fields are saveable; the save runs once and the sheet stays open on failure. */
@Composable
internal fun AddMeasurementSheet(
    personId: String,
    birth: LocalDate?,
    initialType: VitalType,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val colors = LocalHealthColors.current
    val zone = ZoneId.systemDefault()
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable(personId) { mutableStateOf<String?>(null) }
    var typeName by rememberSaveable(personId) { mutableStateOf(initialType.name) }
    var value by rememberSaveable(personId) { mutableStateOf("") }
    var date by rememberSaveable(personId) { mutableStateOf(LocalDate.now().toString()) }
    val type = runCatching { VitalType.valueOf(typeName) }.getOrDefault(VitalType.WEIGHT)
    val messages = mapOf(
        MeasurementError.NOT_A_NUMBER to stringResource(R.string.growth_error_number),
        MeasurementError.NOT_POSITIVE to stringResource(R.string.growth_error_positive),
        MeasurementError.BAD_DATE to stringResource(R.string.growth_error_date),
        MeasurementError.FUTURE to stringResource(R.string.growth_error_future),
        MeasurementError.BEFORE_BIRTH to stringResource(R.string.growth_error_before_birth),
    )
    val failureText = stringResource(R.string.growth_add_failed)

    FormSheet(stringResource(R.string.growth_add), onDismiss, dismissible = !busy) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            Text(stringResource(R.string.growth_add_type), style = HealthType.rowTitle.scaled(), color = colors.t1)
            BadgeRow {
                listOf(
                    VitalType.WEIGHT to R.string.growth_type_weight,
                    VitalType.HEIGHT to R.string.growth_type_height,
                    VitalType.HEAD_CIRC to R.string.growth_type_head,
                ).forEach { (option, labelRes) ->
                    ChoiceChip(
                        stringResource(labelRes), type == option, { typeName = option.name; error = null },
                        Modifier.testTag("growth_add_type_${option.name.lowercase()}"),
                    )
                }
            }
            OutlinedTextField(
                value, { value = it; error = null },
                Modifier.fillMaxWidth().testTag("growth_add_value"),
                label = {
                    Text(
                        stringResource(
                            when (type) {
                                VitalType.WEIGHT -> R.string.growth_field_weight
                                VitalType.HEAD_CIRC -> R.string.growth_field_head
                                else -> R.string.growth_field_height
                            },
                        ),
                    )
                },
                singleLine = true,
            )
            OutlinedTextField(
                date, { date = it; error = null },
                Modifier.fillMaxWidth().testTag("growth_add_date"),
                label = { Text(stringResource(R.string.growth_field_date)) },
                singleLine = true,
            )
        }
        error?.let { SheetErrorLine(it, Modifier.testTag("growth_add_error")) }
        PrimaryButton(
            stringResource(if (busy) R.string.growth_add_saving else R.string.growth_add_save),
            {
                if (!busy) {
                    when (val check = checkMeasurement(value, date, birth, LocalDate.now())) {
                        is MeasurementCheck.Invalid -> error = messages.getValue(check.error)
                        is MeasurementCheck.Valid -> {
                            busy = true
                            error = null
                            val now = System.currentTimeMillis()
                            val vital = Vital(
                                UUID.randomUUID().toString(),
                                personId,
                                check.date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
                                type,
                                check.value,
                                unit = if (type == VitalType.WEIGHT) "kg" else "cm",
                                audit = AuditStamp(now, now, "manual", "This phone"),
                            )
                            scope.launch {
                                try {
                                    repository.upsertVital(vital)
                                    onSaved()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    error = failure.message ?: failureText
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }
                }
            },
            Modifier.fillMaxWidth().testTag("growth_add_save"),
            enabled = !busy && value.isNotBlank(),
            disabledReason = if (busy) null else stringResource(R.string.growth_add_need),
        )
        TextAction(stringResource(R.string.growth_add_cancel), onDismiss, Modifier.fillMaxWidth().testTag("growth_add_cancel"), enabled = !busy)
    }
}

// ---------- Charts ----------

@Composable
private fun rememberChartTypeface(): android.graphics.Typeface {
    val context = LocalContext.current
    return remember(context) { android.graphics.Typeface.create(ResourcesCompat.getFont(context, R.font.ibm_plex_sans), 500, false) }
}

/** Percentile curves for age (days on x) with the measured points; colours are kit tokens and axis text is `HealthType.axis`. */
@Composable
private fun GrowthCanvas(
    table: WhoGrowthTable,
    measurements: List<Pair<Double, Double>>,
    unit: String,
    description: String,
    curveNames: Map<Int, String>,
) {
    val resources = LocalContext.current.resources
    val colors = LocalHealthColors.current
    val chartTypeface = rememberChartTypeface()
    val axisSize = HealthType.axis.scaled().fontSize
    val maxDays = maxOf(730.0, (measurements.maxOfOrNull { it.first } ?: 0.0) + 90.0).coerceAtMost(1826.0)
    val samples = table.points.filter { it.x <= maxDays && it.x.toInt() % 30 == 0 }
    val rawLow = minOf(samples.minOf { it.valueAtZ(-1.880793608) }, measurements.minOfOrNull { it.second } ?: Double.MAX_VALUE)
    val rawHigh = maxOf(samples.maxOf { it.valueAtZ(1.880793608) }, measurements.maxOfOrNull { it.second } ?: 0.0)
    // Round axis ends so the five ticks are whole steps (shared with the lab trend axis).
    val axisRange = LabAxis.nice(listOf(rawLow, rawHigh))
    val low = axisRange.tick(0.0)
    val high = axisRange.tick(1.0)
    Canvas(
        Modifier.fillMaxWidth().height(240.dp).testTag("growth_chart")
            .semantics { contentDescription = description; role = Role.Image },
    ) {
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.t2.toArgb(); textSize = axisSize.toPx(); typeface = chartTypeface; fontVariationSettings = "'wght' 500" }
        val valuePaint = Paint(axisPaint).apply { color = colors.t1.toArgb() }
        val ticks = (0..4).map { low + (high - low) * it / 4 }
        val tickLabels = ticks.map { java.math.BigDecimal.valueOf(it).round(java.math.MathContext(3)).stripTrailingZeros().toPlainString() }
        val left = (tickLabels.maxOf { axisPaint.measureText(it) } + 8.dp.toPx())
        val right = size.width - (axisPaint.measureText(curveNames.getValue(97)) + 8.dp.toPx())
        val bottom = size.height - (axisSize.toPx() + 10.dp.toPx())
        val top = 10.dp.toPx()
        fun x(day: Double) = left + (day / maxDays * (right - left)).toFloat()
        fun y(value: Double) = bottom - ((value - low) / (high - low) * (bottom - top)).toFloat()
        ticks.forEachIndexed { i, v ->
            drawLine(colors.line, Offset(left, y(v)), Offset(right, y(v)))
            drawContext.canvas.nativeCanvas.drawText(tickLabels[i], 0f, y(v) - 2.dp.toPx(), axisPaint)
        }
        for ((percentile, z) in WhoGrowthTable.chartPercentiles) {
            val path = Path()
            samples.forEachIndexed { index, row -> if (index == 0) path.moveTo(x(row.x), y(row.valueAtZ(z))) else path.lineTo(x(row.x), y(row.valueAtZ(z))) }
            drawPath(path, if (percentile == 50) colors.t2 else colors.field, style = Stroke(if (percentile == 50) 1.6.dp.toPx() else 1.1.dp.toPx()))
            samples.lastOrNull()?.let { row -> drawContext.canvas.nativeCanvas.drawText(curveNames.getValue(percentile), right + 4.dp.toPx(), y(row.valueAtZ(z)) + axisSize.toPx() / 3, axisPaint) }
        }
        val visible = measurements.filter { it.first in 0.0..maxDays }
        val path = Path()
        visible.forEachIndexed { index, (day, value) -> if (index == 0) path.moveTo(x(day), y(value)) else path.lineTo(x(day), y(value)) }
        drawPath(path, colors.acc, style = Stroke(2.dp.toPx()))
        visible.forEach { (day, value) ->
            drawCircle(colors.s1, 5.5.dp.toPx(), Offset(x(day), y(value)))
            drawCircle(colors.acc, 4.5.dp.toPx(), Offset(x(day), y(value)))
        }
        visible.lastOrNull()?.let { (day, value) ->
            val label = "${number(value)} $unit"
            val labelX = (x(day) - valuePaint.measureText(label) / 2).coerceIn(left, (right - valuePaint.measureText(label)).coerceAtLeast(left))
            drawContext.canvas.nativeCanvas.drawText(label, labelX, (y(value) - 12.dp.toPx()).coerceAtLeast(top + axisSize.toPx()), valuePaint)
            drawCircle(colors.acc.copy(alpha = 0.4f), 8.dp.toPx(), Offset(x(day), y(value)), style = Stroke(1.dp.toPx()))
        }
        for (i in 0..4) {
            val months = kotlin.math.round(maxDays * i / 4 / 30.4375).toInt()
            val label = resources.getString(R.string.growth_axis_months, months)
            val labelX = (x(maxDays * i / 4) - axisPaint.measureText(label) / 2).coerceIn(0f, size.width - axisPaint.measureText(label))
            drawContext.canvas.nativeCanvas.drawText(label, labelX, size.height - 2.dp.toPx(), axisPaint)
        }
    }
}

/** Weight-for-length curves (cm on x) with the measured same-day pairs. */
@Composable
private fun WflCanvas(
    table: WhoGrowthTable,
    measurements: List<Pair<Double, Double>>,
    description: String,
    curveNames: Map<Int, String>,
) {
    val resources = LocalContext.current.resources
    val colors = LocalHealthColors.current
    val chartTypeface = rememberChartTypeface()
    val axisSize = HealthType.axis.scaled().fontSize
    val maxLength = maxOf(110.0, (measurements.maxOfOrNull { it.first } ?: 0.0) + 5.0).coerceAtMost(125.0)
    val minLength = minOf(45.0, measurements.minOfOrNull { it.first } ?: 45.0)
    val samples = table.points.filter { it.x in minLength..maxLength && (it.x * 10).toInt() % 50 == 0 }
    val rawLow = minOf(samples.minOf { it.valueAtZ(-1.880793608) }, measurements.minOfOrNull { it.second } ?: Double.MAX_VALUE)
    val rawHigh = maxOf(samples.maxOf { it.valueAtZ(1.880793608) }, measurements.maxOfOrNull { it.second } ?: 0.0)
    // Round axis ends so the five ticks are whole steps (shared with the lab trend axis).
    val axisRange = LabAxis.nice(listOf(rawLow, rawHigh))
    val low = axisRange.tick(0.0)
    val high = axisRange.tick(1.0)
    Canvas(
        Modifier.fillMaxWidth().height(240.dp).testTag("growth_chart")
            .semantics { contentDescription = description; role = Role.Image },
    ) {
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.t2.toArgb(); textSize = axisSize.toPx(); typeface = chartTypeface; fontVariationSettings = "'wght' 500" }
        val valuePaint = Paint(axisPaint).apply { color = colors.t1.toArgb() }
        val ticks = (0..4).map { low + (high - low) * it / 4 }
        val tickLabels = ticks.map { java.math.BigDecimal.valueOf(it).round(java.math.MathContext(3)).stripTrailingZeros().toPlainString() }
        val left = (tickLabels.maxOf { axisPaint.measureText(it) } + 8.dp.toPx())
        val right = size.width - 12.dp.toPx()
        val bottom = size.height - (axisSize.toPx() + 10.dp.toPx())
        val top = 10.dp.toPx()
        fun x(length: Double) = left + ((length - minLength) / (maxLength - minLength) * (right - left)).toFloat()
        fun y(weight: Double) = bottom - ((weight - low) / (high - low) * (bottom - top)).toFloat()
        ticks.forEachIndexed { i, v ->
            drawLine(colors.line, Offset(left, y(v)), Offset(right, y(v)))
            drawContext.canvas.nativeCanvas.drawText(tickLabels[i], 0f, y(v) - 2.dp.toPx(), axisPaint)
        }
        for ((percentile, z) in WhoGrowthTable.chartPercentiles) {
            val path = Path()
            samples.forEachIndexed { index, row -> if (index == 0) path.moveTo(x(row.x), y(row.valueAtZ(z))) else path.lineTo(x(row.x), y(row.valueAtZ(z))) }
            drawPath(path, if (percentile == 50) colors.t2 else colors.field, style = Stroke(if (percentile == 50) 1.6.dp.toPx() else 1.1.dp.toPx()))
            // Name each curve above its last point so the 3rd..97th lines are told apart without colour.
            samples.lastOrNull()?.let { row ->
                val name = curveNames.getValue(percentile)
                drawContext.canvas.nativeCanvas.drawText(name, right - axisPaint.measureText(name), y(row.valueAtZ(z)) - 3.dp.toPx(), axisPaint)
            }
        }
        val visible = measurements.filter { it.first in minLength..maxLength }
        visible.forEach { (length, weight) ->
            drawCircle(colors.s1, 5.5.dp.toPx(), Offset(x(length), y(weight)))
            drawCircle(colors.acc, 4.5.dp.toPx(), Offset(x(length), y(weight)))
        }
        visible.lastOrNull()?.let { (length, weight) ->
            val label = "${number(weight)} kg"
            val labelX = (x(length) - valuePaint.measureText(label) / 2).coerceIn(left, (right - valuePaint.measureText(label)).coerceAtLeast(left))
            drawContext.canvas.nativeCanvas.drawText(label, labelX, (y(weight) - 12.dp.toPx()).coerceAtLeast(top + axisSize.toPx()), valuePaint)
        }
        for (i in 0..4) {
            val cm = minLength + (maxLength - minLength) * i / 4
            val label = resources.getString(R.string.growth_axis_cm, cm.toInt())
            val labelX = (x(cm) - axisPaint.measureText(label) / 2).coerceIn(0f, size.width - axisPaint.measureText(label))
            drawContext.canvas.nativeCanvas.drawText(label, labelX, size.height - 2.dp.toPx(), axisPaint)
        }
    }
}
