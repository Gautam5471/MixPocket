package com.loopharbor.music.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        ListeningEventEntity::class,
        DownloadOwnershipEntity::class,
        CachedTrackEntity::class,
        ImportedTrackEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class LoopHarborDatabase : RoomDatabase() {
    abstract fun playlistDao(): PlaylistDao
    abstract fun listeningHistoryDao(): ListeningHistoryDao
    abstract fun downloadOwnershipDao(): DownloadOwnershipDao
    abstract fun cachedTrackDao(): CachedTrackDao
    abstract fun importedTrackDao(): ImportedTrackDao

    companion object {
        @Volatile
        private var instance: LoopHarborDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cached_tracks` (
                        `id` TEXT NOT NULL,
                        `externalId` TEXT,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `genre` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `artworkResId` INTEGER NOT NULL,
                        `artworkUrl` TEXT,
                        `audioUrl` TEXT NOT NULL,
                        `downloadUrl` TEXT,
                        `downloadAllowed` INTEGER NOT NULL,
                        `sourceName` TEXT NOT NULL,
                        `licenseName` TEXT NOT NULL,
                        `licenseUrl` TEXT NOT NULL,
                        `attributionText` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `playlists` ADD COLUMN `ownerId` TEXT NOT NULL DEFAULT 'guest'")
                db.execSQL("ALTER TABLE `playlists` ADD COLUMN `syncId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `playlists` SET `syncId` = 'local_' || `id` WHERE `syncId` = ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlists_ownerId` ON `playlists` (`ownerId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_playlists_ownerId_syncId` ON `playlists` (`ownerId`, `syncId`)")

                db.execSQL("ALTER TABLE `listening_events` ADD COLUMN `ownerId` TEXT NOT NULL DEFAULT 'guest'")
                db.execSQL("ALTER TABLE `listening_events` ADD COLUMN `syncId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `listening_events` SET `syncId` = 'local_ev_' || `id` WHERE `syncId` = ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_listening_events_ownerId` ON `listening_events` (`ownerId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_listening_events_ownerId_syncId` ON `listening_events` (`ownerId`, `syncId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `download_ownership` (
                        `ownerId` TEXT NOT NULL,
                        `trackId` TEXT NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`ownerId`, `trackId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `imported_tracks` (
                        `id` TEXT NOT NULL,
                        `ownerId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `filePath` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `artworkResId` INTEGER NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_imported_tracks_ownerId` ON `imported_tracks` (`ownerId`)")
            }
        }

        fun getInstance(context: Context): LoopHarborDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LoopHarborDatabase::class.java,
                    "loopharbor.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
