package com.familyhealth.app.domain.logic

object MonitoringSchedule {
    private var bundle: MonitoringScheduleBundle? = null

    fun install(catalog: MonitoringScheduleBundle) {
        bundle = catalog
    }

    fun isInstalled(): Boolean = bundle != null

    val version: String get() = requireBundle().version
    val label: String get() = requireBundle().label

    fun testsForSalt(salt: String): List<MonitoringTestEntry> {
        val token = normalizeToken(salt)
        if (token.isEmpty()) return emptyList()
        return requireBundle().entries
            .firstOrNull { entry -> entry.saltTokens.any { normalizeToken(it) == token } }
            ?.tests
            .orEmpty()
    }

    private fun requireBundle(): MonitoringScheduleBundle =
        bundle ?: error("Monitoring schedule catalog is not installed")

    private fun normalizeToken(value: String): String =
        value.trim().lowercase().replace(Regex("[^a-z0-9]+"), "")
}
