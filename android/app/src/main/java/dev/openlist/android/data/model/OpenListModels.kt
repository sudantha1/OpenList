package dev.openlist.android.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class ApiResponse<T>(
    val code: Int = 200,
    val message: String = "",
    val data: T? = null,
)

@Serializable
data class PageData<T>(
    val content: List<T>? = emptyList(),
    val total: Long = 0,
)

// ==================== AUTH & USER ====================

@Serializable
data class LoginRequest(
    val username: String,
    val password: String,
    @SerialName("otp_code") val otpCode: String = "",
)

@Serializable
data class LoginTokenData(
    val token: String = "",
)

@Serializable
data class InitStatusData(
    val initialized: Boolean = true,
)

@Serializable
data class InitSetupRequest(
    val username: String,
    val password: String,
    @SerialName("site_title") val siteTitle: String = "OpenList",
)

@Serializable
data class TwoFactorGenerateData(
    val qr: String = "",
    val secret: String = "",
)

@Serializable
data class User(
    val id: Long = 0,
    val username: String = "",
    val password: String = "",
    @SerialName("base_path") val basePath: String = "/",
    val role: Int = 0, // 0=GENERAL, 1=GUEST, 2=ADMIN
    val disabled: Boolean = false,
    val permission: Int = 0,
    @SerialName("sso_id") val ssoId: String = "",
    @SerialName("allow_ldap") val allowLdap: Boolean = true,
    val otp: Boolean = false,
) {
    val isAdmin: Boolean get() = role == 2
    val isGuest: Boolean get() = role == 1

    fun hasPerm(bit: Int): Boolean = isAdmin || (permission and (1 shl bit)) != 0

    val canSeeHides: Boolean get() = hasPerm(0)
    val canAccessWithoutPassword: Boolean get() = hasPerm(1)
    val canAddOfflineDownload: Boolean get() = hasPerm(2)
    val canWrite: Boolean get() = hasPerm(3)
    val canRename: Boolean get() = hasPerm(4)
    val canMove: Boolean get() = hasPerm(5)
    val canCopy: Boolean get() = hasPerm(6)
    val canRemove: Boolean get() = hasPerm(7)
    val canWebdavRead: Boolean get() = hasPerm(8)
    val canWebdavManage: Boolean get() = hasPerm(9)
    val canFtpRead: Boolean get() = hasPerm(10)
    val canFtpManage: Boolean get() = hasPerm(11)
    val canReadArchives: Boolean get() = hasPerm(12)
    val canDecompress: Boolean get() = hasPerm(13)
    val canShare: Boolean get() = hasPerm(14)
    val canCustomizeShareId: Boolean get() = hasPerm(15)

    companion object {
        val PERMISSION_LABELS = listOf(
            0 to "See hidden files",
            1 to "Access without password",
            2 to "Add offline downloads",
            3 to "Create folder & upload",
            4 to "Rename files",
            5 to "Move files",
            6 to "Copy files",
            7 to "Delete files",
            8 to "WebDAV read",
            9 to "WebDAV manage",
            10 to "FTP/SFTP read",
            11 to "FTP/SFTP manage",
            12 to "Read archives",
            13 to "Decompress archives",
            14 to "Create shares",
            15 to "Custom share ID",
        )
    }
}

@Serializable
data class SshPublicKey(
    val id: Long = 0,
    val title: String = "",
    val fingerprint: String = "",
    @SerialName("added_time") val addedTime: String = "",
    @SerialName("last_used_time") val lastUsedTime: String = "",
)

@Serializable
data class MediaAppKey(
    val id: Long = 0,
    val name: String = "",
    val prefix: String = "",
    val key: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("last_used_at") val lastUsedAt: String? = null,
)

// ==================== FILE SYSTEM ====================

object ObjType {
    const val UNKNOWN = 0
    const val FOLDER = 1
    const val VIDEO = 2
    const val AUDIO = 3
    const val TEXT = 4
    const val IMAGE = 5
}

@Serializable
data class MountDetails(
    @SerialName("total_space") val totalSpace: Long = 0,
    @SerialName("used_space") val usedSpace: Long = 0,
    @SerialName("free_space") val freeSpace: Long = 0,
)

@Serializable
data class FsItem(
    val name: String = "",
    val size: Long = 0,
    @SerialName("is_dir") val isDir: Boolean = false,
    val modified: String = "",
    val created: String = "",
    val sign: String = "",
    val thumb: String = "",
    val type: Int = 0,
    @SerialName("hashinfo") val hashInfoRaw: String = "",
    @SerialName("hash_info") val hashInfo: Map<String, String>? = null,
    @SerialName("mount_details") val mountDetails: MountDetails? = null,
) {
    val extension: String
        get() = name.substringAfterLast('.', "").lowercase()

    val isVideo: Boolean
        get() = !isDir && (type == ObjType.VIDEO || extension in VIDEO_EXTENSIONS)

    val isAudio: Boolean
        get() = !isDir && (type == ObjType.AUDIO || extension in AUDIO_EXTENSIONS)

    val isImage: Boolean
        get() = !isDir && (type == ObjType.IMAGE || extension in IMAGE_EXTENSIONS)

    val isText: Boolean
        get() = !isDir && (type == ObjType.TEXT || extension in TEXT_EXTENSIONS)

    val isArchive: Boolean
        get() = !isDir && extension in ARCHIVE_EXTENSIONS

    val isSubtitle: Boolean
        get() = !isDir && extension in SUBTITLE_EXTENSIONS

    companion object {
        val VIDEO_EXTENSIONS = setOf(
            "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "ts", "m2ts", "mts", "3gp", "rmvb", "vob", "mpg", "mpeg", "ogv", "m3u8",
        )
        val AUDIO_EXTENSIONS = setOf(
            "mp3", "flac", "wav", "aac", "ogg", "oga", "m4a", "opus", "wma", "alac", "aiff", "ape", "dsf", "dff",
        )
        val IMAGE_EXTENSIONS = setOf(
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif", "svg", "ico", "tif", "tiff",
        )
        val TEXT_EXTENSIONS = setOf(
            "txt", "md", "markdown", "json", "xml", "yaml", "yml", "toml", "ini", "conf", "log", "csv",
            "kt", "java", "go", "py", "js", "ts", "tsx", "jsx", "html", "css", "sh", "c", "cpp", "h", "rs", "sql", "srt", "ass", "vtt",
        )
        val ARCHIVE_EXTENSIONS = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "cbz", "cbr")
        val SUBTITLE_EXTENSIONS = setOf("srt", "ass", "ssa", "vtt", "ttml", "dfxp", "sub", "lrc")
    }
}

@Serializable
data class FsListData(
    val content: List<FsItem>? = emptyList(),
    val total: Long = 0,
    val readme: String = "",
    val header: String = "",
    val write: Boolean = false,
    val provider: String = "",
    @SerialName("direct_upload_tools") val directUploadTools: List<String>? = null,
)

@Serializable
data class FsGetData(
    val name: String = "",
    val size: Long = 0,
    @SerialName("is_dir") val isDir: Boolean = false,
    val modified: String = "",
    val created: String = "",
    val sign: String = "",
    val thumb: String = "",
    val type: Int = 0,
    @SerialName("raw_url") val rawUrl: String = "",
    val readme: String = "",
    val header: String = "",
    val provider: String = "",
    val related: List<FsItem>? = null,
    @SerialName("hash_info") val hashInfo: Map<String, String>? = null,
)

@Serializable
data class FsDirItem(
    val name: String = "",
    val modified: String = "",
)

@Serializable
data class FsSearchItem(
    val parent: String = "",
    val name: String = "",
    @SerialName("is_dir") val isDir: Boolean = false,
    val size: Long = 0,
    val type: Int = 0,
) {
    val fullPath: String
        get() = if (parent == "/" || parent.isEmpty()) "/$name" else "${parent.trimEnd('/')}/$name"
}

@Serializable
data class ArchiveMetaData(
    val comment: String = "",
    val encrypted: Boolean = false,
    val content: List<ArchiveNode>? = emptyList(),
    @SerialName("raw_url") val rawUrl: String = "",
    val sign: String = "",
)

@Serializable
data class ArchiveNode(
    val name: String = "",
    val size: Long = 0,
    @SerialName("is_dir") val isDir: Boolean = false,
    val modified: String = "",
    val type: Int = 0,
    val children: List<ArchiveNode>? = null,
)

@Serializable
data class TranscodePlayData(
    val transcode: Boolean = false,
    val reason: String = "",
    @SerialName("job_id") val jobId: String = "",
    @SerialName("master_url") val masterUrl: String = "",
    val profile: String = "",
)

@Serializable
data class DirectLinkData(
    val url: String = "",
    val header: Map<String, List<String>>? = null,
    @SerialName("content_length") val contentLength: Long = 0,
)

@Serializable
data class MultipartInitData(
    @SerialName("upload_id") val uploadId: String = "",
    val state: String = "",
    val path: String = "",
    val size: Long = 0,
    @SerialName("chunk_size") val chunkSize: Long = 0,
    @SerialName("total_chunks") val totalChunks: Int = 0,
    @SerialName("received_bytes") val receivedBytes: Long = 0,
    val resumed: Boolean = false,
)

// ==================== MEDIA LIBRARY ====================

@Serializable
data class MediaStatus(
    val enabled: Boolean = false,
    val types: List<String> = emptyList(),
    @SerialName("emby_enabled") val embyEnabled: Boolean = false,
    @SerialName("subsonic_enabled") val subsonicEnabled: Boolean = false,
    @SerialName("proxy_cover") val proxyCover: Boolean = false,
    val version: String = "",
)

@Serializable
data class MediaItem(
    val id: Long = 0,
    @SerialName("media_type") val mediaType: String = "",
    val name: String = "",
    @SerialName("scraped_name") val scrapedName: String = "",
    val path: String = "",
    val cover: String = "",
    val description: String = "",
    val plot: String = "",
    @SerialName("release_date") val releaseDate: String = "",
    val rating: Double = 0.0,
    val genre: String = "",
    val authors: String = "",
    @SerialName("album_name") val albumName: String = "",
    @SerialName("album_artist") val albumArtist: String = "",
    val duration: Double = 0.0,
    val size: Long = 0,
    @SerialName("track_number") val trackNumber: Int = 0,
    val season: Int = 0,
    val episode: Int = 0,
    @SerialName("video_type") val videoType: String = "",
    @SerialName("scan_path_id") val scanPathId: Long = 0,
    val hidden: Boolean = false,
) {
    val displayTitle: String get() = scrapedName.ifBlank { name }
}

@Serializable
data class MediaAlbum(
    @SerialName("album_name") val albumName: String = "",
    @SerialName("album_artist") val albumArtist: String = "",
    val cover: String = "",
    @SerialName("release_date") val releaseDate: String = "",
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("scan_path_id") val scanPathId: Long = 0,
)

@Serializable
data class MediaArtist(
    val artist: String = "",
    @SerialName("album_count") val albumCount: Int = 0,
    @SerialName("track_count") val trackCount: Int = 0,
    val cover: String = "",
)

@Serializable
data class MediaExif(
    val available: Boolean = false,
    val format: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val camera: String = "",
    val lens: String = "",
    val software: String = "",
    val exposure: String = "",
    val aperture: String = "",
    val iso: Int = 0,
    @SerialName("focal_length") val focalLength: String = "",
    @SerialName("taken_at") val takenAt: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
)

@Serializable
data class MediaStreamUrlData(
    val url: String = "",
    val path: String = "",
    val name: String = "",
    val proxied: Boolean = false,
)

@Serializable
data class MediaUserData(
    @SerialName("item_id") val itemId: Long = 0,
    @SerialName("episode_index") val episodeIndex: Int = 0,
    val position: Double = 0.0,
    val duration: Double = 0.0,
    val played: Boolean = false,
    val favorite: Boolean = false,
)

@Serializable
data class MediaConfig(
    val id: Long = 0,
    @SerialName("media_type") val mediaType: String = "",
    val enabled: Boolean = false,
    @SerialName("last_scan_at") val lastScanAt: String? = null,
    @SerialName("last_scrape_at") val lastScrapeAt: String? = null,
    @SerialName("scraper_config") val scraperConfig: String = "",
)

@Serializable
data class MediaScanPath(
    val id: Long = 0,
    @SerialName("media_type") val mediaType: String = "",
    val name: String = "",
    val path: String = "",
    @SerialName("path_merge") val pathMerge: Boolean = false,
    @SerialName("merge_depth") val mergeDepth: Int = 0,
    @SerialName("type_tag") val typeTag: String = "",
    @SerialName("content_tags") val contentTags: String = "",
    @SerialName("enable_scrape") val enableScrape: Boolean = true,
)

@Serializable
data class MediaScanProgress(
    @SerialName("media_type") val mediaType: String = "",
    val running: Boolean = false,
    val total: Int = 0,
    val done: Int = 0,
    val message: String = "",
    val error: String = "",
)

// ==================== TASKS ====================

enum class TaskQueueType(val route: String, val label: String, val allowRetry: Boolean = true) {
    UPLOAD("upload", "Upload"),
    COPY("copy", "Copy"),
    MOVE("move", "Move"),
    OFFLINE_DOWNLOAD("offline_download", "Offline Download"),
    OFFLINE_TRANSFER("offline_download_transfer", "Offline Transfer"),
    DECOMPRESS("decompress", "Decompress"),
    DECOMPRESS_UPLOAD("decompress_upload", "Decompress Upload"),
    SEED_GENERATE("seed_generate", "Seed Generate"),
    SEED_SAVE("seed_save", "Seed Save", allowRetry = false),
}

@Serializable
data class TaskInfo(
    val id: String = "",
    val name: String = "",
    val creator: String = "",
    @SerialName("creator_role") val creatorRole: Int = 0,
    val state: Int = 0,
    val status: String = "",
    val progress: Double = 0.0,
    @SerialName("start_time") val startTime: String? = null,
    @SerialName("end_time") val endTime: String? = null,
    @SerialName("total_bytes") val totalBytes: Long = 0,
    val error: String = "",
) {
    val stateLabel: String
        get() = when (state) {
            0 -> "Pending"
            1 -> "Running"
            2 -> "Succeeded"
            3 -> "Canceling"
            4 -> "Canceled"
            5 -> "Errored"
            6 -> "Failing"
            7 -> "Failed"
            8 -> "Waiting Retry"
            9 -> "Before Retry"
            else -> "Unknown"
        }
}

// ==================== SHARING ====================

@Serializable
data class ShareItem(
    val id: String = "",
    val files: List<String> = emptyList(),
    val expires: String? = null,
    val pwd: String = "",
    val accessed: Int = 0,
    @SerialName("max_accessed") val maxAccessed: Int = 0,
    val disabled: Boolean = false,
    val remark: String = "",
    val readme: String = "",
    val header: String = "",
    @SerialName("order_by") val orderBy: String = "",
    @SerialName("order_direction") val orderDirection: String = "",
    @SerialName("extract_folder") val extractFolder: String = "",
    val creator: String = "",
    @SerialName("creator_role") val creatorRole: Int = 0,
)

// ==================== ADMIN: STORAGES, DRIVERS, METAS, SETTINGS, INDEX, TRANSCODE ====================

@Serializable
data class StorageItem(
    val id: Long = 0,
    @SerialName("mount_path") val mountPath: String = "",
    val order: Int = 0,
    val driver: String = "",
    @SerialName("cache_expiration") val cacheExpiration: Int = 30,
    @SerialName("custom_cache_policies") val customCachePolicies: String = "",
    val status: String = "",
    val addition: String = "{}",
    val remark: String = "",
    val modified: String = "",
    val disabled: Boolean = false,
    @SerialName("disable_index") val disableIndex: Boolean = false,
    @SerialName("enable_sign") val enableSign: Boolean = false,
    @SerialName("order_by") val orderBy: String = "",
    @SerialName("order_direction") val orderDirection: String = "",
    @SerialName("extract_folder") val extractFolder: String = "",
    @SerialName("web_proxy") val webProxy: Boolean = false,
    @SerialName("webdav_policy") val webdavPolicy: String = "302_redirect",
    @SerialName("proxy_range") val proxyRange: Boolean = false,
    @SerialName("down_proxy_url") val downProxyUrl: String = "",
    @SerialName("disable_proxy_sign") val disableProxySign: Boolean = false,
    @SerialName("mount_details") val mountDetails: MountDetails? = null,
)

@Serializable
data class DriverField(
    val name: String = "",
    val type: String = "string", // string, number, bool, select, text
    val default: String = "",
    val options: String = "",
    val required: Boolean = false,
    val help: String = "",
)

@Serializable
data class DriverConfig(
    val name: String = "",
    @SerialName("local_sort") val localSort: Boolean = false,
    @SerialName("only_local") val onlyLocal: Boolean = false,
    @SerialName("only_proxy") val onlyProxy: Boolean = false,
    @SerialName("no_cache") val noCache: Boolean = false,
    @SerialName("no_upload") val noUpload: Boolean = false,
    @SerialName("default_root") val defaultRoot: String = "",
    val alert: String = "",
)

@Serializable
data class DriverInfo(
    val common: List<DriverField> = emptyList(),
    val additional: List<DriverField> = emptyList(),
    val config: DriverConfig = DriverConfig(),
)

@Serializable
data class MetaItem(
    val id: Long = 0,
    val path: String = "",
    @SerialName("read_users") val readUsers: List<Long>? = null,
    @SerialName("read_users_sub") val readUsersSub: Boolean = false,
    @SerialName("write_users") val writeUsers: List<Long>? = null,
    @SerialName("write_users_sub") val writeUsersSub: Boolean = false,
    val password: String = "",
    @SerialName("p_sub") val pSub: Boolean = false,
    val write: Boolean = false,
    @SerialName("w_sub") val wSub: Boolean = false,
    val hide: String = "",
    @SerialName("h_sub") val hSub: Boolean = false,
    val readme: String = "",
    @SerialName("r_sub") val rSub: Boolean = false,
    val header: String = "",
    @SerialName("header_sub") val headerSub: Boolean = false,
)

@Serializable
data class SettingItem(
    val key: String = "",
    val value: String = "",
    val help: String = "",
    val type: String = "string",
    val options: String = "",
    val group: Int = 0,
    val flag: Int = 0,
    val index: Int = 0,
) {
    val isReadOnly: Boolean get() = flag == 2
    val isDeprecated: Boolean get() = flag == 3
}

enum class SettingGroup(val id: Int, val title: String) {
    SITE(1, "Site"),
    STYLE(2, "Style"),
    PREVIEW(3, "Preview"),
    GLOBAL(4, "Global"),
    OFFLINE_DOWNLOAD(5, "Offline Download"),
    INDEX(6, "Search Index"),
    SSO(7, "SSO"),
    LDAP(8, "LDAP"),
    S3(9, "S3"),
    FTP(10, "FTP / SFTP"),
    TRAFFIC(11, "Traffic"),
    MEDIA(12, "Media"),
    TRANSCODE(13, "Transcode"),
    SINGLE(0, "Other"),
}

@Serializable
data class IndexProgress(
    @SerialName("obj_count") val objCount: Long = 0,
    @SerialName("is_done") val isDone: Boolean = true,
    @SerialName("last_done_time") val lastDoneTime: String? = null,
    val error: String = "",
)

@Serializable
data class ScanProgress(
    @SerialName("obj_count") val objCount: Long = 0,
    @SerialName("is_done") val isDone: Boolean = true,
)

@Serializable
data class TranscodeWorker(
    val id: String = "",
    val name: String = "",
    val version: String = "",
    val capacity: Int = 0,
    val hwaccel: String = "",
    val load: Int = 0,
    val running: Int = 0,
    @SerialName("free_slots") val freeSlots: Int = 0,
    val local: Boolean = false,
    @SerialName("last_seen") val lastSeen: String = "",
)

@Serializable
data class TranscodeJob(
    val id: String = "",
    val path: String = "",
    val status: String = "",
    @SerialName("worker_id") val workerId: String = "",
    @SerialName("created_at") val createdAt: String = "",
    val error: String = "",
)

@Serializable
data class ServerProfile(
    val id: String = "",
    val name: String = "",
    val baseUrl: String = "",
    val username: String = "",
    val token: String = "",
    val isGuest: Boolean = false,
    val lastUsedAt: Long = 0L,
)

@Serializable
data class GenericJsonResult(
    val raw: JsonElement? = null,
)
