package com.familyhealth.app.integration.export

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID

class VaccineCardPdf(private val context: Context) {
    fun create(card: VaccineCardExport): File {
        val outputDirectory = File(context.cacheDir, "exports").apply { mkdirs() }
        val output = File(
            outputDirectory,
            "vaccine-card-${safe(card.shortId)}-${safe(card.generatedDate)}-${UUID.randomUUID()}.pdf",
        )
        val document = PdfDocument()
        try {
            val pageLines = paginate(cardLines(card))
            pageLines.forEachIndexed { pageIndex, lines ->
                val pageNumber = pageIndex + 1
                val page = document.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, pageNumber).create())
                val canvas = page.canvas
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(22, 33, 31) }
                paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                paint.textSize = if (pageIndex == 0) 22f else 16f
                canvas.drawText(
                    if (card.isSample) "Vaccination record — SAMPLE" else if (pageIndex == 0) "Vaccination record" else "Vaccination record — continued",
                    MARGIN,
                    48f,
                    paint,
                )
                paint.textSize = 10f
                canvas.drawText("ID ${card.shortId}", A4_WIDTH - MARGIN - 95f, 48f, paint)
                canvas.drawText("Page $pageNumber of ${pageLines.size}", A4_WIDTH - MARGIN - 72f, A4_HEIGHT - 22f, paint)
                if (pageIndex == 0) {
                    paint.textSize = 15f
                    canvas.drawText(card.personName, MARGIN, 73f, paint)
                    paint.typeface = Typeface.DEFAULT
                    paint.textSize = 10f
                    canvas.drawText("DOB ${formatDate(card.dateOfBirth)}  •  Exported ${formatDate(card.generatedDate)}", MARGIN, 90f, paint)
                    paint.color = Color.rgb(120, 90, 20)
                    canvas.drawText("Due and skipped doses are not included. Verify against your paediatrician and physical card.", MARGIN, 105f, paint)
                } else {
                    paint.typeface = Typeface.DEFAULT
                    paint.textSize = 10f
                    paint.color = Color.rgb(22, 33, 31)
                    canvas.drawText("${card.personName}  •  Exported ${formatDate(card.generatedDate)}", MARGIN, 68f, paint)
                }
                paint.color = Color.rgb(28, 28, 26)
                canvas.drawRect(MARGIN, PAGE_CONTENT_TOP - 10f, A4_WIDTH - MARGIN, PAGE_CONTENT_TOP - 7f, paint)
                var y = PAGE_CONTENT_TOP + 8f
                lines.forEach { line ->
                    if (line.text.isEmpty()) {
                        y += line.height
                        return@forEach
                    }
                    paint.typeface = if (line.heading) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
                    paint.textSize = if (line.heading) 12f else 9.5f
                    paint.color = Color.rgb(22, 33, 31)
                    canvas.drawText(if (line.heading) line.text else "• ${line.text}", if (line.heading) MARGIN else MARGIN + 8f, y, paint)
                    y += line.height
                }
                document.finishPage(page)
            }
            output.outputStream().buffered().use { stream -> document.writeTo(stream) }
        } finally {
            document.close()
        }
        return output
    }

    fun shareIntent(pdf: File, chooserTitle: String = "Share vaccination record"): Intent {
        require(pdf.canonicalPath.startsWith(File(context.cacheDir, "exports").canonicalPath + File.separator))
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", pdf)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = android.content.ClipData.newRawUri("Vaccination record", uri)
        }
        return Intent.createChooser(send, chooserTitle)
    }

    private fun cardLines(card: VaccineCardExport): List<DisplayLine> = buildList {
        add(DisplayLine("Confirmed doses", heading = true, height = 22f))
        card.doses.forEach { dose ->
            add(DisplayLine("${dose.vaccineName}", heading = true, height = 18f))
            dose.detailLines().forEach { detail ->
                wrap(detail).forEach { line -> add(DisplayLine(line, heading = false, height = 12f)) }
            }
            add(DisplayLine("", heading = false, height = 6f))
        }
    }

    private fun paginate(lines: List<DisplayLine>): List<List<DisplayLine>> {
        val pages = mutableListOf<MutableList<DisplayLine>>()
        var current = mutableListOf<DisplayLine>()
        var used = 0f
        val available = A4_HEIGHT - PAGE_CONTENT_TOP - 48f
        for (line in lines) {
            if (current.isNotEmpty() && used + line.height > available) {
                pages += current
                current = mutableListOf()
                used = 0f
            }
            current += line
            used += line.height
        }
        if (current.isNotEmpty()) pages += current
        return pages.ifEmpty { listOf(mutableListOf()) }
    }

    private fun wrap(text: String): List<String> {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9.5f; typeface = Typeface.DEFAULT }
        val width = A4_WIDTH - MARGIN * 2 - 20f
        return text.lines().flatMap { paragraph ->
            val lines = mutableListOf<String>()
            var remaining = paragraph.trim()
            while (remaining.isNotEmpty()) {
                val count = paint.breakText(remaining, true, width, null).coerceAtLeast(1)
                val split = if (count >= remaining.length) remaining.length else remaining.lastIndexOf(' ', count).takeIf { it > 0 } ?: count
                lines += remaining.take(split)
                remaining = remaining.drop(split).trimStart()
            }
            lines.ifEmpty { listOf("") }
        }
    }

    private fun formatDate(iso: String): String = runCatching {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso)?.let {
            SimpleDateFormat("d MMM yyyy", Locale.US).format(it)
        }
    }.getOrNull() ?: iso

    private fun safe(value: String): String = value.replace(Regex("[^A-Za-z0-9_-]"), "-").take(48)

    private companion object {
        const val A4_WIDTH = 595
        const val A4_HEIGHT = 842
        const val MARGIN = 42f
        const val PAGE_CONTENT_TOP = 116f
    }

    private data class DisplayLine(
        val text: String,
        val heading: Boolean,
        val height: Float,
    )
}
