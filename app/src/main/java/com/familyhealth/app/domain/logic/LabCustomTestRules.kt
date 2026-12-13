package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.LabCustomTest
import com.familyhealth.app.domain.model.LabTest
import com.familyhealth.app.domain.model.LabValueType

/** Rules for the lab tests a household adds to the built-in catalog (spec 5.4 "user additions"). */
object LabCustomTestRules {
    /** Uppercase like the built-in codes: a letter first, then letters, digits and underscores. */
    val CODE_PATTERN = Regex("^[A-Z][A-Z0-9_]{1,23}$")
    const val MAX_NAME_LENGTH = 60
    const val MAX_UNIT_LENGTH = 24

    /** The category a custom test is charted and listed under when it names no built-in panel. */
    const val DEFAULT_CATEGORY = "My tests"

    /** The result kinds a custom test can have. RATIO stays a built-in only kind. */
    val ALLOWED_KINDS = listOf(LabValueType.NUMBER, LabValueType.TEXT)

    fun normalizedCode(value: String): String = value.trim().uppercase()

    fun isValidCodeFormat(value: String): Boolean = CODE_PATTERN.matches(normalizedCode(value))

    /**
     * The test as it is stored, or an [IllegalArgumentException] naming the first problem.
     *
     * [builtIn] is the bundled catalog, panels included; its codes (and its names) are reserved. [existing] are the household's
     * live custom tests. A code that matches one of them is an edit of it, unless [isNew] says the person is adding a test,
     * which then must not take the code of a live one. Codes that differ only in punctuation also collide, because the name
     * resolver compares codes with punctuation removed.
     */
    fun preparedForUpsert(
        test: LabCustomTest,
        builtIn: Collection<LabTest>,
        existing: Collection<LabCustomTest> = emptyList(),
        isNew: Boolean = false,
    ): LabCustomTest {
        val code = normalizedCode(test.code)
        require(CODE_PATTERN.matches(code)) {
            "A code starts with a letter and uses 2 to 24 capital letters, digits or underscores."
        }
        val token = LabAliasResolver.normalize(code)
        require(builtIn.none { LabAliasResolver.normalize(it.code) == token }) { "$code is already a built-in test or panel code." }
        val live = existing.filter { it.audit.deletedAt == null }
        require(live.none { it.code != code && LabAliasResolver.normalize(it.code) == token }) { "A similar code is already in use." }
        require(!(isNew && live.any { it.code == code })) { "A test with the code $code already exists." }

        val name = test.displayName.trim()
        require(name.isNotEmpty()) { "A test name is required." }
        require(name.length <= MAX_NAME_LENGTH) { "Keep the test name under $MAX_NAME_LENGTH characters." }
        val nameToken = LabAliasResolver.normalize(name)
        require(nameToken.isNotEmpty()) { "A test name is required." }
        require(builtIn.none { LabAliasResolver.normalize(it.displayName) == nameToken }) { "A built-in test already has this name." }
        require(live.none { it.code != code && LabAliasResolver.normalize(it.displayName) == nameToken }) { "Another of your tests already has this name." }

        require(test.valueType in ALLOWED_KINDS) { "A test result is either a number or text." }
        val unit = test.canonicalUnit?.trim()?.takeIf(String::isNotEmpty)
        if (test.valueType == LabValueType.NUMBER) {
            require(unit != null) { "A unit is required for a numeric test." }
            require(unit.length <= MAX_UNIT_LENGTH) { "Keep the unit under $MAX_UNIT_LENGTH characters." }
        }

        val panel = test.panelCode?.trim()?.uppercase()?.takeIf(String::isNotEmpty)
        if (panel != null) {
            require(builtIn.any { it.isPanel && it.code.equals(panel, ignoreCase = true) }) { "Unknown panel $panel." }
        }
        return test.copy(
            code = code,
            displayName = name,
            canonicalUnit = if (test.valueType == LabValueType.NUMBER) unit else null,
            panelCode = panel,
        )
    }

    /** Why [test] cannot be removed, or null when nothing live uses its code. */
    fun removalBlock(liveResultCount: Int, liveAliasCount: Int): String? = when {
        liveResultCount > 0 && liveAliasCount > 0 ->
            "It is used by $liveResultCount lab ${plural(liveResultCount, "result")} and $liveAliasCount ${plural(liveAliasCount, "alias", "aliases")}. Remove those first."
        liveResultCount > 0 -> "It is used by $liveResultCount lab ${plural(liveResultCount, "result")}. Remove those first."
        liveAliasCount > 0 -> "It is used by $liveAliasCount ${plural(liveAliasCount, "alias", "aliases")}. Remove those first."
        else -> null
    }

    /** The catalog entry a custom test stands for: numeric tests chart, text tests do not. [builtIn] names its panel's category. */
    fun asCatalogTest(test: LabCustomTest, builtIn: Collection<LabTest>): LabTest {
        val panel = test.panelCode?.let { code -> builtIn.firstOrNull { it.isPanel && it.code.equals(code, ignoreCase = true) } }
        val numeric = test.valueType == LabValueType.NUMBER
        return LabTest(
            code = test.code,
            displayName = test.displayName,
            category = panel?.displayName ?: DEFAULT_CATEGORY,
            canonicalUnit = if (numeric) test.canonicalUnit else null,
            valueType = if (numeric) LabValueType.NUMBER else LabValueType.TEXT,
            chartable = numeric,
        )
    }

    /** The built-in catalog followed by the live custom tests, in code order within each group. */
    fun merged(builtIn: List<LabTest>, custom: Collection<LabCustomTest>): List<LabTest> =
        builtIn + custom.filter { it.audit.deletedAt == null }.sortedBy { it.code }.map { asCatalogTest(it, builtIn) }

    private fun plural(count: Int, one: String, many: String = "${one}s") = if (count == 1) one else many
}
