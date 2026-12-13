package com.familyhealth.app.ui.design

import androidx.compose.ui.graphics.Color
import com.familyhealth.app.domain.model.Person

/**
 * Render-time person colours (DESIGN-V3 §3). The stored, synced `colorArgb` is never rewritten: each
 * person maps to the nearest muted palette entry, and on a clash the later-created person takes the
 * next free entry, so no two people in a household share a colour while the palette has room.
 */
object PersonColors {
    data class Member(val id: String, val argb: Long, val createdAt: Long)

    fun assign(members: List<Member>, palette: LongArray = HealthPalette.PERSON): Map<String, Long> {
        val taken = mutableSetOf<Int>()
        val result = linkedMapOf<String, Long>()
        members.sortedWith(compareBy<Member> { it.createdAt }.thenBy { it.id }).forEach { member ->
            val nearest = palette.indices.minBy { distance(member.argb, palette[it]) }
            val index = if (nearest !in taken || taken.size >= palette.size) nearest
            else (1 until palette.size).map { (nearest + it) % palette.size }.first { it !in taken }
            taken += index
            result[member.id] = palette[index]
        }
        return result
    }

    fun forPeople(people: List<Person>): Map<String, Color> =
        assign(people.map { Member(it.id, it.colorArgb, it.audit.createdAt) }).mapValues { Color(it.value) }

    private fun distance(a: Long, b: Long): Long {
        fun channel(v: Long, shift: Int) = (v shr shift) and 0xFF
        val dr = channel(a, 16) - channel(b, 16)
        val dg = channel(a, 8) - channel(b, 8)
        val db = channel(a, 0) - channel(b, 0)
        return dr * dr * 3 + dg * dg * 4 + db * db * 2
    }
}
