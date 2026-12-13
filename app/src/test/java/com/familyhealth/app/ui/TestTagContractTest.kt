package com.familyhealth.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Redesign guardrail (DESIGN-V3 slice 0): every test tag an instrumented test looks up must still be
 * produced somewhere in the app. Renaming a tag therefore fails here until the instrumented tests are
 * updated in the same change, instead of surfacing later as a device-only failure.
 */
class TestTagContractTest {
    private val tagCall = Regex("""testTag\(\s*"([^"]*)"""")
    // testTag = "…", and tag parameters passed down to a composable that applies them (e.g. showOnPageTag = "…").
    private val tagArgument = Regex("""\b[a-z][A-Za-z]*Tag\s*=\s*"([^"]*)"""")
    private val testLookup = Regex("""(?:WithTag|hasTestTag|tagInList)\(\s*"([^"]*)"""")

    private fun sources(path: String): List<String> =
        File(path).walkTopDown().filter { it.isFile && it.extension == "kt" }.map { it.readText() }.toList()

    @Test fun everyInstrumentedTestTagIsStillProducedByTheApp() {
        val app = sources("src/main/java")
        val produced = app.flatMap { text -> (tagCall.findAll(text) + tagArgument.findAll(text)).map { it.groupValues[1] } }
        val literals = produced.filterNot { '$' in it }.toSet()
        val prefixes = produced.filter { '$' in it }.map { it.substringBefore('$') }.filter { it.isNotEmpty() }.toSet()

        val used = sources("src/androidTest/java").flatMap { text -> testLookup.findAll(text).map { it.groupValues[1] } }.toSet()

        assertTrue("Scanned too few app tags (${literals.size}); is the working directory the app module?", literals.size > 150)
        assertTrue("Scanned too few instrumented-test tags (${used.size})", used.size > 30)

        val missing = used.filterNot { tag ->
            val stem = tag.substringBefore('$')
            if ('$' in tag) literals.any { it.startsWith(stem) } || prefixes.any { it.startsWith(stem) || stem.startsWith(it) }
            else tag in literals || prefixes.any { tag.startsWith(it) }
        }.sorted()
        assertTrue("Instrumented tests use tags the app no longer produces: $missing", missing.isEmpty())
    }
}
