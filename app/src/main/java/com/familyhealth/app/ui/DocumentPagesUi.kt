package com.familyhealth.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.DocumentFileAvailability
import com.familyhealth.app.domain.logic.DocumentPageRules
import com.familyhealth.app.domain.model.DocumentPage
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.repository.DocumentPageImport
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.PrimaryButton
import com.familyhealth.app.ui.design.SecondaryButton
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val PageSelectionSaver = listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() })

/**
 * Reorder, split and add pages while a document is still being captured or reviewed (DESIGN-V3 slice 5). The split
 * title and selection are in `rememberSaveable`; the page order always comes from the repository after a change.
 * While a change is running the sheet cannot be dismissed and its actions are off.
 */
@Composable
fun DocumentPagesEditorDialog(
    document: HealthDocument,
    pages: List<DocumentPage>,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onChanged: () -> Unit = {},
) {
    if (document.status !in setOf(DocumentStatus.CAPTURED, DocumentStatus.NEEDS_REVIEW)) return
    // Page images are never uploaded, so a document captured on another phone cannot be edited here: say why, change nothing.
    val pageEditing = remember(document.id, document.originalLocalPath, pages) { DocumentFileAvailability.pageEditing(document, pages) }
    if (pageEditing is DocumentFileAvailability.PageEditing.PageImagesOnOtherPhone) {
        FormSheet(stringResource(R.string.doc_pages_title), onDismiss) {
            Text(
                stringResource(R.string.doc_pages_other_phone),
                Modifier.testTag("document_pages_other_phone"),
                style = HealthType.body.scaled(),
                color = LocalHealthColors.current.t2,
            )
            PrimaryButton(stringResource(R.string.doc_pages_done), onDismiss, Modifier.fillMaxWidth().testTag("document_pages_done"))
        }
        return
    }
    val defaultSplitTitle = stringResource(R.string.doc_pages_split_default, document.title)
    var busy by remember { mutableStateOf(false) }
    var ordered by remember(document.id, pages) { mutableStateOf(pages.sortedBy { it.pageIndex }) }
    var splitTitle by rememberSaveable(document.id) { mutableStateOf(defaultSplitTitle) }
    var splitSelection by rememberSaveable(document.id, stateSaver = PageSelectionSaver) { mutableStateOf(setOf<String>()) }
    var error by rememberSaveable(document.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val colors = LocalHealthColors.current
    val readFailed = stringResource(R.string.doc_pages_error_read)
    val emptyPage = stringResource(R.string.doc_pages_error_empty)
    val addFailed = stringResource(R.string.doc_pages_error_add)
    val reorderFailed = stringResource(R.string.doc_pages_error_reorder)
    val splitFailed = stringResource(R.string.doc_pages_error_split)
    val addPagesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val imports = uris.map { uri ->
                    val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error(readFailed)
                    require(bytes.isNotEmpty()) { emptyPage }
                    DocumentPageImport(bytes, mime)
                }
                repository.addDocumentPages(document.id, imports)
                onChanged()
                onDismiss()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: addFailed
            } finally {
                busy = false
            }
        }
    }
    // Swaps the page at [index] with its neighbour at [other], then reloads the order the repository now holds.
    fun swap(index: Int, other: Int) {
        val ids = ordered.map { it.id }.toMutableList()
        ids[other] = ordered[index].id.also { ids[index] = ordered[other].id }
        busy = true
        scope.launch {
            try {
                repository.reorderDocumentPages(document.id, ids)
                ordered = repository.documentPages(document.id).sortedBy { it.pageIndex }
                onChanged()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: reorderFailed
            } finally {
                busy = false
            }
        }
    }
    FormSheet(stringResource(R.string.doc_pages_title), onDismiss, dismissible = !busy) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            Text(DocumentPageRules.editHint, style = HealthType.body.scaled(), color = colors.t2)
            ordered.forEachIndexed { index, page ->
                val number = index + 1
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val selectLabel = stringResource(R.string.doc_pages_select, number)
                    Checkbox(
                        checked = page.id in splitSelection,
                        onCheckedChange = { checked ->
                            splitSelection = if (checked) splitSelection + page.id else splitSelection - page.id
                        },
                        modifier = Modifier.testTag("document_pages_select_$number").semantics { contentDescription = selectLabel },
                    )
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.doc_pages_page, number), style = HealthType.rowTitle.scaled(), color = colors.t1)
                        Text(stringResource(R.string.doc_pages_size, page.width, page.height), style = HealthType.meta.scaled(), color = colors.t2)
                    }
                    val upLabel = stringResource(R.string.doc_pages_move_up, number)
                    val downLabel = stringResource(R.string.doc_pages_move_down, number)
                    TextAction(
                        stringResource(R.string.doc_pages_up), { swap(index, index - 1) },
                        Modifier.testTag("document_pages_up_$number").semantics { contentDescription = upLabel },
                        enabled = index > 0 && !busy,
                    )
                    TextAction(
                        stringResource(R.string.doc_pages_down), { swap(index, index + 1) },
                        Modifier.testTag("document_pages_down_$number").semantics { contentDescription = downLabel },
                        enabled = index + 1 < ordered.size && !busy,
                    )
                }
            }
            if (ordered.size >= 2) {
                Text(stringResource(R.string.doc_pages_split_heading), style = HealthType.rowTitle.scaled(), color = colors.t1)
                OutlinedTextField(
                    splitTitle, { splitTitle = it }, Modifier.fillMaxWidth().testTag("document_pages_split_title"),
                    label = { Text(stringResource(R.string.doc_pages_split_title)) }, singleLine = true,
                )
                SecondaryButton(
                    stringResource(R.string.doc_pages_split),
                    {
                        busy = true
                        scope.launch {
                            try {
                                repository.splitDocumentPages(document.id, splitSelection.toList(), splitTitle)
                                onChanged()
                                onDismiss()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                error = failure.message ?: splitFailed
                            } finally {
                                busy = false
                            }
                        }
                    },
                    Modifier.testTag("document_pages_split"),
                    enabled = splitSelection.isNotEmpty() && !busy,
                )
            }
            SecondaryButton(
                stringResource(R.string.doc_pages_add),
                { addPagesLauncher.launch(arrayOf("image/jpeg", "image/png", "application/pdf")) },
                Modifier.testTag("document_pages_add"),
                enabled = !busy,
            )
        }
        error?.let { Text(it, Modifier.testTag("document_pages_error"), style = HealthType.meta.scaled(), color = colors.crit) }
        PrimaryButton(stringResource(R.string.doc_pages_done), onDismiss, Modifier.fillMaxWidth().testTag("document_pages_done"), enabled = !busy)
    }
}

fun pagesEditable(document: HealthDocument): Boolean =
    document.status in setOf(DocumentStatus.CAPTURED, DocumentStatus.NEEDS_REVIEW)
