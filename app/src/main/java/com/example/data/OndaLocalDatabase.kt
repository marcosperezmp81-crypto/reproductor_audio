package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [AudioTrackEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class OndaLocalDatabase : RoomDatabase() {
    abstract fun audioTrackDao(): AudioTrackDao

    companion object {
        @Volatile
        private var instance: OndaLocalDatabase? = null

        fun getInstance(context: Context): OndaLocalDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    OndaLocalDatabase::class.java,
                    "onda_local.db",
                ).build().also { instance = it }
            }
        }
    }
}
