package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.BillClaimRules
import com.familyhealth.app.domain.logic.BillFacilityRules
import com.familyhealth.app.domain.logic.BillSpendSummary
import com.familyhealth.app.domain.model.Bill
import com.familyhealth.app.domain.model.ClaimStatus
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.Facility
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.design.BadgeRow
import com.familyhealth.app.ui.design.EmptyState
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.Formatters
import com.familyhealth.app.ui.design.HealthCard
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.MetaLines
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.SectionHeader
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.StatusBadge
import com.familyhealth.app.ui.design.StatusRole
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Bills and claims on the v3 kit (DESIGN-V3 slice 6): a worded claim-status badge on every bill (P-4) and the claim and
 * facility editors as FormSheets whose choice survives recreation. Still filtered by the household's selected person.
 */
@Composable
internal fun BillsScreen(
    state: HealthState,
    repository: HealthRepository,
    scope: kotlinx.coroutines.CoroutineScope,
    snackbars: SnackbarHostState,
    onBack: () -> Unit,
) {
    val colors = LocalHealthColors.current
    val context = LocalContext.current
    var editingBillId by rememberSaveable { mutableStateOf<String?>(null) }
    var mappingBillId by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var historyBill by remember { mutableStateOf<Bill?>(null) }
    val bills = state.bills
        .filter { state.selectedPersonId == null || it.personId == state.selectedPersonId }
        .sortedByDescending { it.date }
    val spendByYear = BillSpendSummary.summarize(bills)

    Column(Modifier.fillMaxSize()) {
        HealthTopBar(
            title = stringResource(R.string.bills_title),
            onBack = onBack,
            marker = state.demoLabel.takeIf { state.isDemoDataVisible },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, bottom = Space.xxxl),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            item(key = "subtitle") {
                MetaLines(listOf(state.selectedPerson?.name.orEmpty(), stringResource(R.string.bills_subtitle)))
            }
            if (bills.isEmpty()) {
                item(key = "empty") { EmptyState(Icons.AutoMirrored.Outlined.ReceiptLong, stringResource(R.string.bills_empty)) }
            } else {
                item(key = "spend") {
                    HealthCard(Modifier.testTag("bills_spend_summary")) {
                        Text(stringResource(R.string.bills_spend_title), style = HealthType.cardTitle.scaled(), color = colors.t1)
                        Text(stringResource(R.string.bills_spend_note), style = HealthType.meta.scaled(), color = colors.t3)
                        spendByYear.forEach { year ->
                            Text(year.year.toString(), style = HealthType.rowTitle.scaled(), color = colors.t1)
                            MetaLines(
                                year.totalsByCurrency.entries.sortedBy { it.key }.map { (currency, total) ->
                                    stringResource(R.string.bills_total_line, currency, number(total))
                                } + year.categories.map { row ->
                                    stringResource(R.string.bills_category_line, row.category.label(), row.currency, number(row.amount))
                                },
                            )
                        }
                    }
                }
                item(key = "header") { SectionHeader(stringResource(R.string.bills_list_header, bills.size)) }
                items(bills, key = { it.id }) { bill ->
                    val document = state.documents.firstOrNull { it.id == bill.documentId }
                    val canEdit = BillClaimRules.canUpdateClaimStatus(document)
                    val canMapFacility = BillFacilityRules.canMapFacility(document)
                    val facilityName = BillFacilityRules.facilityName(bill.facilityId, state.facilities)
                    val lineItems = state.billLineItems.filter { it.billId == bill.id }.sortedBy { it.lineIndex }
                    val badge = claimBadge(bill.insuranceClaimStatus)
                    HealthCard(Modifier.testTag("bill_row")) {
                        Text("${bill.currency} ${number(bill.amount)}", style = HealthType.cardTitle.scaled(), color = colors.t1)
                        BadgeRow { StatusBadge(badge.role, stringResource(badge.textRes)) }
                        MetaLines(
                            buildList {
                                add(bill.category.label())
                                add(billDate(bill.date))
                                facilityName?.let { add(stringResource(R.string.bills_facility_line, it)) }
                                lineItems.forEach { item ->
                                    add(item.description + item.amount?.let { " · ${number(it)}" }.orEmpty())
                                }
                                if (document != null && document.status != DocumentStatus.CONFIRMED) {
                                    add(stringResource(R.string.bills_needs_review))
                                }
                            },
                        )
                        if (canMapFacility && bill.facilityId == null && state.facilities.isNotEmpty()) {
                            SecondaryButton(
                                stringResource(R.string.bills_map_facility), { mappingBillId = bill.id },
                                Modifier.fillMaxWidth().testTag("bill_map_facility"),
                            )
                        }
                        SecondaryButton(
                            stringResource(R.string.bills_update_claim), { editingBillId = bill.id },
                            Modifier.fillMaxWidth().testTag("bill_claim_status"),
                            enabled = canEdit,
                        )
                        AuditHistoryLink { historyBill = bill }
                    }
                }
            }
        }
    }

    bills.firstOrNull { it.id == editingBillId }?.let { bill ->
        ClaimStatusSheet(
            bill = bill,
            busy = busy,
            onDismiss = { editingBillId = null },
            onSave = { status ->
                if (!busy) {
                    busy = true
                    scope.launch {
                        try {
                            repository.updateBillClaimStatus(bill.id, status)
                            editingBillId = null
                            busy = false
                            snackbars.showSnackbar(context.getString(R.string.bills_claim_updated))
                        } catch (cancelled: CancellationException) {
                            busy = false
                            throw cancelled
                        } catch (failure: Exception) {
                            busy = false
                            snackbars.showSnackbar(failure.message ?: context.getString(R.string.bills_claim_failed))
                        }
                    }
                }
            },
        )
    }
    bills.firstOrNull { it.id == mappingBillId }?.let { bill ->
        FacilityMappingSheet(
            bill = bill,
            facilities = state.facilities,
            busy = busy,
            onDismiss = { mappingBillId = null },
            onSave = { facilityId ->
                if (!busy) {
                    busy = true
                    scope.launch {
                        try {
                            repository.updateBillFacility(bill.id, facilityId)
                            mappingBillId = null
                            busy = false
                            snackbars.showSnackbar(context.getString(R.string.bills_facility_mapped))
                        } catch (cancelled: CancellationException) {
                            busy = false
                            throw cancelled
                        } catch (failure: Exception) {
                            busy = false
                            snackbars.showSnackbar(failure.message ?: context.getString(R.string.bills_facility_failed))
                        }
                    }
                }
            },
        )
    }
    historyBill?.let { bill ->
        AuditHistoryEntitySheet(
            AuditHistoryTarget("Bill", bill.id, "${bill.currency} ${number(bill.amount)}"),
            state.auditEntries,
            { historyBill = null },
        )
    }
}

@Composable
private fun ClaimStatusSheet(
    bill: Bill,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (ClaimStatus) -> Unit,
) {
    val colors = LocalHealthColors.current
    var statusName by rememberSaveable(bill.id) { mutableStateOf(bill.insuranceClaimStatus.name) }
    val selected = ClaimStatus.valueOf(statusName)
    FormSheet(stringResource(R.string.bills_claim_sheet_title), onDismiss, dismissible = !busy) {
        Text(
            stringResource(R.string.bills_sheet_amount_date, bill.currency, number(bill.amount), billDate(bill.date)),
            style = HealthType.rowTitle.scaled(), color = colors.t1,
        )
        Text(stringResource(R.string.bills_claim_sheet_hint), style = HealthType.meta.scaled(), color = colors.t2)
        BadgeRow {
            ClaimStatus.entries.forEach { status ->
                ChoiceChip(
                    claimStatusLabel(status), selected == status, { statusName = status.name },
                    Modifier.testTag("bill_claim_option_${status.name.lowercase()}"),
                )
            }
        }
        PrimaryButton(
            stringResource(if (busy) R.string.bills_saving else R.string.bills_save), { onSave(selected) },
            Modifier.fillMaxWidth().testTag("bill_claim_save"), enabled = !busy,
        )
        TextAction(stringResource(R.string.bills_cancel), onDismiss, Modifier.fillMaxWidth().testTag("bill_claim_cancel"), enabled = !busy)
    }
}

@Composable
private fun FacilityMappingSheet(
    bill: Bill,
    facilities: List<Facility>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String?) -> Unit,
) {
    val colors = LocalHealthColors.current
    // An empty id means "No facility".
    var facilityId by rememberSaveable(bill.id) { mutableStateOf(bill.facilityId.orEmpty()) }
    FormSheet(stringResource(R.string.bills_facility_sheet_title), onDismiss, dismissible = !busy) {
        Text(
            stringResource(R.string.bills_sheet_amount_date, bill.currency, number(bill.amount), billDate(bill.date)),
            style = HealthType.rowTitle.scaled(), color = colors.t1,
        )
        Text(BillFacilityRules.directoryHint, style = HealthType.meta.scaled(), color = colors.t2)
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            BadgeRow {
                ChoiceChip(
                    stringResource(R.string.bills_no_facility), facilityId.isBlank(), { facilityId = "" },
                    Modifier.testTag("bill_facility_none"),
                )
                facilities.forEach { facility ->
                    ChoiceChip(
                        facility.name, facilityId == facility.id,
                        { facilityId = if (facilityId == facility.id) "" else facility.id },
                        Modifier.testTag("bill_facility_${facility.id}"),
                    )
                }
            }
        }
        PrimaryButton(
            stringResource(if (busy) R.string.bills_saving else R.string.bills_save), { onSave(facilityId.ifBlank { null }) },
            Modifier.fillMaxWidth().testTag("bill_facility_save"), enabled = !busy,
        )
        TextAction(stringResource(R.string.bills_cancel), onDismiss, Modifier.fillMaxWidth().testTag("bill_facility_cancel"), enabled = !busy)
    }
}

private fun billDate(iso: String): String = runCatching { Formatters.date(LocalDate.parse(iso)) }.getOrDefault(iso)

@Composable
private fun claimStatusLabel(status: ClaimStatus): String = stringResource(
    when (status) {
        ClaimStatus.NONE -> R.string.bills_status_none
        ClaimStatus.TO_CLAIM -> R.string.bills_status_to_claim
        ClaimStatus.SUBMITTED -> R.string.bills_status_submitted
        ClaimStatus.SETTLED -> R.string.bills_status_settled
    },
)

/** Words and state role for a claim status: a to-do needs attention, a settled claim is done (never colour alone, P-4). */
private class ClaimBadge(val role: StatusRole, val textRes: Int)

private fun claimBadge(status: ClaimStatus): ClaimBadge = when (status) {
    ClaimStatus.NONE -> ClaimBadge(StatusRole.Info, R.string.bills_badge_none)
    ClaimStatus.TO_CLAIM -> ClaimBadge(StatusRole.Attention, R.string.bills_badge_to_claim)
    ClaimStatus.SUBMITTED -> ClaimBadge(StatusRole.Info, R.string.bills_badge_submitted)
    ClaimStatus.SETTLED -> ClaimBadge(StatusRole.Ok, R.string.bills_badge_settled)
}
