package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineCatalogEntry
import com.familyhealth.app.domain.model.MedicineForm
import com.familyhealth.app.domain.review.ReviewBlockerKind
import com.familyhealth.app.domain.review.ReviewMedicineField
import com.familyhealth.app.domain.review.ReviewPresentation
import com.familyhealth.app.domain.review.ReviewReadiness
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MedicineCatalogTest {
    private val audit = AuditStamp(1, 1, "dev", "Device")
    // The shipped asset itself, read from the module directory like TestTagContractTest reads sources.
    private val seed = MedicineCatalogSeed.parse(File("src/main/assets/medicine_catalog_seed.json").readText())

    private fun custom(id: String, brand: String, salt: String, deleted: Boolean = false) = MedicineCatalogEntry(
        id, brand, MedicineCatalogRules.brandKey(brand), salt, audit = if (deleted) audit.copy(deletedAt = 5) else audit,
    )

    private fun saved(brand: String?, salt: String, id: String = "m-$brand-$salt") =
        Medicine(id, brand, salt, "500 mg", MedicineForm.TABLET, "tablet", audit = audit)

    // ---- the bundled seed ----

    @Test fun theSeedHoldsTheEightReviewedBrandsWithASourceEach() {
        assertEquals(
            listOf("Dolo 650", "Calpol", "Combiflam", "Saaz", "HCQS", "Wysolone", "Taxim-O", "Cetzine"),
            seed.map { it.brand },
        )
        seed.forEach { entry ->
            assertTrue("${entry.brand} needs an https source", entry.source.startsWith("https://") && entry.source.length > 12)
            assertTrue("${entry.brand} needs a manufacturer", entry.manufacturer.isNotBlank())
            assertTrue("${entry.brand} needs salts", entry.salts.isNotEmpty() && entry.salts.all(String::isNotBlank))
            assertFalse("${entry.brand}: the seed holds no high-alert salt", entry.salts.any(HighAlertRules::isHighAlertSalt))
        }
        val keys = seed.map { MedicineCatalogRules.brandKey(it.brand) }
        assertEquals("brand keys are unique", keys.size, keys.toSet().size)
    }

    @Test fun combiflamHasTwoSalts() {
        val match = MedicineCatalog(seed).match("Tab. Combiflam")
        assertNotNull(match)
        assertEquals(listOf("ibuprofen", "paracetamol"), match!!.salts)
        assertEquals("ibuprofen + paracetamol", match.saltText)
        assertEquals(CatalogOrigin.SEED, match.origin)
    }

    // ---- exact, normalized matching ----

    @Test fun doloMatchesItsWrittenFormsButNotAnotherDoloBrand() {
        val catalog = MedicineCatalog(seed)
        assertEquals("paracetamol", catalog.match("Tab. Dolo 650 mg")?.saltText)
        assertEquals("paracetamol", catalog.match("dolo 650")?.saltText)
        assertNull(catalog.match("Dolo-Cold"))
        assertNull(catalog.match("Dolo"))
        assertNull(catalog.match("Dolo 500"))
    }

    @Test fun cetzineDoesNotMatchCetzineA() {
        val catalog = MedicineCatalog(seed)
        assertEquals("cetirizine", catalog.match("Cetzine")?.saltText)
        assertNull(catalog.match("Cetzine-A"))
        assertNull(catalog.match("Cetzine A"))
        assertNull(catalog.match(""))
        assertNull(catalog.match("Tab."))
    }

    @Test fun aTrailingStrengthNumberOnTheRowIsDroppedAsASecondTry() {
        val catalog = MedicineCatalog(seed)
        assertEquals("cetirizine", catalog.match("Cetzine 10 mg")?.saltText)
        assertEquals("cetirizine", catalog.match("Tab. Cetzine 10")?.saltText)
        assertEquals("cetirizine", catalog.match("Cetzine 10mg")?.saltText)
        assertEquals("paracetamol", catalog.match("Calpol 500 mg")?.saltText)
        // A number that is part of the brand still matches on the full key.
        assertEquals("Dolo 650", catalog.match("Tab Dolo 650 mg")?.brand)
        assertEquals("Dolo 650", catalog.match("Dolo 650")?.brand)
        // Anything else after the brand, or a different brand, does not match.
        assertNull(catalog.match("Cetzine-A 10"))
        assertNull(catalog.match("Cetzine-A 10 mg"))
        assertNull(catalog.match("Dolo-Cold"))
        assertNull(catalog.match("Dolo-Cold 650"))
        assertNull(catalog.match("Saaz DS"))
        assertNull(catalog.match("Saaz DS 500 mg"))
        assertNull(catalog.match("10 mg"))
        // Only one number is dropped.
        assertNull(catalog.match("Cetzine 10 5"))
    }

    @Test fun theFullKeyIsTriedInEverySourceBeforeTheStrengthlessKey() {
        val catalog = MedicineCatalog(seed = seed, custom = listOf(custom("c1", "Cetzine 10", "cetirizine 10")))
        assertEquals(CatalogOrigin.CUSTOM, catalog.match("Cetzine 10 mg")?.origin)
        assertEquals(CatalogOrigin.SEED, catalog.match("Cetzine 5 mg")?.origin)
    }

    // ---- the three sources ----

    @Test fun theHouseholdsOwnEntryWinsAndARemovedOneIsIgnored() {
        val catalog = MedicineCatalog(
            seed = seed,
            custom = listOf(custom("c1", "Dolo 650", "paracetamol 650"), custom("c2", "Zincovit", "multivitamin", deleted = true)),
        )
        assertEquals(CatalogOrigin.CUSTOM, catalog.match("Dolo 650")?.origin)
        assertEquals("paracetamol 650", catalog.match("Dolo 650")?.saltText)
        assertNull(catalog.match("Zincovit"))
    }

    @Test fun aMedicineSavedFromAConfirmedPrescriptionIsKnownUnlessItsSaltIsJustItsName() {
        val catalog = MedicineCatalog(
            seed = seed,
            confirmed = listOf(saved("Rantac", "ranitidine"), saved("Mystery", "Mystery"), saved(null, "ranitidine"), saved("Dolo 650", "something else")),
        )
        val rantac = catalog.match("Tab. Rantac")
        assertEquals("ranitidine", rantac?.saltText)
        assertEquals(CatalogOrigin.CONFIRMED, rantac?.origin)
        assertNull("a salt that only repeats the brand says nothing", catalog.match("Mystery"))
        assertEquals("the seed outranks saved history", CatalogOrigin.SEED, catalog.match("Dolo 650")?.origin)
    }

    @Test fun aBrandKeyWithTwoDifferentSaltsInOneSourceIsNotGuessedAt() {
        val twice = MedicineCatalog(custom = listOf(custom("a", "Alpha", "x"), custom("b", "Alpha", "y")))
        assertNull(twice.match("Alpha"))
        val agree = MedicineCatalog(custom = listOf(custom("a", "Alpha", "x"), custom("b", "alpha", "X")))
        assertEquals("x", agree.match("Alpha")?.saltText)
        // The next source is still tried when one is ambiguous.
        val fallsThrough = MedicineCatalog(
            seed = seed,
            custom = listOf(custom("a", "Calpol", "x"), custom("b", "Calpol", "y")),
        )
        assertEquals(CatalogOrigin.SEED, fallsThrough.match("Calpol")?.origin)
    }

    // ---- suggestions never fill a strength or change a salt on their own ----

    @Test fun theMatchCarriesNoStrengthAndASaltOfferOnlyAppearsWhenItDiffers() {
        val match = MedicineCatalog(seed).match("Dolo 650")!!
        assertEquals(listOf("paracetamol"), match.salts)
        assertNull(MedicineCatalog.offeredSalt("Paracetamol", "Dolo 650", match))
        assertEquals("paracetamol", MedicineCatalog.offeredSalt("", "Dolo 650", match))
        assertEquals("paracetamol", MedicineCatalog.offeredSalt("acetaminophen", "Dolo 650", match))
        val two = MedicineCatalog(seed).match("Combiflam")!!
        assertNull(MedicineCatalog.offeredSalt("Paracetamol + Ibuprofen", "Combiflam", two))
        assertEquals("ibuprofen + paracetamol", MedicineCatalog.offeredSalt("ibuprofen", "Combiflam", two))
    }

    // ---- the high-alert checks still run on a salt the person took from the catalog ----

    private fun row(name: String, salt: String) = ReviewMedicineField(
        asWritten = name, name = name, salt = salt, strength = "7.5 mg", dose = "1", unit = "tablet",
        frequency = "WEEKLY", times = "20:00", daysOfWeek = "TUE", food = "ANY", confidence = 0.95, unreadable = false,
        makeCurrent = true, checked = true,
    )

    private fun blockers(row: ReviewMedicineField) = ReviewReadiness.blockers(
        ReviewPresentation(
            documentId = "d", extractionId = "e", documentDate = "2026-09-16", patientNameMatches = "true",
            medicines = listOf(row), labResults = emptyList(), vitals = emptyList(), growth = null, vaccinesGiven = emptyList(),
            bill = null, nextVisit = null, visit = null, warnings = emptyList(), correctedJson = "{}",
        ),
        personConfirmed = true, isBackfill = false, today = LocalDate.parse("2026-11-03"),
    )

    @Test fun takingAWrongSaltForAMethotrexateNamedRowIsStillBlockedAsASaltMismatch() {
        val catalog = MedicineCatalog(custom = listOf(custom("c1", "Methotrexate 7.5", "folic acid")))
        val original = row("Methotrexate 7.5", "")
        val match = catalog.match(original.name)!!
        // Blank salt: the row falls back to its name, which is high alert. Taking "folic acid" would drop that, so it is not offered.
        assertTrue(HighAlertRules.isHighAlertReviewRow(original.salt, original.name))
        assertNull(MedicineCatalog.offeredSalt(original.salt, original.name, match))
        // Even if the salt were typed by hand, the mismatch blocker still fires.
        val typed = original.applyEdit(original.copy(salt = match.saltText))
        assertTrue(HighAlertRules.nameSaysHighAlertButSaltDoesNot(typed.salt, typed.name))
        assertTrue(blockers(typed).any { it.kind == ReviewBlockerKind.SALT_MISMATCH })
    }

    @Test fun aCatalogSaltThatIsHighAlertTurnsTheGuardsOnAndTakingItClearsTheChecks() {
        val catalog = MedicineCatalog(custom = listOf(custom("c1", "Folitrax", "methotrexate")))
        val original = row("Folitrax", "folic acid").copy(dailyHighAlertAcknowledged = true)
        assertFalse(HighAlertRules.isHighAlertReviewRow(original.salt, original.name))
        val offered = MedicineCatalog.offeredSalt(original.salt, original.name, catalog.match("Folitrax")!!)
        assertEquals("methotrexate", offered)
        // The same edit path the UI uses: confirmations are cleared, and the row is now a high-alert row.
        val taken = original.applyEdit(original.copy(salt = offered!!))
        assertTrue(HighAlertRules.isHighAlertReviewRow(taken.salt, taken.name))
        assertFalse(taken.checked)
        assertFalse(taken.dailyHighAlertAcknowledged)
        assertTrue(blockers(taken).any { it.kind == ReviewBlockerKind.MEDICINE_UNCHECKED })
    }

    @Test fun aSuggestionNeverLowersAHighAlertRowToAnotherSalt() {
        // The household's history says Folitrax is folic acid (wrongly); the row's own salt is methotrexate.
        val catalog = MedicineCatalog(confirmed = listOf(saved("Folitrax", "folic acid")))
        val original = row("Folitrax", "methotrexate")
        val match = catalog.match("Folitrax")!!
        assertEquals("folic acid", match.saltText)
        assertNull(MedicineCatalog.offeredSalt(original.salt, original.name, match))
    }
}
