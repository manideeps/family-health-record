package com.familyhealth.app.platform

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import com.familyhealth.app.R
import com.familyhealth.app.ui.SettingsBlock
import com.familyhealth.app.ui.SettingsGroupTitle
import com.familyhealth.app.ui.SettingsNote
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.Sizes
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.ThemeMode
import com.familyhealth.app.ui.design.scaled

/**
 * Display: Appearance. Light (the default), Dark or Match phone (DESIGN-V3 slice 10). Each choice is one selectable row
 * tagged `settings_theme_<mode>`. The choice is device-local, so [onSelect] only stores it; nothing is synced or audited.
 */
@Composable
fun ThemeSettings(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    val colors = LocalHealthColors.current
    SettingsBlock {
        SettingsGroupTitle(stringResource(R.string.settings_theme_title))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            ThemeMode.entries.forEach { mode ->
                val isSelected = mode == selected
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Sizes.compactButton)
                        .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(mode) })
                        .testTag("settings_theme_${mode.key}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.s),
                ) {
                    RadioButton(selected = isSelected, onClick = null)
                    Text(
                        stringResource(mode.labelRes()),
                        style = HealthType.body.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal).scaled(),
                        color = colors.t1,
                    )
                }
            }
        }
        SettingsNote(stringResource(R.string.settings_theme_note))
    }
}

private fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
    ThemeMode.SYSTEM -> R.string.settings_theme_system
}
