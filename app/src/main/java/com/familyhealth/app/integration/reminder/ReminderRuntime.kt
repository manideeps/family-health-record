package com.familyhealth.app.integration.reminder

import com.familyhealth.app.domain.repository.IntegrationRepository

object ReminderRuntime {
    @Volatile private var dependencies: Dependencies? = null

    fun install(repository: IntegrationRepository, scheduler: ReminderAlarmScheduler, loggedByUser: () -> String) {
        dependencies = Dependencies(repository, scheduler, loggedByUser)
    }

    fun require(): Dependencies = dependencies ?: error("ReminderRuntime must be installed by HealthApplication")

    data class Dependencies(
        val repository: IntegrationRepository,
        val scheduler: ReminderAlarmScheduler,
        val loggedByUser: () -> String,
    )
}
