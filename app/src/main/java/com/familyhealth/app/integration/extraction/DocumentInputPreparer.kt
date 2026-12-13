package com.familyhealth.app.integration.extraction

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.repository.ExtractionJobInput
import com.familyhealth.app.integration.gemini.ExtractionDocumentType
import com.familyhealth.app.integration.gemini.ExtractionInput
import com.familyhealth.app.integration.gemini.ExtractionPersonContext
import com.familyhealth.app.domain.logic.LabAliasResolver
import com.familyhealth.app.integration.gemini.GeminiImage
import com.familyhealth.app.integration.gemini.LabCatalogHint
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.Period
import kotlin.math.max
import kotlin.math.roundToInt

class DocumentInputPreparer(private val context: Context) {
    init {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    fun prepare(job: ExtractionJobInput): ExtractionInput {
        val file = File(job.document.originalLocalPath)
        require(file.isFile && file.length() > 0L) { "Original document is missing" }
        val type = job.document.type.toExtractionType()
        val handwritten = type in HANDWRITTEN_TYPES
        val extractedPdfText = if (
            job.document.originalMimeType == PDF_MIME && type in TEXT_PREFERRED_TYPES
        ) {
            extractPdfText(file).takeIf { it.length >= MIN_TEXT_LENGTH }
        } else {
            null
        }
        val images = when {
            extractedPdfText != null -> emptyList()
            job.document.originalMimeType == PDF_MIME -> renderPdf(file, if (handwritten) 2_600 else 2_000)
            else -> listOf(readImage(file, if (handwritten) 2_600 else 2_000))
        }

        return ExtractionInput(
            documentId = job.document.id,
            documentType = type,
            person = ExtractionPersonContext(
                name = job.person.name,
                dateOfBirth = job.person.dateOfBirth,
                sex = job.person.sex.name,
                ageToday = ageDescription(job.person.dateOfBirth),
            ),
            today = LocalDate.now().toString(),
            visitDate = job.document.documentDate,
            isHandwritten = handwritten,
            text = extractedPdfText ?: job.document.ocrText?.takeIf { it.isNotBlank() && images.isEmpty() },
            images = images,
            knownMedicines = KnownMedicineHints.build(job.knownMedicines, job.customMedicines),
            labCatalog = LabAliasResolver.catalogHints(job.labCatalog, job.labAliases, job.facilityId),
        )
    }

    private fun extractPdfText(file: File): String = runCatching {
        PDDocument.load(file).use { document -> PDFTextStripper().getText(document).trim() }
    }.getOrDefault("")

    private fun renderPdf(file: File, longEdge: Int): List<GeminiImage> {
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return PdfRenderer(descriptor).use { renderer ->
            buildList(renderer.pageCount) {
                for (index in 0 until renderer.pageCount) {
                    renderer.openPage(index).use { page ->
                        val scale = longEdge.toFloat() / max(page.width, page.height).coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(
                            (page.width * scale).roundToInt().coerceAtLeast(1),
                            (page.height * scale).roundToInt().coerceAtLeast(1),
                            Bitmap.Config.ARGB_8888,
                        )
                        try {
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            add(GeminiImage(JPEG_MIME, bitmap.toJpeg()))
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            }
        }
    }

    private fun readImage(file: File, longEdge: Int): GeminiImage {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image" }
        var sample = 1
        while (max(bounds.outWidth / sample, bounds.outHeight / sample) > longEdge * 2) sample *= 2
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: error("Image could not be decoded")
        val scale = (longEdge.toFloat() / max(decoded.width, decoded.height)).coerceAtMost(1f)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).roundToInt(),
                (decoded.height * scale).roundToInt(),
                true,
            )
        } else decoded
        return try {
            GeminiImage(JPEG_MIME, scaled.toJpeg())
        } finally {
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
        }
    }

    private fun Bitmap.toJpeg(): ByteArray = ByteArrayOutputStream().use { output ->
        check(compress(Bitmap.CompressFormat.JPEG, 85, output))
        output.toByteArray()
    }

    private fun ageDescription(dateOfBirth: String): String? = runCatching {
        val period = Period.between(LocalDate.parse(dateOfBirth), LocalDate.now())
        when {
            period.years > 0 -> "${period.years} years ${period.months} months"
            period.months > 0 -> "${period.months} months ${period.days} days"
            else -> "${period.days} days"
        }
    }.getOrNull()

    private fun DocumentType.toExtractionType() = ExtractionDocumentType.valueOf(name)

    private companion object {
        const val PDF_MIME = "application/pdf"
        const val JPEG_MIME = "image/jpeg"
        const val MIN_TEXT_LENGTH = 40
        val HANDWRITTEN_TYPES = setOf(
            ExtractionDocumentType.PRESCRIPTION,
            ExtractionDocumentType.VISIT_SHEET,
            ExtractionDocumentType.GROWTH_SHEET,
        )
        val TEXT_PREFERRED_TYPES = setOf(
            ExtractionDocumentType.LAB_REPORT,
            ExtractionDocumentType.BILL,
            ExtractionDocumentType.IMAGING_REPORT,
            ExtractionDocumentType.DISCHARGE_SUMMARY,
        )
    }
}
