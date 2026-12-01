package com.openlist.android.data.repository

import android.content.Context
import com.openlist.android.data.local.db.CachedFileEntity
import com.openlist.android.data.local.db.DirectoryCacheDao
import com.openlist.android.data.local.db.DirectoryMetaEntity
import com.openlist.android.data.local.session.FolderPasswordStore
import com.openlist.android.data.remote.OpenListApiService
import com.openlist.android.data.remote.dto.AddOfflineDownloadRequest
import com.openlist.android.data.remote.dto.FsDirsRequest
import com.openlist.android.data.remote.dto.FsGetRequest
import com.openlist.android.data.remote.dto.FsListRequest
import com.openlist.android.data.remote.dto.FsMkdirRequest
import com.openlist.android.data.remote.dto.FsMoveCopyRequest
import com.openlist.android.data.remote.dto.FsObjDto
import com.openlist.android.data.remote.dto.FsRemoveRequest
import com.openlist.android.data.remote.dto.FsRenameRequest
import com.openlist.android.data.remote.dto.FsSearchRequest
import com.openlist.android.data.remote.dto.OfflineTaskDto
import com.openlist.android.data.remote.interceptor.ActiveSessionHolder
import com.openlist.android.domain.model.DirectoryListing
import com.openlist.android.domain.model.FileDetail
import com.openlist.android.domain.model.FileItem
import com.openlist.android.domain.model.OfflineTask
import com.openlist.android.domain.model.OpenListException
import com.openlist.android.domain.model.SearchScope
import com.openlist.android.domain.model.ServerProfile
import com.openlist.android.domain.model.ServerStorageUsage
import com.openlist.android.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

data class TextPreviewContent(
    val content: String,
    val isTruncated: Boolean,
    val totalBytes: Long
)

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)

class FileRepository(
    private val context: Context,
    private val apiService: OpenListApiService,
    private val downloadHttpClient: OkHttpClient,
    private val sessionHolder: ActiveSessionHolder,
    private val directoryCacheDao: DirectoryCacheDao,
    private val folderPasswordStore: FolderPasswordStore
) {

    private fun requireActiveServer(): ServerProfile {
        return sessionHolder.activeProfile ?: throw OpenListException.NoActiveServer()
    }

    fun getSessionPassword(path: String): String {
        val server = sessionHolder.activeProfile ?: return ""
        return folderPasswordStore.getPassword(server.id, path)
    }

    fun saveSessionPassword(path: String, password: String) {
        val server = sessionHolder.activeProfile ?: return
        folderPasswordStore.putPassword(server.id, path, password)
    }

    suspend fun getCachedDirectory(path: String): DirectoryListing? = withContext(Dispatchers.IO) {
        val server = sessionHolder.activeProfile ?: return@withContext null
        val normPath = FileUtils.normalizePath(path)
        val meta = directoryCacheDao.getDirectoryMeta(server.id, normPath) ?: return@withContext null
        val cachedEntities = directoryCacheDao.getCachedFiles(server.id, normPath)
        val items = withContext(Dispatchers.Default) {
            cachedEntities.map { it.toDomain(server.normalizedServerUrl) }
        }
        DirectoryListing(
            path = normPath,
            items = items,
            total = meta.total,
            readme = meta.readme,
            header = meta.header,
            canWrite = meta.canWrite,
            provider = meta.provider,
            page = ((items.size - 1).coerceAtLeast(0) / DEFAULT_PER_PAGE) + 1,
            perPage = DEFAULT_PER_PAGE,
            fromCache = true
        )
    }

    suspend fun listDirectory(
        path: String,
        page: Int = 1,
        perPage: Int = DEFAULT_PER_PAGE,
        refresh: Boolean = false,
        explicitPassword: String? = null
    ): Result<DirectoryListing> = withContext(Dispatchers.IO) {
        runCatching {
            val server = requireActiveServer()
            val normPath = FileUtils.normalizePath(path)
            val password = explicitPassword ?: folderPasswordStore.getPassword(server.id, normPath)

            val response = try {
                apiService.listFiles(
                    FsListRequest(
                        path = normPath,
                        password = password,
                        page = page,
                        perPage = perPage,
                        refresh = refresh
                    )
                )
            } catch (e: Exception) {
                throw OpenListException.NetworkFailure(
                    e.message ?: "Network error while loading directory",
                    e
                )
            }

            checkApiCode(response.code, response.message, normPath)
            val data = response.data ?: throw OpenListException.ApiFailure(500, "Empty directory response")

            if (!explicitPassword.isNullOrEmpty()) {
                folderPasswordStore.putPassword(server.id, normPath, explicitPassword)
            }

            val mappedItems = withContext(Dispatchers.Default) {
                data.content.orEmpty().map { dto ->
                    dto.toDomain(
                        serverId = server.id,
                        parentPath = normPath,
                        serverUrl = server.normalizedServerUrl
                    )
                }
            }

            val now = System.currentTimeMillis()
            val metaEntity = DirectoryMetaEntity(
                serverId = server.id,
                path = normPath,
                total = data.total,
                readme = data.readme,
                header = data.header,
                canWrite = data.write,
                provider = data.provider,
                cachedAt = now
            )
            val startIndex = (page - 1) * perPage
            val fileEntities = mappedItems.mapIndexed { idx, item ->
                item.toEntity(serverId = server.id, orderIndex = startIndex + idx, cachedAt = now)
            }

            if (page == 1) {
                directoryCacheDao.replaceDirectoryPage1(metaEntity, fileEntities)
            } else {
                directoryCacheDao.appendDirectoryPage(metaEntity, fileEntities)
            }

            DirectoryListing(
                path = normPath,
                items = mappedItems,
                total = data.total,
                readme = data.readme,
                header = data.header,
                canWrite = data.write,
                provider = data.provider,
                page = page,
                perPage = perPage,
                fromCache = false
            )
        }
    }

    suspend fun getFileDetail(
        path: String,
        explicitPassword: String? = null
    ): Result<FileDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val server = requireActiveServer()
            val normPath = FileUtils.normalizePath(path)
            val password = explicitPassword ?: folderPasswordStore.getPassword(server.id, normPath)

            val response = try {
                apiService.getFile(
                    FsGetRequest(
                        path = normPath,
                        password = password
                    )
                )
            } catch (e: Exception) {
                throw OpenListException.NetworkFailure(
                    e.message ?: "Network error while fetching file details",
                    e
                )
            }

            checkApiCode(response.code, response.message, normPath)
            val data = response.data ?: throw OpenListException.ApiFailure(500, "Missing file metadata")

            val parentPath = FileUtils.parentPathOf(normPath)
            val itemName = data.name.ifBlank { normPath.substringAfterLast('/') }
            val (item, directUrl, resolvedRawUrl, relatedItems) = withContext(Dispatchers.Default) {
                val resolvedThumb = FileUtils.resolveItemThumbnailUrl(
                    serverUrl = server.normalizedServerUrl,
                    fullPath = normPath,
                    fileName = itemName,
                    isDir = data.isDir,
                    rawThumb = data.thumb,
                    sign = data.sign
                )
                val modifiedMs = FileUtils.parseIsoTimestampMs(data.modified)
                val builtItem = FileUtils.buildFileItem(
                    serverId = server.id,
                    name = itemName,
                    path = normPath,
                    parentPath = parentPath,
                    size = data.size,
                    isDir = data.isDir,
                    modifiedEpochMs = modifiedMs,
                    modifiedRaw = data.modified,
                    createdRaw = data.created,
                    sign = data.sign,
                    thumb = resolvedThumb,
                    rawType = data.type,
                    category = FileUtils.classifyFile(itemName, data.isDir, data.type),
                    hashInfo = data.hashinfo
                )
                val direct = FileUtils.buildDirectUrl(server.normalizedServerUrl, normPath, data.sign)
                val resolvedRaw = FileUtils.resolveUrl(server.normalizedServerUrl, data.rawUrl)
                    .ifBlank { if (!data.isDir) direct else "" }
                val related = data.related.orEmpty().map { rel ->
                    rel.toDomain(
                        serverId = server.id,
                        parentPath = parentPath,
                        serverUrl = server.normalizedServerUrl
                    )
                }
                Quadruple(builtItem, direct, resolvedRaw, related)
            }

            FileDetail(
                item = item,
                rawUrl = resolvedRawUrl,
                directUrl = directUrl,
                readme = data.readme,
                header = data.header,
                provider = data.provider,
                related = relatedItems
            )
        }
    }

    fun buildDirectLinkForItem(item: FileItem): String {
        val server = sessionHolder.activeProfile ?: return ""
        return FileUtils.buildDirectUrl(server.normalizedServerUrl, item.path, item.sign)
    }

    suspend fun listSubdirectories(path: String): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val server = requireActiveServer()
            val normPath = FileUtils.normalizePath(path)
            val password = folderPasswordStore.getPassword(server.id, normPath)

            val response = apiService.listDirectories(
                FsDirsRequest(path = normPath, password = password, forceRoot = false)
            )
            if (response.code == 200) {
                withContext(Dispatchers.Default) {
                    response.data.orEmpty().map { dirDto ->
                        val fullPath = FileUtils.joinPath(normPath, dirDto.name)
                        val modMs = FileUtils.parseIsoTimestampMs(dirDto.modified)
                        FileUtils.buildFileItem(
                            serverId = server.id,
                            name = dirDto.name,
                            path = fullPath,
                            parentPath = normPath,
                            size = 0L,
                            isDir = true,
                            modifiedEpochMs = modMs,
                            modifiedRaw = dirDto.modified,
                            category = com.openlist.android.domain.model.FileCategory.FOLDER,
                            rawType = 1
                        )
                    }.distinctBy { it.path }.sortedBy { it.name.lowercase() }
                }
            } else {
                val fallback = listDirectory(normPath, page = 1, perPage = 200).getOrThrow()
                withContext(Dispatchers.Default) {
                    fallback.items.filter { it.isDir }.distinctBy { it.path }.sortedBy { it.name.lowercase() }
                }
            }
        }
    }

    suspend fun searchFiles(
        parentPath: String,
        keywords: String,
        scope: SearchScope = SearchScope.ALL,
        page: Int = 1,
        perPage: Int = DEFAULT_PER_PAGE
    ): Result<Pair<List<FileItem>, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            val server = requireActiveServer()
            val normParent = FileUtils.normalizePath(parentPath)
            val password = folderPasswordStore.getPassword(server.id, normParent)

            val response = try {
                apiService.searchFiles(
                    FsSearchRequest(
                        parent = normParent,
                        keywords = keywords.trim(),
                        scope = scope.apiValue,
                        page = page,
                        perPage = perPage,
                        password = password
                    )
                )
            } catch (e: Exception) {
                throw OpenListException.NetworkFailure(
                    e.message ?: "Search failed due to network error",
                    e
                )
            }

            checkApiCode(response.code, response.message, normParent)
            val data = response.data
            val items = withContext(Dispatchers.Default) {
                data?.content.orEmpty().map { node ->
                    val nodeParent = FileUtils.normalizePath(node.parent)
                    val fullPath = FileUtils.joinPath(nodeParent, node.name)
                    FileUtils.buildFileItem(
                        serverId = server.id,
                        name = node.name,
                        path = fullPath,
                        parentPath = nodeParent,
                        size = node.size,
                        isDir = node.isDir,
                        modifiedEpochMs = 0L,
                        modifiedRaw = "",
                        thumb = FileUtils.resolveItemThumbnailUrl(
                            serverUrl = server.normalizedServerUrl,
                            fullPath = fullPath,
                            fileName = node.name,
                            isDir = node.isDir,
                            rawThumb = ""
                        ),
                        rawType = node.type,
                        category = FileUtils.classifyFile(node.name, node.isDir, node.type)
                    )
                }
            }
            items to (data?.total ?: items.size)
        }
    }

    suspend fun createFolder(parentPath: String, folderName: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            requireActiveServer()
            val cleanName = folderName.trim().trim('/')
            if (cleanName.isEmpty()) throw IllegalArgumentException("Folder name cannot be empty")
            val targetPath = FileUtils.joinPath(parentPath, cleanName)
            val resp = apiService.makeDirectory(FsMkdirRequest(path = targetPath))
            checkApiCode(resp.code, resp.message, parentPath)
        }
    }

    suspend fun renameItem(itemPath: String, newName: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            requireActiveServer()
            val cleanName = newName.trim()
            if (cleanName.isEmpty() || cleanName.contains('/')) {
                throw IllegalArgumentException("Invalid file or folder name")
            }
            val resp = apiService.renameFile(
                FsRenameRequest(path = FileUtils.normalizePath(itemPath), name = cleanName)
            )
            checkApiCode(resp.code, resp.message, itemPath)
        }
    }

    suspend fun moveItems(srcDir: String, dstDir: String, names: List<String>): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireActiveServer()
                if (names.isEmpty()) return@runCatching
                val resp = apiService.moveFiles(
                    FsMoveCopyRequest(
                        srcDir = FileUtils.normalizePath(srcDir),
                        dstDir = FileUtils.normalizePath(dstDir),
                        names = names
                    )
                )
                checkApiCode(resp.code, resp.message, srcDir)
            }
        }

    suspend fun copyItems(srcDir: String, dstDir: String, names: List<String>): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireActiveServer()
                if (names.isEmpty()) return@runCatching
                val resp = apiService.copyFiles(
                    FsMoveCopyRequest(
                        srcDir = FileUtils.normalizePath(srcDir),
                        dstDir = FileUtils.normalizePath(dstDir),
                        names = names
                    )
                )
                checkApiCode(resp.code, resp.message, srcDir)
            }
        }

    suspend fun deleteItems(dir: String, names: List<String>): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireActiveServer()
                if (names.isEmpty()) return@runCatching
                val resp = apiService.removeFiles(
                    FsRemoveRequest(
                        dir = FileUtils.normalizePath(dir),
                        names = names
                    )
                )
                checkApiCode(resp.code, resp.message, dir)
            }
        }

    suspend fun fetchTextPreview(
        filePath: String,
        maxBytes: Int = MAX_TEXT_PREVIEW_BYTES
    ): Result<TextPreviewContent> = withContext(Dispatchers.IO) {
        runCatching {
            val detail = getFileDetail(filePath).getOrThrow()
            if (detail.rawUrl.isBlank()) {
                throw OpenListException.ApiFailure(404, "No stream URL available for this file")
            }
            val request = Request.Builder()
                .url(detail.rawUrl)
                .header("Range", "bytes=0-$maxBytes")
                .get()
                .build()

            downloadHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw OpenListException.ApiFailure(
                        response.code,
                        "HTTP ${response.code} loading document"
                    )
                }
                val body = response.body ?: throw OpenListException.ApiFailure(500, "Empty file body")
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var readTotal = 0
                var truncated = false
                body.byteStream().use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        val allowed = (maxBytes - readTotal).coerceAtLeast(0)
                        if (allowed > 0) {
                            out.write(buf, 0, minOf(n, allowed))
                        }
                        readTotal += n
                        if (readTotal > maxBytes) {
                            truncated = true
                            break
                        }
                    }
                }
                val totalSize = detail.item.size.takeIf { it > 0L } ?: readTotal.toLong()
                TextPreviewContent(
                    content = out.toString(StandardCharsets.UTF_8.name()),
                    isTruncated = truncated || (detail.item.size > maxBytes),
                    totalBytes = totalSize
                )
            }
        }
    }

    /**
     * Uploads modified UTF-8 text/code bytes directly back to OpenList via PUT /api/fs/put.
     */
    suspend fun saveTextFile(
        filePath: String,
        content: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            requireActiveServer()
            val normPath = FileUtils.normalizePath(filePath)
            val encodedPath = FileUtils.encodeUrlPath(normPath)
            val utf8Bytes = content.toByteArray(StandardCharsets.UTF_8)
            val requestBody = utf8Bytes.toRequestBody("text/plain; charset=utf-8".toMediaType())

            val resp = try {
                apiService.uploadStream(
                    encodedFilePath = encodedPath,
                    asTask = "false",
                    overwrite = "true",
                    lastModifiedMs = System.currentTimeMillis().toString(),
                    fileSize = utf8Bytes.size.toString(),
                    body = requestBody
                )
            } catch (e: Exception) {
                throw OpenListException.NetworkFailure(
                    e.message ?: "Network error while saving file",
                    e
                )
            }
            checkApiCode(resp.code, resp.message, normPath)
        }
    }

    suspend fun downloadToTempCache(
        filePath: String,
        cacheSubDir: String,
        onProgress: (Float) -> Unit = {}
    ): Result<Pair<File, FileDetail>> = withContext(Dispatchers.IO) {
        runCatching {
            val server = requireActiveServer()
            val detail = getFileDetail(filePath).getOrThrow()
            if (detail.rawUrl.isBlank()) {
                throw OpenListException.ApiFailure(404, "No downloadable URL for file")
            }

            val targetDir = File(context.cacheDir, "previews/$cacheSubDir").apply { mkdirs() }
            val keyHash = "${server.id}_${detail.item.path}_${detail.item.modifiedEpochMs}".hashCode()
            val safeName = "${keyHash}_${detail.item.name.replace(Regex("[^A-Za-z0-9._-]"), "_")}"
            val targetFile = File(targetDir, safeName)

            if (targetFile.exists() && targetFile.length() > 0L &&
                (detail.item.size <= 0L || targetFile.length() == detail.item.size)
            ) {
                onProgress(1f)
                return@runCatching targetFile to detail
            }

            val request = Request.Builder().url(detail.rawUrl).get().build()
            downloadHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw OpenListException.ApiFailure(response.code, "HTTP ${response.code} downloading file")
                }
                val body = response.body ?: throw OpenListException.ApiFailure(500, "Empty response stream")
                val expectedBytes = body.contentLength().takeIf { it > 0L } ?: detail.item.size

                val tmpFile = File(targetDir, "$safeName.tmp")
                FileOutputStream(tmpFile).use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(32 * 1024)
                        var copied = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            copied += read
                            if (expectedBytes > 0L) {
                                onProgress((copied.toDouble() / expectedBytes.toDouble()).toFloat().coerceIn(0f, 1f))
                            }
                        }
                        output.flush()
                    }
                }
                if (targetFile.exists()) targetFile.delete()
                tmpFile.renameTo(targetFile)
                onProgress(1f)
                targetFile to detail
            }
        }
    }

    suspend fun getAvailableOfflineTools(path: String = "/"): List<String> = withContext(Dispatchers.IO) {
        val normPath = FileUtils.normalizePath(path)
        val serverTools = runCatching {
            val resp = apiService.getOfflineDownloadTools(normPath)
            if (resp.code == 200) resp.data.orEmpty().filter { it.isNotBlank() } else emptyList()
        }.getOrDefault(emptyList())

        serverTools.ifEmpty {
            listOf("aria2", "qBittorrent", "SimpleHttp", "Transmission", "PikPak", "115 Cloud")
        }
    }

    suspend fun addOfflineDownload(
        destinationPath: String,
        urls: List<String>,
        tool: String,
        deletePolicy: String
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            requireActiveServer()
            val cleanedUrls = urls.map { it.trim() }.filter { it.isNotEmpty() }
            if (cleanedUrls.isEmpty()) {
                throw IllegalArgumentException("Enter at least one HTTP, HTTPS, FTP, or Magnet URL")
            }
            val normPath = FileUtils.normalizePath(destinationPath)
            val resp = try {
                apiService.addOfflineDownload(
                    AddOfflineDownloadRequest(
                        urls = cleanedUrls,
                        path = normPath,
                        tool = tool.trim().ifEmpty { "aria2" },
                        deletePolicy = deletePolicy.ifBlank { "delete_on_upload_succeed" }
                    )
                )
            } catch (e: Exception) {
                throw OpenListException.NetworkFailure(
                    e.message ?: "Network error submitting offline download",
                    e
                )
            }
            checkApiCode(resp.code, resp.message, normPath)
            resp.data?.tasks?.size ?: cleanedUrls.size
        }
    }

    suspend fun getOfflineDownloadTasks(): Result<List<OfflineTask>> = withContext(Dispatchers.IO) {
        runCatching {
            requireActiveServer()
            val adminUndone = runCatching { apiService.getAdminOfflineUndone() }.getOrNull()
            val useAdminEndpoint = adminUndone?.code == 200

            val undoneDtos: List<OfflineTaskDto>
            val doneDtos: List<OfflineTaskDto>

            if (useAdminEndpoint) {
                undoneDtos = adminUndone?.data.orEmpty()
                doneDtos = runCatching { apiService.getAdminOfflineDone().data.orEmpty() }
                    .getOrDefault(emptyList())
            } else {
                val userUndone = apiService.getUserOfflineUndone()
                if (userUndone.code == 401) {
                    throw OpenListException.Unauthorized(userUndone.message.ifBlank { "Authentication required" })
                }
                if (userUndone.code == 403) {
                    throw OpenListException.Forbidden(
                        userUndone.message.ifBlank { "Admin or user permission required to view offline tasks" }
                    )
                }
                if (userUndone.code != 200) {
                    throw OpenListException.ApiFailure(
                        userUndone.code,
                        userUndone.message.ifBlank { "Unable to fetch offline tasks" }
                    )
                }
                undoneDtos = userUndone.data.orEmpty()
                doneDtos = runCatching { apiService.getUserOfflineDone().data.orEmpty() }
                    .getOrDefault(emptyList())
            }

            withContext(Dispatchers.Default) {
                buildList {
                    undoneDtos.forEach { add(it.toDomain(isDone = false)) }
                    doneDtos.forEach { add(it.toDomain(isDone = true)) }
                }
            }
        }
    }

    /**
     * Queries /api/me and /api/admin/storage/list to compute aggregate server storage usage.
     * Gracefully returns null if the user is non-admin or if storage drivers do not expose quota metrics.
     */
    suspend fun getServerStorageUsage(): ServerStorageUsage? = withContext(Dispatchers.IO) {
        runCatching {
            sessionHolder.activeProfile ?: return@withContext null
            val meResp = runCatching { apiService.getMe() }.getOrNull()
            // In OpenList v4, role == 2 is Admin; if non-admin, /api/admin/storage/list will be forbidden
            if (meResp != null && meResp.code == 200 && meResp.data != null && meResp.data.role != 2) {
                return@withContext null
            }

            val storageResp = apiService.getAdminStorages(page = 1, perPage = 100)
            if (storageResp.code != 200) return@withContext null

            val activeStorages = storageResp.data?.content.orEmpty()
                .filter { !it.disabled && (it.mountDetails?.totalSpace ?: 0L) > 0L }

            if (activeStorages.isEmpty()) return@withContext null

            val totalBytes = activeStorages.sumOf { it.mountDetails?.totalSpace ?: 0L }
            val usedBytes = activeStorages.sumOf { (it.mountDetails?.usedSpace ?: 0L).coerceAtLeast(0L) }
                .coerceAtMost(totalBytes)
            if (totalBytes <= 0L) return@withContext null

            val fraction = (usedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
            ServerStorageUsage(
                usedBytes = usedBytes,
                totalBytes = totalBytes,
                mountCount = activeStorages.size,
                formattedSummary = "${FileUtils.formatBytes(usedBytes)} / ${FileUtils.formatBytes(totalBytes)}",
                usedFraction = fraction
            )
        }.getOrNull()
    }

    private fun checkApiCode(code: Int, message: String, path: String) {
        when (code) {
            200 -> return
            401 -> throw OpenListException.Unauthorized(
                message.ifBlank { "Authentication required or session expired" }
            )
            403 -> {
                if (message.contains("password", ignoreCase = true)) {
                    throw OpenListException.FolderPasswordRequired(
                        path = path,
                        message = message.ifBlank { "Password required to open this directory" }
                    )
                }
                throw OpenListException.Forbidden(message.ifBlank { "Permission denied" })
            }
            else -> throw OpenListException.ApiFailure(
                code,
                message.ifBlank { "Request failed (code $code)" }
            )
        }
    }

    private fun FsObjDto.toDomain(
        serverId: String,
        parentPath: String,
        serverUrl: String
    ): FileItem {
        val fullPath = FileUtils.joinPath(parentPath, name)
        return FileUtils.buildFileItem(
            serverId = serverId,
            name = name,
            path = fullPath,
            parentPath = parentPath,
            size = size,
            isDir = isDir,
            modifiedEpochMs = FileUtils.parseIsoTimestampMs(modified),
            modifiedRaw = modified,
            createdRaw = created,
            sign = sign,
            thumb = FileUtils.resolveItemThumbnailUrl(
                serverUrl = serverUrl,
                fullPath = fullPath,
                fileName = name,
                isDir = isDir,
                rawThumb = thumb,
                sign = sign
            ),
            rawType = type,
            category = FileUtils.classifyFile(name, isDir, type),
            hashInfo = hashinfo
        )
    }

    private fun FileItem.toEntity(serverId: String, orderIndex: Int, cachedAt: Long): CachedFileEntity =
        CachedFileEntity(
            serverId = serverId,
            path = path,
            parentPath = parentPath,
            name = name,
            size = size,
            isDir = isDir,
            modifiedEpochMs = modifiedEpochMs,
            modifiedRaw = modifiedRaw,
            createdRaw = createdRaw,
            sign = sign,
            thumb = thumb,
            rawType = rawType,
            hashInfo = hashInfo,
            orderIndex = orderIndex,
            cachedAt = cachedAt
        )

    private fun CachedFileEntity.toDomain(serverUrl: String): FileItem =
        FileUtils.buildFileItem(
            serverId = serverId,
            name = name,
            path = path,
            parentPath = parentPath,
            size = size,
            isDir = isDir,
            modifiedEpochMs = modifiedEpochMs,
            modifiedRaw = modifiedRaw,
            createdRaw = createdRaw,
            sign = sign,
            thumb = FileUtils.resolveItemThumbnailUrl(
                serverUrl = serverUrl,
                fullPath = path,
                fileName = name,
                isDir = isDir,
                rawThumb = thumb,
                sign = sign
            ),
            rawType = rawType,
            category = FileUtils.classifyFile(name, isDir, rawType),
            hashInfo = hashInfo
        )

    private fun OfflineTaskDto.toDomain(isDone: Boolean): OfflineTask {
        val clampedProgress = progress.coerceIn(0.0, 100.0)
        return OfflineTask(
            id = id,
            name = name,
            creator = creator,
            state = state,
            statusText = status,
            progress = clampedProgress,
            totalBytes = totalBytes,
            error = error,
            isDone = isDone,
            formattedTotalBytes = if (totalBytes > 0L) FileUtils.formatBytes(totalBytes) else "",
            formattedStatusText = status.ifBlank { String.format(Locale.US, "%.1f%%", clampedProgress) }
        )
    }

    companion object {
        const val DEFAULT_PER_PAGE = 50
        const val MAX_TEXT_PREVIEW_BYTES = 512 * 1024
        const val MAX_TEXT_EDIT_BYTES = 4 * 1024 * 1024
    }
}
