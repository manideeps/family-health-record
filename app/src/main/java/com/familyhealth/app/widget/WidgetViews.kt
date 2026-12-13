package com.familyhealth.app.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.unit.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.Text

/** A 48 dp button (VIS-06): filled `acc` for the one next action, tonal for anything else (VIS-04). */
@Composable
internal fun WidgetButton(
    text: String,
    onClick: Action,
    description: String,
    filled: Boolean,
    modifier: GlanceModifier = GlanceModifier,
) {
    Box(
        modifier = modifier
            .height(WidgetTheme.tapTarget)
            .cornerRadius(WidgetTheme.controlRadius)
            .background(if (filled) WidgetTheme.accent else WidgetTheme.tonal)
            .padding(horizontal = 16.dp)
            .semantics { contentDescription = description }
            .clickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = if (filled) WidgetTheme.buttonStyle else WidgetTheme.tonalButtonStyle, maxLines = 1)
    }
}

/** A small tinted icon; always paired with words by its caller (P-4), so it carries no description of its own. */
@Composable
internal fun WidgetIcon(resId: Int, tint: ColorProvider, size: Dp = WidgetTheme.iconSize) {
    Image(
        provider = ImageProvider(resId),
        contentDescription = null,
        modifier = GlanceModifier.size(size),
        colorFilter = ColorFilter.tint(tint),
    )
}

/** Icon + words in a state colour, e.g. a warning triangle and "Overdue". */
@Composable
internal fun WidgetStateLine(iconRes: Int, text: String, color: ColorProvider) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        WidgetIcon(iconRes, color)
        Spacer(GlanceModifier.width(WidgetTheme.gapSmall))
        Text(text, style = WidgetTheme.stateStyle(color))
    }
}

/** The sample-data marker, in words, on `warnBg`. */
@Composable
internal fun WidgetDemoBadge(label: String) {
    Box(
        modifier = GlanceModifier
            .cornerRadius(WidgetTheme.badgeRadius)
            .background(WidgetTheme.warnBg)
            .padding(horizontal = WidgetTheme.gap, vertical = WidgetTheme.gapSmall),
    ) {
        Text(label, style = WidgetTheme.demoStyle)
    }
}
