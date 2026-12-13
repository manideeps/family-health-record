package com.familyhealth.app.domain.growth

import com.familyhealth.app.domain.model.LengthHeightPosture
import com.familyhealth.app.domain.model.Vital
import com.familyhealth.app.domain.model.VitalType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.*

data class LmsPoint(val x: Double, val l: Double, val m: Double, val s: Double, val publishedMinus2: Double, val publishedMedian: Double, val publishedPlus2: Double) {
    fun valueAtZ(z: Double): Double = if (abs(l) < 1e-9) m * exp(s * z) else m * (1 + l * s * z).pow(1 / l)
    fun zScore(value: Double): Double {
        require(value > 0 && value.isFinite())
        return if (abs(l) < 1e-9) ln(value / m) / s else ((value / m).pow(l) - 1) / (l * s)
    }
    fun percentile(value: Double): Double = normalCdf(zScore(value)) * 100
}

class WhoGrowthTable(val points: List<LmsPoint>) {
    init { require(points.isNotEmpty()); require(points.zipWithNext().all { (a, b) -> a.x < b.x }) }
    /** Published day rows are exact; length/height coordinates interpolate only inside the table. */
    fun at(coordinate: Double): LmsPoint? {
        if (coordinate < points.first().x || coordinate > points.last().x) return null
        val index = points.binarySearchBy(coordinate) { it.x }
        if (index >= 0) return points[index]
        val upper = -index - 1
        if (upper == 0 || upper >= points.size) return null
        val a = points[upper - 1]; val b = points[upper]
        val t = (coordinate - a.x) / (b.x - a.x)
        fun lerp(x: Double, y: Double) = x + (y - x) * t
        return LmsPoint(coordinate, lerp(a.l, b.l), lerp(a.m, b.m), lerp(a.s, b.s), lerp(a.publishedMinus2, b.publishedMinus2), lerp(a.publishedMedian, b.publishedMedian), lerp(a.publishedPlus2, b.publishedPlus2))
    }
    companion object {
        fun parse(lines: Sequence<String>) = WhoGrowthTable(lines.drop(1).filter(String::isNotBlank).map { line ->
            val n = line.split(',').map(String::toDouble)
            LmsPoint(n[0], n[1], n[2], n[3], n[4], n[5], n[6])
        }.toList())
        val chartPercentiles = listOf(3 to -1.880793608, 15 to -1.036433389, 50 to 0.0, 85 to 1.036433389, 97 to 1.880793608)
    }
}

/** Abramowitz–Stegun normal CDF approximation; absolute error < 7.5e-8. */
private fun normalCdf(z: Double): Double {
    val t = 1.0 / (1.0 + 0.2316419 * abs(z))
    val density = exp(-z * z / 2.0) / sqrt(2.0 * Math.PI)
    val tail = density * t * (0.319381530 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + t * 1.330274429))))
    return if (z >= 0) 1 - tail else tail
}

/** WHO growth helpers for weight-for-length/height and BMI charts. */
object WhoGrowthMath {
    const val STANDING_HEIGHT_AGE_DAYS = 730L

    fun resolvedPosture(setting: LengthHeightPosture, ageDays: Long): LengthHeightPosture =
        when (setting) {
            LengthHeightPosture.AUTO ->
                if (ageDays < STANDING_HEIGHT_AGE_DAYS) LengthHeightPosture.LENGTH else LengthHeightPosture.HEIGHT
            else -> setting
        }

    fun weightForLengthTablePrefix(resolved: LengthHeightPosture): String =
        if (resolved == LengthHeightPosture.HEIGHT) "wfh" else "wfl"

    fun bmiKgM2(weightKg: Double, heightCm: Double): Double {
        require(weightKg > 0 && heightCm > 0 && weightKg.isFinite() && heightCm.isFinite())
        val meters = heightCm / 100.0
        return weightKg / (meters * meters)
    }

    data class WeightLengthPoint(val lengthCm: Double, val weightKg: Double)

    fun pairSameDayWeightLength(vitals: List<Vital>, zone: ZoneId = ZoneId.systemDefault()): List<WeightLengthPoint> {
        val byDate = vitals.groupBy { vital ->
            Instant.ofEpochMilli(vital.at).atZone(zone).toLocalDate()
        }
        return byDate.mapNotNull { (_, dayVitals) ->
            val weight = dayVitals.firstOrNull { it.type == VitalType.WEIGHT }?.value1 ?: return@mapNotNull null
            val height = dayVitals.firstOrNull { it.type == VitalType.HEIGHT }?.value1 ?: return@mapNotNull null
            WeightLengthPoint(height, weight)
        }.sortedBy { it.lengthCm }
    }

    data class BmiPoint(val ageDays: Double, val bmi: Double)

    fun bmiSeries(vitals: List<Vital>, birth: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<BmiPoint> {
        val byDate = vitals.groupBy { vital ->
            Instant.ofEpochMilli(vital.at).atZone(zone).toLocalDate()
        }
        return byDate.mapNotNull { (date, dayVitals) ->
            val weight = dayVitals.firstOrNull { it.type == VitalType.WEIGHT }?.value1 ?: return@mapNotNull null
            val height = dayVitals.firstOrNull { it.type == VitalType.HEIGHT }?.value1 ?: return@mapNotNull null
            val ageDays = java.time.temporal.ChronoUnit.DAYS.between(birth, date).toDouble()
            if (ageDays < 0) return@mapNotNull null
            BmiPoint(ageDays, bmiKgM2(weight, height))
        }.sortedBy { it.ageDays }
    }
}
