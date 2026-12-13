package com.familyhealth.app.domain.logic

/**
 * The first-run setup checklist on Today (DESIGN-V3 R-3). Pure: the platform reads the device into
 * [SetupSignals], this decides which steps are done and whether the checklist still shows.
 */
enum class SetupStep(val required: Boolean) {
    FAMILY(true),
    NOTIFICATIONS(true),
    EXACT_ALARMS(true),
    BATTERY(true),
    DRIVE(false),
    AI(false),
}

/** What the device and the app currently say. Built on the platform side, once per resume. */
data class SetupSignals(
    val personNames: List<String>,
    val notificationsAllowed: Boolean,
    val exactAlarmsAllowed: Boolean,
    val batteryUnrestricted: Boolean,
    val driveConfigured: Boolean,
    val aiConfigured: Boolean,
)

data class SetupProgress(val done: Set<SetupStep>, val familyNames: List<String>) {
    val total: Int get() = SetupStep.entries.size
    val doneCount: Int get() = done.size
    val requiredComplete: Boolean get() = SetupStep.entries.filter { it.required }.all { it in done }

    fun isDone(step: SetupStep): Boolean = step in done

    /** The first step still open: the one that gets the filled button (R-5). */
    val nextStep: SetupStep? get() = SetupStep.entries.firstOrNull { it !in done }
}

object SetupChecklist {
    /** The names `DemoSeedData.blankStarterPeople` gives a fresh install. A person still called one of these is not "your family" yet. */
    val starterNames: Set<String> = setOf("Me", "Family member", "Child")

    fun progress(signals: SetupSignals): SetupProgress {
        val family = signals.personNames.map(String::trim).filter { it.isNotEmpty() && starterNames.none { starter -> starter.equals(it, ignoreCase = true) } }
        val done = buildSet {
            if (family.isNotEmpty()) add(SetupStep.FAMILY)
            if (signals.notificationsAllowed) add(SetupStep.NOTIFICATIONS)
            if (signals.exactAlarmsAllowed) add(SetupStep.EXACT_ALARMS)
            if (signals.batteryUnrestricted) add(SetupStep.BATTERY)
            if (signals.driveConfigured) add(SetupStep.DRIVE)
            if (signals.aiConfigured) add(SetupStep.AI)
        }
        return SetupProgress(done, family)
    }

    /** Shown until every required step is done or the user hides it. The optional steps never keep it open. */
    fun isVisible(progress: SetupProgress, hidden: Boolean): Boolean = !hidden && !progress.requiredComplete

    /** "Meera, Arjun, Anaya", or "Meera, Arjun, Anaya +2" when there are more than [limit]. */
    fun familySummary(names: List<String>, limit: Int = 3): String =
        names.take(limit).joinToString(", ") + if (names.size > limit) " +${names.size - limit}" else ""
}
