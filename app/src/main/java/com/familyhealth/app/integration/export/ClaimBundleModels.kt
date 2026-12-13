package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.Bill
import com.familyhealth.app.domain.model.BillLineItem
import com.familyhealth.app.domain.model.Facility
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthEvent
import com.familyhealth.app.domain.model.Person

data class ClaimBundleDocumentEntry(
    val document: HealthDocument,
    val bill: Bill?,
)

data class ClaimBundleExport(
    val event: HealthEvent,
    val person: Person,
    val entries: List<ClaimBundleDocumentEntry>,
    val bills: List<Bill>,
    val generatedAt: Long,
    val isSample: Boolean,
    val facilities: List<Facility> = emptyList(),
    val billLineItems: List<BillLineItem> = emptyList(),
)
