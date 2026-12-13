package com.familyhealth.app.integration.drive

import org.junit.Assert.*
import org.junit.Test

class DrivePathTest {
    @Test fun visitSummaryFileNameUsesAppointmentDateAndDoctor() {
        val name = DrivePath.visitSummaryFileName("2026-10-14", "Dr Kumar")
        assertEquals("2026-10-14_Visit-Summary_Dr-Kumar.pdf", name)
    }
}
