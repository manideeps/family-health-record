package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import java.util.UUID

/** Suggests catalog panels when separate member tests are already listed; never auto-applies. */
object LabPanelSuggestions {
    data class Proposal(
        val panelCode: String,
        val panelName: String,
        val matchedCount: Int,
        val memberCount: Int,
        val summary: String,
        val orderId: String,
        val coveredOrderIds: List<String> = emptyList(),
    )

    fun attachOrderId(panelCode: String, appointmentId: String): String =
        UUID.nameUUIDFromBytes("panel-suggest:$panelCode:$appointmentId".toByteArray()).toString()

    fun proposals(
        appointmentId: String,
        orders: List<MedicalOrder>,
        catalog: List<LabTest>,
    ): List<Proposal> {
        val active = orders.filter {
            it.audit.deletedAt == null &&
                it.kind == OrderKind.LAB_TEST &&
                it.status in setOf(OrderStatus.PENDING, OrderStatus.BOOKED)
        }
        val codes = resolvedCodes(active, catalog)
        return catalog
            .filter { it.isPanel && it.panelMembers.isNotEmpty() }
            .mapNotNull { panel -> panelProposal(panel, codes, active, catalog, appointmentId) }
            .sortedWith(compareByDescending<Proposal> { it.matchedCount.toDouble() / it.memberCount }.thenBy { it.panelCode })
    }

    fun suggestForTexts(texts: List<String>, catalog: List<LabTest>): List<Proposal> {
        val trimmed = texts.map { it.trim() }.filter { it.isNotEmpty() }
        if (trimmed.size < 2) return emptyList()
        val codes = trimmed.mapNotNull { text -> OrderFulfilment.resolveOrderCode(stubOrder(text), catalog) }.toSet()
        return catalog
            .filter { it.isPanel && it.panelMembers.isNotEmpty() }
            .mapNotNull { panel ->
                panelProposal(panel, codes, emptyList(), catalog, appointmentId = "review")
            }
            .sortedWith(compareByDescending<Proposal> { it.matchedCount.toDouble() / it.memberCount }.thenBy { it.panelCode })
    }

    fun consolidateTexts(texts: List<String>, panelCode: String, catalog: List<LabTest>): List<String> {
        val panel = catalog.firstOrNull { it.code.equals(panelCode, ignoreCase = true) && it.isPanel } ?: return texts
        val members = panel.panelMembers.map { it.uppercase() }.toSet()
        val remaining = texts.map { it.trim() }.filter { text ->
            if (text.isBlank()) return@filter false
            if (text.equals(panel.code, ignoreCase = true) || text.equals(panel.displayName, ignoreCase = true)) return@filter false
            val code = OrderFulfilment.resolveOrderCode(stubOrder(text), catalog)?.uppercase()
            code == null || code !in members
        }
        return listOf(panel.code) + remaining
    }

    private fun panelProposal(
        panel: LabTest,
        presentCodes: Set<String>,
        activeOrders: List<MedicalOrder>,
        catalog: List<LabTest>,
        appointmentId: String,
    ): Proposal? {
        val members = panel.panelMembers.map { it.uppercase() }.distinct()
        if (members.isEmpty()) return null
        if (panel.code.uppercase() in presentCodes) return null
        val matchedMemberCodes = members.filter { it in presentCodes }.toSet()
        val matched = matchedMemberCodes.size
        if (matched < 2) return null
        val ratio = matched.toDouble() / members.size
        if (ratio < OrderFulfilment.PANEL_COVERAGE_THRESHOLD) return null
        val coveredOrderIds = if (activeOrders.isEmpty()) {
            emptyList()
        } else {
            activeOrders.filter { order ->
                OrderFulfilment.resolveOrderCode(order, catalog)?.uppercase() in matchedMemberCodes
            }.map { it.id }
        }
        return Proposal(
            panelCode = panel.code,
            panelName = panel.displayName,
            matchedCount = matched,
            memberCount = members.size,
            summary = "${panel.code}: $matched of ${members.size} parts already listed",
            orderId = attachOrderId(panel.code, appointmentId),
            coveredOrderIds = coveredOrderIds,
        )
    }

    private fun resolvedCodes(orders: List<MedicalOrder>, catalog: List<LabTest>): Set<String> =
        orders.mapNotNull { order -> OrderFulfilment.resolveOrderCode(order, catalog)?.uppercase() }.toSet()

    private fun stubOrder(text: String) = MedicalOrder(
        id = "stub",
        appointmentId = "stub",
        personId = "stub",
        kind = OrderKind.LAB_TEST,
        freeText = text,
        audit = AuditStamp(0, 0, "stub"),
    )
}
