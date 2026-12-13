package com.familyhealth.app.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.AdherenceCellState
import com.familyhealth.app.domain.logic.AdherenceGridModel
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.ceil

private const val WEEKLY_ROW = 6
private val CELL_SHAPE = RoundedCornerShape(3.dp)
private val DAILY_CELL = 12.dp
private val WEEKLY_CELL = 14.dp

/**
 * Adherence cells (DESIGN-V3 R-11). A daily grid is week rows of 7 under an M T W T F S S header; a weekly
 * grid is one cell per week, wrapped to 6 per row so no row ever has more than 7 cells. Cells are small fixed
 * squares, so the grid keeps its natural width and the caller puts the count and [AdherenceLegend] beside it,
 * or below it when they do not fit. State is never colour alone: taken is filled, missed has a solid alert
 * edge, skipped a dashed edge, and "not scheduled" is an empty tonal cell. TalkBack reads [description]
 * instead of the cells.
 */
@Composable
fun AdherenceGridChart(model: AdherenceGridModel, description: String, modifier: Modifier = Modifier) {
    val weekly = model.layout == AdherenceGridModel.Layout.WEEKLY
    val colors = LocalHealthColors.current
    val locale = Locale.getDefault()
    val cell = if (weekly) WEEKLY_CELL else DAILY_CELL
    val axisStyle = HealthType.axis.scaled()
    val letters = remember(locale) { DayOfWeek.values().map { it.getDisplayName(TextStyle.NARROW, locale) } }
    // At large font scales a weekday letter can be wider than a cell. Every column grows to the widest letter
    // so the cells stay aligned under their headers.
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val column = if (weekly) cell else {
        // Round the float line width up to whole pixels so a letter cannot clip by a sub-pixel.
        val widest = letters.maxOf {
            val layout = measurer.measure(it, axisStyle, softWrap = false)
            ceil(maxOf(layout.getLineRight(0), layout.size.width.toFloat())).toInt()
        }
        maxOf(cell, with(density) { widest.toDp() })
    }
    Column(modifier.clearAndSetSemantics { contentDescription = description }, verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        if (!weekly) Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            letters.forEach { letter ->
                Box(Modifier.width(column), contentAlignment = Alignment.Center) {
                    Text(letter, style = axisStyle, color = colors.t3, softWrap = false)
                }
            }
        }
        model.cells.chunked(if (weekly) WEEKLY_ROW else 7).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                row.forEach { state ->
                    Box(Modifier.width(column), contentAlignment = Alignment.Center) { AdherenceCell(state, cell) }
                }
            }
        }
    }
}

/**
 * The key to the four cell states: a mini cell of the same style plus its label, in two columns, so colour is
 * never the only cue (P-4). The grid already carries a content description, so the key is hidden from TalkBack.
 */
@Composable
fun AdherenceLegend(modifier: Modifier = Modifier) {
    Row(modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            LegendEntry(AdherenceCellState.TAKEN, R.string.medicines_adherence_legend_taken)
            LegendEntry(AdherenceCellState.SKIPPED, R.string.medicines_adherence_legend_skipped)
        }
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            LegendEntry(AdherenceCellState.MISSED, R.string.medicines_adherence_legend_missed)
            LegendEntry(AdherenceCellState.NONE, R.string.medicines_adherence_legend_not_due)
        }
    }
}

@Composable
private fun LegendEntry(state: AdherenceCellState, label: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically) {
        AdherenceCell(state, DAILY_CELL)
        Text(stringResource(label), style = HealthType.axis.scaled(), color = LocalHealthColors.current.t2)
    }
}

@Composable
private fun AdherenceCell(state: AdherenceCellState, side: Dp) {
    val colors = LocalHealthColors.current
    val modifier = Modifier.size(side)
    when (state) {
        AdherenceCellState.TAKEN -> Box(modifier.clip(CELL_SHAPE).background(colors.acc))
        AdherenceCellState.MISSED -> Box(modifier.clip(CELL_SHAPE).background(colors.critBg).border(1.5.dp, colors.crit, CELL_SHAPE))
        AdherenceCellState.SKIPPED -> Box(
            modifier.clip(CELL_SHAPE).background(colors.s2).drawBehind {
                val stroke = 1.5.dp.toPx()
                drawRoundRect(
                    color = colors.t3, topLeft = Offset(stroke / 2, stroke / 2), size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                    style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))),
                )
            },
        )
        AdherenceCellState.NONE -> Box(modifier.clip(CELL_SHAPE).background(colors.s2))
    }
}
