package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.Facility
import com.familyhealth.app.domain.model.LabTest
import com.familyhealth.app.domain.model.LabTestAlias
import com.familyhealth.app.integration.gemini.LabCatalogHint

object LabAliasRules {
    fun preparedForUpsert(
        alias: LabTestAlias,
        catalog: Collection<LabTest>,
        facilities: Collection<Facility>,
        existing: Collection<LabTestAlias> = emptyList(),
    ): LabTestAlias {
        val text = alias.aliasText.trim()
        require(text.isNotBlank()) { "Alias text is required" }
        val code = alias.code.trim().uppercase()
        require(catalog.any { it.code.equals(code, ignoreCase = true) }) { "Unknown catalog code $code" }
        alias.facilityId?.let { facilityId ->
            require(facilities.any { it.id == facilityId && it.audit.deletedAt == null }) {
                "Unknown facility $facilityId"
            }
        }
        val duplicate = existing.any { other ->
            other.id != alias.id &&
                other.audit.deletedAt == null &&
                other.facilityId == alias.facilityId &&
                other.aliasText.equals(text, ignoreCase = true)
        }
        require(!duplicate) { "An alias with this name already exists for this scope." }
        return alias.copy(
            aliasText = text,
            code = code,
            unitAsPrinted = alias.unitAsPrinted?.trim()?.takeIf(String::isNotEmpty),
        )
    }
}

object LabAliasResolver {
    fun normalize(value: String): String = value.trim().lowercase().replace(Regex("[^a-z0-9]"), "")

    fun resolveCode(
        printedName: String,
        catalog: Collection<LabTest>,
        aliases: Collection<LabTestAlias>,
        facilityId: String? = null,
    ): String? {
        val token = normalize(printedName)
        if (token.isEmpty()) return null
        catalog.firstOrNull { normalize(it.code) == token }?.code?.let { return it.uppercase() }
        catalog.firstOrNull { normalize(it.displayName) == token }?.code?.let { return it.uppercase() }
        matchingAliases(aliases, facilityId)
            .firstOrNull { normalize(it.aliasText) == token }
            ?.code
            ?.let { return it.uppercase() }
        return builtInSuggest(printedName).takeIf { suggested ->
            catalog.any { it.code.equals(suggested, ignoreCase = true) }
        }?.uppercase()
    }

    fun isCatalogCode(value: String, catalog: Collection<LabTest>): Boolean =
        catalog.any { it.code.equals(value.trim(), ignoreCase = true) }

    fun isMapped(
        testName: String,
        asWritten: String,
        catalog: Collection<LabTest>,
        aliases: Collection<LabTestAlias>,
        facilityId: String? = null,
    ): Boolean = isCatalogCode(testName, catalog) ||
        resolveCode(asWritten.ifBlank { testName }, catalog, aliases, facilityId) != null

    fun catalogHints(
        catalog: List<LabTest>,
        aliases: List<LabTestAlias>,
        facilityId: String? = null,
        cap: Int = 200,
    ): List<LabCatalogHint> {
        val scoped = matchingAliases(aliases, facilityId)
        return catalog.map { test ->
            val aliasTexts = scoped
                .filter { it.code.equals(test.code, ignoreCase = true) }
                .map { it.aliasText }
                .distinct()
                .take(cap)
            LabCatalogHint(test.code, test.displayName, aliasTexts)
        }
    }

    fun builtInSuggest(value: String): String = when (normalize(value)) {
        "crp", "creactiveprotein", "creactiveproteinquantitative" -> "CRP"
        "esr", "erythrocytesedimentationrate" -> "ESR"
        "haemoglobin", "hemoglobin", "hb" -> "HB"
        "sgpt", "alt", "altsgpt" -> "ALT"
        "sgot", "ast", "astsgot" -> "AST"
        "platelets", "plateletcount" -> "PLT"
        "creatinine" -> "CREA"
        else -> value.trim()
    }

    private fun matchingAliases(aliases: Collection<LabTestAlias>, facilityId: String?): List<LabTestAlias> =
        aliases.filter { alias ->
            alias.audit.deletedAt == null &&
                (alias.facilityId == null || alias.facilityId == facilityId)
        }
}
