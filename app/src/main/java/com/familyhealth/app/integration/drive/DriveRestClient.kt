package com.familyhealth.app.integration.drive

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

internal const val DRIVE_API_BASE_URL = "https://www.googleapis.com"

class DriveRestClient(
    private val tokenProvider: DriveAccessTokenProvider,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .build(),
    private val json: Json = Json { ignoreUnknownKeys = true },
    /** Overridable so a MockWebServer can stand in for Google in unit tests. */
    baseUrl: String = DRIVE_API_BASE_URL,
) {
    private val apiBase = baseUrl.trimEnd('/')
    private val filesUrl = "$apiBase/drive/v3/files"
    private val uploadUrl = "$apiBase/upload/drive/v3/files"

    private fun filesUrlBuilder(path: String = ""): HttpUrl.Builder = "$filesUrl$path".toHttpUrl().newBuilder()

    suspend fun ensureFolder(name: String, parentId: String): String {
        findFolder(name, parentId)?.let { return it }
        val metadata = buildJsonObject {
            put("name", name)
            put("mimeType", FOLDER_MIME)
            put("parents", JsonArray(listOf(JsonPrimitive(parentId))))
        }
        return executeJson(
            Request.Builder()
                .url("$filesUrl?fields=id")
                .authorized()
                .post(metadata.toString().toRequestBody(JSON)),
        )["id"]?.jsonPrimitive?.content ?: throw DriveFailure.InvalidResponse("Folder id missing")
    }

    suspend fun findFolder(name: String, parentId: String): String? {
        val query = "name = '${escapeQuery(name)}' and '$parentId' in parents and mimeType = '$FOLDER_MIME' and trashed = false"
        val url = filesUrlBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("fields", "files(id,name)")
            .addQueryParameter("pageSize", "10")
            .build()
        val root = executeJson(Request.Builder().url(url).authorized().get())
        return root["files"]?.jsonArray?.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.content
    }

    /** The first non-trashed file called [name] directly under [parentId], or null. Folders are matched too. */
    suspend fun findByName(name: String, parentId: String): DriveFile? {
        val query = "name = '${escapeQuery(name)}' and '$parentId' in parents and trashed = false"
        val url = filesUrlBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("fields", "files(id,name,parents,mimeType)")
            .addQueryParameter("pageSize", "10")
            .build()
        val root = executeJson(Request.Builder().url(url).authorized().get())
        return root["files"]?.jsonArray?.firstOrNull()?.jsonObject?.toDriveFile()
    }

    suspend fun findByAppProperty(key: String, value: String, parentId: String? = null): DriveFile? {
        require(key.matches(Regex("[A-Za-z0-9_-]{1,64}")))
        val parentClause = parentId?.let { " and '$it' in parents" }.orEmpty()
        val query = "appProperties has { key='${escapeQuery(key)}' and value='${escapeQuery(value)}' }$parentClause and trashed = false"
        val url = filesUrlBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("fields", "files(id,name,parents)")
            .addQueryParameter("pageSize", "10")
            .build()
        val root = executeJson(Request.Builder().url(url).authorized().get())
        return root["files"]?.jsonArray?.firstOrNull()?.jsonObject?.toDriveFile()
    }

    suspend fun uploadFile(
        file: File,
        mimeType: String,
        name: String,
        parentId: String,
        appProperties: Map<String, String> = emptyMap(),
    ): DriveFile {
        require(file.isFile && file.length() > 0L)
        return uploadMultipart(file.asRequestBody(mimeType.toMediaType()), name, parentId, appProperties)
    }

    /** Uploads [bytes] as a new file. Drive allows duplicate names, so callers that need idempotence check [findByName] first. */
    suspend fun uploadBytes(
        bytes: ByteArray,
        mimeType: String,
        name: String,
        parentId: String,
        appProperties: Map<String, String> = emptyMap(),
    ): DriveFile = uploadMultipart(bytes.toRequestBody(mimeType.toMediaType()), name, parentId, appProperties)

    private suspend fun uploadMultipart(
        content: RequestBody,
        name: String,
        parentId: String,
        appProperties: Map<String, String>,
    ): DriveFile {
        val metadata = buildJsonObject {
            put("name", name)
            put("parents", JsonArray(listOf(JsonPrimitive(parentId))))
            if (appProperties.isNotEmpty()) {
                put("appProperties", JsonObject(appProperties.mapValues { JsonPrimitive(it.value) }))
            }
        }
        val body = MultipartBody.Builder(RELATED_BOUNDARY)
            .setType("multipart/related".toMediaType())
            .addPart(metadata.toString().toRequestBody(JSON))
            .addPart(content)
            .build()
        val result = executeJson(
            Request.Builder()
                .url("$uploadUrl?uploadType=multipart&fields=id,name,parents")
                .authorized()
                .post(body),
        )
        return result.toDriveFile()
    }

    /** All non-trashed children of [parentId]; follows `nextPageToken` until the listing is complete. */
    suspend fun listChildren(parentId: String): List<DriveFile> {
        val query = "'$parentId' in parents and trashed = false"
        val files = mutableListOf<DriveFile>()
        var pageToken: String? = null
        var pages = 0
        do {
            val url = filesUrlBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("spaces", "drive")
                .addQueryParameter("fields", "nextPageToken,files(id,name,parents,mimeType)")
                .addQueryParameter("pageSize", "1000")
                .apply { pageToken?.let { addQueryParameter("pageToken", it) } }
                .build()
            val root = executeJson(Request.Builder().url(url).authorized().get())
            root["files"]?.jsonArray?.mapNotNullTo(files) { it.jsonObject.toDriveFile() }
            pageToken = root["nextPageToken"]?.jsonPrimitive?.content?.takeIf { it.isNotEmpty() }
            if (++pages > MAX_PAGES) throw DriveFailure.InvalidResponse("Drive listing did not end")
        } while (pageToken != null)
        return files
    }

    /** Downloads the file content (`alt=media`). */
    suspend fun downloadFile(fileId: String): ByteArray {
        val url = filesUrlBuilder("/$fileId").addQueryParameter("alt", "media").build()
        val response = try {
            client.newCall(Request.Builder().url(url).authorized().get().build()).awaitDrive()
        } catch (error: IOException) {
            throw DriveFailure.Network(error)
        }
        response.use {
            if (!it.isSuccessful) throw failureFor(it.code, it.body?.string().orEmpty(), "Drive download failed with HTTP ${it.code}")
            return try {
                it.body?.bytes() ?: ByteArray(0)
            } catch (error: IOException) {
                throw DriveFailure.Network(error)
            }
        }
    }

    /** The email address of the account the current access token belongs to. */
    suspend fun aboutUserEmail(): String {
        val url = "$apiBase/drive/v3/about".toHttpUrl().newBuilder()
            .addQueryParameter("fields", "user(emailAddress)")
            .build()
        val root = executeJson(Request.Builder().url(url).authorized().get())
        return root["user"]?.jsonObject?.get("emailAddress")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: throw DriveFailure.InvalidResponse("Drive account email missing")
    }

    suspend fun trashFile(fileId: String) {
        val metadata = buildJsonObject { put("trashed", true) }
        executeJson(
            Request.Builder()
                .url("$filesUrl/$fileId")
                .authorized()
                .patch(metadata.toString().toRequestBody(JSON)),
        )
    }

    suspend fun updateFileContent(fileId: String, file: File, mimeType: String) {
        require(file.isFile && file.length() > 0L)
        updateContent(fileId, file.asRequestBody(mimeType.toMediaType()))
    }

    suspend fun updateFileBytes(fileId: String, bytes: ByteArray, mimeType: String) {
        updateContent(fileId, bytes.toRequestBody(mimeType.toMediaType()))
    }

    private suspend fun updateContent(fileId: String, content: RequestBody) {
        val response = try {
            client.newCall(
                Request.Builder()
                    .url("$uploadUrl/$fileId?uploadType=media")
                    .authorized()
                    .patch(content)
                    .build(),
            ).awaitDrive()
        } catch (error: IOException) {
            throw DriveFailure.Network(error)
        }
        response.use {
            if (!it.isSuccessful) {
                throw failureFor(it.code, it.body?.string().orEmpty(), "Drive update failed with HTTP ${it.code}")
            }
        }
    }

    suspend fun uploadAppData(file: File, name: String): DriveFile {
        require(file.isFile && file.length() > 0L)
        val metadata = buildJsonObject {
            put("name", name)
            put("parents", JsonArray(listOf(JsonPrimitive("appDataFolder"))))
        }
        val body = MultipartBody.Builder(RELATED_BOUNDARY)
            .setType("multipart/related".toMediaType())
            .addPart(metadata.toString().toRequestBody(JSON))
            .addPart(file.asRequestBody(OCTET_STREAM))
            .build()
        return executeJson(
            Request.Builder()
                .url("$uploadUrl?uploadType=multipart&fields=id,name,parents")
                .authorized()
                .post(body),
        ).toDriveFile()
    }

    suspend fun moveAndRename(fileId: String, oldParentId: String, newParentId: String, newName: String): DriveFile {
        val url = filesUrlBuilder("/$fileId")
            .addQueryParameter("addParents", newParentId)
            .addQueryParameter("removeParents", oldParentId)
            .addQueryParameter("fields", "id,name,parents")
            .build()
        val metadata = buildJsonObject { put("name", newName) }
        return executeJson(
            Request.Builder().url(url).authorized().patch(metadata.toString().toRequestBody(JSON)),
        ).toDriveFile()
    }

    /** The file's name and parents, or null when Drive has no such file (404) or it is already in Drive's own trash. */
    suspend fun getFile(fileId: String): DriveFile? {
        val url = filesUrlBuilder("/$fileId").addQueryParameter("fields", "id,name,parents,trashed").build()
        val root = try {
            executeJson(Request.Builder().url(url).authorized().get())
        } catch (failure: DriveFailure.Api) {
            if (failure.status == 404) return null else throw failure
        }
        if (root["trashed"]?.jsonPrimitive?.content == "true") return null
        return root.toDriveFile()
    }

    /** Moves [fileId] out of every folder in [fromParentIds] into [toParentId], keeping its name. */
    suspend fun moveToFolder(fileId: String, fromParentIds: List<String>, toParentId: String): DriveFile {
        val url = filesUrlBuilder("/$fileId")
            .addQueryParameter("addParents", toParentId)
            .apply { if (fromParentIds.isNotEmpty()) addQueryParameter("removeParents", fromParentIds.joinToString(",")) }
            .addQueryParameter("fields", "id,name,parents")
            .build()
        return executeJson(
            Request.Builder().url(url).authorized().patch("{}".toRequestBody(JSON)),
        ).toDriveFile()
    }

    suspend fun shareFolderWithWriter(folderId: String, email: String) {
        require(email.contains('@'))
        val permission = buildJsonObject {
            put("type", "user")
            put("role", "writer")
            put("emailAddress", email)
        }
        executeJson(
            Request.Builder()
                .url("$filesUrl/$folderId/permissions?sendNotificationEmail=true&fields=id")
                .authorized()
                .post(permission.toString().toRequestBody(JSON)),
        )
    }

    private suspend fun Request.Builder.authorized(): Request.Builder =
        header("Authorization", "Bearer ${tokenProvider.accessToken()}")
            .header("Accept", "application/json")

    private suspend fun executeJson(builder: Request.Builder): JsonObject {
        val response = try {
            client.newCall(builder.build()).awaitDrive()
        } catch (error: IOException) {
            throw DriveFailure.Network(error)
        }
        response.use {
            val body = try {
                it.body?.string().orEmpty()
            } catch (error: IOException) {
                throw DriveFailure.Network(error)
            }
            if (!it.isSuccessful) throw failureFor(it.code, body, "Drive request failed with HTTP ${it.code}")
            return runCatching { json.parseToJsonElement(body).jsonObject }
                .getOrElse { throw DriveFailure.InvalidResponse("Drive returned malformed JSON") }
        }
    }

    /**
     * 401 and a plain 403 mean the user must authorize again. A 429, or a 403 whose error reason is a rate limit,
     * is [DriveFailure.RateLimited]: retry later with the same credentials.
     */
    private fun failureFor(code: Int, body: String, fallback: String): DriveFailure {
        val message = driveError(body)
        return when {
            code == 401 -> DriveFailure.AuthorizationRequired
            code == 429 -> DriveFailure.RateLimited(code, message ?: "Drive rate limit reached")
            code == 403 && driveReasons(body).any { it in RATE_LIMIT_REASONS } ->
                DriveFailure.RateLimited(code, message ?: "Drive rate limit reached")
            code == 403 -> DriveFailure.AuthorizationRequired
            else -> DriveFailure.Api(code, message ?: fallback)
        }
    }

    private fun driveError(body: String): String? = runCatching {
        json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
    }.getOrNull()

    /** Every `reason` in `error.errors[]` and `error.details[]`. */
    private fun driveReasons(body: String): List<String> = runCatching {
        val error = json.parseToJsonElement(body).jsonObject["error"]?.jsonObject ?: return@runCatching emptyList()
        listOf("errors", "details").flatMap { key ->
            error[key]?.jsonArray?.mapNotNull { it.jsonObject["reason"]?.jsonPrimitive?.content }.orEmpty()
        }
    }.getOrDefault(emptyList())

    private fun JsonObject.toDriveFile(): DriveFile = DriveFile(
        id = get("id")?.jsonPrimitive?.content ?: throw DriveFailure.InvalidResponse("Drive file id missing"),
        name = get("name")?.jsonPrimitive?.content.orEmpty(),
        parents = get("parents")?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty(),
        mimeType = get("mimeType")?.jsonPrimitive?.content.orEmpty(),
    )

    private fun escapeQuery(value: String): String = value.replace("\\", "\\\\").replace("'", "\\'")

    private companion object {
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
        const val RELATED_BOUNDARY = "family-health-upload"
        const val MAX_PAGES = 1_000
        val RATE_LIMIT_REASONS = setOf("rateLimitExceeded", "userRateLimitExceeded")
        val JSON = "application/json; charset=utf-8".toMediaType()
        val OCTET_STREAM = "application/octet-stream".toMediaType()
    }
}

data class DriveFile(val id: String, val name: String, val parents: List<String>, val mimeType: String = "")

private suspend fun Call.awaitDrive(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (continuation.isActive) continuation.resume(response) else response.close()
        }
    })
}
