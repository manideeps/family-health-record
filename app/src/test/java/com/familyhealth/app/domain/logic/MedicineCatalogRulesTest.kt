package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.MedicineCatalogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MedicineCatalogRulesTest {
    private val audit = AuditStamp(1, 1, "dev", "Device")
    private fun entry(brand: String, salt: String, form: String? = null, notes: String? = null) =
        MedicineCatalogEntry("id-1", brand, "", salt, form, notes, audit)

    @Test fun aWrittenFormAndUnitAroundTheBrandAreDroppedButItsNumberStays() {
        val dolo = MedicineCatalogRules.brandKey("Dolo 650")
        assertEquals("dolo650", dolo)
        assertEquals(dolo, MedicineCatalogRules.brandKey("Tab. Dolo 650 mg"))
        assertEquals(dolo, MedicineCatalogRules.brandKey("TAB DOLO 650MG"))
        assertEquals(dolo, MedicineCatalogRules.brandKey("tablet  dolo-650"))
        assertEquals("Dolo 650", MedicineCatalogRules.displayBrand("Tab. Dolo 650 mg"))
    }

    @Test fun aDifferentBrandThatStartsTheSameDoesNotMatch() {
        assertNotEquals(MedicineCatalogRules.brandKey("Dolo 650"), MedicineCatalogRules.brandKey("Dolo-Cold"))
        assertNotEquals(MedicineCatalogRules.brandKey("Dolo 650"), MedicineCatalogRules.brandKey("Dolo 500"))
        assertNotEquals(MedicineCatalogRules.brandKey("Cetzine"), MedicineCatalogRules.brandKey("Cetzine-A"))
        assertNotEquals(MedicineCatalogRules.brandKey("Cetzine"), MedicineCatalogRules.brandKey("Tab. Cetzine 10 mg"))
    }

    @Test fun otherFormWordsAndUnitsAreDropped() {
        assertEquals("calpol", MedicineCatalogRules.brandKey("Syp. Calpol"))
        assertEquals("calpol", MedicineCatalogRules.brandKey("Susp Calpol ml"))
        assertEquals("taximo", MedicineCatalogRules.brandKey("Cap Taxim-O"))
        assertEquals("wysolone", MedicineCatalogRules.brandKey("Inj. Wysolone"))
        assertEquals("hcqs", MedicineCatalogRules.brandKey("Tab HCQS mcg"))
        assertEquals("hcqs", MedicineCatalogRules.brandKey("Drops HCQS iu"))
        // A word that only looks like a form or a unit inside the brand stays.
        assertEquals("tabletta", MedicineCatalogRules.brandKey("Tabletta"))
        assertEquals("", MedicineCatalogRules.brandKey("   "))
        assertEquals("", MedicineCatalogRules.brandKey("---"))
    }

    @Test fun preparedTrimsComputesTheKeyAndKeepsTheBrandAsEntered() {
        val value = MedicineCatalogRules.prepared(entry("  Tab. Dolo 650 mg ", "  paracetamol ", form = " ", notes = " my note "))
        assertEquals("Tab. Dolo 650 mg", value.brand)
        assertEquals("dolo650", value.brandKey)
        assertEquals("paracetamol", value.salt)
        assertNull(value.form)
        assertEquals("my note", value.notes)
    }

    @Test fun preparedRefusesABlankBrandOrSaltAndTooLongValues() {
        listOf(
            entry("", "paracetamol"), entry("   ", "paracetamol"), entry("---", "paracetamol"),
            entry("Dolo", ""), entry("Dolo", "  "),
            entry("x".repeat(MedicineCatalogRules.MAX_BRAND_LENGTH + 1), "paracetamol"),
            entry("Dolo", "x".repeat(MedicineCatalogRules.MAX_SALT_LENGTH + 1)),
            entry("Dolo", "paracetamol", form = "x".repeat(MedicineCatalogRules.MAX_FORM_LENGTH + 1)),
            entry("Dolo", "paracetamol", notes = "x".repeat(MedicineCatalogRules.MAX_NOTES_LENGTH + 1)),
        ).forEach { bad ->
            assertTrue("$bad should be refused", runCatching { MedicineCatalogRules.prepared(bad) }.isFailure)
        }
        assertNull(MedicineCatalogRules.problem("Dolo", "paracetamol"))
        assertEquals("A salt is required.", MedicineCatalogRules.problem("Dolo", " "))
        assertEquals("A brand name is required.", MedicineCatalogRules.problem(" ", "paracetamol"))
    }

    @Test fun saltsSplitOnPlusCommaAndSlash() {
        assertEquals(listOf("ibuprofen", "paracetamol"), MedicineCatalogRules.saltList("ibuprofen + paracetamol"))
        assertEquals(listOf("a", "b", "c"), MedicineCatalogRules.saltList("a, b/c"))
        assertEquals("ibuprofen + paracetamol", MedicineCatalogRules.joinSalts(listOf("ibuprofen", "paracetamol")))
        assertTrue(MedicineCatalogRules.saltList("  ").isEmpty())
    }
}
