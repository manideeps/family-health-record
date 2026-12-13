package com.familyhealth.app.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.familyhealth.app.R
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.integration.documents.DocumentFetcher
import com.familyhealth.app.integration.documents.FetchFailure
import com.familyhealth.app.integration.documents.OriginalAvailability
import com.familyhealth.app.ui.design.DestructiveAction
import com.familyhealth.app.ui.design.HealthTopBar
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.TopBarAction
import com.familyhealth.app.ui.design.scaled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private fun FetchFailure.messageRes(): Int = when (this) {
    FetchFailure.NeedsDriveSignIn -> R.string.doc_original_problem_signin
    FetchFailure.Network -> R.string.doc_original_problem_network
    FetchFailure.DriveError -> R.string.doc_original_problem_drive
    FetchFailure.Unverified -> R.string.doc_original_problem_unverified
    FetchFailure.Storage -> R.string.doc_original_problem_storage
}

@Composable
private fun OriginalProblem(text: String, tag: String, onRetry: () -> Unit) {
    Column(
        Modifier.padding(Space.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Text(text, Modifier.testTag(tag), style = HealthType.body.scaled(), color = LocalHealthColors.current.t1)
        TextAction(stringResource(R.string.doc_original_retry), onRetry, Modifier.testTag("document_preview_retry"))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocumentPreview(
    document: HealthDocument,
    onClose: () -> Unit,
    onShare: () -> Unit,
    onHistory: (() -> Unit)? = null,
    onEditMetadata: (() -> Unit)? = null,
    onManagePages: (() -> Unit)? = null,
    /** Asks the caller to delete the document (it shows the confirmation); null hides the action. */
    onDelete: (() -> Unit)? = null,
    /**
     * Gets the file from Drive when this phone does not have it (a document captured on another phone). Null shows the file
     * at `originalLocalPath` as it is, which is what a document captured on this phone has.
     */
    originalFetcher: DocumentFetcher? = null,
) {
    var page by rememberSaveable(document.id) { mutableStateOf(0) }
    var pageCount by remember { mutableIntStateOf(1) }
    var error by remember { mutableStateOf<String?>(null) }
    var fetchAttempt by remember(document.id) { mutableIntStateOf(0) }
    val displayFailure = stringResource(R.string.viewer_error)
    // Keyed on the Drive file id, so a document that was waiting for the other phone is fetched as soon as the id syncs in.
    val original by produceState<OriginalAvailability?>(null, document.id, document.driveFileId, fetchAttempt) {
        value = null
        value = originalFetcher?.ensureLocalOriginal(document)
            ?: OriginalAvailability.Ready(File(document.originalLocalPath), document.originalMimeType, true)
    }
    val ready = original as? OriginalAvailability.Ready
    val bitmap by produceState<Bitmap?>(null, document.id, page, ready?.file) {
        value = null
        error = null
        val source = ready ?: return@produceState
        try {
            value = withContext(Dispatchers.IO) {
                val file = source.file
                if (source.mimeType == "application/pdf") {
                    PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                        pageCount = renderer.pageCount
                        renderer.openPage(page).use { pdfPage ->
                            val width = 1500
                            Bitmap.createBitmap(width, (width * pdfPage.height.toFloat() / pdfPage.width).toInt(), Bitmap.Config.ARGB_8888).also {
                                it.eraseColor(android.graphics.Color.WHITE)
                                pdfPage.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    }
                } else {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, bounds)
                    val options = BitmapFactory.Options().apply { inSampleSize = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 2000) }
                    BitmapFactory.decodeFile(file.absolutePath, options) ?: error("Invalid image")
                }
            }
        } catch (_: Exception) { error = displayFailure }
    }
    var scale by remember(page) { mutableFloatStateOf(1f) }
    var x by remember(page) { mutableFloatStateOf(0f) }
    var y by remember(page) { mutableFloatStateOf(0f) }
    val colors = LocalHealthColors.current
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.bg) {
            Column(Modifier.systemBarsPadding()) {
                HealthTopBar(
                    title = document.title,
                    onBack = onClose,
                    actions = {
                        onEditMetadata?.let { edit ->
                            TopBarAction(Icons.Outlined.Edit, stringResource(R.string.viewer_edit), edit, Modifier.testTag("document_preview_edit"))
                        }
                        TopBarAction(Icons.Outlined.Share, stringResource(R.string.viewer_share), onShare, Modifier.testTag("document_preview_share"))
                    },
                )
                if (onHistory != null || onManagePages != null || onDelete != null) FlowRow(Modifier.fillMaxWidth().padding(horizontal = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    onHistory?.let { history -> TextAction(stringResource(R.string.viewer_history), history, Modifier.testTag("document_preview_history")) }
                    onManagePages?.let { manage -> TextAction(stringResource(R.string.viewer_pages), manage, Modifier.testTag("document_preview_pages")) }
                    onDelete?.let { delete ->
                        DestructiveAction(stringResource(R.string.doc_delete_action), delete, Modifier.testTag("document_preview_delete"), icon = Icons.Outlined.Delete)
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().pointerInput(page) {
                    detectTransformGestures { _, pan, zoom, _ -> scale = (scale * zoom).coerceIn(1f, 5f); x += pan.x; y += pan.y }
                }, contentAlignment = Alignment.Center) {
                    val image = bitmap
                    val availability = original
                    if (image != null) Image(image.asImageBitmap(), stringResource(R.string.viewer_page_description, page + 1), Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = x, translationY = y))
                    else if (availability is OriginalAvailability.WaitingForOtherPhone) OriginalProblem(stringResource(R.string.doc_original_waiting), "document_preview_waiting") { fetchAttempt++ }
                    else if (availability is OriginalAvailability.Failed) OriginalProblem(stringResource(availability.reason.messageRes()), "document_preview_fetch_failed") { fetchAttempt++ }
                    else if (error != null) Text(error!!, Modifier.padding(Space.xxl), style = HealthType.body.scaled(), color = colors.t1)
                    else if (availability == null) Column(Modifier.padding(Space.xxl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.m)) {
                        CircularProgressIndicator()
                        if (originalFetcher != null) Text(stringResource(R.string.doc_original_downloading), Modifier.testTag("document_preview_downloading"), style = HealthType.body.scaled(), color = colors.t2)
                    } else CircularProgressIndicator()
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = Space.s, vertical = Space.s), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    TextAction(stringResource(R.string.viewer_previous), { page-- }, Modifier.testTag("document_preview_previous"), enabled = page > 0)
                    Text(stringResource(R.string.viewer_page_of, page + 1, pageCount), style = HealthType.body.scaled(), color = colors.t1)
                    TextAction(stringResource(R.string.viewer_next), { page++ }, Modifier.testTag("document_preview_next"), enabled = page + 1 < pageCount)
                }
            }
        }
    }
}
