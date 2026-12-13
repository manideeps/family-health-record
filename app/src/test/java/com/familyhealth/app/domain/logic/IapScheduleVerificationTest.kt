package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.Person
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class IapScheduleCatalogTest {
    @Before fun installCatalog() {
        com.familyhealth.app.platform.IapScheduleLoader.installFromClasspath()
    }

    @Test fun bundledJsonMatchesAppendixSeedVersion() {
        val bundle = IapScheduleCatalog.parse(
            javaClass.classLoader.getResourceAsStream("iap_schedule.json")!!.bufferedReader().readText(),
        )
        assertEquals("acvip-appendix-c-2026-01", bundle.version)
        assertTrue(bundle.entries.any { it.code == "MMR" && it.doseNumber == 2 && it.dueAgeDays == 456 })
    }

    @Test fun installedCatalogMatchesBundledJson() {
        assertEquals("acvip-appendix-c-2026-01", IapSchedule.version)
        assertEquals(14, IapSchedule.entries.size)
        assertTrue(IapSchedule.verifyPrompt.contains("paediatrician", ignoreCase = true))
    }
}

class IapScheduleVerificationTest {
    private val child = Person(
        id = "child",
        name = "Anaya",
        dateOfBirth = "2024-06-01",
        isChildOverride = true,
        colorArgb = 1,
        audit = com.familyhealth.app.domain.model.AuditStamp(1, 1, "device"),
    )

    @Test fun eligibleChildNeedsVerificationUntilAcknowledged() {
        assertTrue(
            IapScheduleVerification.needsVerification(
                child.id,
                child,
                scheduleVersion = "acvip-appendix-c-2026-01",
                acknowledgedVersion = null,
            ),
        )
        assertFalse(
            IapScheduleVerification.needsVerification(
                child.id,
                child,
                scheduleVersion = "acvip-appendix-c-2026-01",
                acknowledgedVersion = "acvip-appendix-c-2026-01",
            ),
        )
    }

    @Test fun versionChangeRequiresFreshAcknowledgement() {
        assertTrue(
            IapScheduleVerification.needsVerification(
                child.id,
                child,
                scheduleVersion = "acvip-appendix-c-2026-02",
                acknowledgedVersion = "acvip-appendix-c-2026-01",
            ),
        )
    }

    @Test fun acknowledgementRequiresExplicitConfirmation() {
        assertTrue(runCatching { IapScheduleVerification.validateAcknowledgement(confirmed = false, note = null) }.isFailure)
        IapScheduleVerification.validateAcknowledgement(confirmed = true, note = "Uses alternate timing")
    }
}
