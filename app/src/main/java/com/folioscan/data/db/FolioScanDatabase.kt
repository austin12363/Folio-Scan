package com.folioscan.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Local offline Room database storing scanned plates and extracted layout/OCR regions.
 */
@Database(
    entities = [
        ScanDocumentEntity::class,
        ScanRegionEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class FolioScanDatabase : RoomDatabase() {

    abstract fun scanDocumentDao(): ScanDocumentDao

    companion object {
        private const val DATABASE_NAME = "folioscan.db"

        @Volatile
        private var instance: FolioScanDatabase? = null

        fun getInstance(context: Context): FolioScanDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FolioScanDatabase::class.java,
                    DATABASE_NAME,
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
        }
    }
}
