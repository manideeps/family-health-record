package com.familyhealth.app.domain.growth

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class WhoGrowthTest {
    @Test fun everyBundledTableMatchesThreePublishedWhoReferencePoints() {
        val directory = File("src/main/assets/who")
        val tables = directory.listFiles().orEmpty().filter { it.extension == "csv" && !it.name.contains("expanded") }
        assertTrue("WHO tables must be bundled", tables.size >= 10)
        tables.forEach { file ->
            val table = file.bufferedReader().use { WhoGrowthTable.parse(it.lineSequence()) }
            listOf(table.points.first(), table.points[table.points.size / 2], table.points.last()).forEach { row ->
                assertEquals("${file.name} x=${row.x} median", row.publishedMedian, row.valueAtZ(0.0), 0.0011)
                assertEquals("${file.name} x=${row.x} -2SD", row.publishedMinus2, row.valueAtZ(-2.0), 0.0011)
                assertEquals("${file.name} x=${row.x} +2SD", row.publishedPlus2, row.valueAtZ(2.0), 0.0011)
                assertEquals(50.0, row.percentile(row.m), 0.00002)
            }
        }
    }
    @Test fun outOfRangeCoordinatesAreNotExtrapolated() {
        val table = WhoGrowthTable(listOf(LmsPoint(0.0, 1.0, 10.0, 0.1, 8.0, 10.0, 12.0), LmsPoint(1.0, 1.0, 11.0, 0.1, 8.8, 11.0, 13.2)))
        assertNull(table.at(-1.0)); assertNull(table.at(2.0))
        assertEquals(10.5, table.at(0.5)!!.m, 0.0001)
    }

    @Test fun autoPostureUsesLengthBeforeTwoYears() {
        assertEquals(com.familyhealth.app.domain.model.LengthHeightPosture.LENGTH, WhoGrowthMath.resolvedPosture(com.familyhealth.app.domain.model.LengthHeightPosture.AUTO, 729))
        assertEquals(com.familyhealth.app.domain.model.LengthHeightPosture.HEIGHT, WhoGrowthMath.resolvedPosture(com.familyhealth.app.domain.model.LengthHeightPosture.AUTO, 730))
    }

    @Test fun manualHeightPostureSelectsWfhTable() {
        assertEquals("wfh", WhoGrowthMath.weightForLengthTablePrefix(com.familyhealth.app.domain.model.LengthHeightPosture.HEIGHT))
        assertEquals("wfl", WhoGrowthMath.weightForLengthTablePrefix(com.familyhealth.app.domain.model.LengthHeightPosture.LENGTH))
    }

    @Test fun bmiCalculation() {
        assertEquals(17.777, WhoGrowthMath.bmiKgM2(10.0, 75.0), 0.001)
    }

    @Test fun wflTableMedianMatchesPublishedRow() {
        val table = File("src/main/assets/who/wfl-boys.csv").bufferedReader().use { WhoGrowthTable.parse(it.lineSequence()) }
        val row = table.at(75.0)!!
        assertEquals(row.publishedMedian, row.valueAtZ(0.0), 0.0011)
        assertEquals(50.0, row.percentile(row.m), 0.00002)
    }
}
