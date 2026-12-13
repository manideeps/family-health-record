package com.familyhealth.app.integration.sync.transport

import java.util.TreeMap

/**
 * A [SyncTransport] that keeps everything in memory. It exists for unit tests and fakes (two engines can share one
 * instance to stand in for a shared Drive); production code never uses it. Not thread safe.
 *
 * The `fail…` switches arm a one-shot failure for the next matching call so tests can exercise retry paths.
 */
internal class InMemorySyncTransport(
    var accountEmail: String = "family@example.test",
) : SyncTransport {
    private var familyFile: ByteArray? = null
    private val chunks = TreeMap<String, TreeMap<String, StoredChunk>>()
    private val checkpoints = TreeMap<String, TreeMap<String, ByteArray>>()
    private var trashed = mutableListOf<String>()

    private var nextUploadFailure: SyncTransportFailure? = null
    private var nextUploadStoresFirst = false
    private var nextDownloadFailure: SyncTransportFailure? = null
    private var nextListFailure: SyncTransportFailure? = null

    /** Number of `uploadChunk` calls received, including no-ops and failed ones. */
    var chunkUploadCalls: Int = 0
        private set

    /** Number of chunk files actually created. */
    var chunksCreated: Int = 0
        private set

    /** Number of `download` calls received. */
    var downloadCalls: Int = 0
        private set

    /** Ids of everything passed to [trash]. */
    val trashedIds: List<String> get() = trashed.toList()

    /** The next chunk or checkpoint upload throws [failure] and stores nothing. */
    fun failNextUpload(failure: SyncTransportFailure = SyncTransportFailure.Transient("Simulated transient error")) {
        nextUploadFailure = failure
        nextUploadStoresFirst = false
    }

    /** The next upload stores its file and then throws [failure], like a lost response. */
    fun failNextUploadAfterStoring(failure: SyncTransportFailure = SyncTransportFailure.Transient("Simulated lost response")) {
        nextUploadFailure = failure
        nextUploadStoresFirst = true
    }

    fun failNextDownload(failure: SyncTransportFailure = SyncTransportFailure.Transient("Simulated transient error")) {
        nextDownloadFailure = failure
    }

    /** The next listing call (`listOrigins`, `listChunks`, `listCheckpoints`) throws [failure]. */
    fun failNextList(failure: SyncTransportFailure = SyncTransportFailure.Transient("Simulated transient error")) {
        nextListFailure = failure
    }

    /** The stored bytes of a chunk, or null. */
    fun chunkBytes(origin: String, seqStart: Long): ByteArray? = find(origin, seqStart)?.bytes?.copyOf()

    /** Replaces the stored bytes of an existing chunk, for tamper tests. */
    fun replaceChunkBytes(origin: String, seqStart: Long, bytes: ByteArray) {
        val stored = checkNotNull(find(origin, seqStart)) { "No such chunk" }
        chunks.getValue(origin)[rangeKey(stored.ref)] = stored.copy(bytes = bytes.copyOf())
    }

    private fun find(origin: String, seqStart: Long): StoredChunk? =
        chunks[origin]?.values?.firstOrNull { it.ref.seqStart == seqStart }

    private fun rangeKey(ref: ChunkRef): String = SyncPaths.paddedRange(ref.seqStart, ref.seqEnd)

    override suspend fun accountEmail(): String = accountEmail

    override suspend fun readFamilyFile(): ByteArray? = familyFile?.copyOf()

    override suspend fun createFamilyFileIfAbsent(bytes: ByteArray): Boolean {
        if (familyFile != null) return false
        familyFile = bytes.copyOf()
        return true
    }

    override suspend fun updateFamilyFile(bytes: ByteArray) {
        if (familyFile == null) throw SyncTransportFailure.NotFound("family.json does not exist")
        familyFile = bytes.copyOf()
    }

    override suspend fun listOrigins(): List<String> {
        throwListFailure()
        return chunks.filterValues { it.isNotEmpty() }.keys.toList()
    }

    override suspend fun listChunks(origin: String): List<ChunkRef> {
        throwListFailure()
        SyncPaths.requireSegment(origin)
        return chunks[origin]?.values?.map { it.ref }.orEmpty()
    }

    override suspend fun uploadChunk(origin: String, seqStart: Long, seqEnd: Long, bytes: ByteArray): Boolean {
        chunkUploadCalls++
        SyncPaths.requireSegment(origin)
        val path = SyncPaths.chunkPath(origin, seqStart, seqEnd)
        val failure = nextUploadFailure
        if (failure != null && !nextUploadStoresFirst) {
            nextUploadFailure = null
            throw failure
        }
        val byRange = chunks.getOrPut(origin) { TreeMap() }
        val key = SyncPaths.paddedRange(seqStart, seqEnd)
        val created = key !in byRange
        if (created) {
            byRange[key] = StoredChunk(ChunkRef(path, origin, seqStart, seqEnd), bytes.copyOf())
            chunksCreated++
        }
        if (failure != null) {
            nextUploadFailure = null
            nextUploadStoresFirst = false
            throw failure
        }
        return created
    }

    override suspend fun download(ref: RemoteRef): ByteArray {
        downloadCalls++
        nextDownloadFailure?.let {
            nextDownloadFailure = null
            throw it
        }
        val id = ref.id
        chunks.values.forEach { byRange -> byRange.values.firstOrNull { it.ref.id == id }?.let { return it.bytes.copyOf() } }
        checkpoints.forEach { (device, byName) ->
            byName.forEach { (name, bytes) ->
                if (SyncPaths.checkpointPath(device, name) == id) return bytes.copyOf()
            }
        }
        throw SyncTransportFailure.NotFound("No such file: $id")
    }

    override suspend fun uploadCheckpoint(deviceId: String, name: String, bytes: ByteArray): CheckpointRef {
        val path = SyncPaths.checkpointPath(deviceId, name)
        nextUploadFailure?.let {
            val storeFirst = nextUploadStoresFirst
            nextUploadFailure = null
            nextUploadStoresFirst = false
            if (storeFirst) checkpoints.getOrPut(deviceId) { TreeMap() }.putIfAbsent(name, bytes.copyOf())
            throw it
        }
        checkpoints.getOrPut(deviceId) { TreeMap() }.putIfAbsent(name, bytes.copyOf())
        return CheckpointRef(path, deviceId, name)
    }

    override suspend fun listCheckpoints(deviceId: String?): List<CheckpointRef> {
        throwListFailure()
        return checkpoints
            .filterKeys { deviceId == null || it == deviceId }
            .flatMap { (device, byName) -> byName.keys.map { CheckpointRef(SyncPaths.checkpointPath(device, it), device, it) } }
    }

    override suspend fun trash(ref: RemoteRef) {
        trashed += ref.id
        when (ref) {
            is ChunkRef -> chunks[ref.origin]?.remove(rangeKey(ref))
            is CheckpointRef -> checkpoints[ref.deviceId]?.remove(ref.name)
            else -> Unit
        }
    }

    private fun throwListFailure() {
        nextListFailure?.let {
            nextListFailure = null
            throw it
        }
    }

    private data class StoredChunk(val ref: ChunkRef, val bytes: ByteArray)
}
