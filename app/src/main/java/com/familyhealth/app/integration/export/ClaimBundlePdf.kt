package com.familyhealth.app.integration.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class ClaimBundlePdf(private val context: Context) {
    data class Export(val pdf: File, val csv: File)

    fun create(export: ClaimBundleExport): Export {
        val outputDirectory = File(context.cacheDir, "exports").apply { mkdirs() }
        val key = UUID.randomUUID().toString().take(8)
        val pdfOutput = File(outputDirectory, "claim-${safe(export.event.id)}-$key.pdf")
        val csvOutput = File(outputDirectory, "claim-${safe(export.event.id)}-$key-bills.csv")
        csvOutput.writeText(ClaimBundleBuilder.billsCsv(export))
        val document = PdfDocument()
        try {
            var pageNumber = 0
            pageNumber = drawCover(document, export, pageNumber)
            export.entries.forEach { entry ->
                pageNumber = drawDivider(document, entry, pageNumber)
                pageNumber = appendOriginal(document, entry.document, pageNumber)
            }
            pdfOutput.outputStream().buffered().use { stream -> document.writeTo(stream) }
        } finally {
            document.close()
        }
        return Export(pdf = pdfOutput, csv = csvOutput)
    }

    private fun drawCover(document: PdfDocument, export: ClaimBundleExport, startPage: Int): Int {
        val lines = coverLines(export)
        var pageNumber = startPage
        var index = 0
        while (index < lines.size || pageNumber == startPage) {
            pageNumber++
            val page = document.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, pageNumber).create())
            val canvas = page.canvas
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(22, 33, 31) }
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            paint.textSize = if (pageNumber == startPage + 1) 22f else 16f
            canvas.drawText(
                if (export.isSample) "Insurance claim bundle — SAMPLE"
                else if (pageNumber == startPage + 1) "Insurance claim bundle"
                else "Insurance claim bundle — continued",
                MARGIN,
                48f,
                paint,
            )
            paint.typeface = Typeface.DEFAULT
            paint.textSize = 10f
            canvas.drawText("Page ${pageNumber - startPage}", A4_WIDTH - MARGIN - 48f, A4_HEIGHT - 22f, paint)
            var y = if (pageNumber == startPage + 1) 78f else 68f
            val available = A4_HEIGHT - 56f
            while (index < lines.size && y < available) {
                val line = lines[index]
                paint.typeface = if (line.heading) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
                paint.textSize = if (line.heading) 12f else 9.5f
                paint.color = if (line.warning) Color.rgb(120, 90, 20) else Color.rgb(22, 33, 31)
                canvas.drawText(line.text, MARGIN, y, paint)
                y += line.height
                index++
            }
            document.finishPage(page)
            if (index >= lines.size) break
        }
        return pageNumber
    }

    private fun drawDivider(document: PdfDocument, entry: ClaimBundleDocumentEntry, startPage: Int): Int {
        val pageNumber = startPage + 1
        val page = document.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, pageNumber).create())
        val canvas = page.canvas
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(22, 33, 31) }
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.textSize = 16f
        canvas.drawText(entry.document.title, MARGIN, 72f, paint)
        paint.typeface = Typeface.DEFAULT
        paint.textSize = 11f
        canvas.drawText(
            "${entry.document.type.name.lowercase().replace('_', ' ')} · ${entry.document.documentDate}",
            MARGIN,
            92f,
            paint,
        )
        entry.bill?.let { bill ->
            canvas.drawText(
                "Amount ${bill.amount} ${bill.currency} · Claim ${bill.insuranceClaimStatus.name}",
                MARGIN,
                110f,
                paint,
            )
        }
        paint.color = Color.rgb(120, 120, 118)
        canvas.drawText("Original pages follow.", MARGIN, 132f, paint)
        document.finishPage(page)
        return pageNumber
    }

    private fun appendOriginal(document: PdfDocument, sourceDocument: com.familyhealth.app.domain.model.HealthDocument, startPage: Int): Int {
        val source = File(sourceDocument.originalLocalPath)
        return when (sourceDocument.originalMimeType.lowercase()) {
            "application/pdf" -> appendPdfPages(document, source, startPage)
            "image/jpeg", "image/jpg", "image/png" -> appendImagePage(document, source, startPage)
            else -> appendImagePage(document, source, startPage)
        }
    }

    private fun appendPdfPages(document: PdfDocument, source: File, startPage: Int): Int {
        var pageNumber = startPage
        val descriptor = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)
        PdfRenderer(descriptor).use { renderer ->
            for (index in 0 until renderer.pageCount) {
                renderer.openPage(index).use { page ->
                    pageNumber++
                    val bitmap = renderPdfPage(page)
                    try {
                        val pageInfo = PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, pageNumber).create()
                        val outPage = document.startPage(pageInfo)
                        drawBitmapFit(outPage.canvas, bitmap)
                        document.finishPage(outPage)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
        return pageNumber
    }

    private fun appendImagePage(document: PdfDocument, source: File, startPage: Int): Int {
        val bitmap = decodeImage(source)
        return try {
            val pageNumber = startPage + 1
            val page = document.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, pageNumber).create())
            drawBitmapFit(page.canvas, bitmap)
            document.finishPage(page)
            pageNumber
        } finally {
            bitmap.recycle()
        }
    }

    private fun renderPdfPage(page: PdfRenderer.Page): Bitmap {
        val scale = CONTENT_WIDTH / max(page.width, page.height).coerceAtLeast(1)
        val width = (page.width * scale).roundToInt().coerceAtLeast(1)
        val height = (page.height * scale).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bitmap
    }

    private fun decodeImage(source: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image" }
        var sampleSize = 1
        while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > 2400) sampleSize *= 2
        return BitmapFactory.decodeFile(source.absolutePath, BitmapFactory.Options().apply { inSampleSize = sampleSize })
            ?: error("Could not decode image")
    }

    private fun drawBitmapFit(canvas: android.graphics.Canvas, bitmap: Bitmap) {
        val scale = min(CONTENT_WIDTH / bitmap.width, CONTENT_HEIGHT / bitmap.height)
        val width = bitmap.width * scale
        val height = bitmap.height * scale
        val left = MARGIN + (CONTENT_WIDTH - width) / 2f
        val top = 56f + (CONTENT_HEIGHT - height) / 2f
        canvas.drawBitmap(bitmap, null, RectF(left, top, left + width, top + height), null)
    }

    private fun coverLines(export: ClaimBundleExport): List<CoverLine> = buildList {
        add(CoverLine(export.event.title, heading = true))
        add(CoverLine("${export.person.name} · ${export.event.startDate}${export.event.endDate?.let { " to $it" }.orEmpty()}"))
        if (export.event.hospitalName.isNotBlank()) add(CoverLine(export.event.hospitalName))
        add(CoverLine("Exported ${java.time.Instant.ofEpochMilli(export.generatedAt)}"))
        add(CoverLine("", height = 8f))
        add(
            CoverLine(
                "Includes only human-confirmed bills, prescriptions and reports for this event. Draft or unreviewed records are excluded.",
                warning = true,
                height = 24f,
            ),
        )
        add(CoverLine("Related family members' records are not included.", warning = true, height = 16f))
        add(CoverLine("", height = 8f))
        add(CoverLine("Bill summary", heading = true))
        if (export.bills.isEmpty()) {
            add(CoverLine("No structured bill rows linked to this event."))
        } else {
            export.bills.forEach { bill ->
                add(CoverLine("${bill.date} · ${bill.amount} ${bill.currency} · ${bill.insuranceClaimStatus.name}"))
            }
        }
        add(CoverLine("", height = 8f))
        add(CoverLine("Merged documents (${export.entries.size})", heading = true))
        export.entries.forEach { entry ->
            add(CoverLine("${entry.document.documentDate} — ${entry.document.title}"))
        }
    }

    private data class CoverLine(
        val text: String,
        val heading: Boolean = false,
        val warning: Boolean = false,
        val height: Float = if (heading) 18f else 12f,
    )

    private fun safe(value: String): String = value.replace(Regex("[^A-Za-z0-9_-]"), "-").take(48)

    private companion object {
        const val A4_WIDTH = 595
        const val A4_HEIGHT = 842
        const val MARGIN = 40f
        const val CONTENT_WIDTH = A4_WIDTH - MARGIN * 2
        const val CONTENT_HEIGHT = A4_HEIGHT - 112f
    }
}
