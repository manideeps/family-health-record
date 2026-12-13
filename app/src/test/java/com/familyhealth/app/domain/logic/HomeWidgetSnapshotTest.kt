package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import com.familyhealth.app.integration.reminder.ReminderCopyText
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

class HomeWidgetSnapshotTest {
    private val audit = AuditStamp(1, 1, "device")
    private val zone = ZoneOffset.UTC
    private val now = Instant.parse("2026-09-16T10:00:00Z")

    private fun person(id: String = "person", name: String = "Meera", bloodGroup: String? = null) = Person(
        id = id,
        name = name,
        dateOfBirth = "2018-01-01",
        bloodGroup = bloodGroup,
        colorArgb = 0xFF0000,
        audit = audit,
    )

    private fun dailyPlan(id: String = "plan", personId: String = "person") = MedicationPlan(
        id = id,
        personId = personId,
        medicineId = "med",
        label = "Paracetamol",
        doseAmount = 5.0,
        doseUnit = "ml",
        scheduleType = ScheduleType.DAILY,
        times = listOf("09:00"),
        startDate = "2026-01-01",
        active = true,
        audit = audit,
    )

    @Test fun todayDosesRequiresConfiguredPerson() {
        val snapshot = HomeWidgetSnapshot.todayDoses(null, listOf(person()), emptyList(), emptyList(), now, zone, demoLabel = null)
        assertNotNull(snapshot.emptyMessage)
        assertTrue(snapshot.doses.isEmpty())
    }

    @Test fun todayDosesShowsProgressAndDueLines() {
        val snapshot = HomeWidgetSnapshot.todayDoses(
            personId = "person",
            people = listOf(person()),
            activePlans = listOf(dailyPlan()),
            doseEvents = emptyList(),
            now = now,
            zoneId = zone,
            demoLabel = null,
        )
        assertEquals("Meera", snapshot.personName)
        assertTrue(snapshot.doses.isNotEmpty())
        assertEquals(HomeWidgetSnapshot.DoseLineStatus.DUE, snapshot.doses.first().status)
        assertTrue(snapshot.progressHeadline.contains("0 of"))
    }

    // --- Slice 9 task C: the Today's doses widget lines (R-7, P-5) -------------------------------------------------

    private val text = object : ReminderCopyText {
        override fun title(person: String, medicine: String) = "$person · $medicine"
        override fun doseLine(quantity: String, time: String) = "$quantity · $time"
        override fun medicineDue() = "Medicine due"
        override fun quantity(amount: Double, unit: String) = "$amount $unit"
        override fun weeklyOn(weekdays: String) = "Once a week · $weekdays only"
        override fun daysOnly(weekdays: String) = "$weekdays only"
        override fun everyDay() = "Every day — check this is intended"
        override fun checkSchedule() = "High-alert medicine · check the schedule"
    }

    private fun medicine(id: String, salt: String) =
        Medicine(id, salt = salt, strength = "", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit)

    private fun planAt(id: String, label: String, time: String, medicineId: String = "med", personId: String = "person") =
        dailyPlan(id, personId).copy(label = label, times = listOf(time), medicineId = medicineId)

    private fun slot(time: String): Long = Instant.parse("2026-09-16T$time:00Z").toEpochMilli()

    private fun taken(planId: String, time: String) = DoseEvent(
        "e-$planId", planId, "person", slot(time), slot(time), DoseAction.TAKEN, 5.0, "device", "Household", null, "dose:$planId:${slot(time)}:TAKEN",
    )

    private fun doses(
        plans: List<MedicationPlan>,
        events: List<DoseEvent> = emptyList(),
        medicines: List<Medicine> = emptyList(),
        maxLines: Int = 6,
        person: Person = person(),
        is24Hour: Boolean = false,
    ) = HomeWidgetSnapshot.todayDoses(
        "person", listOf(person), plans, events, now, zone, demoLabel = null,
        maxLines = maxLines, medicines = medicines, highAlertText = text, is24Hour = is24Hour, locale = Locale.ENGLISH,
    )

    @Test fun dosesAreOrderedOverdueThenDueThenLaterThenLoggedAndByTimeNotByText() {
        // now = 10:00. 07:00 is overdue, 09:30 is due now, 11:00 and 14:00 are later, 08:00 is already taken.
        val plans = listOf(
            planAt("later2", "Evening", "14:00"),
            planAt("taken", "Morning", "08:00"),
            planAt("due", "Noon", "09:30"),
            planAt("later1", "Lunch", "11:00"),
            planAt("overdue", "Breakfast", "07:00"),
        )
        val snapshot = doses(plans, listOf(taken("taken", "08:00")))
        assertEquals(listOf("overdue", "due", "later1", "later2", "taken"), snapshot.doses.map { it.planId })
        assertEquals(
            listOf(
                HomeWidgetSnapshot.DoseLineStatus.OVERDUE,
                HomeWidgetSnapshot.DoseLineStatus.DUE,
                HomeWidgetSnapshot.DoseLineStatus.LATER,
                HomeWidgetSnapshot.DoseLineStatus.LATER,
                HomeWidgetSnapshot.DoseLineStatus.TAKEN,
            ),
            snapshot.doses.map { it.status },
        )
    }

    @Test fun eachLineCarriesTheSlotIdentityTheTakenButtonNeeds() {
        val line = doses(listOf(planAt("p1", "Folic acid", "11:00"))).doses.single()
        assertEquals("p1", line.planId)
        assertEquals("person", line.personId)
        assertEquals(slot("11:00"), line.scheduledAt)
        assertEquals("Folic acid", line.label)
        assertEquals("5 ml · 11:00 am", line.detail)
        assertFalse(line.highAlert)
        assertNull(line.weekdayLine)
    }

    @Test fun timesFollowTheSystemClockSetting() {
        val plan = planAt("p1", "Folic acid", "14:00")
        assertEquals("5 ml · 2:00 pm", doses(listOf(plan)).doses.single().detail)
        assertEquals("5 ml · 14:00", doses(listOf(plan), is24Hour = true).doses.single().detail)
    }

    @Test fun aLoggedDoseKeepsItsStatusWordsOutOfTheDetailLine() {
        val line = doses(listOf(planAt("p1", "Folic acid", "08:00")), listOf(taken("p1", "08:00"))).doses.single()
        assertEquals(HomeWidgetSnapshot.DoseLineStatus.TAKEN, line.status)
        assertEquals("5 ml · 8:00 am", line.detail)
    }

    @Test fun methotrexateIsHighAlertWithItsWeekdayInWords() {
        // 2026-09-16 is a Wednesday (ISO 3).
        val mtx = planAt("mtx", "Methotrexate", "09:00", medicineId = "m-mtx").copy(scheduleType = ScheduleType.WEEKLY, daysOfWeek = listOf(3))
        val snapshot = doses(
            listOf(mtx, planAt("fa", "Folic acid", "09:00", medicineId = "m-fa")),
            medicines = listOf(medicine("m-mtx", "methotrexate"), medicine("m-fa", "folic acid")),
        )
        val high = snapshot.doses.single { it.planId == "mtx" }
        val ordinary = snapshot.doses.single { it.planId == "fa" }
        assertTrue(high.highAlert)
        assertEquals("Once a week · Wednesdays only", high.weekdayLine)
        assertFalse(ordinary.highAlert)
        assertNull(ordinary.weekdayLine)
    }

    @Test fun aDailyHighAlertPlanIsFlaggedAndSaysSo() {
        val mtx = planAt("mtx", "Methotrexate", "09:00", medicineId = "m-mtx")
        val line = doses(listOf(mtx), medicines = listOf(medicine("m-mtx", "Methotrexate sodium"))).doses.single()
        assertTrue(line.highAlert)
        assertEquals("Every day — check this is intended", line.weekdayLine)
    }

    @Test fun aDoseWhoseMedicineIsUnknownIsNotJudgedHighAlert() {
        // The widget callback refuses to log it anyway (it needs the medicine to judge); the snapshot never guesses.
        assertFalse(doses(listOf(planAt("p1", "Mystery", "09:00", medicineId = "gone"))).doses.single().highAlert)
    }

    @Test fun extraDosesAreCountedNotDropped() {
        val plans = listOf("08:00", "09:00", "11:00", "12:00", "13:00").mapIndexed { i, time -> planAt("p$i", "Med $i", time) }
        val snapshot = doses(plans, maxLines = 3)
        assertEquals(3, snapshot.doses.size)
        assertEquals(2, snapshot.moreCount)
        assertEquals(0, doses(plans).moreCount)
    }

    @Test fun otherPeoplesPlansAndAsNeededPlansAreNotListed() {
        val plans = listOf(
            planAt("mine", "Mine", "09:00"),
            planAt("theirs", "Theirs", "09:00", personId = "other"),
            planAt("prn", "As needed", "09:00").copy(scheduleType = ScheduleType.AS_NEEDED),
        )
        assertEquals(listOf("mine"), doses(plans).doses.map { it.planId })
    }

    @Test fun childrenAreMarkedSoTheButtonSaysGiven() {
        val plan = planAt("p1", "Syrup", "09:00")
        assertFalse(doses(listOf(plan)).isChild)
        assertTrue(doses(listOf(plan), person = person().copy(isChildOverride = true)).isChild)
    }

    @Test fun emergencyCardListsRecordedAllergies() {
        val allergy = Allergy("a1", "person", "Penicillin", severity = AllergySeverity.SEVERE, source = AllergySource.STATED, audit = audit)
        val snapshot = HomeWidgetSnapshot.emergencyCard(
            personId = "person",
            people = listOf(person(bloodGroup = "O+")),
            allergies = listOf(allergy),
            conditions = emptyList(),
            demoLabel = null,
        )
        assertEquals("Meera", snapshot.personName)
        assertEquals("Blood group: O+", snapshot.bloodGroupLine)
        assertTrue(snapshot.allergyLines.single().contains("Penicillin"))
    }
}
