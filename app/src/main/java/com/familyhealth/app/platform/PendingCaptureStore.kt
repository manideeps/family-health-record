package com.familyhealth.app.platform

import com.familyhealth.app.domain.model.CaptureMode
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

@Serializable
data class PendingCapture(val id: String, val path: String, val mime: String, val name: String, val source: String, val pageCount: Int = 1, val captureMode: CaptureMode = CaptureMode())

/** Staging survives process death before the user assigns a person or document date. */
class PendingCaptureStore(private val context: Context) {
    private val directory = File(context.filesDir, "pending").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun stage(uri: Uri, source: String, pageCount: Int = 1, captureMode: CaptureMode = CaptureMode()): PendingCapture = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: if (uri.path?.endsWith(".pdf") == true) "application/pdf" else "image/jpeg"
        require(mime in setOf("application/pdf", "image/jpeg", "image/png")) { "Choose a PDF, JPEG or PNG document." }
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: "Captured record"
        val id = UUID.randomUUID().toString()
        val partial = File(directory, "$id.partial")
        val original = File(directory, "$id.original")
        try {
            resolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "This file could not be opened. Please choose it again." }
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_BYTES) { "This file is larger than 30 MB. Split it into smaller documents." }
                        output.write(buffer, 0, count)
                    }
                    require(total > 0) { "This file is empty." }
                    output.fd.sync()
                }
            }
            check(partial.renameTo(original)) { "Could not save this capture." }
            // The scanner reports its own page count; a PDF picked or shared from elsewhere is counted from the staged copy.
            val pages = if (mime == "application/pdf" && pageCount <= 1) PdfPageCounter.count(original) else pageCount
            val capture = PendingCapture(id, original.absolutePath, mime, name, source, pages, captureMode)
            FileOutputStream(File(directory, "$id.json")).use { output ->
                output.write(json.encodeToString(capture).encodeToByteArray())
                output.fd.sync()
            }
            capture
        } catch (error: Exception) {
            partial.delete()
            throw error
        }
    }

    suspend fun pending(): List<PendingCapture> = withContext(Dispatchers.IO) {
        directory.listFiles().orEmpty().filter { it.extension == "json" }.sortedBy { it.lastModified() }.mapNotNull {
            runCatching { json.decodeFromString<PendingCapture>(it.readText()) }.getOrNull()?.takeIf { item -> File(item.path).isFile }
        }
    }

    suspend fun complete(capture: PendingCapture) = withContext(Dispatchers.IO) {
        File(directory, "${capture.id}.json").delete()
        File(capture.path).delete()
        Unit
    }

    companion object { const val MAX_BYTES = 30L * 1024 * 1024 }
}
