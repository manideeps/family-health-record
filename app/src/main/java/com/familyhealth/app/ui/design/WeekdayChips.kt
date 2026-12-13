package com.familyhealth.app.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/** ISO weekday codes, Monday first; index + 1 is the ISO day number. */
internal val weekdayCodes = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")

/**
 * Multi-select weekday chips (DESIGN-V3 section 5), ISO day numbers 1 (Monday) to 7 (Sunday). The selected ones add
 * weight, a check and a 2 dp `acc` edge, not only a tone (VIS-11). They wrap (VIS-12). Each chip is tagged
 * `<testTagPrefix>_MON` ... `<testTagPrefix>_SUN`.
 */
@Composable
fun WeekdayChips(selected: Set<Int>, onToggle: (Int) -> Unit, testTagPrefix: String, modifier: Modifier = Modifier) {
    val colors = LocalHealthColors.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        Text(stringResource(R.string.review_weekdays_label).uppercase(), style = HealthType.label.scaled(), color = colors.t3)
        BadgeRow {
            weekdayCodes.forEachIndexed { index, code ->
                val day = index + 1
                val isSelected = day in selected
                val shape = RoundedCornerShape(Radius.control)
                val fullName = DayOfWeek.of(day).getDisplayName(TextStyle.FULL, Locale.getDefault())
                Row(
                    Modifier.testTag("${testTagPrefix}_$code").heightIn(min = 48.dp).widthIn(min = 56.dp).clip(shape)
                        .background(if (isSelected) colors.accSoft else colors.s1)
                        .border(if (isSelected) 2.dp else 1.dp, if (isSelected) colors.acc else colors.field, shape)
                        .toggleable(value = isSelected, role = Role.Checkbox, onValueChange = { onToggle(day) })
                        .semantics { contentDescription = fullName }
                        .padding(horizontal = Space.m),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.xs, Alignment.CenterHorizontally),
                ) {
                    if (isSelected) Icon(Icons.Outlined.Done, contentDescription = null, tint = colors.acc, modifier = Modifier.size(16.dp))
                    Text(
                        stringResource(weekdayLabel(day)),
                        style = HealthType.button.copy(fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium).scaled(),
                        color = colors.t1,
                    )
                }
            }
        }
    }
}

private fun weekdayLabel(day: Int): Int = when (day) {
    1 -> R.string.review_weekday_mon
    2 -> R.string.review_weekday_tue
    3 -> R.string.review_weekday_wed
    4 -> R.string.review_weekday_thu
    5 -> R.string.review_weekday_fri
    6 -> R.string.review_weekday_sat
    else -> R.string.review_weekday_sun
}
