package com.familyhealth.app.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview

/** Kit gallery for Android Studio previews and the slice 1 visual check. Fictional values only. */
@Composable
fun KitGallery() {
    val c = LocalHealthColors.current
    val people = listOf("Meera" to c.toPerson(0), "Arjun" to c.toPerson(1), "Anaya" to c.toPerson(2))
    Column(Modifier.background(c.bg).fillMaxWidth()) {
        HealthTopBar(leading = { PersonSwitcher("Everyone", people, onClick = {}) }, marker = "Sample data") {
            TopBarAction(Icons.Outlined.CameraAlt, "Capture a document", {})
            TopBarAction(Icons.Outlined.Settings, "Settings", {})
        }
        Column(Modifier.padding(horizontal = Space.l), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            ScreenTitle("Today")
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                SummaryTile("2", "doses due", {}, Modifier.weight(1f))
                SummaryTile("1", "to review", {}, Modifier.weight(1f), StatusRole.Attention)
                SummaryTile("1", "running low", {}, Modifier.weight(1f), StatusRole.Warn)
            }
            SectionHeader("Due now · 8:00 pm")
            HealthCard {
                PersonName("Meera", people[0].second)
                Text("Methotrexate 15 mg", style = HealthType.cardTitle.scaled(), color = c.t1)
                HighAlertBadge("Once a week · Mondays only")
                PrimaryButton("Taken", {})
                Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) { SecondaryButton("Skip", {}); TextAction("Snooze", {}) }
            }
            HealthCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
                ListRow("Dr Kumar", metaLines = listOf("Wed 4 Nov", "Meera", "3 of 4 tests ready"), leading = { IconWell(Icons.Outlined.CalendarMonth) },
                    badge = { StatusBadge(StatusRole.Warn, "Book LFT by Tue") }, onClick = {})
                RowDivider()
                ListRow("Folic acid 5 mg", metaLines = listOf("Meera", "Refill before Friday"), leading = { IconWell(Icons.Outlined.Inventory2) },
                    badge = { StatusBadge(StatusRole.Warn, "4 days left", icon = Icons.Outlined.Inventory2) }, onClick = {})
            }
            BadgeRow {
                StatusBadge(StatusRole.Critical, "High", icon = Icons.Outlined.ArrowUpward)
                StatusBadge(StatusRole.Attention, "Check this")
                StatusBadge(StatusRole.Ok, "8:05 am")
                StatusBadge(StatusRole.Info, "Due 17 Nov")
            }
            SegmentedControl(listOf("Current · 3", "As needed · 1", "Stopped · 2"), 0, {})
            HealthCard {
                RowHeader("Anaya Rao", leading = { PersonAvatar("Anaya", people[2].second) }, trailing = { StatusBadge(StatusRole.Ok, "Normal") })
                RowHeader("Sat 5 Dec", trailing = { Text("9:30 pm", style = HealthType.meta.scaled(), color = c.t2) })
                // A long header: at large font scales the badge drops to its own line under the text.
                RowHeader("C-reactive protein · 1 Dec 2026", trailing = { StatusBadge(StatusRole.Warn, "Slightly high") })
            }
            HealthCard { RangeBar(38.0, 0.0, 20.0, 60.0, StatusRole.Critical, "38 is above the range 0 to 20") }
            PrimaryButton("Confirm 1 of 2", {}, enabled = false, disabledReason = "Check the highlighted field to confirm.")
            Row { DestructiveAction("Reject", {}) }
            EmptyState(Icons.Outlined.EventAvailable, "Nothing else scheduled. Appointments, tests and vaccines appear here.")
        }
        HealthBottomNav(
            listOf(
                NavEntry("Today", Icons.Outlined.EventAvailable), NavEntry("Medicines", Icons.Outlined.Medication),
                NavEntry("Records", Icons.Outlined.Description, badgeCount = 1), NavEntry("Family", Icons.Outlined.People),
            ),
            selectedIndex = 0, onSelect = {},
        )
    }
}

private fun HealthColors.toPerson(index: Int) = androidx.compose.ui.graphics.Color(HealthPalette.PERSON[index])

@Preview(name = "Kit · 1.0", widthDp = 390, heightDp = 1500, showBackground = true)
@Composable
private fun KitPreview() = HealthTheme { KitGallery() }

@Preview(name = "Kit · font 1.3", widthDp = 390, heightDp = 1700, fontScale = 1.3f, showBackground = true)
@Composable
private fun KitPreviewLarge() = HealthTheme { KitGallery() }
