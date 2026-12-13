package com.familyhealth.app.integration.extraction

import com.familyhealth.app.domain.repository.IntegrationRepository

object SearchablePdfRuntime {
    @Volatile private var dependencies: Dependencies? = null

    fun install(repository: IntegrationRepository, generator: SearchablePdfGenerator) {
        dependencies = Dependencies(repository, generator)
    }

    fun require(): Dependencies = dependencies ?: error("SearchablePdfRuntime must be installed by HealthApplication")

    data class Dependencies(
        val repository: IntegrationRepository,
        val generator: SearchablePdfGenerator,
    )
}
