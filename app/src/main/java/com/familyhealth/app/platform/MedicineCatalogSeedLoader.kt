package com.familyhealth.app.platform

import android.content.Context
import com.familyhealth.app.domain.logic.MedicineCatalogSeed
import com.familyhealth.app.domain.logic.SeedMedicine

/** Reads the bundled medicine seed once per process. A seed that cannot be read leaves the catalog to the household's own entries. */
object MedicineCatalogSeedLoader {
    private const val ASSET = "medicine_catalog_seed.json"

    @Volatile private var cached: List<SeedMedicine>? = null

    fun fromAssets(context: Context): List<SeedMedicine> = cached ?: synchronized(this) {
        cached ?: runCatching {
            MedicineCatalogSeed.parse(context.applicationContext.assets.open(ASSET).bufferedReader().use { it.readText() })
        }.getOrNull()?.also { cached = it } ?: emptyList()
    }
}
