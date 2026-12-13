package com.familyhealth.app.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

data class PersonChoice(val id: String, val name: String, val color: Color)

/**
 * One-of-N person choice for screens that show a single person while the household scope is Everyone
 * (DESIGN-V3 section 4). Chips wrap onto the next line (VIS-12). The selected chip adds weight, a check and
 * a 2 dp `acc` edge, not only a tone change (VIS-11); unselected chips use the `field` outline.
 */
@Composable
fun PersonChips(people: List<PersonChoice>, selectedId: String?, onSelect: (String) -> Unit, modifier: Modifier = Modifier) =
    BadgeRow(modifier) {
        val colors = LocalHealthColors.current
        people.forEach { person ->
            val selected = person.id == selectedId
            val shape = RoundedCornerShape(22.dp)
            Row(
                Modifier.heightIn(min = Sizes.compactButton).clip(shape)
                    .background(if (selected) colors.accSoft else colors.s1)
                    .border(if (selected) 2.dp else 1.dp, if (selected) colors.acc else colors.field, shape)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(person.id) })
                    .padding(start = Space.s, end = Space.m),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
            ) {
                PersonAvatar(person.name, person.color)
                Text(
                    person.name,
                    style = HealthType.rowTitle.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold).scaled(),
                    color = colors.t1,
                )
                if (selected) Icon(Icons.Outlined.Done, contentDescription = null, tint = colors.acc, modifier = Modifier.size(18.dp))
            }
        }
    }
