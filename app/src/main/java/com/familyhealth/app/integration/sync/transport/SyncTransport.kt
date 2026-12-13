package com.familyhealth.app.integration.sync.transport

/**
 * Where the family's encrypted sync files live. Layout under the visible `Family Health/_Sync/` folder:
 *
 * ```
 * family.json
 * changes/<originDeviceId>/<seqStart>-<seqEnd>.fhsync        immutable; 12-digit zero-padded numbers
 * checkpoints/<deviceId>/<yyyyMMdd-HHmmss>.fhsnap
 * ```
 *
 * A transport only moves opaque bytes. It knows nothing about keys or entities, and it never edits a chunk after
 * upload. Every operation throws [SyncTransportFailure] and nothing else (cancellation excepted).
 */
interface SyncTransport {
    /** The email of the account this transport writes to, used to pin the sync account before any write. */
    suspend fun accountEmail(): String

    /** The bytes of `family.json`, or null if the family has not been set up in this storage. */
    suspend fun readFamilyFile(): ByteArray?

    /** Creates `family.json` only if it does not exist. Returns false (and writes nothing) if it already does. */
    suspend fun createFamilyFileIfAbsent(bytes: ByteArray): Boolean

    /** Replaces `family.json`. Throws [SyncTransportFailure.NotFound] if it does not exist. */
    suspend fun updateFamilyFile(bytes: ByteArray)

    /** Device ids that have a folder under `changes/`, sorted. */
    suspend fun listOrigins(): List<String>

    /** Every chunk of [origin], complete (pagination handled inside), sorted by `seqStart` ascending. */
    suspend fun listChunks(origin: String): List<ChunkRef>

    /**
     * Stores the chunk under its deterministic name. If a chunk with that name already exists this is a successful
     * no-op and the existing file is left untouched. Returns true if a file was created, false if it already existed.
     */
    suspend fun uploadChunk(origin: String, seqStart: Long, seqEnd: Long, bytes: ByteArray): Boolean

    suspend fun download(ref: RemoteRef): ByteArray

    /** Stores a checkpoint named [name] (`yyyyMMdd-HHmmss`, no extension) for [deviceId]. Same-name upload is a no-op. */
    suspend fun uploadCheckpoint(deviceId: String, name: String, bytes: ByteArray): CheckpointRef

    /** Checkpoints of [deviceId], or of every device when null. Sorted by name ascending within a device. */
    suspend fun listCheckpoints(deviceId: String? = null): List<CheckpointRef>

    /** Moves the file to the trash (recoverable). A file that is already gone is not an error. */
    suspend fun trash(ref: RemoteRef)
}

/** A handle to a stored file. [id] is opaque to callers (a Drive file id, or a path in the in-memory fake). */
interface RemoteRef {
    val id: String
}

data class ChunkRef(
    override val id: String,
    val origin: String,
    val seqStart: Long,
    val seqEnd: Long,
) : RemoteRef {
    /** The path that is bound into the chunk's AES-GCM AAD: `changes/<origin>/<start>-<end>`, no extension. */
    val path: String get() = SyncPaths.chunkPath(origin, seqStart, seqEnd)
}

data class CheckpointRef(
    override val id: String,
    val deviceId: String,
    val name: String,
) : RemoteRef {
    /** The path that is bound into the checkpoint's AES-GCM AAD: `checkpoints/<device>/<name>`, no extension. */
    val path: String get() = SyncPaths.checkpointPath(deviceId, name)
}

/** Typed transport failures. Callers decide on retries from [retryable]. */
sealed class SyncTransportFailure(message: String, cause: Throwable? = null) : Exception(message, cause) {
    abstract val retryable: Boolean

    /** The user must authorize Drive again. Do not retry until they do. */
    class AuthRequired(message: String = "Drive authorization is required", cause: Throwable? = null) :
        SyncTransportFailure(message, cause) {
        override val retryable: Boolean get() = false
    }

    /** Rate limited, offline or a server error: the same call may succeed later. */
    class Transient(message: String, cause: Throwable? = null) : SyncTransportFailure(message, cause) {
        override val retryable: Boolean get() = true
    }

    class NotFound(message: String, cause: Throwable? = null) : SyncTransportFailure(message, cause) {
        override val retryable: Boolean get() = false
    }

    class Other(message: String, cause: Throwable? = null) : SyncTransportFailure(message, cause) {
        override val retryable: Boolean get() = false
    }
}

/** Names and paths of the sync layout. Shared by every transport and by the chunk codec's AAD. */
object SyncPaths {
    const val SYNC_FOLDER = "_Sync"
    const val FAMILY_FILE = "family.json"
    const val CHANGES_FOLDER = "changes"
    const val CHECKPOINTS_FOLDER = "checkpoints"
    const val CHUNK_EXTENSION = ".fhsync"
    const val CHECKPOINT_EXTENSION = ".fhsnap"
    private const val SEQ_DIGITS = 12
    private val CHUNK_FILE = Regex("^(\\d{$SEQ_DIGITS})-(\\d{$SEQ_DIGITS})${Regex.escape(CHUNK_EXTENSION)}$")
    private val SEGMENT = Regex("^[A-Za-z0-9._-]{1,128}$")
    private val CHECKPOINT_NAME = Regex("^\\d{8}-\\d{6}$")

    /** Zero-padded so that lexical order is numeric order. */
    fun paddedRange(seqStart: Long, seqEnd: Long): String {
        require(seqStart in 1..seqEnd) { "Invalid sequence range $seqStart-$seqEnd" }
        return String.format(java.util.Locale.ROOT, "%0${SEQ_DIGITS}d-%0${SEQ_DIGITS}d", seqStart, seqEnd)
    }

    fun chunkFileName(seqStart: Long, seqEnd: Long): String = paddedRange(seqStart, seqEnd) + CHUNK_EXTENSION

    /** `(start, end)` for a name written by [chunkFileName], null for anything else. */
    fun parseChunkFileName(name: String): Pair<Long, Long>? {
        val match = CHUNK_FILE.matchEntire(name) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        return if (start in 1..end) start to end else null
    }

    fun chunkPath(origin: String, seqStart: Long, seqEnd: Long): String =
        "$CHANGES_FOLDER/${requireSegment(origin)}/${paddedRange(seqStart, seqEnd)}"

    fun checkpointPath(deviceId: String, name: String): String =
        "$CHECKPOINTS_FOLDER/${requireSegment(deviceId)}/${requireCheckpointName(name)}"

    fun checkpointFileName(name: String): String = requireCheckpointName(name) + CHECKPOINT_EXTENSION

    /** The checkpoint name for a file name written by [checkpointFileName], else null. */
    fun parseCheckpointFileName(fileName: String): String? =
        fileName.removeSuffix(CHECKPOINT_EXTENSION).takeIf { fileName.endsWith(CHECKPOINT_EXTENSION) && CHECKPOINT_NAME.matches(it) }

    /** Device ids become folder names and AAD path parts, so they must not contain separators. */
    fun requireSegment(value: String): String {
        require(SEGMENT.matches(value) && value != "." && value != "..") { "Unsafe path segment" }
        return value
    }

    fun requireCheckpointName(name: String): String {
        require(CHECKPOINT_NAME.matches(name)) { "Checkpoint name must look like yyyyMMdd-HHmmss" }
        return name
    }
}
