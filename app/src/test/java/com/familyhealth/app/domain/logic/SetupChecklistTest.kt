package com.familyhealth.app.domain.logic

import com.familyhealth.app.platform.DemoSeedData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupChecklistTest {
    private fun signals(
        names: List<String> = listOf("Me", "Family member", "Child"),
        notifications: Boolean = false,
        exact: Boolean = false,
        battery: Boolean = false,
        drive: Boolean = false,
        ai: Boolean = false,
    ) = SetupSignals(names, notifications, exact, battery, drive, ai)

    @Test fun aFreshInstallHasNothingDone() {
        val progress = SetupChecklist.progress(signals())
        assertEquals(0, progress.doneCount)
        assertEquals(6, progress.total)
        assertEquals(SetupStep.FAMILY, progress.nextStep)
        assertFalse(progress.requiredComplete)
        assertTrue(SetupChecklist.isVisible(progress, hidden = false))
    }

    @Test fun theStarterPlaceholdersAreExactlyWhatTheAppSeeds() {
        var counter = 0
        val seeded = DemoSeedData.blankStarterPeople(1L, "device", "Phone") { "id-${counter++}" }.map { it.name }.toSet()
        assertEquals(SetupChecklist.starterNames, seeded)
    }

    @Test fun anyPersonWithARealNameCompletesTheFamilyStep() {
        val progress = SetupChecklist.progress(signals(names = listOf("Me", "Meera", "Child")))
        assertTrue(progress.isDone(SetupStep.FAMILY))
        assertEquals(listOf("Meera"), progress.familyNames)
    }

    @Test fun placeholdersAreMatchedIgnoringCaseAndSpaces() {
        assertFalse(SetupChecklist.progress(signals(names = listOf(" me ", "FAMILY MEMBER", "child", "  "))).isDone(SetupStep.FAMILY))
    }

    @Test fun everyStepReadsItsOwnSignal() {
        assertEquals(setOf(SetupStep.NOTIFICATIONS), SetupChecklist.progress(signals(notifications = true)).done)
        assertEquals(setOf(SetupStep.EXACT_ALARMS), SetupChecklist.progress(signals(exact = true)).done)
        assertEquals(setOf(SetupStep.BATTERY), SetupChecklist.progress(signals(battery = true)).done)
        assertEquals(setOf(SetupStep.DRIVE), SetupChecklist.progress(signals(drive = true)).done)
        assertEquals(setOf(SetupStep.AI), SetupChecklist.progress(signals(ai = true)).done)
    }

    @Test fun nextStepIsTheFirstOpenOneInOrder() {
        val progress = SetupChecklist.progress(signals(names = listOf("Meera"), notifications = true))
        assertEquals(2, progress.doneCount)
        assertEquals(SetupStep.EXACT_ALARMS, progress.nextStep)
    }

    @Test fun theChecklistClosesOnceTheFourRequiredStepsAreDone() {
        val progress = SetupChecklist.progress(signals(names = listOf("Meera"), notifications = true, exact = true, battery = true))
        assertEquals(4, progress.doneCount)
        assertTrue(progress.requiredComplete)
        assertFalse(SetupChecklist.isVisible(progress, hidden = false))
        assertEquals(SetupStep.DRIVE, progress.nextStep)
    }

    @Test fun anOptionalStepAloneDoesNotCloseIt() {
        val progress = SetupChecklist.progress(signals(drive = true, ai = true))
        assertFalse(progress.requiredComplete)
        assertTrue(SetupChecklist.isVisible(progress, hidden = false))
    }

    @Test fun hidingItWinsEvenWhenStepsAreOpen() {
        assertFalse(SetupChecklist.isVisible(SetupChecklist.progress(signals()), hidden = true))
    }

    @Test fun everythingDoneLeavesNoNextStep() {
        val all = SetupChecklist.progress(signals(listOf("Meera"), notifications = true, exact = true, battery = true, drive = true, ai = true))
        assertEquals(6, all.doneCount)
        assertNull(all.nextStep)
    }

    @Test fun familySummaryListsThreeNamesThenCountsTheRest() {
        assertEquals("Meera, Arjun, Anaya", SetupChecklist.familySummary(listOf("Meera", "Arjun", "Anaya")))
        assertEquals("Meera, Arjun, Anaya +2", SetupChecklist.familySummary(listOf("Meera", "Arjun", "Anaya", "Ravi", "Isha")))
    }
}
