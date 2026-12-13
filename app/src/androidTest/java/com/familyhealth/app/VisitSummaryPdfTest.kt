package com.familyhealth.app

import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.integration.export.VisitSummary
import com.familyhealth.app.integration.export.VisitSummaryPdf
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.*
import org.junit.Test

class VisitSummaryPdfTest {
    @Test fun longQuestionsSurvivePaginationAndExportsDoNotOverwriteOneAnother() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        PDFBoxResourceLoader.init(context)
        val questions = (1..45).map { "Question $it: " + "Recorded question with a long explanation. ".repeat(8) }
        val summary = VisitSummary("Fictional person", "1990-01-01", "2026-09-16", "Sample doctor",
            emptyList(), listOf("Recorded allergy"), emptyList(), listOf("CBC - booked"), listOf("CRP: 0.04 mg/L"), emptyList(), questions,
            "sample01", appointmentDate = "2026-10-14", isSample = true)
        val exporter = VisitSummaryPdf(context)
        val first = exporter.create(summary)
        val second = exporter.create(summary.copy(questions = listOf("Different visit questions")))
        try {
            assertNotEquals(first.file.path, second.file.path)
            PDDocument.load(first.file).use { pdf ->
                assertTrue(pdf.numberOfPages > 1)
                val text = PDFTextStripper().getText(pdf)
                assertTrue(text.contains("Question 45:"))
                assertTrue(text.contains("SAMPLE"))
                assertTrue(text.contains("Recorded allergy"))
                assertTrue(text.contains("0.04 mg/L"))
                assertFalse(text.contains("Different visit questions"))
            }
        } finally { first.file.delete(); second.file.delete() }
    }
}
