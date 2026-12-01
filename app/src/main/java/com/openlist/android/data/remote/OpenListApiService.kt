package com.openlist.android.data.remote

import com.openlist.android.data.remote.dto.AddOfflineDownloadData
import com.openlist.android.data.remote.dto.AddOfflineDownloadRequest
import com.openlist.android.data.remote.dto.ApiResponse
import com.openlist.android.data.remote.dto.FsDirDto
import com.openlist.android.data.remote.dto.FsDirsRequest
import com.openlist.android.data.remote.dto.FsGetData
import com.openlist.android.data.remote.dto.FsGetRequest
import com.openlist.android.data.remote.dto.FsListData
import com.openlist.android.data.remote.dto.FsListRequest
import com.openlist.android.data.remote.dto.FsMkdirRequest
import com.openlist.android.data.remote.dto.FsMoveCopyRequest
import com.openlist.android.data.remote.dto.FsRemoveRequest
import com.openlist.android.data.remote.dto.FsRenameRequest
import com.openlist.android.data.remote.dto.FsSearchData
import com.openlist.android.data.remote.dto.FsSearchRequest
import com.openlist.android.data.remote.dto.LoginData
import com.openlist.android.data.remote.dto.LoginRequest
import com.openlist.android.data.remote.dto.MeData
import com.openlist.android.data.remote.dto.OfflineTaskDto
import com.openlist.android.data.remote.dto.StorageListData
import com.openlist.android.data.remote.interceptor.ActiveSessionHolder
import kotlinx.serialization.json.JsonElement
import okhttp3.RequestBody
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Query

interface OpenListApiService {

    @POST("api/auth/login")
    suspend fun login(
        @Body request: LoginRequest,
        @Header(ActiveSessionHolder.HEADER_TARGET_SERVER_URL) targetServerUrl: String? = null,
        @Header(ActiveSessionHolder.HEADER_SKIP_AUTH) skipAuth: String = "true"
    ): ApiResponse<LoginData>

    @GET("api/me")
    suspend fun getMe(
        @Header(ActiveSessionHolder.HEADER_TARGET_SERVER_URL) targetServerUrl: String? = null,
        @Header(ActiveSessionHolder.HEADER_OVERRIDE_TOKEN) overrideToken: String? = null,
        @Header(ActiveSessionHolder.HEADER_SKIP_AUTH) skipAuth: String? = null
    ): ApiResponse<MeData>

    @POST("api/fs/list")
    suspend fun listFiles(
        @Body request: FsListRequest
    ): ApiResponse<FsListData>

    @POST("api/fs/get")
    suspend fun getFile(
        @Body request: FsGetRequest
    ): ApiResponse<FsGetData>

    @POST("api/fs/dirs")
    suspend fun listDirectories(
        @Body request: FsDirsRequest
    ): ApiResponse<List<FsDirDto>>

    @POST("api/fs/search")
    suspend fun searchFiles(
        @Body request: FsSearchRequest
    ): ApiResponse<FsSearchData>

    @POST("api/fs/mkdir")
    suspend fun makeDirectory(
        @Body request: FsMkdirRequest
    ): ApiResponse<JsonElement>

    @POST("api/fs/rename")
    suspend fun renameFile(
        @Body request: FsRenameRequest
    ): ApiResponse<JsonElement>

    @POST("api/fs/move")
    suspend fun moveFiles(
        @Body request: FsMoveCopyRequest
    ): ApiResponse<JsonElement>

    @POST("api/fs/copy")
    suspend fun copyFiles(
        @Body request: FsMoveCopyRequest
    ): ApiResponse<JsonElement>

    @POST("api/fs/remove")
    suspend fun removeFiles(
        @Body request: FsRemoveRequest
    ): ApiResponse<JsonElement>

    @PUT("api/fs/put")
    suspend fun uploadStream(
        @Header("File-Path") encodedFilePath: String,
        @Header("As-Task") asTask: String = "false",
        @Header("Overwrite") overwrite: String = "true",
        @Header("Last-Modified") lastModifiedMs: String,
        @Header("X-File-Size") fileSize: String? = null,
        @Body body: RequestBody
    ): ApiResponse<JsonElement>

    @GET("api/public/offline_download_tools")
    suspend fun getOfflineDownloadTools(
        @Query("path") path: String = "/"
    ): ApiResponse<List<String>>

    @POST("api/fs/add_offline_download")
    suspend fun addOfflineDownload(
        @Body request: AddOfflineDownloadRequest
    ): ApiResponse<AddOfflineDownloadData>

    @GET("api/admin/task/offline_download/undone")
    suspend fun getAdminOfflineUndone(): ApiResponse<List<OfflineTaskDto>>

    @GET("api/admin/task/offline_download/done")
    suspend fun getAdminOfflineDone(): ApiResponse<List<OfflineTaskDto>>

    @GET("api/task/offline_download/undone")
    suspend fun getUserOfflineUndone(): ApiResponse<List<OfflineTaskDto>>

    @GET("api/task/offline_download/done")
    suspend fun getUserOfflineDone(): ApiResponse<List<OfflineTaskDto>>

    @GET("api/admin/storage/list")
    suspend fun getAdminStorages(
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 100
    ): ApiResponse<StorageListData>
}
