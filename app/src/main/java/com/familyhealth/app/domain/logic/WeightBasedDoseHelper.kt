package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.ScheduleType
import com.familyhealth.app.domain.model.Vital
import com.familyhealth.app.domain.model.VitalType
import java.time.LocalDate

data class WeightDoseComputation(
    val weightKg: Double,
    val doseMg: Double,
    val doseMl: Double,
)

/** Computes ml helpers only from clinician-written plan fields and recorded weights; review/backfill never set these inputs. */
object WeightBasedDoseHelper {
    fun eligiblePerson(person: Person): Boolean = person.isChildOverride == true

    fun hasStoredInputs(plan: MedicationPlan): Boolean =
        plan.scheduleType == ScheduleType.AS_NEEDED &&
            (plan.doseMgPerKg != null || plan.concentrationMgPerMl != null ||
                !plan.weightDoseDoctorName.isNullOrBlank() || !plan.weightDoseNoteDate.isNullOrBlank())

    fun canCompute(plan: MedicationPlan): Boolean =
        plan.scheduleType == ScheduleType.AS_NEEDED &&
            plan.doseMgPerKg != null && plan.concentrationMgPerMl != null

    fun latestWeightKg(vitals: List<Vital>, personId: String): Double? =
        vitals.asSequence()
            .filter { vital -> vital.personId == personId && vital.type == VitalType.WEIGHT && vital.audit.deletedAt == null }
            .maxByOrNull { it.at }
            ?.let(::normalizeWeightKg)

    fun compute(plan: MedicationPlan, weightKg: Double): WeightDoseComputation? {
        val mgPerKg = plan.doseMgPerKg ?: return null
        val concentration = plan.concentrationMgPerMl ?: return null
        requirePositive(mgPerKg, "Dose mg/kg must be positive")
        requirePositive(concentration, "Concentration mg/ml must be positive")
        requirePositive(weightKg, "Weight must be positive")
        val doseMg = weightKg * mgPerKg
        val doseMl = doseMg / concentration
        require(doseMl.isFinite() && doseMl > 0.0) { "Computed ml must be positive" }
        return WeightDoseComputation(weightKg, doseMg, doseMl)
    }

    fun attributionLine(plan: MedicationPlan): String? {
        val name = plan.weightDoseDoctorName?.trim().orEmpty()
        val date = plan.weightDoseNoteDate?.trim().orEmpty()
        if (name.isBlank() || date.isBlank()) return null
        val formattedDate = runCatching { LocalDate.parse(date).toString() }.getOrDefault(date)
        return "based on Dr $name's note of $formattedDate; confirm with your doctor when weight changes"
    }

    fun validateDraft(
        scheduleType: ScheduleType,
        personIsChild: Boolean,
        doseMgPerKg: Double?,
        concentrationMgPerMl: Double?,
        doctorName: String?,
        noteDate: String?,
    ) {
        if (scheduleType != ScheduleType.AS_NEEDED || !personIsChild) {
            require(doseMgPerKg == null && concentrationMgPerMl == null && doctorName.isNullOrBlank() && noteDate.isNullOrBlank()) {
                "Weight-based dose fields apply only to as-needed child plans"
            }
            return
        }
        val any = doseMgPerKg != null || concentrationMgPerMl != null || !doctorName.isNullOrBlank() || !noteDate.isNullOrBlank()
        if (!any) return
        requirePositive(requireNotNull(doseMgPerKg) { "Enter dose mg/kg as written" }, "Enter a positive dose mg/kg")
        requirePositive(requireNotNull(concentrationMgPerMl) { "Enter concentration mg/ml as written" }, "Enter a positive concentration mg/ml")
        require(!doctorName.isNullOrBlank()) { "Enter the doctor's name from the note" }
        require(!noteDate.isNullOrBlank() && runCatching { LocalDate.parse(noteDate.trim()) }.isSuccess) {
            "Enter the note date as YYYY-MM-DD"
        }
    }

    private fun requirePositive(value: Double, message: String) {
        require(value.isFinite() && value > 0.0) { message }
    }

    private fun normalizeWeightKg(vital: Vital): Double? {
        if (!vital.value1.isFinite() || vital.value1 <= 0.0) return null
        return when (vital.unit.trim().lowercase()) {
            "kg" -> vital.value1
            "g" -> vital.value1 / 1000.0
            "lb", "lbs" -> vital.value1 * 0.453592
            else -> null
        }
    }
}
