package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class TagSyncConverters {
  @TypeConverter
  fun fromSyncStatus(status: TagSyncStatus): String = status.name

  @TypeConverter
  fun toSyncStatus(value: String): TagSyncStatus =
    runCatching { TagSyncStatus.valueOf(value) }.getOrDefault(TagSyncStatus.UNSCANNED)
}

@Database(entities = [TrackEntity::class], version = 1, exportSchema = false)
@TypeConverters(TagSyncConverters::class)
abstract class TagSyncDatabase : RoomDatabase() {
  abstract fun trackDao(): TrackDao

  companion object {
    @Volatile private var instance: TagSyncDatabase? = null

    fun getInstance(context: Context): TagSyncDatabase {
      return instance
        ?: synchronized(this) {
          instance
            ?: Room.databaseBuilder(
                context.applicationContext,
                TagSyncDatabase::class.java,
                "tagsync_library.db",
              )
              .fallbackToDestructiveMigration(dropAllTables = true)
              .build()
              .also { instance = it }
        }
    }
  }
}
