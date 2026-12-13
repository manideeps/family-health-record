package com.familyhealth.app.platform

import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.integration.export.FullSpecExport
import java.io.File

/** Human-readable records and immutable originals. Secret stores are deliberately outside this archive. */
object RecordArchive {
    fun create(state: HealthState, output: File): File =
        FullSpecExport.createZip(state, output).zipFile ?: error("Export zip was not created")
}
