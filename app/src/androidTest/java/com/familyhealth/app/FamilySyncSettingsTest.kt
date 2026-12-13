package com.familyhealth.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.familyhealth.app.integration.sync.runtime.FamilySyncError
import com.familyhealth.app.integration.sync.runtime.FamilySyncStatusSnapshot
import com.familyhealth.app.integration.sync.runtime.FamilySyncStatusStore
import com.familyhealth.app.platform.FamilySyncBackend
import com.familyhealth.app.platform.FamilySyncSettings
import com.familyhealth.app.platform.SetupMode
import com.familyhealth.app.platform.SetupProblem
import com.familyhealth.app.platform.SetupResult
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.integration.sync.engine.RestoreState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Settings > Backup & Drive > Family sync (DESIGN-V3, docs/SYNC-PLAN.md S3/S7). The composable is driven with a fake
 * [FamilySyncBackend] over a real [FamilySyncStatusStore] that lives in a test-only preferences file, so no family key, Drive
 * account or the app's real sync status is read or written.
 */
class FamilySyncSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val now = 1_800_000_000_000L
    private val minute = 60_000L
    private lateinit var backend: FakeBackend

    @Before fun freshBackend() {
        context.getSharedPreferences(TEST_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        backend = FakeBackend(context)
    }

    @After fun cleanUp() {
        context.getSharedPreferences(TEST_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private class FakeBackend(context: Context) : FamilySyncBackend {
        val store = FamilySyncStatusStore(context.getSharedPreferences(TEST_PREFS, Context.MODE_PRIVATE))
        var setUp = false
        var email: String? = null
        var connectResult: SetupResult = SetupResult.Done
        var lastMode: SetupMode? = null
        var lastPassphrase: String? = null
        var connectCalls = 0
        var syncRequests = 0
        var syncReady = true
        var left = false
        val restore = MutableStateFlow<RestoreState>(RestoreState.Idle)
        val resumeCalls = mutableListOf<Boolean>()

        override fun restoreState(): Flow<RestoreState> = restore
        override fun resumeRestore(auto: Boolean) { resumeCalls += auto }

        override fun isSetUp() = setUp
        override fun accountEmail() = email
        override fun deviceName() = "Test phone"
        override fun snapshot(): FamilySyncStatusSnapshot = store.snapshot()
        override fun snapshots(): Flow<FamilySyncStatusSnapshot> = store.snapshots()
        override suspend fun connect(mode: SetupMode, passphrase: CharArray): SetupResult {
            connectCalls++
            lastMode = mode
            lastPassphrase = String(passphrase)
            val result = connectResult
            if (result is SetupResult.Done) setUp = true
            return result
        }
        override fun setPaused(paused: Boolean) { store.paused = paused }
        override fun confirmAccount() = store.setPinnedAutomatically(false)
        override fun syncNow(): Boolean { syncRequests++; return syncReady }
        override fun leave() { left = true; setUp = false }
    }

    private fun show(driveConnected: Boolean = true, fontScale: Float? = null) {
        compose.setContent {
            val density = LocalDensity.current
            val shown = if (fontScale == null) density else Density(density.density, fontScale)
            CompositionLocalProvider(LocalDensity provides shown) {
                FamilyHealthTheme {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        FamilySyncSettings(backend, driveConnected, now = { now })
                    }
                }
            }
        }
    }

    private fun tagged(tag: String) = compose.onNodeWithTag(tag).also { runCatching { it.performScrollTo() } }

    // The note composables put the tag on a container, so the text is on a descendant.
    private fun assertHasText(tag: String, text: String) { tagged(tag).assert(hasAnyDescendant(hasText(text, substring = true))) }

    private fun exists(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String) = compose.waitUntil(5_000) { exists(tag) }

    private fun waitGone(tag: String) = compose.waitUntil(5_000) { !exists(tag) }

    private fun setUpPhone(email: String? = null) {
        backend.setUp = true
        backend.email = email
    }

    // ---------- not set up ----------

    @Test fun notSetUpShowsTheExplanationAndBothButtons() {
        show()
        tagged("family_sync_intro").assertIsDisplayed()
        tagged("family_sync_setup").assertIsDisplayed().assertIsEnabled()
        tagged("family_sync_join").assertIsDisplayed().assertIsEnabled()
        assertFalse(exists("family_sync_status"))
        assertFalse(exists("family_sync_reason_drive"))
    }

    @Test fun bothButtonsAreDisabledWithAReasonWhenDriveIsNotConnected() {
        show(driveConnected = false)
        tagged("family_sync_reason_drive").assertIsDisplayed()
        tagged("family_sync_setup").assertIsNotEnabled()
        tagged("family_sync_join").assertIsNotEnabled()
    }

    // ---------- passphrase sheet ----------

    @Test fun aShortPassphraseBlocksJoining() {
        show()
        tagged("family_sync_join").performClick()
        waitFor("family_sync_passphrase")
        assertFalse(exists("family_sync_passphrase_confirm"))
        compose.onNodeWithTag("family_sync_submit").assertIsNotEnabled()
        compose.onNodeWithTag("family_sync_passphrase").performTextInput("short")
        compose.onNodeWithTag("family_sync_submit").assertIsNotEnabled()
        compose.onNodeWithTag("family_sync_passphrase").performTextInput("er and longer")
        compose.onNodeWithTag("family_sync_submit").assertIsEnabled()
        assertEquals(0, backend.connectCalls)
    }

    @Test fun settingUpNeedsTheRepeatToMatch() {
        show()
        tagged("family_sync_setup").performClick()
        waitFor("family_sync_passphrase_confirm")
        compose.onNodeWithTag("family_sync_passphrase").performTextInput("correct horse battery")
        compose.onNodeWithTag("family_sync_passphrase_confirm").performTextInput("correct horse batterX")
        compose.onNodeWithTag("family_sync_submit").assertIsNotEnabled()
        compose.onNodeWithTag("family_sync_passphrase_confirm").performTextInput("!")
        compose.onNodeWithTag("family_sync_submit").assertIsNotEnabled()
        assertEquals(0, backend.connectCalls)
    }

    @Test fun settingUpSavesAndShowsTheStatus() {
        show()
        tagged("family_sync_setup").performClick()
        waitFor("family_sync_passphrase_confirm")
        compose.onNodeWithTag("family_sync_passphrase").performTextInput("correct horse battery")
        compose.onNodeWithTag("family_sync_passphrase_confirm").performTextInput("correct horse battery")
        compose.onNodeWithTag("family_sync_submit").assertIsEnabled().performClick()
        waitFor("family_sync_status")
        waitGone("family_sync_passphrase")
        assertEquals(SetupMode.SET_UP, backend.lastMode)
        assertEquals("correct horse battery", backend.lastPassphrase)
        tagged("family_sync_status").assertContentDescriptionContains("Not synced yet", substring = true)
        assertFalse(exists("family_sync_setup"))
    }

    @Test fun settingUpWhereAFamilyAlreadyExistsIsRefusedAndOffersJoin() {
        backend.connectResult = SetupResult.Problem(SetupProblem.FAMILY_EXISTS)
        show()
        tagged("family_sync_setup").performClick()
        waitFor("family_sync_passphrase_confirm")
        compose.onNodeWithTag("family_sync_passphrase").performTextInput("correct horse battery")
        compose.onNodeWithTag("family_sync_passphrase_confirm").performTextInput("correct horse battery")
        compose.onNodeWithTag("family_sync_submit").performClick()
        waitFor("family_sync_problem")
        compose.onNodeWithTag("family_sync_problem").assertTextContains("A family is already set up in this Google Drive", substring = true)
        compose.onNodeWithTag("family_sync_problem").assertTextContains("use Join", substring = true)
        compose.onNodeWithTag("family_sync_problem").assertTextContains("Family Health/_Sync", substring = true)
        // Not set up and no notice that a join happened: the phone's vault was left alone.
        assertFalse(backend.setUp)
        assertFalse(exists("family_sync_notice"))
        waitFor("family_sync_switch_to_join")
        compose.onNodeWithTag("family_sync_switch_to_join").performClick()
        waitGone("family_sync_passphrase_confirm")
        assertFalse(exists("family_sync_problem"))
    }

    @Test fun aWrongPassphraseIsExplainedAndKeepsTheSheetOpen() {
        backend.connectResult = SetupResult.Problem(SetupProblem.WRONG_PASSPHRASE)
        show()
        tagged("family_sync_join").performClick()
        waitFor("family_sync_passphrase")
        compose.onNodeWithTag("family_sync_passphrase").performTextInput("correct horse battery")
        compose.onNodeWithTag("family_sync_submit").performClick()
        waitFor("family_sync_problem")
        compose.onNodeWithTag("family_sync_problem").assertTextContains("doesn't open this family", substring = true)
        assertFalse(backend.setUp)
        assertFalse(exists("family_sync_switch_to_setup"))
    }

    @Test fun noFamilyYetOffersToSetOneUp() {
        backend.connectResult = SetupResult.Problem(SetupProblem.NO_FAMILY)
        show()
        tagged("family_sync_join").performClick()
        waitFor("family_sync_passphrase")
        compose.onNodeWithTag("family_sync_passphrase").performTextInput("correct horse battery")
        compose.onNodeWithTag("family_sync_submit").performClick()
        waitFor("family_sync_switch_to_setup")
        compose.onNodeWithTag("family_sync_switch_to_setup").performClick()
        waitFor("family_sync_passphrase_confirm")
        assertFalse(exists("family_sync_problem"))
    }

    @Test fun cancelClosesTheSheetWithoutConnecting() {
        show()
        tagged("family_sync_join").performClick()
        waitFor("family_sync_cancel")
        compose.onNodeWithTag("family_sync_cancel").performClick()
        waitGone("family_sync_passphrase")
        assertEquals(0, backend.connectCalls)
        tagged("family_sync_join").assertIsDisplayed()
    }

    // ---------- restore after joining ----------

    @Test fun aRestoreInProgressShowsProgressAndTriesToResumeOnce() {
        backend.store.setRestorePending()
        backend.restore.value = RestoreState.Running
        setUpPhone()
        show()
        tagged("family_sync_restore").assertContentDescriptionContains("Restoring family records", substring = true)
        tagged("family_sync_restore_progress").assertIsDisplayed()
        assertFalse(exists("family_sync_restore_retry"))
        tagged("family_sync_now").assertIsNotEnabled()
        compose.waitUntil(5_000) { backend.resumeCalls.isNotEmpty() }
        assertEquals(listOf(true), backend.resumeCalls)
    }

    @Test fun aFinishedRestoreShowsTheCount() {
        backend.restore.value = RestoreState.Done(applied = 42)
        setUpPhone()
        show()
        tagged("family_sync_restore").assertContentDescriptionContains("Restored 42 records", substring = true)
    }

    @Test fun noSnapshotYetExplainsAndTryAgainRetries() {
        backend.store.setRestorePending()
        backend.restore.value = RestoreState.NoCheckpoint
        setUpPhone()
        show()
        tagged("family_sync_restore").assertContentDescriptionContains("No family snapshot yet", substring = true)
        assertHasText("family_sync_restore_note", "tap Sync now")
        tagged("family_sync_restore_retry").performClick()
        compose.waitUntil(5_000) { false in backend.resumeCalls }
    }

    @Test fun anOldPhoneIsToldToUpdateTheApp() {
        backend.store.setRestorePending()
        backend.restore.value = RestoreState.UpdateNeeded
        setUpPhone()
        show()
        tagged("family_sync_restore").assertContentDescriptionContains("Update the app on this phone", substring = true)
        tagged("family_sync_restore_retry").assertIsDisplayed()
    }

    // ---------- status lines ----------

    private fun assertStatus(text: String) {
        setUpPhone()
        show()
        tagged("family_sync_status").assertIsDisplayed().assertContentDescriptionContains(text, substring = true)
    }

    @Test fun statusNotSyncedYet() = assertStatus("Not synced yet")

    @Test fun statusSyncedMinutesAgo() {
        backend.store.recordSuccess(now - 5 * minute)
        assertStatus("Synced 5 min ago")
    }

    @Test fun statusSyncedHoursAgo() {
        backend.store.recordSuccess(now - 3 * 60 * minute)
        assertStatus("Synced 3 hours ago")
    }

    @Test fun statusReconnectGoogleDrive() {
        backend.store.recordSuccess(now - 2 * 60 * minute)
        backend.store.recordError(FamilySyncError.RECONNECT_NEEDED)
        assertStatus("Reconnect Google Drive")
        assertHasText("family_sync_status_note", "Last synced 2 hours ago")
    }

    @Test fun statusUpdateTheApp() {
        backend.store.setUpdateNeeded(true)
        assertStatus("Update the app to keep syncing")
    }

    @Test fun statusPaused() {
        backend.store.paused = true
        assertStatus("Paused")
    }

    @Test fun statusMovesOnWhenTheStoreChanges() {
        setUpPhone()
        show()
        tagged("family_sync_status").assertContentDescriptionContains("Not synced yet", substring = true)
        backend.store.recordSuccess(now - minute)
        compose.waitUntil(5_000) {
            runCatching { compose.onNodeWithTag("family_sync_status").assertContentDescriptionContains("Synced 1 min ago", substring = true) }.isSuccess
        }
    }

    // ---------- account ----------

    @Test fun theAccountSyncUsesIsShown() {
        setUpPhone("family@example.com")
        show()
        assertHasText("family_sync_account", "family@example.com")
        assertFalse(exists("family_sync_account_check"))
    }

    @Test fun anAutomaticallyPinnedAccountAsksForConfirmation() {
        backend.store.setPinnedAutomatically(true)
        setUpPhone("family@example.com")
        show()
        tagged("family_sync_account_check").assertIsDisplayed()
        tagged("family_sync_account_no").performClick()
        tagged("family_sync_account_help").assertIsDisplayed()
        assertTrue(backend.store.snapshot().pinnedAutomatically)
        tagged("family_sync_account_yes").performClick()
        compose.waitUntil(5_000) { !exists("family_sync_account_check") }
        assertFalse(backend.store.snapshot().pinnedAutomatically)
        assertFalse(exists("family_sync_account_help"))
    }

    // ---------- pause, sync now, leave ----------

    @Test fun thePauseSwitchTogglesTheStore() {
        setUpPhone()
        show()
        tagged("family_sync_pause").assertIsOff()
        tagged("family_sync_pause").performClick()
        compose.waitUntil(5_000) { backend.store.paused }
        tagged("family_sync_pause").assertIsOn()
        tagged("family_sync_status").assertContentDescriptionContains("Paused", substring = true)
        tagged("family_sync_now").assertIsNotEnabled()
        tagged("family_sync_now_reason").assertIsDisplayed()
        tagged("family_sync_pause").performClick()
        compose.waitUntil(5_000) { !backend.store.paused }
        tagged("family_sync_pause").assertIsOff()
        tagged("family_sync_now").assertIsEnabled()
    }

    @Test fun syncNowAsksTheBackendAndSaysSo() {
        setUpPhone()
        show()
        tagged("family_sync_now").assertIsEnabled().performClick()
        waitFor("family_sync_notice")
        assertEquals(1, backend.syncRequests)
        assertHasText("family_sync_notice", "Sync requested")
    }

    @Test fun syncNowSaysWhenSyncCannotStart() {
        backend.syncReady = false
        setUpPhone()
        show()
        tagged("family_sync_now").performClick()
        waitFor("family_sync_notice")
        assertHasText("family_sync_notice", "isn't ready")
    }

    @Test fun syncNowIsDisabledWithoutDrive() {
        setUpPhone()
        show(driveConnected = false)
        tagged("family_sync_now").assertIsNotEnabled()
        tagged("family_sync_now_reason").assertIsDisplayed()
    }

    @Test fun theDeviceNameIsShown() {
        setUpPhone()
        show()
        assertHasText("family_sync_device", "Test phone")
    }

    @Test fun leavingNeedsAConfirmAndCancelKeepsTheFamily() {
        setUpPhone()
        show()
        tagged("family_sync_leave").performClick()
        waitFor("family_sync_leave_confirm")
        compose.onNodeWithTag("family_sync_leave_cancel").performClick()
        waitGone("family_sync_leave_confirm")
        assertFalse(backend.left)
        tagged("family_sync_status").assertIsDisplayed()
    }

    @Test fun confirmingLeaveClearsTheFamilyAndOffersSetUpAgain() {
        setUpPhone()
        show()
        tagged("family_sync_leave").performClick()
        waitFor("family_sync_leave_confirm")
        compose.onNodeWithTag("family_sync_leave_confirm").performClick()
        waitFor("family_sync_setup")
        assertTrue(backend.left)
        assertFalse(exists("family_sync_status"))
        tagged("family_sync_join").assertIsDisplayed()
    }

    // ---------- accessibility ----------

    @Test fun controlsKeepTheirTouchTargetsAtFontScaleTwo() {
        backend.store.setPinnedAutomatically(true)
        setUpPhone("family@example.com")
        show(fontScale = 2f)
        tagged("family_sync_status").assertIsDisplayed()
        tagged("family_sync_pause").assertIsDisplayed().assertHeightIsAtLeast(60.dp)
        tagged("family_sync_now").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        tagged("family_sync_account_yes").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        tagged("family_sync_account_no").assertIsDisplayed().assertHeightIsAtLeast(44.dp)
        tagged("family_sync_leave").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }

    private companion object {
        const val TEST_PREFS = "family_sync_settings_test"
    }
}
