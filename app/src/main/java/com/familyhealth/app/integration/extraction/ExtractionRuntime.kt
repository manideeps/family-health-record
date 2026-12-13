package com.familyhealth.app.integration.extraction

import com.familyhealth.app.domain.repository.IntegrationRepository

/** Application composition root installs this once; receivers/workers never fabricate dependencies. */
object ExtractionRuntime {
    @Volatile
    private var dependencies: Dependencies? = null

    fun install(repository: IntegrationRepository, reader: DocumentReader, preparer: DocumentInputPreparer) {
        dependencies = Dependencies(repository, reader, preparer)
    }

    fun require(): Dependencies = dependencies
        ?: error("ExtractionRuntime must be installed by HealthApplication")

    data class Dependencies(
        val repository: IntegrationRepository,
        val reader: DocumentReader,
        val preparer: DocumentInputPreparer,
    )
}
