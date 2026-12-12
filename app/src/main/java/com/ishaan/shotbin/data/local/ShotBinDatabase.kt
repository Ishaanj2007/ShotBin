package com.ishaan.shotbin.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ScreenshotEntity::class,
        FolderSourceEntity::class,
        DeletionEventEntity::class,
        VolumeCheckpointEntity::class
    ],
    version = 5,
    exportSchema = false
)
@TypeConverters(ShotBinTypeConverters::class)
abstract class ShotBinDatabase : RoomDatabase() {
    abstract fun screenshotDao(): ScreenshotDao
    abstract fun folderSourceDao(): FolderSourceDao
    abstract fun deletionEventDao(): DeletionEventDao
    abstract fun volumeCheckpointDao(): VolumeCheckpointDao

    companion object {
        private const val THIRTY_DAYS_MILLIS: Long = 30L * 24L * 60L * 60L * 1000L

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val now = System.currentTimeMillis()
                db.execSQL("ALTER TABLE screenshots ADD COLUMN trashedAtMillis INTEGER")
                db.execSQL("ALTER TABLE screenshots ADD COLUMN purgeAtMillis INTEGER")
                db.execSQL("ALTER TABLE screenshots ADD COLUMN previousLifecycleState TEXT")
                db.execSQL(
                    """
                    UPDATE screenshots
                    SET lifecycleState = 'IN_APP_TRASH',
                        trashedAtMillis = CASE WHEN updatedAtMillis > 0 THEN updatedAtMillis ELSE $now END,
                        purgeAtMillis = (CASE WHEN updatedAtMillis > 0 THEN updatedAtMillis ELSE $now END) + $THIRTY_DAYS_MILLIS,
                        previousLifecycleState = 'TIMED',
                        expiresAtMillis = NULL,
                        timerDurationMillis = NULL,
                        isCustomTimerOverride = 0,
                        deletionState = 'NONE'
                    WHERE lifecycleState = 'EXPIRED'
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    ALTER TABLE screenshots
                    ADD COLUMN sourceId TEXT NOT NULL DEFAULT '$DEFAULT_SCREENSHOT_SOURCE_ID'
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_screenshots_sourceId ON screenshots(sourceId)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS folder_sources (
                        sourceId TEXT NOT NULL PRIMARY KEY,
                        treeUri TEXT NOT NULL,
                        displayName TEXT NOT NULL,
                        relativePathHint TEXT NOT NULL,
                        addedAtMillis INTEGER NOT NULL,
                        lastScannedAtMillis INTEGER,
                        hasAccess INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS deletion_events (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        mediaStoreId INTEGER NOT NULL,
                        sourceId TEXT NOT NULL,
                        eventType TEXT NOT NULL,
                        bytesReclaimed INTEGER NOT NULL,
                        occurredAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_deletion_events_occurredAtMillis ON deletion_events(occurredAtMillis)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_deletion_events_mediaStoreId ON deletion_events(mediaStoreId)"
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    ALTER TABLE screenshots
                    ADD COLUMN decisionQueueState TEXT NOT NULL DEFAULT 'NONE'
                    """.trimIndent()
                )
                db.execSQL(
                    "ALTER TABLE screenshots ADD COLUMN decisionQueuedAtMillis INTEGER"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_screenshots_decisionQueueState ON screenshots(decisionQueueState)"
                )
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    ALTER TABLE screenshots
                    ADD COLUMN volumeName TEXT NOT NULL DEFAULT 'external_primary'
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_screenshots_volumeName_mediaStoreId ON screenshots(volumeName, mediaStoreId)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS volume_checkpoints (
                        volumeName TEXT NOT NULL PRIMARY KEY,
                        mediaStoreVersion TEXT NOT NULL,
                        lastGeneration INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: ShotBinDatabase? = null

        fun getInstance(context: Context): ShotBinDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ShotBinDatabase::class.java,
                    "shotbin_local.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
