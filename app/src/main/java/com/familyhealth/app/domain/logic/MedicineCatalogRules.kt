package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.MedicineCatalogEntry
import java.util.Locale

/**
 * Rules for the medicine catalog (spec 6.3). The catalog only suggests: the review step shows what a brand is known to
 * contain and a person taps to use it. Matching is deliberately narrow: one normalized brand key, exact equality, no
 * fuzzy or prefix matching, so "Cetzine" never stands for "Cetzine-A".
 */
object MedicineCatalogRules {
    const val MAX_BRAND_LENGTH = 80
    const val MAX_SALT_LENGTH = 120
    const val MAX_FORM_LENGTH = 40
    const val MAX_NOTES_LENGTH = 200

    /** Dosage-form words a prescription writes before the brand ("Tab. Dolo 650"). Compared without a trailing dot. */
    private val LEADING_FORM_WORDS = setOf(
        "tab", "tablet", "cap", "capsule", "syp", "syrup", "susp", "suspension", "inj", "drops",
    )

    /** Unit words written after the brand ("Dolo 650 mg"). The number before them stays: it can be part of the brand. */
    private val TRAILING_UNIT_WORDS = setOf("mg", "ml", "mcg", "g", "iu")

    private val GLUED_UNIT = Regex("^(.*\\d)(mg|ml|mcg|g|iu)$")

    /**
     * The brand as it reads without the dosage form in front and the unit behind, case kept: "Tab. Dolo 650 mg" is
     * "Dolo 650". Hyphens and other punctuation inside the brand stay ("Dolo-Cold").
     */
    fun displayBrand(raw: String): String {
        val tokens = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        while (tokens.size > 1 && tokens.first().trimEnd('.').lowercase(Locale.ROOT) in LEADING_FORM_WORDS) tokens.removeAt(0)
        if (tokens.size > 1 && tokens.last().lowercase(Locale.ROOT) in TRAILING_UNIT_WORDS) {
            tokens.removeAt(tokens.lastIndex)
        } else if (tokens.isNotEmpty()) {
            // "650mg" written as one word.
            GLUED_UNIT.matchEntire(tokens.last().lowercase(Locale.ROOT))?.let { match ->
                tokens[tokens.lastIndex] = tokens.last().substring(0, match.groupValues[1].length)
            }
        }
        return tokens.joinToString(" ")
    }

    /**
     * The key two spellings of one brand share: [displayBrand], lowercased, with everything but letters and digits removed.
     * Blank when nothing is left (the caller must not match on a blank key).
     */
    fun brandKey(raw: String): String =
        displayBrand(raw).lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{Nd}]+"), "")

    private val PURE_NUMBER = Regex("^\\d+([.,]\\d+)?$")

    /**
     * The key of the row with one trailing pure-number word (a strength written after the brand, "Cetzine 10 mg") taken off,
     * or null when the row has no such word or nothing would be left. Only a second try after [brandKey]: a brand whose own
     * number is part of its name ("Dolo 650") matches on the full key first.
     */
    fun keyWithoutTrailingNumber(raw: String): String? {
        val tokens = displayBrand(raw).split(' ').filter { it.isNotEmpty() }
        if (tokens.size < 2 || !PURE_NUMBER.matches(tokens.last())) return null
        return brandKey(tokens.dropLast(1).joinToString(" ")).takeIf { it.isNotEmpty() }
    }

    /** The salts of a catalog value written as "a + b" (also "a, b" and "a / b"), trimmed, in order, without blanks. */
    fun saltList(salt: String): List<String> = salt.split(Regex("\\s*[+,/]\\s*")).map(String::trim).filter(String::isNotEmpty)

    /** The salts as one editable value: "ibuprofen + paracetamol". */
    fun joinSalts(salts: List<String>): String = salts.joinToString(" + ")

    /** The entry as it is stored (trimmed, key computed), or an [IllegalArgumentException] naming the first problem. */
    fun prepared(entry: MedicineCatalogEntry): MedicineCatalogEntry {
        val brand = entry.brand.trim()
        require(brand.isNotEmpty()) { "A brand name is required." }
        require(brand.length <= MAX_BRAND_LENGTH) { "Keep the brand under $MAX_BRAND_LENGTH characters." }
        val key = brandKey(brand)
        require(key.isNotEmpty()) { "A brand name is required." }
        val salt = entry.salt.trim()
        require(salt.isNotEmpty()) { "A salt is required." }
        require(salt.length <= MAX_SALT_LENGTH) { "Keep the salt under $MAX_SALT_LENGTH characters." }
        val form = entry.form?.trim()?.takeIf(String::isNotEmpty)
        require(form == null || form.length <= MAX_FORM_LENGTH) { "Keep the form under $MAX_FORM_LENGTH characters." }
        val notes = entry.notes?.trim()?.takeIf(String::isNotEmpty)
        require(notes == null || notes.length <= MAX_NOTES_LENGTH) { "Keep the notes under $MAX_NOTES_LENGTH characters." }
        return entry.copy(brand = brand, brandKey = key, salt = salt, form = form, notes = notes)
    }

    /** Why [brand] and [salt] cannot be saved yet, or null. The same checks as [prepared], for a form that shows the reason. */
    fun problem(brand: String, salt: String): String? = runCatching {
        prepared(MedicineCatalogEntry("", brand, "", salt, audit = AuditStamp(0, 0, "", "")))
    }.exceptionOrNull()?.message
}
