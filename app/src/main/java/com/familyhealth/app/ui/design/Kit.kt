package com.familyhealth.app.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.SecureFlagPolicy
import kotlin.math.roundToInt

/** The v3 component kit (DESIGN-V3 §5). Screens use these instead of hand-rolling styles. */

private val colors: HealthColors
    @Composable get() = LocalHealthColors.current

// ---------- Text roles ----------

@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.semantics { heading() }, style = HealthType.screenTitle.scaled(), color = colors.t1,
)

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) = Text(
    text.uppercase(), modifier.padding(top = Space.xxl, bottom = Space.s).semantics { heading() },
    style = HealthType.label.scaled(), color = colors.t3,
)

// ---------- People ----------

/** Decorative avatar: always shown next to the person's name (P-3), so it is hidden from TalkBack. */
@Composable
fun PersonAvatar(name: String, color: Color, modifier: Modifier = Modifier, size: Dp = Sizes.avatar) = Box(
    modifier.size(size).clip(CircleShape).background(colors.personTint(color)).clearAndSetSemantics { },
    contentAlignment = Alignment.Center,
) {
    Text(
        name.trim().firstOrNull()?.uppercase() ?: "?",
        color = colors.onPerson,
        style = HealthType.label.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.sp, fontSize = (12 * size.value / Sizes.avatar.value).sp),
    )
}

@Composable
fun PersonName(name: String, color: Color, modifier: Modifier = Modifier) = Row(
    modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
) {
    PersonAvatar(name, color)
    Text(name, style = HealthType.rowTitle.scaled(), color = colors.t2)
}

/** Top-bar scope switcher: "Everyone" with stacked avatars, or one person. */
@Composable
fun PersonSwitcher(label: String, people: List<Pair<String, Color>>, onClick: () -> Unit, modifier: Modifier = Modifier) = Row(
    modifier.heightIn(min = Sizes.barAction).clip(RoundedCornerShape(22.dp)).background(colors.s2)
        .clickable(role = Role.Button, onClickLabel = "Change person", onClick = onClick)
        .semantics(mergeDescendants = true) { contentDescription = "Showing $label. Change person" }
        .padding(start = Space.xs + 2.dp, end = Space.m),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
) {
    val stacked = people.take(3)
    Box(Modifier.width(Sizes.avatar + 20.dp * (stacked.size - 1).coerceAtLeast(0)).height(Sizes.avatar)) {
        stacked.forEachIndexed { index, (name, color) ->
            PersonAvatar(name, color, Modifier.offset(x = 20.dp * index).border(2.dp, colors.s2, CircleShape))
        }
    }
    Text(label, style = HealthType.rowTitle.scaled(), color = colors.t1)
    Icon(Icons.Outlined.ExpandMore, contentDescription = null, tint = colors.t1, modifier = Modifier.size(18.dp))
}

// ---------- Bars ----------

@Composable
fun TopBarAction(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier) = IconButton(
    onClick, modifier.size(Sizes.barAction).clip(CircleShape).background(colors.s2),
) { Icon(icon, contentDescription = contentDescription, tint = colors.t1, modifier = Modifier.size(22.dp)) }

/**
 * Top bar. Tab screens pass [leading] (usually [PersonSwitcher]); detail screens pass [title] and
 * [onBack]. [actions] holds at most two [TopBarAction]s; [marker] is the app-level preview marker.
 */
@Composable
fun HealthTopBar(
    modifier: Modifier = Modifier,
    title: String? = null,
    onBack: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    marker: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) = Column(modifier.fillMaxWidth()) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.s, vertical = Space.m),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        if (onBack != null) {
            IconButton(onBack, Modifier.size(Sizes.barAction)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = colors.t1)
            }
        } else Spacer(Modifier.width(Space.s))
        leading?.invoke()
        if (title != null) Text(
            title, Modifier.weight(1f).semantics { heading() }, style = HealthType.barTitle.scaled(), color = colors.t1,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        ) else Spacer(Modifier.weight(1f))
        actions()
        Spacer(Modifier.width(Space.s))
    }
    if (marker != null) Text(
        marker.uppercase(), Modifier.padding(start = Space.l, bottom = Space.xs).clip(RoundedCornerShape(Radius.badge))
            .background(colors.s2).padding(horizontal = Space.s, vertical = 2.dp),
        style = HealthType.label.scaled(), color = colors.t2,
    )
}

data class NavEntry(val label: String, val icon: ImageVector, val badgeCount: Int = 0, val testTag: String? = null)

@Composable
fun HealthBottomNav(entries: List<NavEntry>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) = Column(
    modifier.fillMaxWidth().background(colors.s1),
) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Space.s, vertical = Space.s)) {
        entries.forEachIndexed { index, entry ->
            val selected = index == selectedIndex
            val tint = if (selected) colors.acc else colors.t2
            Column(
                Modifier.weight(1f).heightIn(min = 56.dp)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(index) })
                    .then(if (entry.testTag != null) Modifier.testTag(entry.testTag) else Modifier)
                    .semantics(mergeDescendants = true) {
                        contentDescription = entry.label + if (entry.badgeCount > 0) ", ${entry.badgeCount} to review" else ""
                    },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                Box(
                    Modifier.width(56.dp).height(32.dp).clip(RoundedCornerShape(16.dp))
                        .background(if (selected) colors.accSoft else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(entry.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    if (entry.badgeCount > 0) Box(
                        Modifier.align(Alignment.TopEnd).padding(end = 10.dp).widthIn(min = 18.dp).height(18.dp)
                            .clip(CircleShape).background(colors.att),
                        contentAlignment = Alignment.Center,
                    ) { Text("${entry.badgeCount}", color = colors.s1, style = HealthType.axis.copy(fontWeight = FontWeight.Bold)) }
                }
                Text(
                    entry.label, color = tint,
                    style = HealthType.label.copy(letterSpacing = HealthType.badge.letterSpacing, fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold).scaled(),
                )
            }
        }
    }
}

// ---------- Surfaces and rows ----------

/** The one card: `s1`, radius 16, no border. [emphasis] adds a 2 dp state border only where a state requires it. */
@Composable
fun HealthCard(
    modifier: Modifier = Modifier,
    emphasis: StatusRole? = null,
    contentPadding: PaddingValues = PaddingValues(Space.l),
    content: @Composable ColumnScope.() -> Unit,
) = Column(
    modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(colors.s1)
        .then(if (emphasis != null) Modifier.border(2.dp, emphasis.content(colors), RoundedCornerShape(Radius.card)) else Modifier)
        .padding(contentPadding),
    verticalArrangement = Arrangement.spacedBy(Space.m),
    content = content,
)

/**
 * Facts stacked one per line, left-aligned (DESIGN-V3 VIS-12). Use instead of joining more than two
 * facts with " · ", which wraps mid-phrase on narrow screens and large text.
 */
@Composable
fun MetaLines(lines: List<String>, modifier: Modifier = Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
    lines.filter { it.isNotBlank() }.forEach { Text(it, style = HealthType.meta.scaled(), color = colors.t2) }
}

/** Badges and chips that wrap onto the next line, left-aligned, instead of overflowing sideways (VIS-12). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BadgeRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) = FlowRow(
    modifier, horizontalArrangement = Arrangement.spacedBy(Space.s), verticalArrangement = Arrangement.spacedBy(Space.s),
) { content() }

/**
 * The one list row. A chevron appears only when the row navigates; a row that picks a value (the person
 * switcher) passes `showChevron = false`. Pass one short [meta] line, or [metaLines] for several facts
 * stacked vertically.
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    meta: String? = null,
    metaLines: List<String> = emptyList(),
    leading: (@Composable () -> Unit)? = null,
    badge: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    showChevron: Boolean = onClick != null,
) = Row(
    modifier.fillMaxWidth().heightIn(min = Sizes.listRow)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .padding(vertical = Space.m),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
) {
    leading?.invoke()
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        Text(title, style = HealthType.rowTitle.scaled(), color = colors.t1)
        if (meta != null) Text(meta, style = HealthType.meta.scaled(), color = colors.t2)
        if (metaLines.isNotEmpty()) MetaLines(metaLines)
        badge?.invoke()
    }
    trailing?.invoke()
    if (onClick != null && showChevron) Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.t3, modifier = Modifier.size(20.dp))
}

/** Round icon well for [ListRow] leading content; [role] tints it with a state colour (e.g. the all-clear check). */
@Composable
fun IconWell(icon: ImageVector, modifier: Modifier = Modifier, role: StatusRole? = null, size: Dp = 40.dp) = Box(
    modifier.size(size).clip(CircleShape).background(role?.container(colors) ?: colors.s2), contentAlignment = Alignment.Center,
) { Icon(icon, contentDescription = null, tint = role?.content(colors) ?: colors.t1, modifier = Modifier.size(if (size > 40.dp) 24.dp else 20.dp)) }

@Composable
fun RowDivider(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(colors.line))

/**
 * Header line of a card: optional [leading] (a 28 dp [PersonAvatar]), the [text] in 13/18 semibold `t2`,
 * and [trailing] (a [StatusBadge] or a plain time) pushed to the end. When the trailing item does not fit
 * beside the text (large font scale, VIS-12) it drops to its own line under the text, right-aligned; the
 * text is never truncated.
 */
@Composable
fun RowHeader(
    text: String,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val density = LocalDensity.current
    val gap = with(density) { Space.s.roundToPx() }
    val lineGap = with(density) { Space.xs.roundToPx() }
    Layout(
        content = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                leading?.invoke()
                Text(text, Modifier.weight(1f, fill = false), style = HealthType.meta.copy(fontWeight = FontWeight.SemiBold).scaled(), color = colors.t2)
            }
            if (trailing != null) Box(contentAlignment = Alignment.CenterEnd) { trailing() }
        },
        modifier = modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val group = measurables[0]
        val trailingPlaceable = measurables.getOrNull(1)?.measure(Constraints(maxWidth = constraints.maxWidth))
        val natural = group.maxIntrinsicWidth(Constraints.Infinity)
        // Unbounded width (e.g. inside a horizontal scroller): there is nothing to wrap against, so take the natural
        // single-line width and keep everything on one line.
        val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth
        else (natural + (trailingPlaceable?.let { gap + it.width } ?: 0)).coerceAtLeast(constraints.minWidth)
        val sameLine = trailingPlaceable == null || natural + gap + trailingPlaceable.width <= maxWidth
        val groupPlaceable = group.measure(
            Constraints(maxWidth = if (trailingPlaceable != null && sameLine) maxWidth - gap - trailingPlaceable.width else maxWidth),
        )
        if (trailingPlaceable == null) {
            layout(maxWidth, groupPlaceable.height) { groupPlaceable.placeRelative(0, 0) }
        } else if (sameLine) {
            val height = maxOf(groupPlaceable.height, trailingPlaceable.height)
            layout(maxWidth, height) {
                groupPlaceable.placeRelative(0, (height - groupPlaceable.height) / 2)
                trailingPlaceable.placeRelative(maxWidth - trailingPlaceable.width, (height - trailingPlaceable.height) / 2)
            }
        } else {
            layout(maxWidth, groupPlaceable.height + lineGap + trailingPlaceable.height) {
                groupPlaceable.placeRelative(0, 0)
                trailingPlaceable.placeRelative(maxWidth - trailingPlaceable.width, groupPlaceable.height + lineGap)
            }
        }
    }
}

// ---------- Status ----------

fun StatusRole.defaultIcon(): ImageVector = when (this) {
    StatusRole.Critical -> Icons.Outlined.ErrorOutline
    StatusRole.Warn -> Icons.Outlined.WarningAmber
    StatusRole.Attention -> Icons.Outlined.Visibility
    StatusRole.Ok -> Icons.Outlined.CheckCircle
    StatusRole.Info -> Icons.Outlined.Info
}

/** State badge: colour + icon + words, announced as "<role>: <text>" (P-4). */
@Composable
fun StatusBadge(role: StatusRole, text: String, modifier: Modifier = Modifier, icon: ImageVector = role.defaultIcon()) = Row(
    modifier.heightIn(min = Sizes.badge).clip(RoundedCornerShape(Radius.badge)).background(role.container(colors))
        .clearAndSetSemantics { contentDescription = "${role.spoken}: $text" }
        .padding(horizontal = Space.s, vertical = 2.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs),
) {
    Icon(icon, contentDescription = null, tint = role.content(colors), modifier = Modifier.size(15.dp))
    Text(text, style = HealthType.badge.scaled(), color = role.content(colors))
}

/** High-alert medicine schedule, e.g. "Once a week · Mondays only" (DESIGN-V3 §6). */
@Composable
fun HighAlertBadge(text: String, modifier: Modifier = Modifier) = Row(
    modifier.heightIn(min = 30.dp).clip(RoundedCornerShape(Radius.badge)).background(colors.s2)
        .clearAndSetSemantics { contentDescription = "High-alert medicine: $text" }
        .padding(horizontal = 10.dp, vertical = Space.xs),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    Icon(Icons.Outlined.Report, contentDescription = null, tint = colors.t1, modifier = Modifier.size(16.dp))
    Text(text, style = HealthType.badge.copy(fontWeight = FontWeight.Bold).scaled(), color = colors.t1)
}

@Composable
fun SummaryTile(value: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, role: StatusRole? = null) = Column(
    modifier.clip(RoundedCornerShape(14.dp)).background(colors.s1)
        .clickable(role = Role.Button, onClick = onClick)
        .semantics(mergeDescendants = true) { contentDescription = "$value $label" + (role?.let { ", ${it.spoken}" } ?: "") }
        .heightIn(min = 76.dp).padding(Space.m),
    verticalArrangement = Arrangement.spacedBy(Space.xs),
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(value, style = HealthType.display.copy(fontSize = 26.sp, lineHeight = 30.sp).scaled(), color = role?.content(colors) ?: colors.t1)
        if (role != null) Icon(role.defaultIcon(), contentDescription = null, tint = role.content(colors), modifier = Modifier.size(18.dp))
    }
    Text(label, style = HealthType.meta.scaled(), color = colors.t2)
}

// ---------- Actions ----------

/**
 * The one filled action per region (VIS-04). When disabled with a [disabledReason], the reason is
 * shown above the button (VIS-05).
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    disabledReason: String? = null,
    icon: ImageVector? = null,
) = Column(
    // One merged node: a test tag or TalkBack sees the button, its disabled state and the reason together.
    modifier.semantics(mergeDescendants = true) { if (!enabled) disabled() },
    verticalArrangement = Arrangement.spacedBy(Space.s),
) {
    if (!enabled && disabledReason != null) Text(disabledReason, style = HealthType.meta.scaled(), color = colors.t2)
    Button(
        onClick, Modifier.fillMaxWidth().heightIn(min = Sizes.button), enabled = enabled, shape = RoundedCornerShape(Radius.control),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.acc, contentColor = colors.onAcc,
            disabledContainerColor = colors.s2, disabledContentColor = colors.t2,
        ),
    ) {
        if (icon != null) { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(Space.s)) }
        Text(text, style = HealthType.button.scaled())
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) = Button(
    onClick, modifier.heightIn(min = Sizes.button), enabled = enabled, shape = RoundedCornerShape(Radius.control),
    colors = ButtonDefaults.buttonColors(containerColor = colors.s2, contentColor = colors.t1, disabledContainerColor = colors.s2, disabledContentColor = colors.t3),
) { Text(text, style = HealthType.button.scaled()) }

@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) = TextButton(
    onClick, modifier.heightIn(min = Sizes.compactButton), enabled = enabled, shape = RoundedCornerShape(Radius.control),
) { Text(text, style = HealthType.button.scaled(), color = if (enabled) colors.acc else colors.t3) }

@Composable
fun DestructiveAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Outlined.Close,
    enabled: Boolean = true,
) = TextButton(
    onClick, modifier.heightIn(min = Sizes.button), enabled = enabled, shape = RoundedCornerShape(Radius.control),
) {
    val tint = if (enabled) colors.crit else colors.t3
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Text(text, style = HealthType.button.scaled(), color = tint)
}

/** Determinate progress: track `s2`, fill `acc`, announced as [description] (the setup checklist, R-3). */
@Composable
fun ProgressBar(fraction: Float, description: String, modifier: Modifier = Modifier) = Box(
    modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(colors.s2)
        .clearAndSetSemantics {
            contentDescription = description
            progressBarRangeInfo = ProgressBarRangeInfo(fraction.coerceIn(0f, 1f), 0f..1f)
        },
) { Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(8.dp).background(colors.acc)) }

/** Segmented control: track `s2`; the selected segment is `s1`, bold, with a check (VIS-11). */
@Composable
fun SegmentedControl(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.track)).background(colors.s2).padding(Space.xs),
    horizontalArrangement = Arrangement.spacedBy(Space.xs),
) {
    options.forEachIndexed { index, option ->
        val selected = index == selectedIndex
        Row(
            Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(Radius.segment))
                .background(if (selected) colors.s1 else Color.Transparent)
                .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(index) })
                .padding(horizontal = Space.s),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected) { Icon(Icons.Outlined.Done, contentDescription = null, tint = colors.t1, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(Space.xs)) }
            Text(
                option, style = HealthType.button.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium).scaled(),
                color = if (selected) colors.t1 else colors.t2, textAlign = TextAlign.Center,
            )
        }
    }
}

// ---------- Data ----------

/**
 * Lab range bar: the printed range as an `okBg` band with an `ok` outline (band and track are close in
 * colour), the value marker in its state colour, and the low and high values centred under the band edges.
 * Labelled for TalkBack as e.g. "38 is above the range 0 to 20". If the two edge labels would touch (large
 * text, narrow band) they merge into one centred "low – high" line instead.
 */
@Composable
fun RangeBar(value: Double, low: Double, high: Double, max: Double, role: StatusRole, description: String, modifier: Modifier = Modifier) =
    BoxWithConstraints(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }) {
        val barWidth = maxWidth
        val widthPx = constraints.maxWidth.toFloat()
        fun at(v: Double) = barWidth * (v.coerceIn(0.0, max) / max).toFloat()
        fun atPx(v: Double) = widthPx * (v.coerceIn(0.0, max) / max).toFloat()
        val bandShape = RoundedCornerShape(5.dp)
        val measurer = rememberTextMeasurer()
        val axisStyle = HealthType.axis.scaled()
        val gapPx = with(LocalDensity.current) { Space.xs.toPx() }
        val lowText = Formatters.amount(low)
        val highText = Formatters.amount(high)
        val lowWidth = measurer.measure(lowText, axisStyle).size.width
        val highWidth = measurer.measure(highText, axisStyle).size.width
        fun centred(centerPx: Float, textWidth: Int) = (centerPx - textWidth / 2f).coerceIn(0f, (widthPx - textWidth).coerceAtLeast(0f))
        val lowX = centred(atPx(low), lowWidth)
        val highX = centred(atPx(high), highWidth)
        val overlap = lowX + lowWidth + gapPx > highX
        val rangeText = "$lowText – $highText"
        val rangeX = centred((atPx(low) + atPx(high)) / 2f, measurer.measure(rangeText, axisStyle).size.width)
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Box(Modifier.fillMaxWidth().height(20.dp)) {
                Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(colors.s2))
                Box(
                    Modifier.align(Alignment.CenterStart).offset(x = at(low)).width(at(high) - at(low)).height(10.dp)
                        .clip(bandShape).background(colors.okBg).border(1.5.dp, colors.ok, bandShape),
                )
                Box(Modifier.align(Alignment.CenterStart).offset(x = at(value) - 10.dp).size(20.dp).clip(CircleShape).background(colors.s1).padding(3.dp).clip(CircleShape).background(role.content(colors)))
            }
            Box(Modifier.fillMaxWidth()) {
                if (overlap) {
                    Text(rangeText, Modifier.offset { IntOffset(rangeX.roundToInt(), 0) }, style = axisStyle, color = colors.t3)
                } else {
                    Text(lowText, Modifier.offset { IntOffset(lowX.roundToInt(), 0) }, style = axisStyle, color = colors.t3)
                    Text(highText, Modifier.offset { IntOffset(highX.roundToInt(), 0) }, style = axisStyle, color = colors.t3)
                }
            }
        }
    }

// ---------- Editors and empty states ----------

/**
 * Bottom-sheet editor replacing multi-field dialogs. Callers keep their field state in
 * `rememberSaveable` so input survives rotation and process death. While [dismissible] is false (a save is
 * running) the sheet refuses to hide, so it never disappears from view while still open. A [secure] sheet
 * sets the window's secure flag (FLAG_SECURE), so its contents stay out of screenshots and the recents
 * thumbnail; the emergency card editor uses it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormSheet(
    title: String,
    onDismiss: () -> Unit,
    dismissible: Boolean = true,
    secure: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val canHide by rememberUpdatedState(dismissible)
    FormSheetContainer(
        title, { if (canHide) onDismiss() },
        rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != SheetValue.Hidden || canHide }),
        secure, content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FormSheetContainer(
    title: String,
    onDismiss: () -> Unit,
    sheetState: SheetState,
    secure: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) = ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = colors.s1,
    contentColor = colors.t1,
    properties = ModalBottomSheetProperties(securePolicy = if (secure) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit),
) {
    Column(
        Modifier.fillMaxWidth().padding(start = Space.l, end = Space.l, bottom = Space.xxl),
        verticalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Text(title, Modifier.semantics { heading() }, style = HealthType.barTitle.scaled(), color = colors.t1)
        content()
    }
}

@Composable
fun EmptyState(icon: ImageVector, text: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) =
    HealthCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            IconWell(icon)
            Text(text, Modifier.weight(1f), style = HealthType.body.scaled(), color = colors.t2)
        }
        if (actionLabel != null && onAction != null) SecondaryButton(actionLabel, onAction)
    }
