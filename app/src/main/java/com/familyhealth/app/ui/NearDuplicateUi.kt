package com.familyhealth.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.familyhealth.app.domain.logic.NearDuplicateRules
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.repository.HealthRepository
import kotlinx.coroutines.launch

@Composable
fun NearDuplicateMergeDialog(
    source: HealthDocument,
    matches: List<NearDuplicateRules.Match>,
    repository: HealthRepository,
    onDismiss: () -> Unit,
    onMerged: () -> Unit,
) {
    if (matches.isEmpty()) return
    var error by remember(source.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Similar record found") },
        text = {
            Column {
                Meta(NearDuplicateRules.hint)
                matches.forEach { match ->
                    ItemTitle(match.document.title)
                    Meta("${formatDocumentDate(match.document)} · ${(match.overlapRatio * 100).toInt()}% overlap · ${match.summary}")
                }
                error?.let { Meta(it) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val mergeTarget = matches.first().document
                    scope.launch {
                        runCatching { repository.mergeNearDuplicateDocuments(source.id, mergeTarget.id) }
                            .onSuccess { onMerged(); onDismiss() }
                            .onFailure { error = it.message ?: "Could not merge these records." }
                    }
                },
                modifier = Modifier.testTag("near_duplicate_merge"),
            ) { Text("Merge into this review") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("near_duplicate_keep_both")) { Text("Keep both") }
        },
    )
}

@Composable
fun CaptureNearDuplicateDialog(
    similar: HealthDocument,
    onDismiss: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Similar record recently confirmed") },
    text = {
        Meta("You captured a similar ${similar.type.label()} on ${formatDate(similar.documentDate)} (${similar.title}). This is a reminder only; your new capture is still saved separately.")
    },
    confirmButton = {
        TextButton(onClick = onDismiss, modifier = Modifier.testTag("capture_near_duplicate_ok")) { Text("OK") }
    },
)
