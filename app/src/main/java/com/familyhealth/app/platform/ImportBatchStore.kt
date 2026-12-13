package com.familyhealth.app.platform

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.familyhealth.app.domain.logic.ImportBatch
import com.familyhealth.app.domain.logic.ImportBatchFile
import com.familyhealth.app.domain.logic.ImportBatchRules
import com.familyhealth.app.domain.logic.ImportBatchSettings
import com.familyhealth.app.domain.logic.ImportFileStatus
import com.familyhealth.app.domain.logic.ImportRejection
import com.familyhealth.app.domain.logic.LeftoverAction
import com.familyhealth.app.domain.logic.LeftoverPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Stages a bulk import (spec 6.11) away from `pending/`, which holds single captures and is shown as one on every launch.
 * Each batch is `import/<batchId>/` with `manifest.json` and one `<fileId>.original` per accepted file. The picker's grants
 * die with the task, so every file is copied here at once; the manifest is rewritten (atomically) after each step so a
 * restart sees which files are finished and which are still waiting.
 */
class ImportBatchStore(context: Context, private val root: File = File(context.filesDir, "import")) {
    private val resolver = context.applicationContext.contentResolver
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()

    /** Copies every picked file into a new batch. A wrong type, an oversize, an empty or an unreadable file is recorded as rejected. */
    suspend fun stage(uris: List<Uri>, now: Long = System.currentTimeMillis()): ImportBatch = withContext(Dispatchers.IO) {
        val batchId = UUID.randomUUID().toString()
        ImportBatchActivity.begin(batchId)
        try {
            val directory = batchDirectory(batchId).apply { mkdirs() }
            var batch = ImportBatch(batchId, now)
            writeManifest(batch)
            for (uri in uris) {
                batch = batch.copy(files = batch.files + stageOne(directory, uri))
                writeManifest(batch)
            }
            batch
        } finally {
            ImportBatchActivity.end(batchId)
        }
    }

    /**
     * Finds the batches a restart left behind and tidies each: half-written copies and orphaned files are deleted, the manifest
     * is corrected (see [ImportBatchRules.planLeftover]) and a batch with nothing usable is removed. Batches being staged or run
     * by this process are skipped. Returns only those that need the owner: [LeftoverAction.RESUME] or [LeftoverAction.CHOOSE].
     */
    suspend fun recoverLeftovers(): List<LeftoverPlan> = withContext(Dispatchers.IO) {
        val plans = mutableListOf<LeftoverPlan>()
        for (directory in root.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.lastModified() }) {
            val batchId = directory.name
            if (ImportBatchActivity.isActive(batchId)) continue
            val plan = lock.withLock {
                if (ImportBatchActivity.isActive(batchId)) return@withLock null
                val manifest = readManifest(batchId)
                if (manifest == null) {
                    // Died before the first manifest was written: nothing in here is described, so nothing is usable.
                    directory.deleteRecursively()
                    return@withLock null
                }
                val planned = ImportBatchRules.planLeftover(manifest) { stagedFile(batchId, it.id).isFile }
                if (planned.action == LeftoverAction.DISCARD) {
                    directory.deleteRecursively()
                    return@withLock null
                }
                removeStrays(directory, planned.batch)
                if (planned.batch != manifest) writeManifest(planned.batch)
                planned
            }
            if (plan != null) plans += plan
        }
        plans.sortedBy { it.batch.createdAt }
    }

    /** Moves failed files whose copy is still here back to waiting, so [ImportBatchRunner] imports just those again. */
    suspend fun retryFailed(batchId: String): ImportBatch =
        update(batchId) { batch -> batch.withFailedRetried { stagedFile(batchId, it.id).isFile } }

    /** How many failed files of [batch] can still be retried because their staged copy is on disk. */
    suspend fun retryableCount(batch: ImportBatch): Int = withContext(Dispatchers.IO) {
        batch.failedFiles.count { stagedFile(batch.batchId, it.id).isFile }
    }

    suspend fun markReadingQueued(batchId: String, documentIds: List<String>): ImportBatch =
        update(batchId) { it.withReadingQueued(documentIds) }

    /** Deletes what a crash can leave in a batch folder: partial copies, a temporary manifest, and copies nobody waits for. */
    private fun removeStrays(directory: File, batch: ImportBatch) {
        val wanted = batch.files.filter { it.status == ImportFileStatus.STAGED || it.status == ImportFileStatus.FAILED }.map { stagedName(it.id) }.toSet()
        directory.listFiles().orEmpty().forEach { entry ->
            val stray = when {
                entry.name == MANIFEST -> false
                entry.name.endsWith(".original") -> entry.name !in wanted
                else -> true
            }
            if (stray) entry.delete()
        }
    }

    /** Every batch left on disk, oldest first (a restart's unfinished work). */
    suspend fun batches(): List<ImportBatch> = withContext(Dispatchers.IO) {
        root.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { readManifest(it.name) }.sortedBy { it.createdAt }
    }

    suspend fun batch(batchId: String): ImportBatch? = withContext(Dispatchers.IO) { readManifest(batchId) }

    suspend fun saveSettings(batchId: String, settings: ImportBatchSettings): ImportBatch =
        update(batchId) { it.withSettings(settings) }

    /** Records one file's outcome the moment it happens, so a restart does not redo finished files. */
    suspend fun recordOutcome(batchId: String, fileId: String, status: ImportFileStatus, documentId: String? = null): ImportBatch =
        update(batchId) { it.withOutcome(fileId, status, documentId) }

    suspend fun read(batchId: String, file: ImportBatchFile): ByteArray = withContext(Dispatchers.IO) {
        File(batchDirectory(batchId), stagedName(file.id)).readBytes()
    }

    fun stagedFile(batchId: String, fileId: String): File = File(batchDirectory(batchId), stagedName(fileId))

    /** Deletes one staged file once its outcome is recorded. */
    suspend fun discardFile(batchId: String, fileId: String) = withContext(Dispatchers.IO) {
        stagedFile(batchId, fileId).delete()
        Unit
    }

    /** Removes the batch folder: staged originals and manifest. */
    suspend fun delete(batchId: String) = withContext(Dispatchers.IO) {
        lock.withLock { batchDirectory(batchId).deleteRecursively() }
        Unit
    }

    private suspend fun update(batchId: String, change: (ImportBatch) -> ImportBatch): ImportBatch = withContext(Dispatchers.IO) {
        lock.withLock {
            val current = checkNotNull(readManifest(batchId)) { "This import is no longer on this phone." }
            change(current).also(::writeManifest)
        }
    }

    private fun stageOne(directory: File, uri: Uri): ImportBatchFile {
        val id = UUID.randomUUID().toString()
        val (queriedName, declaredSize) = describe(uri)
        val name = queriedName ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: ImportBatchRules.FALLBACK_TITLE
        val source = ImportBatchRules.sourceFor(uri.authority)
        fun rejected(reason: ImportRejection, size: Long = 0L) =
            ImportBatchFile(id, name, "", size, source, ImportFileStatus.REJECTED, reason)

        val mime = try { ImportBatchRules.acceptedMime(resolver.getType(uri), name) } catch (_: Exception) { null }
            ?: return rejected(ImportRejection.WRONG_TYPE)
        if (declaredSize != null && declaredSize > ImportBatchRules.MAX_BYTES) return rejected(ImportRejection.TOO_LARGE, declaredSize)
        val partial = File(directory, "$id.partial")
        try {
            val total = copy(uri, partial)
            when {
                total == UNOPENABLE -> return rejected(ImportRejection.UNREADABLE)
                total == EMPTY -> return rejected(ImportRejection.EMPTY)
                total < 0 -> return rejected(ImportRejection.TOO_LARGE, -total)
            }
            check(partial.renameTo(File(directory, stagedName(id)))) { "Could not save this file." }
            return ImportBatchFile(id, name, mime, total, source, ImportFileStatus.STAGED)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return rejected(ImportRejection.UNREADABLE)
        } finally {
            partial.delete()
        }
    }

    /** Streams [uri] into [target]. Returns the byte count; [EMPTY], [UNOPENABLE], or the negated count when it passed the cap. */
    private fun copy(uri: Uri, target: File): Long {
        val input = resolver.openInputStream(uri) ?: return UNOPENABLE
        input.use { stream ->
            FileOutputStream(target).use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > ImportBatchRules.MAX_BYTES) return -total
                    output.write(buffer, 0, count)
                }
                if (total == 0L) return EMPTY
                output.fd.sync()
                return total
            }
        }
    }

    private fun describe(uri: Uri): Pair<String?, Long?> = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null to null
            val name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getString)
            val size = cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getLong)
            name?.takeIf { it.isNotBlank() } to size
        } ?: (null to null)
    } catch (_: Exception) {
        null to null
    }

    private fun batchDirectory(batchId: String) = File(root, batchId)

    private fun stagedName(fileId: String) = "$fileId.original"

    private fun readManifest(batchId: String): ImportBatch? {
        val manifest = File(batchDirectory(batchId), MANIFEST)
        return runCatching { json.decodeFromString<ImportBatch>(manifest.readText()) }.getOrNull()
    }

    /** Write-then-rename, so a crash leaves the previous complete manifest rather than half a file. */
    private fun writeManifest(batch: ImportBatch) {
        val directory = batchDirectory(batch.batchId).apply { mkdirs() }
        val temporary = File(directory, "$MANIFEST.tmp")
        FileOutputStream(temporary).use { output ->
            output.write(json.encodeToString(batch).encodeToByteArray())
            output.fd.sync()
        }
        check(temporary.renameTo(File(directory, MANIFEST))) { "Could not save the import list." }
    }

    private companion object {
        const val MANIFEST = "manifest.json"
        const val EMPTY = 0L
        const val UNOPENABLE = Long.MIN_VALUE
    }
}

/**
 * The batches this process is staging or importing right now. Startup recovery leaves them alone, so an activity that was
 * recreated (a new view model) never mistakes a live import for one a restart interrupted.
 */
object ImportBatchActivity {
    private val active = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun begin(batchId: String) { active.add(batchId) }

    fun end(batchId: String) { active.remove(batchId) }

    fun isActive(batchId: String): Boolean = batchId in active
}
