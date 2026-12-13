package com.familyhealth.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot

import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.platform.DeleteEverythingSettings
import com.familyhealth.app.platform.Das28FeatureFlagSettings
import com.familyhealth.app.platform.DriveSettings
import com.familyhealth.app.integration.claude.ClaudeSettings
import com.familyhealth.app.integration.extraction.ExtractionProvider
import com.familyhealth.app.integration.extraction.ExtractionProviderStore
import com.familyhealth.app.platform.AiSettingsSection
import com.familyhealth.app.platform.LargeTextSettings
import com.familyhealth.app.platform.PrivacySettings
import com.familyhealth.app.platform.ReminderPermissionSettings
import com.familyhealth.app.platform.SyncBundleSettings
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.SamplePreviewSettings
import com.familyhealth.app.ui.SettingsScreen
import com.familyhealth.app.ui.SettingsSlots
import com.familyhealth.app.ui.design.RowDivider
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * DESIGN-V3 slice 8: Settings is one screen of eight kit sections. The secret fields stay masked and unsaved, and
 * Delete everything is a sheet whose confirm button needs the exact phrase. Settings is rendered with the real platform
 * sections and a recording repository, so no vault is read or deleted.
 */
class SettingsUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val providers = ExtractionProviderStore(context)
    private var originalProvider: ExtractionProvider? = null

    // The provider choice lives in the app's own preferences, so put it back as the test found it.
    @Before fun rememberProvider() { originalProvider = providers.provider() }

    @After fun restoreProvider() { originalProvider?.let(providers::setProvider) }

    /** Records the name of every repository call; Settings must never reach deleteEverything without the exact phrase. */
    private val calls = mutableListOf<String>()
    private val recording: HealthRepository = Proxy.newProxyInstance(
        HealthRepository::class.java.classLoader, arrayOf(HealthRepository::class.java),
    ) { proxy, method, args ->
        // Object methods (Compose compares remembered keys with equals/hashCode) must not be recorded or return null.
        when (method.name) {
            "equals" -> proxy === args?.firstOrNull()
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "RecordingHealthRepository"
            else -> { synchronized(calls) { calls += method.name }; null }
        }
    } as HealthRepository

    private val sections = listOf("ai", "backup", "reminders", "privacy", "display", "records", "sample", "danger")

    @Composable private fun Settings() {
        val scope = rememberCoroutineScope()
        SettingsScreen(
            state = HealthState(),
            onBack = {},
            slots = SettingsSlots(
                ai = { AiSettingsSection() },
                backup = {
                    DriveSettings(onConnectDrive = {}, driveStatus = "Not connected. Your records are saved on this phone.", onUploadPending = {})
                    RowDivider()
                    SyncBundleSettings(recording, onPickImportFile = {}, onShareExportFile = {})
                },
                reminders = { ReminderPermissionSettings() },
                privacy = { PrivacySettings(onExport = {}, onExportToDrive = {}, onLockChange = {}) },
                display = { LargeTextSettings(false, recording, scope) },
                das28 = { Das28FeatureFlagSettings(false, recording, scope) },
                sample = { SamplePreviewSettings(active = false, onEnter = {}, onExit = {}) },
                danger = { DeleteEverythingSettings(recording, scope, onStatus = {}) },
            ),
            onOpenLabAliases = {},
        )
    }

    private fun show() = compose.setContent { FamilyHealthTheme { Settings() } }

    @Test fun everySectionHeaderIsPresentInOrder() {
        show()
        val names = mapOf(
            "ai" to "AI document reading", "backup" to "Backup & Drive", "reminders" to "Reminders", "privacy" to "Privacy",
            "display" to "Display", "records" to "Records", "sample" to "Sample preview", "danger" to "Danger zone",
        )
        val tops = sections.map { name ->
            val header = compose.onNodeWithTag("settings_section_$name")
            header.assertTextContains(names.getValue(name), ignoreCase = true)
            header.getUnclippedBoundsInRoot().top
        }
        assertEquals("Sections are out of order: $tops", tops.sorted(), tops)
        assertEquals(sections.size, tops.distinct().size)
    }

    @Test fun recordsHoldsAliasesHistoryAndDas28() {
        show()
        compose.onNodeWithTag("settings_lab_aliases").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings_change_history").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings_das28_enabled").performScrollTo().assertIsDisplayed()
    }

    @Test fun theSamplePreviewButtonKeepsItsExactText() {
        show()
        compose.onNodeWithText("View sample design preview").performScrollTo().assertIsDisplayed()
    }

    @Test fun deleteEverythingNeedsTheExactPhraseAndNeverRunsOnAPartialOne() {
        show()
        compose.onNodeWithTag("delete_everything_open").performScrollTo().performClick()
        val confirm = compose.onNodeWithTag("delete_everything_confirm")
        confirm.assertIsNotEnabled()

        // A partial phrase, even with the acknowledgement ticked, stays disabled and a tap on it does nothing.
        compose.onNodeWithTag("delete_everything_phrase").performTextInput("Family")
        compose.onNodeWithTag("delete_everything_acknowledge").performClick()
        confirm.assertIsNotEnabled()
        confirm.performClick()

        // The exact phrase without the acknowledgement is also not enough.
        compose.onNodeWithTag("delete_everything_acknowledge").performClick()
        compose.onNodeWithTag("delete_everything_phrase").performTextReplacement("Family Health")
        confirm.assertIsNotEnabled()

        // Both together enable it (it is not tapped here: a real delete restarts the process); breaking the phrase disables it again.
        compose.onNodeWithTag("delete_everything_acknowledge").performClick()
        confirm.assertIsEnabled()
        compose.onNodeWithTag("delete_everything_phrase").performTextReplacement("Family Healt")
        confirm.assertIsNotEnabled()
        confirm.performClick()

        assertTrue("deleteEverything was called on a partial phrase: $calls", calls.none { it == "deleteEverything" })
    }

    @Test fun claudeIsTheDefaultProviderAndShowsTheClaudeKeyField() {
        providers.setProvider(ExtractionProvider.CLAUDE)
        show()
        compose.onNodeWithTag("settings_ai_provider_claude").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("settings_ai_provider_gemini").assertIsNotSelected()
        compose.onNodeWithTag("settings_claude_key").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings_claude_printed_model").assertTextContains("claude-haiku-5-5")
        compose.onNodeWithTag("settings_claude_handwritten_model").assertTextContains("claude-sonnet-5-5")
        compose.onAllNodesWithTag("settings_gemini_key").assertCountEquals(0)
    }

    @Test fun anUnsetProviderPreferenceMeansClaude() {
        // The default comes from the store, not from the UI: with nothing stored the section opens on Claude.
        context.getSharedPreferences("extraction_provider", Context.MODE_PRIVATE).edit().clear().commit()
        assertEquals(ExtractionProvider.CLAUDE, providers.provider())
        show()
        compose.onNodeWithTag("settings_claude_key").performScrollTo().assertIsDisplayed()
    }

    @Test fun switchingToGeminiShowsTheGeminiKeyFieldAndSavesTheChoice() {
        providers.setProvider(ExtractionProvider.CLAUDE)
        show()
        compose.onNodeWithTag("settings_ai_provider_gemini").performScrollTo().performClick()
        compose.onNodeWithTag("settings_gemini_key").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithTag("settings_claude_key").assertCountEquals(0)
        assertEquals(ExtractionProvider.GEMINI, providers.provider())

        compose.onNodeWithTag("settings_ai_provider_claude").performScrollTo().performClick()
        compose.onNodeWithTag("settings_claude_key").performScrollTo().assertIsDisplayed()
        assertEquals(ExtractionProvider.CLAUDE, providers.provider())
    }

    @Test fun theGeminiChoiceSurvivesAFreshComposition() {
        providers.setProvider(ExtractionProvider.GEMINI)
        show()
        compose.onNodeWithTag("settings_ai_provider_gemini").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("settings_gemini_key").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithTag("settings_claude_key").assertCountEquals(0)
    }

    @Test fun claudeVerifyIsDisabledWithAReasonUntilAKeyIsTyped() {
        // Needs a vault with no saved Claude key; an emulator that already holds one cannot show this state.
        assumeTrue(ClaudeSettings(context).apiKey()?.also { it.fill('\u0000') } == null)
        providers.setProvider(ExtractionProvider.CLAUDE)
        show()
        compose.onNodeWithTag("settings_claude_verify").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.settings_ai_reason_key)).assertExists()
        compose.onNodeWithTag("settings_claude_key").performScrollTo().performTextInput("sk-ant-not-a-real-key")
        compose.onNodeWithTag("settings_claude_verify").assertIsEnabled()
    }

    @Test fun anInvalidClaudeModelIdIsRejectedBeforeAnyNetworkCall() {
        providers.setProvider(ExtractionProvider.CLAUDE)
        show()
        compose.onNodeWithTag("settings_claude_key").performScrollTo().performTextInput("sk-ant-not-a-real-key")
        compose.onNodeWithTag("settings_claude_printed_model").performScrollTo().performTextReplacement("gpt-4")
        compose.onNodeWithTag("settings_claude_verify").performScrollTo().performClick()
        // The model check runs first, so this never reaches the verifier (and never the real API).
        compose.onNodeWithText(context.getString(R.string.settings_claude_status_bad_model)).performScrollTo().assertIsDisplayed()
    }

    @Test fun theClaudeKeyAndPassphraseFieldsAreMasked() = assertMasked(ExtractionProvider.CLAUDE, "settings_claude_key")

    @Test fun theGeminiKeyAndPassphraseFieldsAreMasked() = assertMasked(ExtractionProvider.GEMINI, "settings_gemini_key")

    @Test fun claudeSecretsAreNotKeptInSavedInstanceState() = assertSecretsNotSaved(ExtractionProvider.CLAUDE, "settings_claude_key")

    @Test fun geminiSecretsAreNotKeptInSavedInstanceState() = assertSecretsNotSaved(ExtractionProvider.GEMINI, "settings_gemini_key")

    private fun assertMasked(provider: ExtractionProvider, keyTag: String) {
        providers.setProvider(provider)
        show()
        val password = SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)
        listOf(keyTag, "settings_sync_passphrase").forEach { tag ->
            compose.onNodeWithTag(tag).performScrollTo().assert(password)
        }
    }

    private fun assertSecretsNotSaved(provider: ExtractionProvider, keyTag: String) {
        providers.setProvider(provider)
        val tester = StateRestorationTester(compose)
        tester.setContent { FamilyHealthTheme { Settings() } }
        val secret = "not-a-real-secret-12345"
        val fields = listOf(keyTag, "settings_sync_passphrase")
        fields.forEach { tag -> compose.onNodeWithTag(tag).performScrollTo().performTextInput(secret) }
        // A masked field may expose bullets instead of the text, so compare lengths: typed means 23 characters, restored-empty means 0.
        fields.forEach { tag -> compose.onNodeWithTag(tag).assert(editableLength(secret.length)) }

        tester.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        fields.forEach { tag -> compose.onNodeWithTag(tag).performScrollTo().assert(editableLength(0)) }
    }

    private fun editableLength(length: Int) = SemanticsMatcher("editable text has length $length") {
        it.config.getOrNull(SemanticsProperties.EditableText)?.text?.length == length
    }
}
