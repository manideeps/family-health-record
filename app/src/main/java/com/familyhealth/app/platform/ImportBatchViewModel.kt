package com.familyhealth.app.platform

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.familyhealth.app.HealthApplication
import com.familyhealth.app.R
import com.familyhealth.app.domain.logic.ImportBatch
import com.familyhealth.app.domain.logic.ImportBatchRules
import com.familyhealth.app.domain.logic.ImportBatchSettings
import com.familyhealth.app.domain.logic.ImportSummary
import com.familyhealth.app.domain.logic.LeftoverAction
import com.familyhealth.app.integration.extraction.BackfillBulkWorker
import com.familyhealth.app.integration.extraction.ExtractionProviderStore
import com.familyhealth.app.integration.extraction.ExtractionWorker
import com.familyhealth.app.integration.extraction.PostCapturePipeline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** What the bulk-import flow is showing. Survives rotation because it lives in the view model. */
sealed interface ImportSessionState {
    data object Idle : ImportSessionState
    data object Staging : ImportSessionState
    /** Files are copied; the batch sheet asks for person, type and date. */
    data class Choosing(val batch: ImportBatch, val personId: String?) : ImportSessionState
    /** A batch an earlier run of the app left half done: Continue it or Discard it. */
    data class Resume(val batch: ImportBatch) : ImportSessionState
    data class Running(val finished: Int, val total: Int) : ImportSessionState
    /** [retryable] failed files still have their staged copy in [batchId]'s folder, which stays until the summary is dismissed. */
    data class Done(val summary: ImportSummary, val note: String?, val batchId: String? = null, val retryable: Int = 0) : ImportSessionState
    data class Failed(val message: String) : ImportSessionState
}

/**
 * Drives one bulk import. Staging and the import loop run in the application scope, not the activity's, so a rotation or
 * a finishing activity does not stop them half way; the manifest on disk is the truth about what is finished. At start-up
 * it also looks for a batch an earlier run left behind and offers to continue it.
 */
class ImportBatchViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as HealthApplication
    private val store = ImportBatchStore(application)
    private val mutableState = MutableStateFlow<ImportSessionState>(ImportSessionState.Idle)
    val state: StateFlow<ImportSessionState> = mutableState
    private var personId: String? = null

    init {
        viewModelScope.launch { offerLeftover() }
    }

    /** The person the owner was looking at when they pressed Import; pre-selected on the sheet, still changeable. */
    fun rememberPerson(id: String?) { personId = id }

    fun stage(uris: List<Uri>) {
        if (uris.isEmpty() || !mutableState.compareAndSet(ImportSessionState.Idle, ImportSessionState.Staging)) return
        app.applicationScope.launch {
            mutableState.value = try {
                ImportSessionState.Choosing(store.stage(uris), personId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ImportSessionState.Failed(app.getString(R.string.import_stage_failed))
            }
        }
    }

    /** Cancel on the sheet: the staged batch is deleted. */
    fun cancel() {
        val choosing = mutableState.value as? ImportSessionState.Choosing ?: return
        mutableState.value = ImportSessionState.Idle
        app.applicationScope.launch {
            store.delete(choosing.batch.batchId)
            offerLeftover()
        }
    }

    fun start(settings: ImportBatchSettings) {
        val choosing = mutableState.value as? ImportSessionState.Choosing ?: return
        val batchId = choosing.batch.batchId
        mutableState.value = ImportSessionState.Running(0, ImportBatchRules.importableCount(choosing.batch))
        app.applicationScope.launch { runBatch(batchId, settings) }
    }

    /** Continue on the resume prompt: the saved settings are used and only the files still waiting are imported. */
    fun resume() {
        val prompt = mutableState.value as? ImportSessionState.Resume ?: return
        val batchId = prompt.batch.batchId
        mutableState.value = ImportSessionState.Running(
            ImportBatchRules.finishedCount(prompt.batch),
            ImportBatchRules.importableCount(prompt.batch),
        )
        app.applicationScope.launch { runBatch(batchId, settings = null) }
    }

    /** Discard on the resume prompt: the batch folder goes; documents already imported stay. */
    fun discard() {
        val prompt = mutableState.value as? ImportSessionState.Resume ?: return
        mutableState.value = ImportSessionState.Idle
        app.applicationScope.launch {
            store.delete(prompt.batch.batchId)
            offerLeftover()
        }
    }

    /** Retry on the summary: only the failed files whose staged copy is still there are imported again. */
    fun retry() {
        val done = mutableState.value as? ImportSessionState.Done ?: return
        val batchId = done.batchId ?: return
        if (done.retryable == 0) return
        mutableState.value = ImportSessionState.Running(0, done.retryable)
        app.applicationScope.launch {
            try {
                store.retryFailed(batchId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.value = ImportSessionState.Failed(app.getString(R.string.import_stopped))
                return@launch
            }
            runBatch(batchId, settings = null)
        }
    }

    /** OK on the summary or the failure dialog. The batch folder, kept for Retry, is removed here. */
    fun dismiss() {
        val current = mutableState.value
        if (current !is ImportSessionState.Done && current !is ImportSessionState.Failed) return
        mutableState.value = ImportSessionState.Idle
        app.applicationScope.launch {
            (current as? ImportSessionState.Done)?.batchId?.let { store.delete(it) }
            offerLeftover()
        }
    }

    /**
     * The one end-to-end run, for a new batch, a resumed one and a retry: the loop, then the end-of-batch reading step, then
     * the summary. The folder is removed here unless failed files still have a copy for Retry (dismiss removes it then).
     */
    private suspend fun runBatch(batchId: String, settings: ImportBatchSettings?) {
        try {
            val runner = ImportBatchRunner(store, app.repository) { document ->
                // The same chain a single capture gets; extraction is queued once for the batch below.
                PostCapturePipeline.enqueue(app, document.id, document.isBackfill, requestExtraction = false)
            }
            val finished = runner.run(batchId, settings) { done, total -> mutableState.value = ImportSessionState.Running(done, total) }
            val note = queueReading(finished)
            val retryable = store.retryableCount(finished)
            if (retryable == 0) store.delete(batchId)
            mutableState.value = ImportSessionState.Done(
                ImportBatchRules.summarize(finished), note,
                batchId = batchId.takeIf { retryable > 0 }, retryable = retryable,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The batch stays on disk with its manifest; the next start offers to continue it.
            mutableState.value = ImportSessionState.Failed(app.getString(R.string.import_stopped))
        }
    }

    /**
     * Reading with AI, once per document: the documents this batch has imported and not yet queued. Backfill documents go to
     * the newest-first worker; current ones are queued as a normal capture would be. Without a key nothing is queued and the
     * owner is told. A resumed batch queues everything it imported before the interruption, because this step never ran then.
     */
    private suspend fun queueReading(batch: ImportBatch): String? {
        val settings = batch.settings ?: return null
        val ids = batch.documentsToRead()
        if (!settings.readWithAi || ids.isEmpty()) return null
        if (!ExtractionProviderStore.isReady(app)) return app.getString(R.string.extraction_needs_key)
        val note = if (settings.isBackfill) {
            BackfillBulkWorker.enqueue(app)
            app.getString(R.string.import_reading_queued_backfill)
        } else {
            ids.forEach { ExtractionWorker.enqueue(app, it, isBackfill = false) }
            app.getString(R.string.import_reading_queued)
        }
        // Recorded so a Retry that follows does not queue the same documents again. The folder may be about to go; that is fine.
        runCatching { store.markReadingQueued(batch.batchId, ids) }
        return note
    }

    /** Looks for a batch an earlier run left behind and, when the flow is idle, offers it. One batch is offered at a time. */
    private suspend fun offerLeftover() {
        if (mutableState.value != ImportSessionState.Idle) return
        val plan = try {
            store.recoverLeftovers().firstOrNull()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return
        val next = when (plan.action) {
            LeftoverAction.RESUME -> ImportSessionState.Resume(plan.batch)
            LeftoverAction.CHOOSE -> ImportSessionState.Choosing(plan.batch, personId = null)
            LeftoverAction.DISCARD -> return
        }
        mutableState.compareAndSet(ImportSessionState.Idle, next)
    }
}
