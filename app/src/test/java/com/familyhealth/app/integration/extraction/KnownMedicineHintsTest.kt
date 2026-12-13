package com.familyhealth.app.integration.extraction

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineCatalogEntry
import com.familyhealth.app.domain.model.MedicineForm
import com.familyhealth.app.integration.gemini.ExtractionPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KnownMedicineHintsTest {
    private val audit = AuditStamp(1, 1, "dev", "Device")
    private fun custom(brand: String, salt: String, deleted: Boolean = false) =
        MedicineCatalogEntry("c-$brand", brand, brand.lowercase(), salt, audit = if (deleted) audit.copy(deletedAt = 3) else audit)
    private fun saved(brand: String, salt: String) = Medicine("m-$brand", brand, salt, "5 mg", MedicineForm.TABLET, "tablet", audit = audit)

    @Test fun ownEntriesComeFirstAsBrandAndSaltWithNoStrengthAndRemovedOnesAreLeftOut() {
        val hints = KnownMedicineHints.build(
            saved = listOf(saved("Rantac", "ranitidine")),
            custom = listOf(custom("Zincovit", "multivitamin"), custom("Gone", "x", deleted = true)),
        )
        assertEquals(listOf("Zincovit", "Rantac"), hints.map { it.brand })
        assertEquals("multivitamin", hints[0].salt)
        assertNull(hints[0].strength)
        assertEquals("5 mg", hints[1].strength)
    }

    @Test fun theListStaysWithinThePromptCapAndTheHouseholdsEntriesSurviveIt() {
        val many = (1..80).map { saved("Brand$it", "salt$it") }
        val hints = KnownMedicineHints.build(many, listOf(custom("Mine", "my salt")))
        assertEquals(ExtractionPrompt.MAX_KNOWN_MEDICINES, hints.size)
        assertEquals("Mine", hints.first().brand)
    }
}
