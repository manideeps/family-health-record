package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineCatalogEntry
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One entry of the bundled medicine seed (`medicine_catalog_seed.json`): salts only, never a strength, with where it was checked. */
@Serializable
data class SeedMedicine(
    val brand: String,
    val salts: List<String>,
    val manufacturer: String,
    val source: String,
)

@Serializable
private data class MedicineSeedBundle(val version: String, val entries: List<SeedMedicine>)

object MedicineCatalogSeed {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(raw: String): List<SeedMedicine> {
        val bundle = json.decodeFromString<MedicineSeedBundle>(raw.trim())
        require(bundle.version.isNotBlank()) { "Medicine seed version is required" }
        bundle.entries.forEach { entry ->
            require(MedicineCatalogRules.brandKey(entry.brand).isNotEmpty()) { "Each seed medicine needs a brand" }
            require(entry.salts.isNotEmpty() && entry.salts.all { it.isNotBlank() }) { "${entry.brand}: salts are required" }
        }
        return bundle.entries
    }
}

/** Where a [CatalogMatch] came from, in the order they are trusted: the household's own additions, the bundled seed, then its history. */
enum class CatalogOrigin { CUSTOM, SEED, CONFIRMED }

/** What the catalog knows about a brand: the brand as the catalog spells it and the salt or salts it contains. */
data class CatalogMatch(val brand: String, val salts: List<String>, val origin: CatalogOrigin) {
    /** The salts as one value for a salt field: "ibuprofen + paracetamol". */
    val saltText: String get() = MedicineCatalogRules.joinSalts(salts)
}

/**
 * The medicine catalog the review step reads (spec 6.3): the bundled seed, the household's own additions and the medicines
 * already saved from confirmed prescriptions. It only suggests; nothing here writes a row, and it never knows a strength.
 *
 * [match] is exact on [MedicineCatalogRules.brandKey]. Where a source holds one key with different salts (brand names are not
 * unique) that source is skipped for the key rather than guessed at, and the next one is tried.
 */
class MedicineCatalog(
    seed: List<SeedMedicine> = emptyList(),
    custom: List<MedicineCatalogEntry> = emptyList(),
    confirmed: List<Medicine> = emptyList(),
) {
    private val byOrigin: List<Pair<CatalogOrigin, Map<String, CatalogMatch>>> = listOf(
        CatalogOrigin.CUSTOM to unambiguous(
            custom.filter { it.audit.deletedAt == null }.map { Candidate(it.brandKey.ifEmpty { MedicineCatalogRules.brandKey(it.brand) }, it.brand, MedicineCatalogRules.saltList(it.salt)) },
            CatalogOrigin.CUSTOM,
        ),
        CatalogOrigin.SEED to unambiguous(
            seed.map { Candidate(MedicineCatalogRules.brandKey(it.brand), it.brand, it.salts) },
            CatalogOrigin.SEED,
        ),
        CatalogOrigin.CONFIRMED to unambiguous(
            confirmed.filter { it.audit.deletedAt == null }.mapNotNull { medicine ->
                val brand = medicine.brandName?.trim().orEmpty()
                val key = MedicineCatalogRules.brandKey(brand)
                val salts = MedicineCatalogRules.saltList(medicine.salt)
                // A salt that only repeats the brand (the fallback a row without a salt is stored with) says nothing.
                if (key.isEmpty() || salts.isEmpty() || MedicineCatalogRules.brandKey(medicine.salt) == key) null
                else Candidate(key, brand, salts)
            },
            CatalogOrigin.CONFIRMED,
        ),
    )

    /**
     * The match for a medicine as written on a prescription, or null when no source knows exactly that brand. The full key is
     * tried across every source first; only then the key without one trailing strength number ("Cetzine 10 mg" finds "Cetzine").
     */
    fun match(rowName: String): CatalogMatch? {
        val key = MedicineCatalogRules.brandKey(rowName)
        if (key.isEmpty()) return null
        lookup(key)?.let { return it }
        return MedicineCatalogRules.keyWithoutTrailingNumber(rowName)?.let(::lookup)
    }

    private fun lookup(key: String): CatalogMatch? = byOrigin.firstNotNullOfOrNull { (_, entries) -> entries[key] }

    private class Candidate(val key: String, val brand: String, val salts: List<String>)

    private fun unambiguous(candidates: List<Candidate>, origin: CatalogOrigin): Map<String, CatalogMatch> =
        candidates.filter { it.key.isNotEmpty() }.groupBy { it.key }.mapNotNull { (key, group) ->
            val distinct = group.map { saltKey(it.salts) }.toSet()
            if (distinct.size != 1) null else key to group.first().let { CatalogMatch(it.brand, it.salts, origin) }
        }.toMap()

    private fun saltKey(salts: List<String>): String =
        salts.map { it.trim().lowercase(Locale.ROOT) }.sorted().joinToString("+")

    companion object {
        /** Whether [rowSalt] already says what [match] says: the same salts, in any order and case. A blank salt does not. */
        fun saltAgrees(rowSalt: String, match: CatalogMatch): Boolean {
            val row = MedicineCatalogRules.saltList(rowSalt).map { it.lowercase(Locale.ROOT) }.sorted()
            return row.isNotEmpty() && row == match.salts.map { it.trim().lowercase(Locale.ROOT) }.sorted()
        }

        /**
         * The salt text a "Use <salt>" button may offer for a Review row, or null when none is offered: the row already says it,
         * or taking it would drop a high-alert guard (the row's stored salt is high-alert and the catalog's is not), which a
         * suggestion must never do. Taking it is always an explicit tap; the high-alert checks then run on the new salt.
         */
        fun offeredSalt(rowSalt: String, rowName: String, match: CatalogMatch): String? {
            if (saltAgrees(rowSalt, match)) return null
            val dropsGuard = HighAlertRules.isHighAlertReviewRow(rowSalt, rowName) && !HighAlertRules.isHighAlertSalt(match.saltText)
            return match.saltText.takeIf { !dropsGuard }
        }
    }
}
