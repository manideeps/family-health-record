package com.familyhealth.app.domain.logic

import com.familyhealth.app.platform.MonitoringScheduleLoader
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class MonitoringScheduleCatalogTest {
    @Before fun installCatalog() {
        MonitoringScheduleLoader.installFromClasspath()
    }

    @Test fun bundledCatalogInstallsWithMethotrexateAndHcqEntries() {
        assertTrue(MonitoringSchedule.isInstalled())
        assertEquals("1", MonitoringSchedule.version)
        val mtx = MonitoringSchedule.testsForSalt("methotrexate")
        assertEquals(3, mtx.size)
        assertEquals("CBC", mtx.first().labTestCode)
        val hcq = MonitoringSchedule.testsForSalt("HCQ")
        assertEquals(1, hcq.size)
        assertEquals("Eye exam", hcq.single().displayName)
        assertEquals(365, hcq.single().defaultEveryDays)
    }

    @Test fun parseRejectsEmptyEntries() {
        assertTrue(runCatching {
            MonitoringScheduleCatalog.parse("""{"version":"1","label":"x","entries":[]}""")
        }.isFailure)
    }
}
