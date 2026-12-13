package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.EntityId
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.MedicationSideEffect

/** Side-effect rows are created only through explicit Medicines UI actions; review/backfill never set them. */
object SideEffectRules {
    fun prepared(
        plan: MedicationPlan,
        text: String,
        loggedAt: Long,
        id: EntityId,
        audit: AuditStamp,
    ): MedicationSideEffect {
        require(plan.audit.deletedAt == null) { "Medicine plan is no longer available" }
        val trimmed = text.trim()
        require(trimmed.isNotBlank()) { "Describe the side effect" }
        require(trimmed.length <= 500) { "Keep the note under 500 characters" }
        return MedicationSideEffect(id, plan.id, plan.personId, loggedAt, trimmed, audit)
    }
}
