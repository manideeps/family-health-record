package com.familyhealth.app

import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.integration.export.VaccineCardDose
import com.familyhealth.app.integration.export.VaccineCardExport
import com.familyhealth.app.integration.export.VaccineCardPdf
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.*
import org.junit.Test

class VaccineCardPdfTest {
    @Test fun longHistorySurvivesPaginationAndExportsDoNotOverwriteOneAnother() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        PDFBoxResourceLoader.init(context)
        val doses = (1..35).map { index ->
            VaccineCardDose("Vaccine $index", index, "2024-${"%02d".format(index.coerceAtMost(12))}-01", brand = "Brand $index")
        }
        val card = VaccineCardExport("Fictional child", "2024-06-01", "2026-09-16", doses, "sample01", isSample = true)
        val exporter = VaccineCardPdf(context)
        val first = exporter.create(card)
        val second = exporter.create(card.copy(doses = listOf(VaccineCardDose("Typhoid", 1, "2025-01-01"))))
        try {
            assertNotEquals(first.path, second.path)
            PDDocument.load(first).use { pdf ->
                assertTrue(pdf.numberOfPages > 1)
                val text = PDFTextStripper().getText(pdf)
                assertTrue(text.contains("SAMPLE"))
                assertTrue(text.contains("Vaccine 35"))
                assertTrue(text.contains("Brand 35"))
                assertFalse(text.contains("Typhoid"))
            }
        } finally {
            first.delete()
            second.delete()
        }
    }
}
