package dev.openlist.android.data.cache

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "api_cache")
data class ApiCacheEntity(
    @PrimaryKey val cacheKey: String,
    val serverId: String,
    val endpoint: String,
    val payloadJson: String,
    val sizeBytes: Long,
    val createdAt: Long,
    val lastAccessedAt: Long,
    val expiresAt: Long,
)

@Entity(tableName = "cached_files")
data class CachedFileEntity(
    @PrimaryKey val cacheKey: String,
    val serverId: String,
    val remotePath: String,
    val localPath: String,
    val mimeType: String,
    val sizeBytes: Long,
    val createdAt: Long,
    val lastAccessedAt: Long,
    val expiresAt: Long,
)

@Entity(tableName = "video_playback_state")
data class VideoPlaybackStateEntity(
    @PrimaryKey val mediaKey: String, // "$serverId::$remotePath"
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val audioTrackIndex: Int? = null,
    val subtitleTrackIndex: Int? = null,
    val videoZoom: Float = 1f,
    val subtitleDelayMs: Long = 0L,
    val subtitleSpeed: Float = 1f,
    val playbackSpeed: Float = 1f,
    val externalSubtitlesJson: String = "[]",
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "server_profiles")
data class ServerProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val baseUrl: String,
    val username: String,
    val token: String,
    val isGuest: Boolean = false,
    val lastUsedAt: Long = System.currentTimeMillis(),
)

@Dao
interface ApiCacheDao {
    @Query("SELECT * FROM api_cache WHERE cacheKey = :key LIMIT 1")
    suspend fun get(key: String): ApiCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: ApiCacheEntity)

    @Query("UPDATE api_cache SET lastAccessedAt = :now WHERE cacheKey = :key")
    suspend fun touch(key: String, now: Long)

    @Query("DELETE FROM api_cache WHERE expiresAt <= :now")
    suspend fun deleteExpired(now: Long): Int

    @Query("DELETE FROM api_cache WHERE serverId = :serverId AND cacheKey LIKE :prefix || '%'")
    suspend fun deleteByPrefix(serverId: String, prefix: String)

    @Query("DELETE FROM api_cache WHERE serverId = :serverId")
    suspend fun deleteForServer(serverId: String)

    @Query("DELETE FROM api_cache")
    suspend fun clearAll()

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM api_cache")
    suspend fun totalSizeBytes(): Long

    @Query("SELECT COUNT(*) FROM api_cache")
    suspend fun count(): Int

    @Query("SELECT * FROM api_cache ORDER BY lastAccessedAt ASC LIMIT :limit")
    suspend fun oldestEntries(limit: Int): List<ApiCacheEntity>

    @Query("DELETE FROM api_cache WHERE cacheKey IN (:keys)")
    suspend fun deleteByKeys(keys: List<String>)
}

@Dao
interface CachedFileDao {
    @Query("SELECT * FROM cached_files WHERE cacheKey = :key LIMIT 1")
    suspend fun get(key: String): CachedFileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: CachedFileEntity)

    @Query("UPDATE cached_files SET lastAccessedAt = :now WHERE cacheKey = :key")
    suspend fun touch(key: String, now: Long)

    @Query("SELECT * FROM cached_files WHERE expiresAt <= :now")
    suspend fun getExpired(now: Long): List<CachedFileEntity>

    @Query("SELECT * FROM cached_files ORDER BY lastAccessedAt ASC")
    suspend fun getAllOldestFirst(): List<CachedFileEntity>

    @Query("DELETE FROM cached_files WHERE cacheKey = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM cached_files")
    suspend fun clearAll()

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM cached_files")
    suspend fun totalSizeBytes(): Long

    @Query("SELECT COUNT(*) FROM cached_files")
    suspend fun count(): Int
}

@Dao
interface VideoPlaybackStateDao {
    @Query("SELECT * FROM video_playback_state WHERE mediaKey = :mediaKey LIMIT 1")
    suspend fun get(mediaKey: String): VideoPlaybackStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: VideoPlaybackStateEntity)

    @Query("DELETE FROM video_playback_state WHERE updatedAt <= :olderThan")
    suspend fun deleteOlderThan(olderThan: Long)
}

@Dao
interface ServerProfileDao {
    @Query("SELECT * FROM server_profiles ORDER BY lastUsedAt DESC")
    fun observeAll(): Flow<List<ServerProfileEntity>>

    @Query("SELECT * FROM server_profiles ORDER BY lastUsedAt DESC")
    suspend fun getAll(): List<ServerProfileEntity>

    @Query("SELECT * FROM server_profiles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ServerProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ServerProfileEntity)

    @Query("DELETE FROM server_profiles WHERE id = :id")
    suspend fun delete(id: String)
}

@Database(
    entities = [
        ApiCacheEntity::class,
        CachedFileEntity::class,
        VideoPlaybackStateEntity::class,
        ServerProfileEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class OpenListDatabase : RoomDatabase() {
    abstract fun apiCacheDao(): ApiCacheDao
    abstract fun cachedFileDao(): CachedFileDao
    abstract fun videoPlaybackStateDao(): VideoPlaybackStateDao
    abstract fun serverProfileDao(): ServerProfileDao

    companion object {
        @Volatile
        private var INSTANCE: OpenListDatabase? = null

        fun getInstance(context: Context): OpenListDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OpenListDatabase::class.java,
                    "openlist_app.db",
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also { INSTANCE = it }
            }
    }
}
