package com.familyhealth.app.integration.sync.transport

import com.familyhealth.app.integration.drive.DriveFailure
import com.familyhealth.app.integration.drive.DriveFile
import com.familyhealth.app.integration.drive.DriveRestClient
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * [SyncTransport] over Google Drive. [rootFolderId] yields the id of the visible `Family Health` folder; the `_Sync`
 * tree is created beneath it on the first write. Reads never create folders: a missing folder reads as empty.
 *
 * Folder ids are cached in memory for the lifetime of this object, so create a fresh transport per sync run.
 * Drive allows duplicate names, so the "exists" checks are check-then-create and two devices racing to upload the
 * identical immutable chunk could both succeed; the content is the same, and listings de-duplicate by range.
 */
class DriveSyncTransport(
    private val drive: DriveRestClient,
    private val rootFolderId: suspend () -> String,
) : SyncTransport {
    private val folderLock = Mutex()
    private val folderIds = HashMap<String, String>()

    override suspend fun accountEmail(): String = guard { drive.aboutUserEmail() }

    override suspend fun readFamilyFile(): ByteArray? = guard {
        val sync = folder(listOf(SyncPaths.SYNC_FOLDER), create = false) ?: return@guard null
        val file = drive.findByName(SyncPaths.FAMILY_FILE, sync) ?: return@guard null
        drive.downloadFile(file.id)
    }

    override suspend fun createFamilyFileIfAbsent(bytes: ByteArray): Boolean = guard {
        val sync = checkNotNull(folder(listOf(SyncPaths.SYNC_FOLDER), create = true))
        if (drive.findByName(SyncPaths.FAMILY_FILE, sync) != null) return@guard false
        drive.uploadBytes(bytes, JSON_MIME, SyncPaths.FAMILY_FILE, sync)
        true
    }

    override suspend fun updateFamilyFile(bytes: ByteArray) = guard {
        val sync = folder(listOf(SyncPaths.SYNC_FOLDER), create = false)
            ?: throw SyncTransportFailure.NotFound("family.json does not exist")
        val file = drive.findByName(SyncPaths.FAMILY_FILE, sync)
            ?: throw SyncTransportFailure.NotFound("family.json does not exist")
        drive.updateFileBytes(file.id, bytes, JSON_MIME)
    }

    override suspend fun listOrigins(): List<String> = guard {
        val changes = folder(CHANGES_PATH, create = false) ?: return@guard emptyList()
        drive.listChildren(changes).filter { it.isFolder() }.map { it.name }.sorted()
    }

    override suspend fun listChunks(origin: String): List<ChunkRef> = guard {
        SyncPaths.requireSegment(origin)
        val folder = folder(CHANGES_PATH + origin, create = false) ?: return@guard emptyList()
        drive.listChildren(folder)
            .mapNotNull { file ->
                val (start, end) = SyncPaths.parseChunkFileName(file.name) ?: return@mapNotNull null
                ChunkRef(file.id, origin, start, end)
            }
            .distinctBy { it.seqStart to it.seqEnd }
            .sortedWith(compareBy({ it.seqStart }, { it.seqEnd }))
    }

    override suspend fun uploadChunk(origin: String, seqStart: Long, seqEnd: Long, bytes: ByteArray): Boolean = guard {
        SyncPaths.requireSegment(origin)
        val name = SyncPaths.chunkFileName(seqStart, seqEnd)
        val folder = checkNotNull(folder(CHANGES_PATH + origin, create = true))
        if (drive.findByName(name, folder) != null) return@guard false
        drive.uploadBytes(bytes, OCTET_MIME, name, folder)
        true
    }

    override suspend fun download(ref: RemoteRef): ByteArray = guard { drive.downloadFile(ref.id) }

    override suspend fun uploadCheckpoint(deviceId: String, name: String, bytes: ByteArray): CheckpointRef = guard {
        SyncPaths.requireSegment(deviceId)
        val fileName = SyncPaths.checkpointFileName(name)
        val folder = checkNotNull(folder(CHECKPOINTS_PATH + deviceId, create = true))
        val file = drive.findByName(fileName, folder) ?: drive.uploadBytes(bytes, OCTET_MIME, fileName, folder)
        CheckpointRef(file.id, deviceId, name)
    }

    override suspend fun listCheckpoints(deviceId: String?): List<CheckpointRef> = guard {
        val root = folder(CHECKPOINTS_PATH, create = false) ?: return@guard emptyList()
        val devices: List<Pair<String, String>> = if (deviceId != null) {
            SyncPaths.requireSegment(deviceId)
            val id = folder(CHECKPOINTS_PATH + deviceId, create = false) ?: return@guard emptyList()
            listOf(deviceId to id)
        } else {
            drive.listChildren(root).filter { it.isFolder() }.map { it.name to it.id }.sortedBy { it.first }
        }
        devices.flatMap { (device, folderId) ->
            drive.listChildren(folderId)
                .mapNotNull { file ->
                    val name = SyncPaths.parseCheckpointFileName(file.name) ?: return@mapNotNull null
                    CheckpointRef(file.id, device, name)
                }
                .distinctBy { it.name }
                .sortedBy { it.name }
        }
    }

    override suspend fun trash(ref: RemoteRef) {
        try {
            guard { drive.trashFile(ref.id) }
        } catch (_: SyncTransportFailure.NotFound) {
            // Already gone: the goal of trashing is met.
        }
    }

    private fun DriveFile.isFolder(): Boolean = mimeType == FOLDER_MIME

    /** Resolves `Family Health/<path...>`. With [create] false, returns null as soon as a segment is missing. */
    private suspend fun folder(path: List<String>, create: Boolean): String? = folderLock.withLock {
        var parent = rootFolderId()
        val walked = mutableListOf<String>()
        for (segment in path) {
            walked += segment
            val key = walked.joinToString("/")
            val cached = folderIds[key]
            parent = if (cached != null) {
                cached
            } else {
                val id = if (create) drive.ensureFolder(segment, parent) else drive.findFolder(segment, parent)
                if (id == null) return@withLock null
                folderIds[key] = id
                id
            }
        }
        parent
    }

    private suspend inline fun <T> guard(block: () -> T): T = try {
        block()
    } catch (failure: DriveFailure) {
        throw failure.toTransportFailure()
    }

    private fun DriveFailure.toTransportFailure(): SyncTransportFailure = when (this) {
        DriveFailure.AuthorizationRequired -> SyncTransportFailure.AuthRequired(cause = this)
        is DriveFailure.RateLimited -> SyncTransportFailure.Transient(message.orEmpty(), this)
        is DriveFailure.Network -> SyncTransportFailure.Transient(message.orEmpty(), this)
        is DriveFailure.Api -> when {
            status == 404 -> SyncTransportFailure.NotFound(message.orEmpty(), this)
            status == 408 || status in 500..599 -> SyncTransportFailure.Transient(message.orEmpty(), this)
            else -> SyncTransportFailure.Other(message.orEmpty(), this)
        }
        is DriveFailure.InvalidResponse -> SyncTransportFailure.Other(message.orEmpty(), this)
    }

    private companion object {
        val CHANGES_PATH = listOf(SyncPaths.SYNC_FOLDER, SyncPaths.CHANGES_FOLDER)
        val CHECKPOINTS_PATH = listOf(SyncPaths.SYNC_FOLDER, SyncPaths.CHECKPOINTS_FOLDER)
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
        const val JSON_MIME = "application/json"
        const val OCTET_MIME = "application/octet-stream"
    }
}
