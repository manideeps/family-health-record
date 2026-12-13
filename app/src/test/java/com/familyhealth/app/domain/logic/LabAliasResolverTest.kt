package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.Facility
import com.familyhealth.app.domain.model.LabTest
import com.familyhealth.app.domain.model.LabTestAlias
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LabAliasResolverTest {
    private val catalog = listOf(
        LabTest("CRP", displayName = "C-Reactive Protein", category = "Inflammation", canonicalUnit = "mg/L"),
        LabTest("HB", displayName = "Haemoglobin", category = "Haematology", canonicalUnit = "g/dL"),
    )
    private val aliases = listOf(
        LabTestAlias("a1", facilityId = "lab-a", aliasText = "CRP (Quantitative)", code = "CRP", audit = com.familyhealth.app.domain.model.AuditStamp(1, 1, "device")),
        LabTestAlias("a2", facilityId = null, aliasText = "Hemoglobin", code = "HB", audit = com.familyhealth.app.domain.model.AuditStamp(1, 1, "device")),
    )

    @Test fun resolvesFacilityScopedAliasBeforeGlobal() {
        assertEquals("CRP", LabAliasResolver.resolveCode("CRP (Quantitative)", catalog, aliases, facilityId = "lab-a"))
    }

    @Test fun resolvesGlobalAliasWhenFacilityMatchesOrNull() {
        assertEquals("HB", LabAliasResolver.resolveCode("Hemoglobin", catalog, aliases, facilityId = null))
        assertEquals("HB", LabAliasResolver.resolveCode("Hemoglobin", catalog, aliases, facilityId = "other-lab"))
    }

    @Test fun builtInSuggestStillMapsCommonNames() {
        assertEquals("CRP", LabAliasResolver.resolveCode("C reactive protein", catalog, emptyList()))
    }

    @Test fun isMappedChecksCatalogCodeOrAlias() {
        assertTrue(LabAliasResolver.isMapped("CRP", "CRP (Quantitative)", catalog, aliases, facilityId = "lab-a"))
        assertFalse(LabAliasResolver.isMapped("Unknown test", "Unknown test", catalog, aliases))
    }

    @Test fun catalogHintsAttachFacilityScopedAliases() {
        val hints = LabAliasResolver.catalogHints(catalog, aliases, facilityId = "lab-a")
        val crp = hints.single { it.code == "CRP" }
        assertEquals(listOf("CRP (Quantitative)"), crp.aliases)
        assertEquals(listOf("Hemoglobin"), hints.single { it.code == "HB" }.aliases)
    }
}

class LabAliasRulesTest {
    private val catalog = listOf(LabTest("CRP", displayName = "CRP", category = "Inflammation", canonicalUnit = "mg/L"))
    private val facilities = listOf(
        Facility("lab-a", "Lab A", com.familyhealth.app.domain.model.FacilityType.LAB, audit = com.familyhealth.app.domain.model.AuditStamp(1, 1, "device")),
    )
    private val existing = listOf(
        LabTestAlias("a1", facilityId = "lab-a", aliasText = "CRP Q", code = "CRP", audit = com.familyhealth.app.domain.model.AuditStamp(1, 1, "device")),
    )

    @Test fun rejectsDuplicateAliasInSameScope() {
        val duplicate = LabTestAlias("a2", facilityId = "lab-a", aliasText = "crp q", code = "CRP", audit = com.familyhealth.app.domain.model.AuditStamp(1, 1, "device"))
        assertFalse(
            runCatching { LabAliasRules.preparedForUpsert(duplicate, catalog, facilities, existing) }.isSuccess,
        )
    }

    @Test fun allowsEditingSameAliasId() {
        val edited = existing.single().copy(aliasText = "CRP Quant")
        val saved = LabAliasRules.preparedForUpsert(edited, catalog, facilities, existing)
        assertEquals("CRP Quant", saved.aliasText)
    }
}
