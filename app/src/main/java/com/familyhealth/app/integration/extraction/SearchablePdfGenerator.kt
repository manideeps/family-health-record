package com.familyhealth.app.integration.extraction

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class SearchablePdfGenerator(private val context: Context) {
    init {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    suspend fun generate(documentId: String, source: File, mimeType: String): SearchablePdfResult =
        withContext(Dispatchers.IO) {
            require(source.isFile && source.length() > 0L)
            if (mimeType == PDF_MIME) {
                nativePdfText(source)?.let { text ->
                    return@withContext SearchablePdfResult(source, text, reusedOriginal = true)
                }
            }

            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                val output = outputFile(documentId)
                val recognizedText = mutableListOf<String>()
                val outputDocument = PDDocument()
                try {
                    if (mimeType == PDF_MIME) {
                        forEachRenderedPdfPage(source) { bitmap ->
                            val recognized = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
                            recognizedText += recognized.text.trim()
                            addSearchablePage(outputDocument, bitmap, recognized)
                        }
                    } else {
                        val bitmap = decodeImage(source)
                        try {
                            val recognized = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
                            recognizedText += recognized.text.trim()
                            addSearchablePage(outputDocument, bitmap, recognized)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                    output.parentFile?.mkdirs()
                    outputDocument.save(output)
                } finally {
                    outputDocument.close()
                }
                SearchablePdfResult(
                    file = output,
                    ocrText = recognizedText.joinToString("\n\n").trim(),
                    reusedOriginal = false,
                )
            } finally {
                recognizer.close()
            }
        }

    private fun nativePdfText(source: File): String? = runCatching {
        PDDocument.load(source).use { document ->
            PDFTextStripper().getText(document).trim().takeIf { it.length >= MIN_TEXT_LENGTH }
        }
    }.getOrNull()

    private suspend fun forEachRenderedPdfPage(source: File, block: suspend (Bitmap) -> Unit) {
        val descriptor = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)
        PdfRenderer(descriptor).use { renderer ->
            for (index in 0 until renderer.pageCount) {
                renderer.openPage(index).use { page ->
                    val scale = TARGET_LONG_EDGE.toFloat() / max(page.width, page.height).coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(
                        (page.width * scale).roundToInt().coerceAtLeast(1),
                        (page.height * scale).roundToInt().coerceAtLeast(1),
                        Bitmap.Config.ARGB_8888,
                    )
                    try {
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        block(bitmap)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    private fun decodeImage(source: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image" }
        var sampleSize = 1
        while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > TARGET_LONG_EDGE * 2) {
            sampleSize *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            source.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sampleSize },
        ) ?: error("Image could not be decoded")
        val scale = (TARGET_LONG_EDGE.toFloat() / max(decoded.width, decoded.height)).coerceAtMost(1f)
        if (scale >= 1f) return decoded
        return Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * scale).roundToInt(),
            (decoded.height * scale).roundToInt(),
            true,
        ).also { decoded.recycle() }
    }

    private fun addSearchablePage(document: PDDocument, bitmap: Bitmap, recognized: Text) {
        val pageSize = fitPage(bitmap.width, bitmap.height)
        val page = PDPage(pageSize)
        document.addPage(page)
        PDPageContentStream(document, page).use { stream ->
            val image = LosslessFactory.createFromImage(document, bitmap)
            stream.drawImage(image, 0f, 0f, pageSize.width, pageSize.height)
            stream.setRenderingMode(RenderingMode.NEITHER)
            recognized.textBlocks.flatMap { it.lines }.flatMap { it.elements }.forEach { element ->
                addInvisibleText(stream, element.text, element.boundingBox, bitmap, pageSize)
            }
        }
    }

    private fun addInvisibleText(
        stream: PDPageContentStream,
        rawText: String,
        bounds: Rect?,
        bitmap: Bitmap,
        pageSize: PDRectangle,
    ) {
        if (bounds == null || bounds.width() <= 0 || bounds.height() <= 0) return
        val text = rawText.filter { character ->
            character >= ' ' && runCatching { PDType1Font.HELVETICA.encode(character.toString()) }.isSuccess
        }.trim()
        if (text.isEmpty()) return
        val scaleX = pageSize.width / bitmap.width
        val scaleY = pageSize.height / bitmap.height
        val x = bounds.left * scaleX
        val y = pageSize.height - bounds.bottom * scaleY
        val fontSize = (bounds.height() * scaleY).coerceIn(3f, 36f)
        runCatching {
            stream.beginText()
            stream.setFont(PDType1Font.HELVETICA, fontSize)
            stream.newLineAtOffset(x, y)
            stream.showText(text)
            stream.endText()
        }.onFailure {
            runCatching { stream.endText() }
        }
    }

    private fun fitPage(width: Int, height: Int): PDRectangle {
        val maxDimension = 1_440f
        val scale = (maxDimension / max(width, height)).coerceAtMost(1f)
        return PDRectangle(width * scale, height * scale)
    }

    private fun outputFile(documentId: String): File {
        require(documentId.matches(Regex("[A-Za-z0-9_-]{1,100}")))
        return File(context.filesDir, "documents/searchable/$documentId.pdf")
    }

    private companion object {
        const val PDF_MIME = "application/pdf"
        const val MIN_TEXT_LENGTH = 40
        const val TARGET_LONG_EDGE = 2_000
    }
}

data class SearchablePdfResult(
    val file: File,
    val ocrText: String,
    val reusedOriginal: Boolean,
)
