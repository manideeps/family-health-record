package com.familyhealth.app.integration.reminder

import android.content.res.Resources
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.HighAlertRules
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.ScheduleType
import com.familyhealth.app.ui.design.Formatters
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * What a reminder notification says (DESIGN-V3 P-5, R-6). [collapsed] is the one-line text; [expanded] is the same
 * content with the high-alert weekday line on its own line, shown through BigTextStyle.
 */
data class ReminderCopy(val title: String, val collapsed: String, val expanded: String)

/** The few words the dose copy needs, so the builder stays free of Android and testable on the JVM. */
interface ReminderCopyText {
    /** "Meera · Methotrexate 15 mg". */
    fun title(person: String, medicine: String): String
    /** "1 tablet · 8:00 pm". */
    fun doseLine(quantity: String, time: String): String
    /** Generic title when neither a person nor a medicine can be named. */
    fun medicineDue(): String
    /** "1 tablet", "15 mg": the amount in words with its unit. */
    fun quantity(amount: Double, unit: String): String
    /** "Once a week · Tuesdays only". */
    fun weeklyOn(weekdays: String): String
    /** "Mondays and Thursdays only". */
    fun daysOnly(weekdays: String): String
    /** A high-alert plan that runs every day. Never colour-only: it is a sentence. */
    fun everyDay(): String
    /** A high-alert plan whose schedule is not weekday based. */
    fun checkSchedule(): String
}

object ReminderCopyBuilder {
    /**
     * Copy for a dose reminder. [slotAt] is the dose's own slot (not a snoozed fire time); [doseAmount] is the amount
     * for that slot (a taper step can differ from the plan's base amount). A missing [medicine] falls back to the
     * plan label for the title and cannot be judged high-alert; a missing [person] drops the name prefix.
     */
    fun dose(
        person: Person?,
        plan: MedicationPlan,
        medicine: Medicine?,
        slotAt: Long,
        doseAmount: Double,
        zone: ZoneId,
        locale: Locale,
        is24Hour: Boolean,
        text: ReminderCopyText,
    ): ReminderCopy {
        val medicineName = medicineTitle(medicine) ?: plan.label.trim()
        val personName = person?.let { it.nickname.trim().ifBlank { it.name.trim() } }.orEmpty()
        val title = when {
            medicineName.isBlank() -> personName.ifBlank { text.medicineDue() }
            personName.isBlank() -> medicineName
            else -> text.title(personName, medicineName)
        }

        val time = Formatters.time(Instant.ofEpochMilli(slotAt).atZone(zone).toLocalTime(), is24Hour, locale)
        val doseLine = text.doseLine(text.quantity(doseAmount, plan.doseUnit), time)
        val alertLine = highAlertLine(plan, medicine, locale, text)
        return if (alertLine == null) {
            ReminderCopy(title, doseLine, doseLine)
        } else {
            ReminderCopy(title, "$doseLine · $alertLine", "$doseLine\n$alertLine")
        }
    }

    /** "Methotrexate 15 mg": brand or salt, then strength unless the name already carries it. */
    internal fun medicineTitle(medicine: Medicine?): String? {
        medicine ?: return null
        val name = medicine.brandName?.trim().orEmpty().ifBlank { medicine.salt.trim().replaceFirstChar { it.uppercase() } }
        if (name.isBlank()) return null
        val strength = medicine.strength.trim()
        return if (strength.isBlank() || name.contains(strength, ignoreCase = true)) name else "$name $strength"
    }

    internal fun highAlertLine(plan: MedicationPlan, medicine: Medicine?, locale: Locale, text: ReminderCopyText): String? {
        if (!HighAlertRules.isHighAlert(medicine)) return null
        if (HighAlertRules.isDailyHighAlert(plan, medicine)) return text.everyDay()
        val days = HighAlertRules.scheduledDays(plan)
        if (days.isEmpty()) return text.checkSchedule()
        val weekdays = Formatters.weekdays(days, locale)
        return if (plan.scheduleType == ScheduleType.WEEKLY && days.size == 1) text.weeklyOn(weekdays) else text.daysOnly(weekdays)
    }
}

/** [ReminderCopyText] backed by `strings_notifications.xml` and `plurals.xml`. */
class ResourcesReminderCopyText(private val resources: Resources) : ReminderCopyText {
    override fun title(person: String, medicine: String): String = resources.getString(R.string.notification_title_person_medicine, person, medicine)
    override fun doseLine(quantity: String, time: String): String = resources.getString(R.string.notification_dose_line, quantity, time)
    override fun medicineDue(): String = resources.getString(R.string.notification_title_dose)
    override fun quantity(amount: Double, unit: String): String = Formatters.quantity(resources, amount, unit)
    override fun weeklyOn(weekdays: String): String = resources.getString(R.string.notification_highalert_weekly, weekdays)
    override fun daysOnly(weekdays: String): String = resources.getString(R.string.notification_highalert_days, weekdays)
    override fun everyDay(): String = resources.getString(R.string.notification_highalert_daily)
    override fun checkSchedule(): String = resources.getString(R.string.notification_highalert_other)
}
