package com.familyhealth.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.R
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.SettingsSwitchRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Display: the doctor-friendly large-text switch (effective scale max(system, 1.3), DESIGN-V3 VIS-08). */
@Composable
fun LargeTextSettings(
    enabled: Boolean,
    repository: HealthRepository,
    scope: CoroutineScope,
    onStatus: (String) -> Unit = {},
) {
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    SettingsSwitchRow(
        title = stringResource(R.string.settings_large_text_title),
        metaLines = listOf(
            stringResource(if (enabled) R.string.settings_large_text_on else R.string.settings_large_text_off),
            stringResource(R.string.settings_large_text_note),
        ),
        checked = enabled,
        onCheckedChange = { value ->
            if (busy) return@SettingsSwitchRow
            busy = true
            scope.launch {
                try {
                    repository.setLargeTextEnabled(value)
                    onStatus(context.getString(if (value) R.string.settings_large_text_enabled_status else R.string.settings_large_text_disabled_status))
                } catch (error: Exception) {
                    onStatus(error.message ?: context.getString(R.string.settings_large_text_failed))
                } finally {
                    busy = false
                }
            }
        },
        modifier = Modifier.testTag("settings_large_text"),
    )
}
