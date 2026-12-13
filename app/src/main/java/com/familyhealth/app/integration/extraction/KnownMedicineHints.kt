package com.familyhealth.app.integration.extraction

import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineCatalogEntry
import com.familyhealth.app.integration.gemini.ExtractionPrompt
import com.familyhealth.app.integration.gemini.KnownMedicine
import java.util.Locale

/**
 * The known-medicine hints sent with an extraction: the household's own catalog entries (brand to salt, no strength) first,
 * then the medicines already saved, within the prompt's cap. Hints only: the model is told never to add a medicine that is
 * not on the page, and a hint never fills a row on its own.
 */
internal object KnownMedicineHints {
    fun build(
        saved: List<Medicine>,
        custom: List<MedicineCatalogEntry>,
        cap: Int = ExtractionPrompt.MAX_KNOWN_MEDICINES,
    ): List<KnownMedicine> {
        val own = custom.filter { it.audit.deletedAt == null }.map { KnownMedicine(it.brand, it.salt, null, null) }
        val history = saved.map { KnownMedicine(it.brandName, it.salt, it.strength, it.form.name) }
        return (own + history).distinctBy { listOf(it.brand, it.salt, it.strength).joinToString("|") { part -> part.orEmpty().trim().lowercase(Locale.ROOT) } }
            .take(cap)
    }
}
