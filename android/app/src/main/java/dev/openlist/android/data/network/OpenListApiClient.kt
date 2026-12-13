package dev.openlist.android.data.network

import android.content.ContentResolver
import android.net.Uri
import dev.openlist.android.data.cache.SmartCacheManager
import dev.openlist.android.data.model.*
import dev.openlist.android.data.prefs.AppPreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class OpenListApiException(
    val code: Int,
    override val message: String,
) : Exception(message)

class OpenListApiClient(
    private val cacheManager: SmartCacheManager,
    private val prefsRepo: AppPreferencesRepository,
) {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @Volatile
    var serverId: String = "default"

    @Volatile
    var baseUrl: String = ""
        private set

    @Volatile
    var token: String = ""
        private set

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun configure(serverId: String, baseUrl: String, token: String) {
        this.serverId = serverId
        this.baseUrl = normalizeBaseUrl(baseUrl)
        this.token = token
    }

    fun updateToken(newToken: String) {
        this.token = newToken
    }

    companion object {
        fun normalizeBaseUrl(url: String): String {
            var trimmed = url.trim().trimEnd('/')
            if (trimmed.isNotEmpty() && !trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
                trimmed = "http://$trimmed"
            }
            return trimmed
        }

        /** OpenList static password hash: sha256(password + "-https://github.com/alist-org/alist") */
        fun staticPasswordHash(password: String): String {
            val md = MessageDigest.getInstance("SHA-256")
            val digest = md.digest("$password-https://github.com/alist-org/alist".toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun encodeUrlPath(path: String): String {
            val clean = if (path.startsWith("/")) path else "/$path"
            return clean.split("/").joinToString("/") { segment ->
                if (segment.isEmpty()) "" else URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
            }
        }
    }

    fun buildDownloadUrl(remotePath: String, sign: String = "", proxy: Boolean = false): String {
        val prefix = if (proxy) "/p" else "/d"
        val encoded = encodeUrlPath(remotePath)
        return buildString {
            append(baseUrl)
            append(prefix)
            append(encoded)
            if (sign.isNotBlank()) {
                append("?sign=")
                append(URLEncoder.encode(sign, "UTF-8"))
            }
        }
    }

    fun buildShareUrl(shareId: String): String = "$baseUrl/@s/$shareId"

    fun buildMediaCoverUrl(cover: String): String {
        if (cover.isBlank()) return ""
        return when {
            cover.startsWith("http://") || cover.startsWith("https://") -> cover
            cover.startsWith("thumb:") -> "$baseUrl/api/public/media/thumb?path=${URLEncoder.encode(cover.removePrefix("thumb:"), "UTF-8")}"
            cover.startsWith("/") -> "$baseUrl$cover"
            else -> "$baseUrl/$cover"
        }
    }

    fun authHeaders(): Map<String, String> =
        if (token.isNotBlank()) mapOf("Authorization" to token) else emptyMap()

    // ==================== LOW-LEVEL REQUEST HELPERS ====================

    private suspend fun <T> executeJson(
        method: String,
        endpoint: String,
        bodyJson: String? = null,
        dataSerializer: KSerializer<T>,
        requireAuth: Boolean = true,
        customBaseUrl: String? = null,
    ): T = withContext(Dispatchers.IO) {
        val host = customBaseUrl?.let(::normalizeBaseUrl) ?: baseUrl
        if (host.isBlank()) throw OpenListApiException(0, "Server URL is not configured")

        val reqBuilder = Request.Builder().url("$host$endpoint")
        if (requireAuth && token.isNotBlank()) {
            // OpenList uses raw token in Authorization header (no "Bearer " prefix)
            reqBuilder.header("Authorization", token)
        }
        when (method.uppercase()) {
            "GET" -> reqBuilder.get()
            "POST" -> reqBuilder.post((bodyJson ?: "{}").toRequestBody(jsonMediaType))
            "PUT" -> reqBuilder.put((bodyJson ?: "{}").toRequestBody(jsonMediaType))
            "DELETE" -> reqBuilder.delete(bodyJson?.toRequestBody(jsonMediaType))
            else -> reqBuilder.method(method, bodyJson?.toRequestBody(jsonMediaType))
        }

        val response = httpClient.newCall(reqBuilder.build()).execute()
        val rawBody = response.body?.string() ?: ""
        if (!response.isSuccessful && rawBody.isBlank()) {
            throw OpenListApiException(response.code, "HTTP ${response.code}: ${response.message}")
        }

        val envelopeSerializer = ApiResponse.serializer(dataSerializer)
        val parsed = try {
            json.decodeFromString(envelopeSerializer, rawBody)
        } catch (e: Exception) {
            throw OpenListApiException(response.code, "Invalid server response: ${e.message ?: rawBody.take(140)}")
        }

        if (parsed.code != 200) {
            throw OpenListApiException(parsed.code, parsed.message.ifBlank { "Error code ${parsed.code}" })
        }

        @Suppress("UNCHECKED_CAST")
        parsed.data ?: (Unit as? T) ?: throw OpenListApiException(parsed.code, "Empty response data")
    }

    private suspend fun executeVoid(
        method: String,
        endpoint: String,
        bodyJson: String? = null,
        requireAuth: Boolean = true,
        customBaseUrl: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val host = customBaseUrl?.let(::normalizeBaseUrl) ?: baseUrl
        if (host.isBlank()) throw OpenListApiException(0, "Server URL is not configured")

        val reqBuilder = Request.Builder().url("$host$endpoint")
        if (requireAuth && token.isNotBlank()) {
            reqBuilder.header("Authorization", token)
        }
        when (method.uppercase()) {
            "GET" -> reqBuilder.get()
            "POST" -> reqBuilder.post((bodyJson ?: "{}").toRequestBody(jsonMediaType))
            "PUT" -> reqBuilder.put((bodyJson ?: "{}").toRequestBody(jsonMediaType))
            else -> reqBuilder.method(method, bodyJson?.toRequestBody(jsonMediaType))
        }

        val response = httpClient.newCall(reqBuilder.build()).execute()
        val rawBody = response.body?.string() ?: ""
        if (!response.isSuccessful && rawBody.isBlank()) {
            throw OpenListApiException(response.code, "HTTP ${response.code}: ${response.message}")
        }
        val parsed = runCatching {
            json.decodeFromString(ApiResponse.serializer(JsonElement.serializer()), rawBody)
        }.getOrNull()
        if (parsed != null && parsed.code != 200) {
            throw OpenListApiException(parsed.code, parsed.message.ifBlank { "Error code ${parsed.code}" })
        }
        parsed?.message ?: "success"
    }

    private suspend fun <T> cachedQuery(
        cacheKey: String,
        endpoint: String,
        serializer: KSerializer<T>,
        forceRefresh: Boolean = false,
        ttlOverrideMs: Long? = null,
        fetcher: suspend () -> T,
    ): T {
        val cachePrefs = prefsRepo.preferencesFlow.first().cache
        if (cachePrefs.enabled && !forceRefresh) {
            cacheManager.getApiResponse(cacheKey)?.let { cachedJson ->
                runCatching { return json.decodeFromString(serializer, cachedJson) }
            }
        }
        val fresh = fetcher()
        if (cachePrefs.enabled) {
            val ttlMs = ttlOverrideMs ?: (cachePrefs.apiTtlMinutes.coerceIn(1, 1440) * 60_000L)
            runCatching {
                cacheManager.putApiResponse(
                    key = cacheKey,
                    serverId = serverId,
                    endpoint = endpoint,
                    payloadJson = json.encodeToString(serializer, fresh),
                    ttlMs = ttlMs,
                )
            }
        }
        return fresh
    }

    // ==================== CONNECTION & AUTH ====================

    suspend fun ping(targetBaseUrl: String): Boolean = withContext(Dispatchers.IO) {
        val host = normalizeBaseUrl(targetBaseUrl)
        runCatching {
            val req = Request.Builder().url("$host/ping").get().build()
            httpClient.newCall(req).execute().use { resp ->
                resp.isSuccessful && (resp.body?.string()?.trim()?.equals("pong", ignoreCase = true) == true)
            }
        }.getOrDefault(false)
    }

    suspend fun getInitStatus(targetBaseUrl: String): InitStatusData =
        executeJson("GET", "/api/public/init_status", null, InitStatusData.serializer(), requireAuth = false, customBaseUrl = targetBaseUrl)

    suspend fun initSetup(targetBaseUrl: String, username: String, password: String, siteTitle: String) {
        val body = json.encodeToString(InitSetupRequest(username, password, siteTitle))
        executeVoid("POST", "/api/public/init/setup", body, requireAuth = false, customBaseUrl = targetBaseUrl)
    }

    suspend fun login(
        targetBaseUrl: String,
        username: String,
        password: String,
        otpCode: String = "",
        useLdap: Boolean = false,
    ): String {
        val endpoint = if (useLdap) "/api/auth/login/ldap" else "/api/auth/login/hash"
        val pwdValue = if (useLdap) password else staticPasswordHash(password)
        val body = json.encodeToString(LoginRequest(username, pwdValue, otpCode))
        val data = executeJson("POST", endpoint, body, LoginTokenData.serializer(), requireAuth = false, customBaseUrl = targetBaseUrl)
        return data.token
    }

    suspend fun getMe(): User =
        executeJson("GET", "/api/me", null, User.serializer())

    suspend fun updateMe(username: String, password: String = "") {
        val body = buildJsonObject {
            put("username", username)
            if (password.isNotBlank()) put("password", password)
        }.toString()
        executeVoid("POST", "/api/me/update", body)
    }

    suspend fun logout() {
        runCatching { executeVoid("GET", "/api/auth/logout") }
    }

    suspend fun generate2FA(): TwoFactorGenerateData =
        executeJson("POST", "/api/auth/2fa/generate", "{}", TwoFactorGenerateData.serializer())

    suspend fun verify2FA(code: String, secret: String) {
        val body = buildJsonObject {
            put("code", code)
            put("secret", secret)
        }.toString()
        executeVoid("POST", "/api/auth/2fa/verify", body)
    }

    suspend fun listMySshKeys(page: Int = 1, perPage: Int = 50): PageData<SshPublicKey> =
        executeJson("GET", "/api/me/sshkey/list?page=$page&per_page=$perPage", null, PageData.serializer(SshPublicKey.serializer()))

    suspend fun addMySshKey(title: String, key: String) {
        val body = buildJsonObject {
            put("title", title)
            put("key", key)
        }.toString()
        executeVoid("POST", "/api/me/sshkey/add", body)
    }

    suspend fun deleteMySshKey(id: Long) {
        executeVoid("POST", "/api/me/sshkey/delete?id=$id", "{}")
    }

    suspend fun listMyAppKeys(): List<MediaAppKey> =
        executeJson("GET", "/api/me/appkey/list", null, ListSerializer(MediaAppKey.serializer()))

    suspend fun createMyAppKey(name: String): MediaAppKey {
        val body = buildJsonObject { put("name", name) }.toString()
        return executeJson("POST", "/api/me/appkey/create", body, MediaAppKey.serializer())
    }

    suspend fun deleteMyAppKey(id: Long) {
        executeVoid("POST", "/api/me/appkey/delete?id=$id", "{}")
    }

    // ==================== PUBLIC SETTINGS & CAPABILITIES ====================

    suspend fun getPublicSettings(forceRefresh: Boolean = false): Map<String, String> =
        cachedQuery(
            cacheKey = "$serverId::public_settings",
            endpoint = "/api/public/settings",
            serializer = MapSerializer(String.serializer(), String.serializer()),
            forceRefresh = forceRefresh,
            ttlOverrideMs = 30 * 60_000L,
        ) {
            executeJson("GET", "/api/public/settings", null, MapSerializer(String.serializer(), String.serializer()), requireAuth = false)
        }

    suspend fun getMediaStatus(forceRefresh: Boolean = false): MediaStatus =
        cachedQuery(
            cacheKey = "$serverId::media_status",
            endpoint = "/api/public/media_status",
            serializer = MediaStatus.serializer(),
            forceRefresh = forceRefresh,
            ttlOverrideMs = 15 * 60_000L,
        ) {
            runCatching {
                executeJson("GET", "/api/public/media_status", null, MediaStatus.serializer(), requireAuth = false)
            }.getOrDefault(MediaStatus(enabled = false))
        }

    suspend fun getOfflineDownloadTools(path: String = ""): List<String> =
        runCatching {
            val q = if (path.isNotBlank()) "?path=${URLEncoder.encode(path, "UTF-8")}" else ""
            executeJson("GET", "/api/public/offline_download_tools$q", null, ListSerializer(String.serializer()), requireAuth = false)
        }.getOrDefault(emptyList())

    suspend fun getArchiveExtensions(): List<String> =
        runCatching {
            executeJson("GET", "/api/public/archive_extensions", null, ListSerializer(String.serializer()), requireAuth = false)
        }.getOrDefault(FsItem.ARCHIVE_EXTENSIONS.toList())

    // ==================== FILE SYSTEM ====================

    suspend fun fsList(
        path: String,
        password: String = "",
        page: Int = 1,
        perPage: Int = 0,
        refresh: Boolean = false,
    ): FsListData {
        val normalized = path.ifBlank { "/" }
        val key = "$serverId::fs_list::$normalized::$page::$perPage"
        return cachedQuery(
            cacheKey = key,
            endpoint = "/api/fs/list",
            serializer = FsListData.serializer(),
            forceRefresh = refresh,
        ) {
            val body = buildJsonObject {
                put("path", normalized)
                put("password", password)
                put("page", page)
                put("per_page", perPage)
                put("refresh", refresh)
            }.toString()
            executeJson("POST", "/api/fs/list", body, FsListData.serializer())
        }
    }

    suspend fun fsGet(path: String, password: String = "", forceRefresh: Boolean = false): FsGetData {
        val normalized = path.ifBlank { "/" }
        val key = "$serverId::fs_get::$normalized"
        return cachedQuery(
            cacheKey = key,
            endpoint = "/api/fs/get",
            serializer = FsGetData.serializer(),
            forceRefresh = forceRefresh,
            ttlOverrideMs = 5 * 60_000L, // Signed URLs can expire, keep short TTL
        ) {
            val body = buildJsonObject {
                put("path", normalized)
                put("password", password)
            }.toString()
            executeJson("POST", "/api/fs/get", body, FsGetData.serializer())
        }
    }

    suspend fun fsDirs(path: String, password: String = "", forceRoot: Boolean = false): List<FsDirItem> {
        val body = buildJsonObject {
            put("path", path.ifBlank { "/" })
            put("password", password)
            put("force_root", forceRoot)
        }.toString()
        return executeJson("POST", "/api/fs/dirs", body, ListSerializer(FsDirItem.serializer()))
    }

    suspend fun fsSearch(
        parent: String = "/",
        keywords: String,
        scope: Int = 0,
        page: Int = 1,
        perPage: Int = 50,
        password: String = "",
    ): PageData<FsSearchItem> {
        val body = buildJsonObject {
            put("parent", parent.ifBlank { "/" })
            put("keywords", keywords)
            put("scope", scope)
            put("page", page)
            put("per_page", perPage)
            put("password", password)
        }.toString()
        return executeJson("POST", "/api/fs/search", body, PageData.serializer(FsSearchItem.serializer()))
    }

    suspend fun fsMkdir(path: String) {
        executeVoid("POST", "/api/fs/mkdir", buildJsonObject { put("path", path) }.toString())
        cacheManager.invalidateDirectory(serverId, path.substringBeforeLast('/', "/"))
    }

    suspend fun fsRename(path: String, newName: String, overwrite: Boolean = false) {
        val body = buildJsonObject {
            put("path", path)
            put("name", newName)
            put("overwrite", overwrite)
        }.toString()
        executeVoid("POST", "/api/fs/rename", body)
        cacheManager.invalidateDirectory(serverId, path.substringBeforeLast('/', "/"))
    }

    suspend fun fsBatchRename(srcDir: String, renames: List<Pair<String, String>>) {
        val body = buildJsonObject {
            put("src_dir", srcDir)
            put("rename_objects", buildJsonArray {
                renames.forEach { (src, dst) ->
                    add(buildJsonObject {
                        put("src_name", src)
                        put("new_name", dst)
                    })
                }
            })
        }.toString()
        executeVoid("POST", "/api/fs/batch_rename", body)
        cacheManager.invalidateDirectory(serverId, srcDir)
    }

    suspend fun fsRegexRename(srcDir: String, srcRegex: String, newRegex: String) {
        val body = buildJsonObject {
            put("src_dir", srcDir)
            put("src_name_regex", srcRegex)
            put("new_name_regex", newRegex)
        }.toString()
        executeVoid("POST", "/api/fs/regex_rename", body)
        cacheManager.invalidateDirectory(serverId, srcDir)
    }

    suspend fun fsMove(srcDir: String, dstDir: String, names: List<String>, overwrite: Boolean = false) {
        val body = buildJsonObject {
            put("src_dir", srcDir)
            put("dst_dir", dstDir)
            put("names", buildJsonArray { names.forEach { add(JsonPrimitive(it)) } })
            put("overwrite", overwrite)
        }.toString()
        executeVoid("POST", "/api/fs/move", body)
        cacheManager.invalidateDirectory(serverId, srcDir)
        cacheManager.invalidateDirectory(serverId, dstDir)
    }

    suspend fun fsCopy(srcDir: String, dstDir: String, names: List<String>, overwrite: Boolean = false) {
        val body = buildJsonObject {
            put("src_dir", srcDir)
            put("dst_dir", dstDir)
            put("names", buildJsonArray { names.forEach { add(JsonPrimitive(it)) } })
            put("overwrite", overwrite)
        }.toString()
        executeVoid("POST", "/api/fs/copy", body)
        cacheManager.invalidateDirectory(serverId, dstDir)
    }

    suspend fun fsRemove(dir: String, names: List<String>) {
        val body = buildJsonObject {
            put("dir", dir)
            put("names", buildJsonArray { names.forEach { add(JsonPrimitive(it)) } })
        }.toString()
        executeVoid("POST", "/api/fs/remove", body)
        cacheManager.invalidateDirectory(serverId, dir)
    }

    suspend fun fsRemoveEmptyDirectory(srcDir: String) {
        executeVoid("POST", "/api/fs/remove_empty_directory", buildJsonObject { put("src_dir", srcDir) }.toString())
        cacheManager.invalidateDirectory(serverId, srcDir)
    }

    suspend fun fsUploadStream(
        contentResolver: ContentResolver,
        uri: Uri,
        remotePath: String,
        contentLength: Long,
        mimeType: String = "application/octet-stream",
        asTask: Boolean = true,
        overwrite: Boolean = true,
        onProgress: (bytesSent: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        val encodedPath = URLEncoder.encode(remotePath, "UTF-8").replace("+", "%20")
        val body = object : RequestBody() {
            override fun contentType() = mimeType.toMediaTypeOrNull()
            override fun contentLength() = contentLength
            override fun writeTo(sink: BufferedSink) {
                contentResolver.openInputStream(uri)?.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var uploaded = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        sink.write(buffer, 0, read)
                        uploaded += read
                        onProgress(uploaded, contentLength)
                    }
                } ?: throw IOException("Unable to read selected file")
            }
        }
        val req = Request.Builder()
            .url("$baseUrl/api/fs/put")
            .header("Authorization", token)
            .header("File-Path", encodedPath)
            .header("As-Task", asTask.toString())
            .header("Overwrite", overwrite.toString())
            .apply {
                if (contentLength >= 0) header("X-File-Size", contentLength.toString())
            }
            .put(body)
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string() ?: ""
            val parsed = runCatching { json.decodeFromString(ApiResponse.serializer(JsonElement.serializer()), raw) }.getOrNull()
            if (!resp.isSuccessful || (parsed != null && parsed.code != 200)) {
                throw OpenListApiException(parsed?.code ?: resp.code, parsed?.message ?: "Upload failed (HTTP ${resp.code})")
            }
        }
        cacheManager.invalidateDirectory(serverId, remotePath.substringBeforeLast('/', "/"))
    }

    suspend fun fsAddOfflineDownload(urls: List<String>, path: String, tool: String, deletePolicy: String = "delete_on_upload_succeed") {
        val body = buildJsonObject {
            put("urls", buildJsonArray { urls.forEach { add(JsonPrimitive(it)) } })
            put("path", path.ifBlank { "/" })
            put("tool", tool)
            put("delete_policy", deletePolicy)
        }.toString()
        executeVoid("POST", "/api/fs/add_offline_download", body)
    }

    suspend fun fsArchiveMeta(path: String, password: String = "", archivePass: String = ""): ArchiveMetaData {
        val body = buildJsonObject {
            put("path", path)
            put("password", password)
            put("archive_pass", archivePass)
            put("refresh", false)
        }.toString()
        return executeJson("POST", "/api/fs/archive/meta", body, ArchiveMetaData.serializer())
    }

    suspend fun fsArchiveDecompress(
        srcDir: String,
        dstDir: String,
        names: List<String>,
        archivePass: String = "",
        putIntoNewDir: Boolean = true,
        overwrite: Boolean = false,
    ) {
        val body = buildJsonObject {
            put("src_dir", srcDir)
            put("dst_dir", dstDir)
            put("name", buildJsonArray { names.forEach { add(JsonPrimitive(it)) } })
            put("archive_pass", archivePass)
            put("put_into_new_dir", putIntoNewDir)
            put("overwrite", overwrite)
        }.toString()
        executeVoid("POST", "/api/fs/archive/decompress", body)
    }

    suspend fun fsTranscodePlay(path: String): TranscodePlayData {
        val body = buildJsonObject { put("path", path) }.toString()
        return executeJson("POST", "/api/fs/transcode/play", body, TranscodePlayData.serializer())
    }

    suspend fun fetchTextContent(url: String, maxBytes: Int = 2 * 1024 * 1024): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).apply {
            if (token.isNotBlank()) header("Authorization", token)
        }.get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            String(bytes.copyOf(bytes.size.coerceAtMost(maxBytes)), Charsets.UTF_8)
        }
    }

    suspend fun downloadFileBytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).apply {
            if (token.isNotBlank()) header("Authorization", token)
        }.get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            resp.body?.bytes() ?: ByteArray(0)
        }
    }

    // ==================== MEDIA LIBRARY ====================

    suspend fun listMedia(
        mediaType: String,
        page: Int = 1,
        pageSize: Int = 40,
        keyword: String = "",
        orderBy: String = "name",
        orderDir: String = "asc",
    ): PageData<MediaItem> {
        val q = buildString {
            append("?media_type=${URLEncoder.encode(mediaType, "UTF-8")}")
            append("&page=$page&page_size=$pageSize")
            append("&order_by=$orderBy&order_dir=$orderDir")
            if (keyword.isNotBlank()) append("&keyword=${URLEncoder.encode(keyword, "UTF-8")}")
        }
        return executeJson("GET", "/api/fs/media/list$q", null, PageData.serializer(MediaItem.serializer()))
    }

    suspend fun listMediaResume(mediaType: String = "", limit: Int = 20): List<MediaItem> {
        val q = if (mediaType.isNotBlank()) "?media_type=$mediaType&limit=$limit" else "?limit=$limit"
        return runCatching {
            executeJson("GET", "/api/fs/media/resume$q", null, ListSerializer(MediaItem.serializer()))
        }.getOrDefault(emptyList())
    }

    suspend fun listMediaFavorites(mediaType: String = "", page: Int = 1, pageSize: Int = 40): PageData<MediaItem> {
        val q = buildString {
            append("?page=$page&page_size=$pageSize")
            if (mediaType.isNotBlank()) append("&media_type=$mediaType")
        }
        return executeJson("GET", "/api/fs/media/favorites$q", null, PageData.serializer(MediaItem.serializer()))
    }

    suspend fun listMediaAlbums(page: Int = 1, pageSize: Int = 40, keyword: String = ""): PageData<MediaAlbum> {
        val q = "?page=$page&page_size=$pageSize" + if (keyword.isNotBlank()) "&keyword=${URLEncoder.encode(keyword, "UTF-8")}" else ""
        return executeJson("GET", "/api/fs/media/albums$q", null, PageData.serializer(MediaAlbum.serializer()))
    }

    suspend fun listMediaArtists(page: Int = 1, pageSize: Int = 40, keyword: String = ""): PageData<MediaArtist> {
        val q = "?page=$page&page_size=$pageSize" + if (keyword.isNotBlank()) "&keyword=${URLEncoder.encode(keyword, "UTF-8")}" else ""
        return executeJson("GET", "/api/fs/media/artists$q", null, PageData.serializer(MediaArtist.serializer()))
    }

    suspend fun getMediaExif(itemId: Long): MediaExif =
        executeJson("GET", "/api/fs/media/exif?id=$itemId", null, MediaExif.serializer())

    suspend fun getMediaStreamUrl(path: String): MediaStreamUrlData =
        executeJson("GET", "/api/fs/media/stream_url?path=${URLEncoder.encode(path, "UTF-8")}", null, MediaStreamUrlData.serializer())

    suspend fun saveMediaProgress(itemId: Long, positionSec: Double, durationSec: Double, played: Boolean = false) {
        val body = buildJsonObject {
            put("item_id", itemId)
            put("position", positionSec)
            put("duration", durationSec)
            put("played", played)
        }.toString()
        runCatching { executeVoid("POST", "/api/fs/media/progress", body) }
    }

    suspend fun setMediaFavorite(itemId: Long, favorite: Boolean) {
        val body = buildJsonObject {
            put("item_id", itemId)
            put("favorite", favorite)
        }.toString()
        executeVoid("POST", "/api/fs/media/favorite", body)
    }

    // ==================== TASKS ====================

    suspend fun listTasks(queue: TaskQueueType, done: Boolean): List<TaskInfo> {
        val suffix = if (done) "done" else "undone"
        return runCatching {
            executeJson("GET", "/api/task/${queue.route}/$suffix", null, ListSerializer(TaskInfo.serializer()))
        }.getOrDefault(emptyList())
    }

    suspend fun cancelTask(queue: TaskQueueType, tid: String) {
        executeVoid("POST", "/api/task/${queue.route}/cancel?tid=${URLEncoder.encode(tid, "UTF-8")}", "{}")
    }

    suspend fun deleteTask(queue: TaskQueueType, tid: String) {
        executeVoid("POST", "/api/task/${queue.route}/delete?tid=${URLEncoder.encode(tid, "UTF-8")}", "{}")
    }

    suspend fun retryTask(queue: TaskQueueType, tid: String) {
        if (!queue.allowRetry) return
        executeVoid("POST", "/api/task/${queue.route}/retry?tid=${URLEncoder.encode(tid, "UTF-8")}", "{}")
    }

    suspend fun clearDoneTasks(queue: TaskQueueType) {
        executeVoid("POST", "/api/task/${queue.route}/clear_done", "{}")
    }

    suspend fun clearSucceededTasks(queue: TaskQueueType) {
        executeVoid("POST", "/api/task/${queue.route}/clear_succeeded", "{}")
    }

    suspend fun retryFailedTasks(queue: TaskQueueType) {
        if (!queue.allowRetry) return
        executeVoid("POST", "/api/task/${queue.route}/retry_failed", "{}")
    }

    // ==================== SHARING ====================

    suspend fun listShares(page: Int = 1, perPage: Int = 50): PageData<ShareItem> =
        executeJson("GET", "/api/share/list?page=$page&per_page=$perPage", null, PageData.serializer(ShareItem.serializer()))

    suspend fun createShare(
        files: List<String>,
        pwd: String = "",
        expires: String? = null,
        maxAccessed: Int = 0,
        remark: String = "",
        customId: String = "",
    ): ShareItem {
        val body = buildJsonObject {
            put("files", buildJsonArray { files.forEach { add(JsonPrimitive(it)) } })
            if (pwd.isNotBlank()) put("pwd", pwd)
            if (!expires.isNullOrBlank()) put("expires", expires)
            if (maxAccessed > 0) put("max_accessed", maxAccessed)
            if (remark.isNotBlank()) put("remark", remark)
            if (customId.isNotBlank()) put("id", customId)
        }.toString()
        return executeJson("POST", "/api/share/create", body, ShareItem.serializer())
    }

    suspend fun setShareEnabled(id: String, enabled: Boolean) {
        val action = if (enabled) "enable" else "disable"
        executeVoid("POST", "/api/share/$action?id=${URLEncoder.encode(id, "UTF-8")}", "{}")
    }

    suspend fun deleteShare(id: String) {
        executeVoid("POST", "/api/share/delete?id=${URLEncoder.encode(id, "UTF-8")}", "{}")
    }

    // ==================== ADMIN: STORAGES & DRIVERS ====================

    suspend fun adminListStorages(page: Int = 1, perPage: Int = 100): PageData<StorageItem> =
        executeJson("GET", "/api/admin/storage/list?page=$page&per_page=$perPage", null, PageData.serializer(StorageItem.serializer()))

    suspend fun adminGetStorage(id: Long): StorageItem =
        executeJson("GET", "/api/admin/storage/get?id=$id", null, StorageItem.serializer())

    suspend fun adminCreateStorage(storage: StorageItem) {
        executeVoid("POST", "/api/admin/storage/create", json.encodeToString(storage))
        cacheManager.invalidateServerApiCache(serverId)
    }

    suspend fun adminUpdateStorage(storage: StorageItem) {
        executeVoid("POST", "/api/admin/storage/update", json.encodeToString(storage))
        cacheManager.invalidateServerApiCache(serverId)
    }

    suspend fun adminDeleteStorage(id: Long) {
        executeVoid("POST", "/api/admin/storage/delete?id=$id", "{}")
        cacheManager.invalidateServerApiCache(serverId)
    }

    suspend fun adminSetStorageEnabled(id: Long, enabled: Boolean) {
        val action = if (enabled) "enable" else "disable"
        executeVoid("POST", "/api/admin/storage/$action?id=$id", "{}")
        cacheManager.invalidateServerApiCache(serverId)
    }

    suspend fun adminLoadAllStorages() {
        executeVoid("POST", "/api/admin/storage/load_all", "{}")
        cacheManager.invalidateServerApiCache(serverId)
    }

    suspend fun adminListDriverNames(): List<String> =
        cachedQuery(
            cacheKey = "$serverId::driver_names",
            endpoint = "/api/admin/driver/names",
            serializer = ListSerializer(String.serializer()),
            ttlOverrideMs = 60 * 60_000L,
        ) {
            executeJson("GET", "/api/admin/driver/names", null, ListSerializer(String.serializer()))
        }

    suspend fun adminGetDriverInfo(driverName: String): DriverInfo =
        cachedQuery(
            cacheKey = "$serverId::driver_info::$driverName",
            endpoint = "/api/admin/driver/info",
            serializer = DriverInfo.serializer(),
            ttlOverrideMs = 60 * 60_000L,
        ) {
            executeJson(
                "GET",
                "/api/admin/driver/info?driver=${URLEncoder.encode(driverName, "UTF-8")}",
                null,
                DriverInfo.serializer(),
            )
        }

    // ==================== ADMIN: USERS ====================

    suspend fun adminListUsers(page: Int = 1, perPage: Int = 100): PageData<User> =
        executeJson("GET", "/api/admin/user/list?page=$page&per_page=$perPage", null, PageData.serializer(User.serializer()))

    suspend fun adminCreateUser(user: User) {
        executeVoid("POST", "/api/admin/user/create", json.encodeToString(user))
    }

    suspend fun adminUpdateUser(user: User) {
        executeVoid("POST", "/api/admin/user/update", json.encodeToString(user))
    }

    suspend fun adminDeleteUser(id: Long) {
        executeVoid("POST", "/api/admin/user/delete?id=$id", "{}")
    }

    suspend fun adminCancelUser2FA(id: Long) {
        executeVoid("POST", "/api/admin/user/cancel_2fa?id=$id", "{}")
    }

    suspend fun adminDelUserCache(username: String) {
        executeVoid("POST", "/api/admin/user/del_cache?username=${URLEncoder.encode(username, "UTF-8")}", "{}")
    }

    // ==================== ADMIN: METAS ====================

    suspend fun adminListMetas(page: Int = 1, perPage: Int = 100): PageData<MetaItem> =
        executeJson("GET", "/api/admin/meta/list?page=$page&per_page=$perPage", null, PageData.serializer(MetaItem.serializer()))

    suspend fun adminCreateMeta(meta: MetaItem) {
        executeVoid("POST", "/api/admin/meta/create", json.encodeToString(meta))
    }

    suspend fun adminUpdateMeta(meta: MetaItem) {
        executeVoid("POST", "/api/admin/meta/update", json.encodeToString(meta))
    }

    suspend fun adminDeleteMeta(id: Long) {
        executeVoid("POST", "/api/admin/meta/delete?id=$id", "{}")
    }

    // ==================== ADMIN: SETTINGS ====================

    suspend fun adminListSettings(group: Int? = null): List<SettingItem> {
        val q = if (group != null) "?group=$group" else ""
        return executeJson("GET", "/api/admin/setting/list$q", null, ListSerializer(SettingItem.serializer()))
    }

    suspend fun adminSaveSettings(items: List<SettingItem>) {
        executeVoid("POST", "/api/admin/setting/save", json.encodeToString(items))
        cacheManager.invalidateServerApiCache(serverId)
    }

    suspend fun adminResetToken(): String =
        executeJson("POST", "/api/admin/setting/reset_token", "{}", String.serializer())

    suspend fun adminSetAria2(uri: String, secret: String): String {
        val body = buildJsonObject {
            put("uri", uri)
            put("secret", secret)
        }.toString()
        return executeJson("POST", "/api/admin/setting/set_aria2", body, String.serializer())
    }

    suspend fun adminSetQbittorrent(url: String, seedtime: String) {
        val body = buildJsonObject {
            put("url", url)
            put("seedtime", seedtime)
        }.toString()
        executeVoid("POST", "/api/admin/setting/set_qbit", body)
    }

    suspend fun adminSetTransmission(uri: String, seedtime: String) {
        val body = buildJsonObject {
            put("uri", uri)
            put("seedtime", seedtime)
        }.toString()
        executeVoid("POST", "/api/admin/setting/set_transmission", body)
    }

    // ==================== ADMIN: INDEX, SCAN, MEDIA, TRANSCODE ====================

    suspend fun adminIndexProgress(): IndexProgress =
        executeJson("GET", "/api/admin/index/progress", null, IndexProgress.serializer())

    suspend fun adminBuildIndex() = executeVoid("POST", "/api/admin/index/build", "{}")
    suspend fun adminUpdateIndex(paths: List<String> = listOf("/"), maxDepth: Int = -1) {
        val body = buildJsonObject {
            put("paths", buildJsonArray { paths.forEach { add(JsonPrimitive(it)) } })
            put("max_depth", maxDepth)
        }.toString()
        executeVoid("POST", "/api/admin/index/update", body)
    }
    suspend fun adminStopIndex() = executeVoid("POST", "/api/admin/index/stop", "{}")
    suspend fun adminClearIndex() = executeVoid("POST", "/api/admin/index/clear", "{}")

    suspend fun adminScanProgress(): ScanProgress =
        executeJson("GET", "/api/admin/scan/progress", null, ScanProgress.serializer())

    suspend fun adminStartScan(path: String = "/", limit: Double = 0.0) {
        val body = buildJsonObject {
            put("path", path)
            put("limit", limit)
        }.toString()
        executeVoid("POST", "/api/admin/scan/start", body)
    }
    suspend fun adminStopScan() = executeVoid("POST", "/api/admin/scan/stop", "{}")

    suspend fun adminListMediaConfigs(): List<MediaConfig> =
        runCatching {
            executeJson("GET", "/api/admin/media/config/list", null, ListSerializer(MediaConfig.serializer()))
        }.getOrDefault(emptyList())

    suspend fun adminSaveMediaConfig(mediaType: String, enabled: Boolean) {
        val body = buildJsonObject {
            put("media_type", mediaType)
            put("enabled", enabled)
        }.toString()
        executeVoid("POST", "/api/admin/media/config/save", body)
    }

    suspend fun adminListMediaScanPaths(mediaType: String = ""): List<MediaScanPath> {
        val q = if (mediaType.isNotBlank()) "?media_type=$mediaType" else ""
        return runCatching {
            executeJson("GET", "/api/admin/media/scan_paths$q", null, ListSerializer(MediaScanPath.serializer()))
        }.getOrDefault(emptyList())
    }

    suspend fun adminCreateMediaScanPath(mediaType: String, name: String, path: String, enableScrape: Boolean = true) {
        val body = buildJsonObject {
            put("media_type", mediaType)
            put("name", name)
            put("path", path)
            put("enable_scrape", enableScrape)
        }.toString()
        executeVoid("POST", "/api/admin/media/scan_paths/create", body)
    }

    suspend fun adminDeleteMediaScanPath(id: Long) {
        executeVoid("POST", "/api/admin/media/scan_paths/delete?id=$id", "{}")
    }

    suspend fun adminStartMediaScan(mediaType: String, scanPathId: Long = 0) {
        val body = buildJsonObject {
            put("media_type", mediaType)
            put("scan_path_id", scanPathId)
        }.toString()
        executeVoid("POST", "/api/admin/media/scan/start", body)
    }

    suspend fun adminMediaScanProgress(mediaType: String): MediaScanProgress =
        executeJson("GET", "/api/admin/media/scan/progress?media_type=$mediaType", null, MediaScanProgress.serializer())

    suspend fun adminStartMediaScrape(mediaType: String) {
        val body = buildJsonObject {
            put("media_type", mediaType)
            put("item_id", 0)
        }.toString()
        executeVoid("POST", "/api/admin/media/scrape/start", body)
    }

    suspend fun adminDeleteInvalidMedia(mediaType: String = "") {
        val q = if (mediaType.isNotBlank()) "?media_type=$mediaType" else ""
        executeVoid("POST", "/api/admin/media/delete_invalid$q", "{}")
    }

    suspend fun adminListTranscodeWorkers(): List<TranscodeWorker> =
        runCatching {
            executeJson("GET", "/api/admin/transcode/workers", null, ListSerializer(TranscodeWorker.serializer()))
        }.getOrDefault(emptyList())

    suspend fun adminListTranscodeJobs(): List<TranscodeJob> =
        runCatching {
            executeJson("GET", "/api/admin/transcode/jobs", null, ListSerializer(TranscodeJob.serializer()))
        }.getOrDefault(emptyList())

    suspend fun adminCancelTranscodeJob(jobId: String) {
        executeVoid("POST", "/api/admin/transcode/cancel", buildJsonObject { put("job_id", jobId) }.toString())
    }
}
