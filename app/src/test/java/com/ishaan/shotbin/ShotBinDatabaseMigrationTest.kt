package com.ishaan.shotbin

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ishaan.shotbin.data.local.DEFAULT_SCREENSHOT_SOURCE_ID
import com.ishaan.shotbin.data.local.DecisionQueueState
import com.ishaan.shotbin.data.local.DeletionEventEntity
import com.ishaan.shotbin.data.local.DeletionEventType
import com.ishaan.shotbin.data.local.DeletionState
import com.ishaan.shotbin.data.local.FolderSourceEntity
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ShotBinDatabase
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ShotBinDatabaseMigrationTest {

    private val dbName = "migration_test_shotbin.db"

    private class V1SchemaHelper(context: Context, name: String) :
        SQLiteOpenHelper(context, name, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS screenshots (
                    mediaStoreId INTEGER NOT NULL PRIMARY KEY,
                    contentUri TEXT NOT NULL,
                    displayName TEXT NOT NULL,
                    relativePath TEXT NOT NULL,
                    sizeBytes INTEGER NOT NULL,
                    dateAddedMillis INTEGER NOT NULL,
                    detectedAtMillis INTEGER NOT NULL,
                    popupPresentedAtMillis INTEGER,
                    lifecycleState TEXT NOT NULL,
                    timerDurationMillis INTEGER,
                    isCustomTimerOverride INTEGER NOT NULL,
                    expiresAtMillis INTEGER,
                    deletionState TEXT NOT NULL,
                    retryCount INTEGER NOT NULL,
                    lastErrorMessage TEXT,
                    updatedAtMillis INTEGER NOT NULL
                )
                """.trimIndent()
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private class V2SchemaHelper(context: Context, name: String) :
        SQLiteOpenHelper(context, name, null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS screenshots (
                    mediaStoreId INTEGER NOT NULL PRIMARY KEY,
                    contentUri TEXT NOT NULL,
                    displayName TEXT NOT NULL,
                    relativePath TEXT NOT NULL,
                    sizeBytes INTEGER NOT NULL,
                    dateAddedMillis INTEGER NOT NULL,
                    detectedAtMillis INTEGER NOT NULL,
                    popupPresentedAtMillis INTEGER,
                    lifecycleState TEXT NOT NULL,
                    timerDurationMillis INTEGER,
                    isCustomTimerOverride INTEGER NOT NULL,
                    expiresAtMillis INTEGER,
                    deletionState TEXT NOT NULL,
                    retryCount INTEGER NOT NULL,
                    lastErrorMessage TEXT,
                    updatedAtMillis INTEGER NOT NULL,
                    trashedAtMillis INTEGER,
                    purgeAtMillis INTEGER,
                    previousLifecycleState TEXT
                )
                """.trimIndent()
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private class V3SchemaHelper(context: Context, name: String) :
        SQLiteOpenHelper(context, name, null, 3) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS screenshots (
                    mediaStoreId INTEGER NOT NULL PRIMARY KEY,
                    contentUri TEXT NOT NULL,
                    displayName TEXT NOT NULL,
                    relativePath TEXT NOT NULL,
                    sizeBytes INTEGER NOT NULL,
                    dateAddedMillis INTEGER NOT NULL,
                    detectedAtMillis INTEGER NOT NULL,
                    popupPresentedAtMillis INTEGER,
                    lifecycleState TEXT NOT NULL,
                    timerDurationMillis INTEGER,
                    isCustomTimerOverride INTEGER NOT NULL,
                    expiresAtMillis INTEGER,
                    deletionState TEXT NOT NULL,
                    retryCount INTEGER NOT NULL,
                    lastErrorMessage TEXT,
                    updatedAtMillis INTEGER NOT NULL,
                    trashedAtMillis INTEGER,
                    purgeAtMillis INTEGER,
                    previousLifecycleState TEXT,
                    sourceId TEXT NOT NULL DEFAULT 'default_screenshots'
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_screenshots_sourceId` ON `screenshots` (`sourceId`)"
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

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    @After
    fun cleanup() {
        ApplicationProvider.getApplicationContext<Context>().deleteDatabase(dbName)
    }

    @Test
    fun `migration 1 to 3 converts EXPIRED rows to IN_APP_TRASH and backfills default sourceId`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(dbName)

        val v1Helper = V1SchemaHelper(context, dbName)
        val v1Db = v1Helper.writableDatabase
        val baseTime = 1_700_000_000_000L

        fun insertV1(
            id: Long,
            lifecycle: String,
            deletion: String = "NONE",
            expiresAt: Long? = null
        ) {
            v1Db.execSQL(
                """
                INSERT INTO screenshots (
                    mediaStoreId, contentUri, displayName, relativePath, sizeBytes,
                    dateAddedMillis, detectedAtMillis, popupPresentedAtMillis,
                    lifecycleState, timerDurationMillis, isCustomTimerOverride,
                    expiresAtMillis, deletionState, retryCount, lastErrorMessage, updatedAtMillis
                ) VALUES (
                    $id, 'content://media/external/images/media/$id', 'Shot_$id.png',
                    'Pictures/Screenshots/', 1024, $baseTime, $baseTime, $baseTime,
                    '$lifecycle', NULL, 0, ${expiresAt ?: "NULL"}, '$deletion', 0, NULL, $baseTime
                )
                """.trimIndent()
            )
        }

        insertV1(1L, "PENDING_DECISION")
        insertV1(2L, "TIMED", expiresAt = baseTime + 3_600_000L)
        insertV1(3L, "KEPT")
        insertV1(4L, "EXPIRED", deletion = "AWAITING_CONFIRMATION", expiresAt = baseTime - 5_000L)
        insertV1(5L, "DELETED", deletion = "TRASHED_RECOVERABLE")
        insertV1(6L, "DELETED", deletion = "NONE")
        insertV1(7L, "REMOVED_EXTERNALLY")
        v1Db.close()
        v1Helper.close()

        val roomV4 = Room.databaseBuilder(context, ShotBinDatabase::class.java, dbName)
            .addMigrations(
                ShotBinDatabase.MIGRATION_1_2,
                ShotBinDatabase.MIGRATION_2_3,
                ShotBinDatabase.MIGRATION_3_4
            )
            .allowMainThreadQueries()
            .build()

        try {
            val dao = roomV4.screenshotDao()

            // Migrated EXPIRED -> IN_APP_TRASH
            val migrated = dao.getById(4L)
            assertNotNull(migrated)
            assertEquals(LifecycleState.IN_APP_TRASH, migrated?.lifecycleState)
            assertEquals(DeletionState.NONE, migrated?.deletionState)
            assertEquals(LifecycleState.TIMED, migrated?.previousLifecycleState)
            assertNull(migrated?.expiresAtMillis)
            assertEquals(baseTime, migrated?.trashedAtMillis)
            assertEquals(
                baseTime + ScreenshotLifecycleEngine.DEFAULT_TRASH_RETENTION_MILLIS,
                migrated?.purgeAtMillis
            )
            assertEquals(DEFAULT_SCREENSHOT_SOURCE_ID, migrated?.sourceId)

            // Preserved states + default sourceId
            assertEquals(LifecycleState.PENDING_DECISION, dao.getById(1L)?.lifecycleState)
            assertEquals(DEFAULT_SCREENSHOT_SOURCE_ID, dao.getById(1L)?.sourceId)
            assertEquals(LifecycleState.TIMED, dao.getById(2L)?.lifecycleState)
            assertEquals(LifecycleState.KEPT, dao.getById(3L)?.lifecycleState)
            assertEquals(LifecycleState.DELETED, dao.getById(5L)?.lifecycleState)
            assertEquals(DeletionState.TRASHED_RECOVERABLE, dao.getById(5L)?.deletionState)
            assertEquals(LifecycleState.DELETED, dao.getById(6L)?.lifecycleState)
            assertEquals(DeletionState.NONE, dao.getById(6L)?.deletionState)
            assertEquals(LifecycleState.REMOVED_EXTERNALLY, dao.getById(7L)?.lifecycleState)

            // Deleted tab query shows IN_APP_TRASH (4) + TRASHED_RECOVERABLE (5), excluding permanently deleted (6)
            val deletedItems = dao.observeDeleted().first().map { it.mediaStoreId }.toSet()
            assertTrue(4L in deletedItems)
            assertTrue(5L in deletedItems)
            assertEquals(setOf(4L, 5L), deletedItems)
        } finally {
            roomV4.close()
        }
    }

    @Test
    fun `migration 2 to 3 preserves screenshots and creates folder_sources and deletion_events tables`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(dbName)

        val v2Helper = V2SchemaHelper(context, dbName)
        val v2Db = v2Helper.writableDatabase
        val baseTime = 1_750_000_000_000L

        v2Db.execSQL(
            """
            INSERT INTO screenshots (
                mediaStoreId, contentUri, displayName, relativePath, sizeBytes,
                dateAddedMillis, detectedAtMillis, popupPresentedAtMillis,
                lifecycleState, timerDurationMillis, isCustomTimerOverride,
                expiresAtMillis, deletionState, retryCount, lastErrorMessage,
                updatedAtMillis, trashedAtMillis, purgeAtMillis, previousLifecycleState
            ) VALUES (
                42, 'content://media/external/images/media/42', 'KeepMe.png',
                'Pictures/Screenshots/', 245760, $baseTime, $baseTime, $baseTime,
                'KEPT', NULL, 0, NULL, 'NONE', 0, NULL, $baseTime, NULL, NULL, NULL
            )
            """.trimIndent()
        )
        v2Db.close()
        v2Helper.close()

        val roomV4 = Room.databaseBuilder(context, ShotBinDatabase::class.java, dbName)
            .addMigrations(ShotBinDatabase.MIGRATION_2_3, ShotBinDatabase.MIGRATION_3_4)
            .allowMainThreadQueries()
            .build()

        try {
            val preserved = roomV4.screenshotDao().getById(42L)
            assertNotNull(preserved)
            assertEquals("KeepMe.png", preserved?.displayName)
            assertEquals(LifecycleState.KEPT, preserved?.lifecycleState)
            assertEquals(DEFAULT_SCREENSHOT_SOURCE_ID, preserved?.sourceId)
            assertEquals(DecisionQueueState.NONE, preserved?.decisionQueueState)

            // Verify new folder_sources table works cleanly
            roomV4.folderSourceDao().upsert(
                FolderSourceEntity(
                    sourceId = "saf_abc123",
                    treeUri = "content://com.android.externalstorage.documents/tree/primary%3APictures%2FMemes",
                    displayName = "Memes",
                    relativePathHint = "Pictures/Memes/",
                    addedAtMillis = baseTime,
                    lastScannedAtMillis = baseTime,
                    hasAccess = true
                )
            )
            val savedSource = roomV4.folderSourceDao().getById("saf_abc123")
            assertNotNull(savedSource)
            assertEquals("Memes", savedSource?.displayName)

            // Verify new deletion_events table works cleanly
            roomV4.deletionEventDao().insert(
                DeletionEventEntity(
                    mediaStoreId = 42L,
                    sourceId = "saf_abc123",
                    eventType = DeletionEventType.PERMANENTLY_DELETED,
                    bytesReclaimed = 245_760L,
                    occurredAtMillis = baseTime + 10_000L
                )
            )
            val events = roomV4.deletionEventDao().getAll()
            assertEquals(1, events.size)
            assertEquals(245_760L, events.first().bytesReclaimed)
            assertEquals(DeletionEventType.PERMANENTLY_DELETED, events.first().eventType)
        } finally {
            roomV4.close()
        }
    }

    @Test
    fun `migration 3 to 4 adds persistent decision queue columns and preserves existing rows`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(dbName)

        val v3Helper = V3SchemaHelper(context, dbName)
        val v3Db = v3Helper.writableDatabase
        val baseTime = 1_760_000_000_000L

        v3Db.execSQL(
            """
            INSERT INTO screenshots (
                mediaStoreId, contentUri, displayName, relativePath, sizeBytes,
                dateAddedMillis, detectedAtMillis, popupPresentedAtMillis,
                lifecycleState, timerDurationMillis, isCustomTimerOverride,
                expiresAtMillis, deletionState, retryCount, lastErrorMessage,
                updatedAtMillis, trashedAtMillis, purgeAtMillis, previousLifecycleState, sourceId
            ) VALUES (
                77, 'content://media/external/images/media/77', 'PendingShot.png',
                'Pictures/Screenshots/', 512000, $baseTime, $baseTime, NULL,
                'PENDING_DECISION', NULL, 0, NULL, 'NONE', 0, NULL, $baseTime, NULL, NULL, NULL, 'default_screenshots'
            )
            """.trimIndent()
        )
        v3Db.close()
        v3Helper.close()

        val roomV4 = Room.databaseBuilder(context, ShotBinDatabase::class.java, dbName)
            .addMigrations(ShotBinDatabase.MIGRATION_3_4)
            .allowMainThreadQueries()
            .build()

        try {
            val dao = roomV4.screenshotDao()
            val row = dao.getById(77L)
            assertNotNull(row)
            assertEquals(DecisionQueueState.NONE, row?.decisionQueueState)
            assertNull(row?.decisionQueuedAtMillis)

            // Queue operations work cleanly on migrated table
            val updated = dao.updateDecisionQueueState(77L, DecisionQueueState.QUEUED, baseTime + 500L)
            assertEquals(1, updated)
            assertEquals(1, dao.countPendingDecisionQueue())
            assertEquals(77L, dao.getNextQueuedDecision()?.mediaStoreId)
        } finally {
            roomV4.close()
        }
    }
}
