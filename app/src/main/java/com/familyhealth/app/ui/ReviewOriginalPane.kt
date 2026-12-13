package com.familyhealth.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.familyhealth.app.R
import com.familyhealth.app.domain.model.DocumentPage
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.review.ReviewRegion
import com.familyhealth.app.ui.design.FormSheet
import com.familyhealth.app.ui.design.HealthType
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.Radius
import com.familyhealth.app.ui.design.Space
import com.familyhealth.app.ui.design.TextAction
import com.familyhealth.app.ui.design.scaled
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Decodes document pages for Review's original pane. Blocking: call it from `Dispatchers.IO`. */
internal object ReviewOriginalImages {
    class Loaded(val bitmap: Bitmap, val pageCount: Int)

    /**
     * Page [index] of [document] with its longest edge near [maxEdge] px. The stored page images are used when the
     * document has them (PDF pages are already rendered to images at import); otherwise the original file is read.
     */
    fun load(document: HealthDocument, pages: List<DocumentPage>, index: Int, maxEdge: Int): Loaded {
        val ordered = pages.sortedBy { it.pageIndex }
        if (ordered.isNotEmpty()) {
            val page = ordered[index.coerceIn(0, ordered.lastIndex)]
            val pageFile = File(page.localPath)
            // Page images never reach Drive: on a phone that did not capture the document the rows exist without files,
            // so the original (if it is here) is read instead.
            if (pageFile.isFile) return Loaded(decodeImage(pageFile, maxEdge), ordered.size)
        }
        val original = File(document.originalLocalPath)
        return if (document.originalMimeType == "application/pdf") renderPdf(original, index, maxEdge)
        else Loaded(decodeImage(original, maxEdge), 1)
    }

    private fun decodeImage(file: File, maxEdge: Int): Bitmap {
        require(file.isFile) { "Missing page file" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (longest / (sample * 2) >= maxEdge) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, options) ?: error("Invalid image")
    }

    private fun renderPdf(file: File, index: Int, maxEdge: Int): Loaded {
        require(file.isFile) { "Missing original file" }
        return PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
            renderer.openPage(index.coerceIn(0, renderer.pageCount - 1)).use { page ->
                val width = maxEdge.coerceIn(300, 1500)
                val bitmap = Bitmap.createBitmap(width, (width * page.height.toFloat() / page.width).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                Loaded(bitmap, renderer.pageCount)
            }
        }
    }
}

private sealed interface OriginalPageState {
    data object Loading : OriginalPageState
    data object Failed : OriginalPageState
    class Ready(val loaded: ReviewOriginalImages.Loaded) : OriginalPageState
}

@Composable
private fun rememberOriginalPage(document: HealthDocument, pages: List<DocumentPage>, index: Int, maxEdge: Int): OriginalPageState {
    val pageFiles = remember(pages) { pages.sortedBy { it.pageIndex }.map { it.localPath } }
    val state by produceState<OriginalPageState>(OriginalPageState.Loading, document.id, document.originalLocalPath, pageFiles, index, maxEdge) {
        value = OriginalPageState.Loading
        value = try {
            OriginalPageState.Ready(withContext(Dispatchers.IO) { ReviewOriginalImages.load(document, pages, index, maxEdge) })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            OriginalPageState.Failed
        } catch (_: OutOfMemoryError) {
            OriginalPageState.Failed
        }
    }
    return state
}

/**
 * The original, pinned above the form (DESIGN-V3 R-8 v1) as a slim strip: a small thumbnail of the top of the first page
 * (at most 112 dp, and at most [maxImageHeight]) beside "Whole page" and a "Hide original" toggle that stays reachable
 * when collapsed. The thumbnail also steps aside while the keyboard is up, so the field being typed in keeps its room.
 * Row-level crops are not part of v1.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReviewOriginalPane(
    document: HealthDocument,
    pages: List<DocumentPage>,
    collapsed: Boolean,
    onCollapsedChange: (Boolean) -> Unit,
    onWholePage: () -> Unit,
    maxImageHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = LocalHealthColors.current
    val showImage = !collapsed && !WindowInsets.isImeVisible
    val thumbnailHeight = maxImageHeight.coerceAtMost(112.dp)
    Column(modifier.fillMaxWidth().background(colors.s1).testTag("review_original_pane")) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.xs),
            horizontalArrangement = Arrangement.spacedBy(Space.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showImage) {
                val page = rememberOriginalPage(document, pages, index = 0, maxEdge = 600)
                Box(
                    Modifier.width(thumbnailHeight * 0.8f).height(thumbnailHeight)
                        .clip(RoundedCornerShape(Radius.control)).background(colors.s2)
                        .clickable(onClick = onWholePage),
                    contentAlignment = Alignment.Center,
                ) {
                    when (page) {
                        is OriginalPageState.Ready -> Image(
                            page.loaded.bitmap.asImageBitmap(),
                            contentDescription = stringResource(R.string.review_original_description),
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter,
                        )
                        OriginalPageState.Loading -> CircularProgressIndicator(Modifier.size(24.dp))
                        OriginalPageState.Failed -> Text(
                            stringResource(R.string.review_original_unavailable),
                            Modifier.padding(Space.xs), style = HealthType.meta.scaled(), color = colors.t2,
                        )
                    }
                }
            }
            Column(
                Modifier.weight(1f),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(Space.xs, Alignment.CenterVertically),
            ) {
                TextAction(stringResource(R.string.review_whole_page), onWholePage, Modifier.testTag("review_whole_page"))
                TextAction(
                    stringResource(if (collapsed) R.string.review_original_show else R.string.review_original_hide),
                    { onCollapsedChange(!collapsed) },
                    Modifier.testTag("review_original_toggle"),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
    }
}

/**
 * The whole page in a kit sheet, so it opens over the editor without leaving its composition (form state is kept).
 * Multi-page documents step page by page; the page number is saved with the sheet.
 *
 * "Show on page" opens it at [initialPage] (0-based) with [highlight], a box in 0..1 of that page, drawn over the image
 * and scrolled into view. The box is drawn only while its own page is showing.
 */
@Composable
internal fun ReviewWholePageSheet(
    document: HealthDocument,
    pages: List<DocumentPage>,
    initialPage: Int = 0,
    highlight: ReviewRegion? = null,
    onDismiss: () -> Unit,
) {
    val colors = LocalHealthColors.current
    var index by rememberSaveable(document.id) { mutableIntStateOf(initialPage.coerceAtLeast(0)) }
    val page = rememberOriginalPage(document, pages, index, maxEdge = 2000)
    var count by remember(document.id) { mutableIntStateOf(maxOf(pages.size, document.pageCount, 1)) }
    if (page is OriginalPageState.Ready) count = page.loaded.pageCount
    // A page number past the end (the count was not known until the file loaded) lands on the last page.
    LaunchedEffect(page) {
        if (page is OriginalPageState.Ready && index >= page.loaded.pageCount) index = page.loaded.pageCount - 1
    }
    val scroll = rememberScrollState()
    FormSheet(stringResource(R.string.review_whole_page_title), onDismiss) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(scroll).testTag("review_whole_page_sheet"),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            when (page) {
                is OriginalPageState.Ready -> {
                    val shown = highlight?.takeIf { it.page == index }
                    var imageHeight by remember { mutableIntStateOf(0) }
                    val margin = with(LocalDensity.current) { 96.dp.toPx() }
                    Box(Modifier.fillMaxWidth().onSizeChanged { imageHeight = it.height }) {
                        Image(
                            page.loaded.bitmap.asImageBitmap(),
                            contentDescription = stringResource(R.string.viewer_page_description, index + 1),
                            modifier = Modifier.fillMaxWidth(),
                            contentScale = ContentScale.FillWidth,
                        )
                        if (shown != null) {
                            val description = stringResource(R.string.review_whole_page_highlight_description)
                            Canvas(Modifier.matchParentSize().semantics { contentDescription = description }.testTag("review_whole_page_highlight")) {
                                // The image fills the width, so 0..1 of the page is 0..1 of this box in both directions.
                                val topLeft = Offset((shown.x * size.width).toFloat(), (shown.y * size.height).toFloat())
                                val box = Size((shown.width * size.width).toFloat(), (shown.height * size.height).toFloat())
                                drawRect(colors.acc.copy(alpha = 0.18f), topLeft, box)
                                drawRect(colors.acc, topLeft, box, style = Stroke(width = 3.dp.toPx()))
                            }
                        }
                    }
                    // Brings the box into view once the image has its height; the scroll state clamps to the page.
                    LaunchedEffect(shown, imageHeight) {
                        if (shown != null && imageHeight > 0) scroll.scrollTo((shown.y * imageHeight - margin).toInt().coerceAtLeast(0))
                    }
                }
                OriginalPageState.Loading -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                OriginalPageState.Failed -> Text(
                    stringResource(R.string.review_original_unavailable), style = HealthType.body.scaled(), color = colors.t2,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextAction(stringResource(R.string.viewer_previous), { index-- }, Modifier.testTag("review_whole_page_previous"), enabled = index > 0)
            Text(stringResource(R.string.viewer_page_of, index + 1, count), style = HealthType.body.scaled(), color = colors.t1)
            TextAction(stringResource(R.string.viewer_next), { index++ }, Modifier.testTag("review_whole_page_next"), enabled = index + 1 < count)
        }
        TextAction(stringResource(R.string.review_whole_page_close), onDismiss, Modifier.testTag("review_whole_page_close"))
    }
}
