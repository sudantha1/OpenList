package com.openlist.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class ApiResponse<T>(
    val code: Int = 500,
    val message: String = "",
    val data: T? = null
)

@Serializable
data class LoginRequest(
    val username: String,
    val password: String,
    @SerialName("otp_code")
    val otpCode: String = ""
)

@Serializable
data class LoginData(
    val token: String = ""
)

@Serializable
data class MeData(
    val id: Long = 0L,
    val username: String = "",
    @SerialName("base_path")
    val basePath: String = "/",
    val role: Int = 0,
    val disabled: Boolean = false,
    val permission: Int = 0,
    val otp: Boolean = false,
    @SerialName("sso_id")
    val ssoId: String = ""
)

@Serializable
data class FsListRequest(
    val path: String,
    val password: String = "",
    val page: Int = 1,
    @SerialName("per_page")
    val perPage: Int = 50,
    val refresh: Boolean = false
)

@Serializable
data class FsObjDto(
    val name: String = "",
    val size: Long = 0L,
    @SerialName("is_dir")
    val isDir: Boolean = false,
    val modified: String = "",
    val created: String = "",
    val sign: String = "",
    val thumb: String = "",
    val type: Int = 0,
    val hashinfo: String = "",
    @SerialName("hash_info")
    val hashInfo: JsonElement? = null
)

@Serializable
data class FsListData(
    val content: List<FsObjDto>? = null,
    val total: Int = 0,
    val readme: String = "",
    val header: String = "",
    val write: Boolean = false,
    val provider: String = ""
)

@Serializable
data class FsGetRequest(
    val path: String,
    val password: String = ""
)

@Serializable
data class FsGetData(
    val name: String = "",
    val size: Long = 0L,
    @SerialName("is_dir")
    val isDir: Boolean = false,
    val modified: String = "",
    val created: String = "",
    val sign: String = "",
    val thumb: String = "",
    val type: Int = 0,
    val hashinfo: String = "",
    @SerialName("raw_url")
    val rawUrl: String = "",
    val readme: String = "",
    val header: String = "",
    val provider: String = "",
    val related: List<FsObjDto>? = null
)

@Serializable
data class FsDirsRequest(
    val path: String,
    val password: String = "" ,
    @SerialName("force_root")
    val forceRoot: Boolean = false
)

@Serializable
data class FsDirDto(
    val name: String = "",
    val modified: String = ""
)

@Serializable
data class FsSearchRequest(
    val parent: String,
    val keywords: String,
    val scope: Int = 0,
    val page: Int = 1,
    @SerialName("per_page")
    val perPage: Int = 50,
    val password: String = ""
)

@Serializable
data class SearchNodeDto(
    val parent: String = "/",
    val name: String = "",
    @SerialName("is_dir")
    val isDir: Boolean = false,
    val size: Long = 0L,
    val type: Int = 0
)

@Serializable
data class FsSearchData(
    val content: List<SearchNodeDto>? = null,
    val total: Int = 0
)

@Serializable
data class FsMkdirRequest(
    val path: String
)

@Serializable
data class FsRenameRequest(
    val path: String,
    val name: String
)

@Serializable
data class FsMoveCopyRequest(
    @SerialName("src_dir")
    val srcDir: String,
    @SerialName("dst_dir")
    val dstDir: String,
    val names: List<String>
)

@Serializable
data class FsRemoveRequest(
    val dir: String,
    val names: List<String>
)

@Serializable
data class AddOfflineDownloadRequest(
    val urls: List<String>,
    val path: String,
    val tool: String,
    @SerialName("delete_policy")
    val deletePolicy: String = "delete_on_upload_succeed"
)

@Serializable
data class AddOfflineDownloadData(
    val tasks: List<OfflineTaskDto>? = null
)

@Serializable
data class OfflineTaskDto(
    val id: String = "",
    val name: String = "",
    val creator: String = "",
    @SerialName("creator_role")
    val creatorRole: Int = -1,
    val state: Int = 0,
    val status: String = "",
    val progress: Double = 0.0,
    @SerialName("total_bytes")
    val totalBytes: Long = 0L,
    val error: String = ""
)

@Serializable
data class StorageDetailsDto(
    @SerialName("total_space")
    val totalSpace: Long = 0L,
    @SerialName("used_space")
    val usedSpace: Long = 0L,
    @SerialName("free_space")
    val freeSpace: Long = 0L
)

@Serializable
data class StorageItemDto(
    val id: Long = 0L,
    @SerialName("mount_path")
    val mountPath: String = "",
    val driver: String = "",
    val status: String = "",
    val disabled: Boolean = false,
    @SerialName("mount_details")
    val mountDetails: StorageDetailsDto? = null
)

@Serializable
data class StorageListData(
    val content: List<StorageItemDto>? = null,
    val total: Int = 0
)
