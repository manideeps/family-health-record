package com.familyhealth.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.testTag
import com.familyhealth.app.domain.logic.SparklineDayState
import com.familyhealth.app.ui.design.LocalHealthColors

internal val CardShape = RoundedCornerShape(16.dp)
internal val FieldShape = RoundedCornerShape(12.dp)

/**
 * Legacy card restyled to the v3 card (DESIGN-V3 slice 1): `s1`, radius 16, no border. A border is drawn
 * only when a caller passes one for a state (e.g. low stock), and [emphasis] marks the item due now.
 */
@Composable
internal fun ClinicalCard(
    modifier: Modifier = Modifier,
    border: Color = Color.Unspecified,
    emphasis: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val stroke = when {
        emphasis -> BorderStroke(2.dp, FamilyHealthColors.Accent)
        border != Color.Unspecified -> BorderStroke(2.dp, border)
        else -> null
    }
    Card(
    modifier = modifier.fillMaxWidth(),
    shape = CardShape,
    border = stroke,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) }
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) = Text(
    text = text.uppercase(), modifier = modifier.padding(top = 6.dp),
    color = FamilyHealthColors.Section, fontSize = scaledSp(12f),
    fontWeight = FontWeight.SemiBold, letterSpacing = scaledSp(0.7f),
)

@Composable
internal fun Heading(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier, color = MaterialTheme.colorScheme.onBackground,
    fontSize = scaledSp(26f), lineHeight = scaledSp(30f), letterSpacing = scaledSp(-0.5f), fontWeight = FontWeight.Bold,
)

@Composable
internal fun TitleSmall(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier, color = MaterialTheme.colorScheme.onSurface,
    fontSize = scaledSp(20f), lineHeight = scaledSp(24f), letterSpacing = scaledSp(-0.2f), fontWeight = FontWeight.Bold,
)

@Composable
internal fun ItemTitle(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier, color = MaterialTheme.colorScheme.onSurface,
    fontSize = scaledSp(16f), lineHeight = scaledSp(20f), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
)

@Composable
internal fun Meta(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant,
    fontSize = scaledSp(13f), lineHeight = scaledSp(18f), maxLines = 3, overflow = TextOverflow.Ellipsis,
)

@Composable
internal fun Muted(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier, color = FamilyHealthColors.Ink3, fontSize = scaledSp(12f), lineHeight = scaledSp(16f),
)

enum class Tone { Accent, Warning, Danger, Success, Neutral, Outline }

/** Legacy chip restyled as a v3 state badge: state colour on its tint; neutral tones stay tonal grey. */
@Composable
internal fun StatusChip(text: String, tone: Tone = Tone.Neutral, modifier: Modifier = Modifier) {
    val (container, content) = when (tone) {
        Tone.Danger -> FamilyHealthColors.DangerSoft to FamilyHealthColors.Danger
        Tone.Warning -> FamilyHealthColors.WarningSoft to FamilyHealthColors.Warning
        Tone.Success -> FamilyHealthColors.SuccessSoft to FamilyHealthColors.Success
        Tone.Accent -> LocalHealthColors.current.infoBg to LocalHealthColors.current.info
        Tone.Neutral, Tone.Outline -> FamilyHealthColors.ControlSoft to FamilyHealthColors.Ink2
    }
    Box(
        modifier = modifier.height(26.dp).clip(RoundedCornerShape(8.dp))
            .background(container)
            .padding(horizontal = 8.dp), contentAlignment = Alignment.Center,
    ) { Text(text, color = content, fontSize = scaledSp(13f), fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

@Composable
internal fun Avatar(name: String, modifier: Modifier = Modifier, color: Color = FamilyHealthColors.Accent) {
    val tokens = LocalHealthColors.current
    Box(modifier.size(36.dp).clip(CircleShape).background(tokens.personTint(color)), contentAlignment = Alignment.Center) {
        Text(name.trim().firstOrNull()?.uppercase() ?: "?", color = tokens.onPerson, fontWeight = FontWeight.Bold, fontSize = scaledSp(14f))
    }
}

@Composable
internal fun PersonTabs(
    people: List<Pair<String, String>>,
    selectedId: String?,
    avatarColors: Map<String, Color> = emptyMap(),
    onSelect: (String) -> Unit,
) = Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    people.forEach { (id, name) ->
        FilterChip(modifier = Modifier.height(36.dp), shape = RoundedCornerShape(18.dp), selected = id == selectedId, onClick = { onSelect(id) }, label = { Text(name, fontWeight = FontWeight.SemiBold) },
            leadingIcon = { Avatar(name, Modifier.size(24.dp), avatarColors[id] ?: FamilyHealthColors.Ink3) },
            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FamilyHealthColors.Controls, selectedLabelColor = FamilyHealthColors.OnControls),
            border = FilterChipDefaults.filterChipBorder(enabled = true, selected = id == selectedId, borderColor = FamilyHealthColors.BorderStrong, selectedBorderColor = FamilyHealthColors.Controls))
    }
}

@Composable
internal fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) = Button(
    onClick, modifier.height(44.dp), enabled = enabled, shape = RoundedCornerShape(12.dp),
    colors = ButtonDefaults.buttonColors(
        containerColor = FamilyHealthColors.Controls, contentColor = FamilyHealthColors.OnControls,
        disabledContainerColor = FamilyHealthColors.ControlSoft, disabledContentColor = FamilyHealthColors.Ink2,
    ),
) { Text(text, fontWeight = FontWeight.SemiBold) }

@Composable
internal fun TonalButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Button(
    onClick, modifier.height(36.dp), shape = RoundedCornerShape(12.dp), contentPadding = ButtonDefaults.ContentPadding,
    colors = ButtonDefaults.buttonColors(containerColor = FamilyHealthColors.ControlSoft, contentColor = FamilyHealthColors.Ink),
) { Text(text, fontSize = scaledSp(13f), fontWeight = FontWeight.SemiBold) }

/** Kept for callers; restyled as the v3 secondary (tonal, no outline). */
@Composable
internal fun OutlineButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) = Button(
    onClick, modifier.height(36.dp), enabled = enabled, shape = RoundedCornerShape(12.dp), contentPadding = ButtonDefaults.ContentPadding,
    colors = ButtonDefaults.buttonColors(
        containerColor = FamilyHealthColors.ControlSoft, contentColor = FamilyHealthColors.Ink,
        disabledContainerColor = FamilyHealthColors.ControlSoft, disabledContentColor = FamilyHealthColors.Ink3,
    ),
) { Text(text, fontSize = scaledSp(13f), fontWeight = FontWeight.SemiBold) }

/** Amber is intentionally reserved for a bounded warning message, never a general status chip. */
@Composable
internal fun WarningBanner(message: String, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().clip(FieldShape).background(FamilyHealthColors.WarningSoft).padding(horizontal = 12.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = FamilyHealthColors.Warning, modifier = Modifier.size(20.dp))
    Text(message, color = FamilyHealthColors.Warning, fontSize = scaledSp(13f), lineHeight = scaledSp(18f), fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun DismissibleWarningBanner(message: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().clip(FieldShape).background(FamilyHealthColors.WarningSoft).padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = FamilyHealthColors.Warning, modifier = Modifier.size(20.dp))
    Text(message, color = FamilyHealthColors.Warning, fontSize = scaledSp(13f), lineHeight = scaledSp(18f), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
    IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
        Icon(Icons.Outlined.Close, contentDescription = "Dismiss", tint = FamilyHealthColors.Warning, modifier = Modifier.size(18.dp))
    }
}

@Composable
internal fun EmptyState(title: String, detail: String, action: String? = null, onAction: (() -> Unit)? = null) = ClinicalCard {
    TitleSmall(title)
    Meta(detail)
    if (action != null && onAction != null) TonalButton(action, onClick = onAction)
}

@Composable
internal fun ClickRow(title: String, detail: String, badge: Pair<String, Tone>? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) { ItemTitle(title); Meta(detail) }
    if (badge != null) { Spacer(Modifier.width(8.dp)); StatusChip(badge.first, badge.second) }
}

@Composable
internal fun AdherenceSparklineBar(
    days: List<com.familyhealth.app.domain.logic.SparklineDay>,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    Row(
        modifier.then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        days.forEach { day ->
            Spacer(
                Modifier.weight(1f).height(8.dp).background(
                    when (day.state) {
                        SparklineDayState.COMPLETE, SparklineDayState.LOGGED -> FamilyHealthColors.Controls
                        SparklineDayState.SKIPPED, SparklineDayState.PARTIAL -> FamilyHealthColors.ControlSoft
                        SparklineDayState.MISSED -> FamilyHealthColors.Range
                        SparklineDayState.NONE -> FamilyHealthColors.Grid
                    },
                    RoundedCornerShape(2.dp),
                ),
            )
        }
    }
}
