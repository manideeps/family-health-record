package com.familyhealth.app.integration.export

import android.content.Context
import android.content.Intent
import android.graphics.DashPathEffect
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.familyhealth.app.domain.logic.LabAxis
import com.familyhealth.app.domain.logic.LabNumbers
import java.io.File
import java.time.LocalDate
import java.util.UUID

class VisitSummaryPdf(private val context: Context) {
    data class Export(val file: File, val exportKey: String)

    fun create(summary: VisitSummary): Export {
        val exportKey = UUID.randomUUID().toString()
        val outputDirectory = File(context.cacheDir, "exports").apply { mkdirs() }
        val output = File(outputDirectory, "visit-summary-${safe(summary.shortId)}-${safe(summary.generatedDate)}-$exportKey.pdf")
        val document = PdfDocument()
        try {
            val layout = layout(summary)
            layout.pageLines.forEachIndexed { pageIndex, lines ->
                val pageNumber = pageIndex + 1
                val page = document.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, pageNumber).create())
                val canvas = page.canvas
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(22, 33, 31) }
                paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                paint.textSize = if (pageIndex == 0) 22f else 16f
                canvas.drawText(
                    if (summary.isSample) "Visit summary — SAMPLE"
                    else if (pageIndex == 0) "Visit summary"
                    else "Visit summary — continued",
                    MARGIN,
                    48f,
                    paint,
                )
                paint.textSize = 10f
                canvas.drawText("ID ${summary.shortId}", A4_WIDTH - MARGIN - 95f, 48f, paint)
                canvas.drawText("Page $pageNumber of ${layout.pageLines.size}", A4_WIDTH - MARGIN - 72f, A4_HEIGHT - 22f, paint)
                if (pageIndex == 0) {
                    VisitSummaryQrEncoder.encode(summary.qrPayload)?.let { qr ->
                        canvas.drawBitmap(qr, null, RectF(A4_WIDTH - MARGIN - 58f, 58f, A4_WIDTH - MARGIN - 6f, 110f), paint)
                    }
                    paint.textSize = 15f
                    canvas.drawText(summary.personName, MARGIN, 73f, paint)
                    paint.typeface = Typeface.DEFAULT
                    paint.textSize = 10f
                    canvas.drawText("DOB ${summary.dateOfBirth}  •  Prepared ${summary.generatedDate}", MARGIN, 90f, paint)
                    summary.doctorName?.let { canvas.drawText("For $it", MARGIN, 105f, paint) }
                    if (layout.compact && summary.labTrendCharts.isNotEmpty()) {
                        drawMiniCharts(canvas, summary.labTrendCharts, MARGIN, 118f, A4_WIDTH - MARGIN * 2, paint)
                    }
                } else {
                    paint.typeface = Typeface.DEFAULT
                    paint.textSize = 10f
                    canvas.drawText("${summary.personName}  •  Prepared ${summary.generatedDate}", MARGIN, 68f, paint)
                }
                paint.color = Color.rgb(28, 28, 26)
                val contentTop = if (pageIndex == 0 && layout.compact && summary.labTrendCharts.isNotEmpty()) {
                    PAGE_CONTENT_TOP + chartBlockHeight(summary.labTrendCharts.size) + 8f
                } else {
                    PAGE_CONTENT_TOP
                }
                canvas.drawRect(MARGIN, contentTop - 10f, A4_WIDTH - MARGIN, contentTop - 7f, paint)
                var y = contentTop + 8f
                lines.forEach { line ->
                    if (line.text.isEmpty()) {
                        y += line.height
                        return@forEach
                    }
                    paint.typeface = if (line.heading) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
                    paint.textSize = if (line.heading) (if (layout.compact) 11f else 12f) else if (layout.compact) 9f else 9.5f
                    paint.color = if (line.alert) Color.rgb(180, 45, 45) else Color.rgb(22, 33, 31)
                    canvas.drawText(if (line.heading) line.text else "• ${line.text}", if (line.heading) MARGIN else MARGIN + 8f, y, paint)
                    y += line.height
                }
                document.finishPage(page)
            }
            output.outputStream().buffered().use { stream -> document.writeTo(stream) }
        } finally {
            document.close()
        }
        return Export(output, exportKey)
    }

    fun shareIntent(pdf: File, chooserTitle: String = "Share visit summary"): Intent {
        require(pdf.canonicalPath.startsWith(File(context.cacheDir, "exports").canonicalPath + File.separator))
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", pdf)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = android.content.ClipData.newRawUri("Visit summary", uri)
        }
        return Intent.createChooser(send, chooserTitle)
    }

    private fun layout(summary: VisitSummary): Layout {
        val lines = summaryLines(summary)
        val compactCandidate = summary.labTrendCharts.isNotEmpty() || lines.size <= 42
        val chartHeight = if (compactCandidate && summary.labTrendCharts.isNotEmpty()) {
            chartBlockHeight(summary.labTrendCharts.size) + 8f
        } else 0f
        val compactHeights = lines.map { if (it.heading) 18f else if (it.text.isEmpty()) 6f else 10.5f }
        val regularHeights = lines.map { it.height }
        val compactAvailable = A4_HEIGHT - (PAGE_CONTENT_TOP + chartHeight) - 48f
        val compactUsed = compactHeights.sum()
        val compact = compactCandidate && compactUsed <= compactAvailable
        val pageLines = paginate(
            lines = lines.mapIndexed { index, line ->
                line.copy(height = if (compact) compactHeights[index] else regularHeights[index])
            },
            availableHeight = if (compact) compactAvailable else A4_HEIGHT - PAGE_CONTENT_TOP - 48f,
        )
        return Layout(pageLines, compact)
    }

    private fun summaryLines(summary: VisitSummary): List<DisplayLine> = buildList {
        summary.appointmentDate?.let { addSection("Appointment", listOf(it)) }
        addSection("Record period", listOf(summary.period))
        if (summary.labTrendCharts.isNotEmpty()) {
            addSection(
                "Lab trends",
                summary.labTrendCharts.map { chart ->
                    val latest = chart.points.last()
                    buildString {
                        append("${chart.name} (${chart.code}): ${LabNumbers.format(latest.value)} ${chart.unit} on ${latest.date}")
                        if (chart.medicationMarkers.isNotEmpty()) {
                            append(" · ${chart.medicationMarkers.size} medication change marker${if (chart.medicationMarkers.size == 1) "" else "s"}")
                        }
                    }
                },
            )
        }
        summary.sections().forEach { (title, values) -> addSection(title, values, alert = title == "Allergies" && values.isNotEmpty()) }
    }

    private fun drawMiniCharts(
        canvas: android.graphics.Canvas,
        charts: List<VisitSummaryLabChart>,
        left: Float,
        top: Float,
        width: Float,
        paint: Paint,
    ) {
        val chartWidth = (width - (charts.size - 1) * 8f) / charts.size.coerceAtLeast(1)
        charts.forEachIndexed { index, chart ->
            val chartLeft = left + index * (chartWidth + 8f)
            drawMiniChart(canvas, chart, chartLeft, top, chartWidth, MINI_CHART_HEIGHT, paint)
        }
    }

    private fun drawMiniChart(
        canvas: android.graphics.Canvas,
        chart: VisitSummaryLabChart,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        paint: Paint,
    ) {
        val titlePaint = Paint(paint).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 8f
            color = Color.rgb(22, 33, 31)
        }
        canvas.drawText("${chart.code} · ${chart.unit}", left, top + 8f, titlePaint)
        val plotTop = top + 12f
        val plotBottom = top + height - 8f
        val plotLeft = left + 4f
        val plotRight = left + width - 4f
        val axis = LabAxis.of(chart.points.flatMap { listOfNotNull(it.value, it.low, it.high) })
        val dates = chart.points.mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }
        val firstDate = dates.firstOrNull() ?: return
        val lastDate = dates.lastOrNull() ?: firstDate
        val daySpan = (lastDate.toEpochDay() - firstDate.toEpochDay()).coerceAtLeast(1)
        fun x(date: LocalDate) = plotLeft + ((date.toEpochDay() - firstDate.toEpochDay()).toFloat() / daySpan) * (plotRight - plotLeft)
        fun y(value: Double) = plotBottom - axis.fraction(value) * (plotBottom - plotTop)
        val bandPaint = Paint(paint).apply { color = Color.argb(36, 120, 120, 118) }
        chart.points.firstNotNullOfOrNull { point -> point.low?.let { low -> point.high?.let { high -> low to high } } }?.let { (low, high) ->
            canvas.drawRect(plotLeft, y(high), plotRight, y(low), bandPaint)
        }
        val markerPaint = Paint(paint).apply {
            color = Color.rgb(28, 28, 26)
            strokeWidth = 0.75f
            pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
        }
        chart.medicationMarkers.map { it.date }.distinct().forEach { dateText ->
            val markerDate = runCatching { LocalDate.parse(dateText) }.getOrNull() ?: return@forEach
            canvas.drawLine(x(markerDate), plotTop, x(markerDate), plotBottom, markerPaint)
        }
        val gridPaint = Paint(paint).apply { color = Color.rgb(220, 220, 218); strokeWidth = 0.5f }
        canvas.drawRect(plotLeft, plotTop, plotRight, plotBottom, gridPaint)
        val linePaint = Paint(paint).apply {
            color = Color.rgb(22, 33, 31)
            strokeWidth = 1.5f
            style = Paint.Style.STROKE
        }
        chart.points.zipWithNext { a, b ->
            val dateA = runCatching { LocalDate.parse(a.date) }.getOrNull() ?: return@zipWithNext
            val dateB = runCatching { LocalDate.parse(b.date) }.getOrNull() ?: return@zipWithNext
            canvas.drawLine(x(dateA), y(a.value), x(dateB), y(b.value), linePaint)
        }
        val pointPaint = Paint(paint).apply { color = Color.rgb(22, 33, 31) }
        chart.points.forEach { point ->
            val date = runCatching { LocalDate.parse(point.date) }.getOrNull() ?: return@forEach
            canvas.drawCircle(x(date), y(point.value), 2.5f, pointPaint)
        }
    }

    private fun chartBlockHeight(count: Int): Float = MINI_CHART_HEIGHT + 14f

    private fun MutableList<DisplayLine>.addSection(title: String, values: List<String>, alert: Boolean = false) {
        add(DisplayLine(title, heading = true, alert = alert, height = 22f))
        values.ifEmpty { listOf("Not recorded") }.forEach { value ->
            wrap(value).forEach { line -> add(DisplayLine(line, heading = false, alert = alert, height = 12f)) }
        }
        add(DisplayLine("", heading = false, alert = false, height = 8f))
    }

    private fun paginate(lines: List<DisplayLine>, availableHeight: Float): List<List<DisplayLine>> {
        val pages = mutableListOf<MutableList<DisplayLine>>()
        var current = mutableListOf<DisplayLine>()
        var used = 0f
        var available = availableHeight
        val followUpAvailable = A4_HEIGHT - PAGE_CONTENT_TOP - 48f
        for (line in lines) {
            if (current.isNotEmpty() && used + line.height > available) {
                pages += current
                current = mutableListOf()
                used = 0f
                available = followUpAvailable
            }
            current += line
            used += line.height
        }
        if (current.isNotEmpty()) pages += current
        if (pages.isEmpty()) pages.add(mutableListOf())
        return pages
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

    private fun safe(value: String): String = value.replace(Regex("[^A-Za-z0-9_-]"), "-").take(48)

    private data class Layout(val pageLines: List<List<DisplayLine>>, val compact: Boolean)

    private data class DisplayLine(
        val text: String,
        val heading: Boolean,
        val alert: Boolean,
        val height: Float,
    )

    private companion object {
        const val A4_WIDTH = 595
        const val A4_HEIGHT = 842
        const val MARGIN = 42f
        const val PAGE_CONTENT_TOP = 116f
        const val MINI_CHART_HEIGHT = 42f
    }
}
