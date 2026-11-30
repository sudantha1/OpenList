package com.openlist.android.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        DirectoryMetaEntity::class,
        CachedFileEntity::class,
        PlaybackProgressEntity::class,
        TransferTaskEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class OpenListDatabase : RoomDatabase() {

    abstract fun directoryCacheDao(): DirectoryCacheDao
    abstract fun playbackProgressDao(): PlaybackProgressDao
    abstract fun transferDao(): TransferDao

    companion object {
        const val DB_NAME = "openlist_client.db"

        fun create(context: Context): OpenListDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                OpenListDatabase::class.java,
                DB_NAME
            )
                .fallbackToDestructiveMigration()
                .build()
        }
    }
}
