package com.folioscan.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Local offline Room v2 database storing scanned documents, multi-page regions, and live
 * background processing queue state. Multi-instance invalidation ensures `:ocr` service updates
 * stream directly into main-process Compose Flows.
 */
@Database(
    entities = [
        ScanDocumentEntity::class,
        ScanRegionEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class FolioScanDatabase : RoomDatabase() {

    abstract fun scanDocumentDao(): ScanDocumentDao

    companion object {
        private const val DATABASE_NAME = "folioscan.db"

        /**
         * Non-destructive migration from v1 to v2 adding FIFO queue status columns,
         * multi-page image path lists, and per-region `page_index` / `task_mode`.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE scan_documents ADD COLUMN processing_status TEXT NOT NULL DEFAULT 'READY'",
                )
                db.execSQL(
                    "ALTER TABLE scan_documents ADD COLUMN progress_percent INTEGER NOT NULL DEFAULT 100",
                )
                db.execSQL(
                    "ALTER TABLE scan_documents ADD COLUMN progress_message TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE scan_documents ADD COLUMN task_mode TEXT NOT NULL DEFAULT 'AUTO'",
                )
                db.execSQL(
                    "ALTER TABLE scan_documents ADD COLUMN page_image_paths_json TEXT NOT NULL DEFAULT '[]'",
                )
                db.execSQL(
                    "ALTER TABLE scan_regions ADD COLUMN page_index INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE scan_regions ADD COLUMN task_mode TEXT NOT NULL DEFAULT 'OCR'",
                )
            }
        }

        @Volatile
        private var instance: FolioScanDatabase? = null

        fun getInstance(context: Context): FolioScanDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FolioScanDatabase::class.java,
                    DATABASE_NAME,
                )
                    .addMigrations(MIGRATION_1_2)
                    .enableMultiInstanceInvalidation()
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
        }
    }
}
