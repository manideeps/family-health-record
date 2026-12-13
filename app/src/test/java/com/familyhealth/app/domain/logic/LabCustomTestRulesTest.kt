package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.LabCustomTest
import com.familyhealth.app.domain.model.LabTest
import com.familyhealth.app.domain.model.LabValueType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LabCustomTestRulesTest {
    private val builtIn = listOf(
        LabTest("HB", displayName = "Haemoglobin", category = "Haematology", canonicalUnit = "g/dL"),
        LabTest("T3", displayName = "T3", category = "Thyroid", canonicalUnit = "ng/dL"),
        LabTest("THYROID", displayName = "Thyroid profile", category = "Panel", valueType = LabValueType.TEXT, isPanel = true, panelMembers = listOf("T3"), chartable = false),
    )
    private val stamp = AuditStamp(1, 1, "device")

    private fun test(
        code: String = "ZINC",
        name: String = "Zinc",
        unit: String? = "ug/dL",
        kind: LabValueType = LabValueType.NUMBER,
        panel: String? = null,
        audit: AuditStamp = stamp,
    ) = LabCustomTest(code, name, unit, kind, panel, audit)

    private fun prepare(test: LabCustomTest, existing: List<LabCustomTest> = emptyList(), isNew: Boolean = false) =
        LabCustomTestRules.preparedForUpsert(test, builtIn, existing, isNew)

    private fun refusal(test: LabCustomTest, existing: List<LabCustomTest> = emptyList(), isNew: Boolean = false): String =
        assertThrows(IllegalArgumentException::class.java) { prepare(test, existing, isNew) }.message.orEmpty()

    @Test fun acceptsANumericTestAndNormalizesCodeNameAndUnit() {
        val prepared = prepare(test(code = " zinc ", name = "  Zinc, serum ", unit = " ug/dL "))
        assertEquals("ZINC", prepared.code)
        assertEquals("Zinc, serum", prepared.displayName)
        assertEquals("ug/dL", prepared.canonicalUnit)
        assertEquals(LabValueType.NUMBER, prepared.valueType)
    }

    @Test fun codeFormatIsUppercaseLettersDigitsAndUnderscoresStartingWithALetter() {
        assertTrue(LabCustomTestRules.isValidCodeFormat("zn"))
        assertTrue(LabCustomTestRules.isValidCodeFormat("ANTI_DSDNA2"))
        assertTrue(LabCustomTestRules.isValidCodeFormat("A".repeat(24)))
        assertFalse(LabCustomTestRules.isValidCodeFormat("A".repeat(25)))
        assertFalse(LabCustomTestRules.isValidCodeFormat("Z"))
        assertFalse(LabCustomTestRules.isValidCodeFormat("1ZN"))
        assertFalse(LabCustomTestRules.isValidCodeFormat("_ZN"))
        assertFalse(LabCustomTestRules.isValidCodeFormat("ZN-1"))
        assertFalse(LabCustomTestRules.isValidCodeFormat("ZN 1"))
        assertFalse(LabCustomTestRules.isValidCodeFormat(""))
        assertTrue(refusal(test(code = "zn!")).contains("starts with a letter"))
    }

    @Test fun aCodeOfABuiltInTestOrPanelIsReserved() {
        assertTrue(refusal(test(code = "HB")).contains("built-in"))
        assertTrue(refusal(test(code = "thyroid")).contains("built-in"))
        // Codes that differ only in punctuation resolve to the same token, so they collide too.
        assertTrue(refusal(test(code = "T_3")).contains("built-in"))
    }

    @Test fun aCodeSimilarToAnotherOfYourTestsIsRefusedButTheSameCodeIsAnEdit() {
        val zinc = test()
        assertTrue(refusal(test(code = "ZIN_C", name = "Other"), listOf(zinc)).contains("similar"))
        assertEquals("ZINC", prepare(zinc.copy(displayName = "Zinc level"), listOf(zinc)).code)
    }

    @Test fun addingATestWhoseCodeIsLiveIsRefusedOnlyForANewTest() {
        val zinc = test()
        assertTrue(refusal(zinc, listOf(zinc), isNew = true).contains("already exists"))
        assertEquals("ZINC", prepare(zinc, listOf(zinc), isNew = false).code)
    }

    @Test fun aRemovedTestFreesItsCodeAndName() {
        val removed = test(audit = stamp.copy(deletedAt = 5))
        assertEquals("ZINC", prepare(test(), listOf(removed), isNew = true).code)
        assertEquals("ZIN_C", prepare(test(code = "ZIN_C"), listOf(removed), isNew = true).code)
    }

    @Test fun aNameIsRequiredAndMustNotRepeatAnother() {
        assertTrue(refusal(test(name = "   ")).contains("name is required"))
        assertTrue(refusal(test(name = "---")).contains("name is required"))
        assertTrue(refusal(test(name = "haemoglobin")).contains("built-in"))
        assertTrue(refusal(test(code = "COPPER", name = "Zinc"), listOf(test())).contains("Another"))
        assertTrue(refusal(test(name = "x".repeat(61))).contains("under 60"))
    }

    @Test fun aNumericTestNeedsAUnitAndATextTestDropsIt() {
        assertTrue(refusal(test(unit = null)).contains("unit is required"))
        assertTrue(refusal(test(unit = "  ")).contains("unit is required"))
        val text = prepare(test(unit = "ug/dL", kind = LabValueType.TEXT))
        assertNull(text.canonicalUnit)
        assertEquals(LabValueType.TEXT, text.valueType)
        assertNull(prepare(test(unit = null, kind = LabValueType.TEXT)).canonicalUnit)
    }

    @Test fun ratioIsNotAKindOfCustomTest() {
        assertTrue(refusal(test(kind = LabValueType.RATIO)).contains("number or text"))
    }

    @Test fun aPanelMustBeABuiltInPanel() {
        assertEquals("THYROID", prepare(test(panel = "thyroid")).panelCode)
        assertNull(prepare(test(panel = "  ")).panelCode)
        assertTrue(refusal(test(panel = "HB")).contains("Unknown panel"))
        assertTrue(refusal(test(panel = "NOPE")).contains("Unknown panel"))
    }

    @Test fun aTestInUseCannotBeRemovedAndTheReasonCountsWhatUsesIt() {
        assertNull(LabCustomTestRules.removalBlock(0, 0))
        assertEquals("It is used by 1 lab result. Remove those first.", LabCustomTestRules.removalBlock(1, 0))
        assertEquals("It is used by 3 lab results. Remove those first.", LabCustomTestRules.removalBlock(3, 0))
        assertEquals("It is used by 1 alias. Remove those first.", LabCustomTestRules.removalBlock(0, 1))
        assertEquals("It is used by 2 aliases. Remove those first.", LabCustomTestRules.removalBlock(0, 2))
        assertEquals("It is used by 2 lab results and 1 alias. Remove those first.", LabCustomTestRules.removalBlock(2, 1))
    }

    @Test fun theCatalogTestOfANumericOneChartsAndAPanelNamesItsCategory() {
        val numeric = LabCustomTestRules.asCatalogTest(test(panel = "THYROID"), builtIn)
        assertEquals("Thyroid profile", numeric.category)
        assertEquals("ug/dL", numeric.canonicalUnit)
        assertTrue(numeric.chartable)
        assertFalse(numeric.isPanel)

        val text = LabCustomTestRules.asCatalogTest(test(kind = LabValueType.TEXT, unit = null), builtIn)
        assertEquals(LabCustomTestRules.DEFAULT_CATEGORY, text.category)
        assertFalse(text.chartable)
        assertEquals(LabValueType.TEXT, text.valueType)
    }

    @Test fun mergedAddsOnlyLiveCustomTestsAfterTheBuiltInOnesInCodeOrder() {
        val merged = LabCustomTestRules.merged(
            builtIn,
            listOf(test(code = "ZINC"), test(code = "COPPER", name = "Copper"), test(code = "GONE", name = "Gone", audit = stamp.copy(deletedAt = 3))),
        )
        assertEquals(listOf("HB", "T3", "THYROID", "COPPER", "ZINC"), merged.map { it.code })
        // Built-in codes still resolve first, and the merged list resolves a custom name like any other.
        assertEquals("ZINC", LabAliasResolver.resolveCode("Zinc", merged, emptyList()))
    }
}
