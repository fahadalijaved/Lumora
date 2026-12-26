package com.fahadali.lumora.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PlaylistEntity::class,
        ChannelEntity::class,
        FavoriteEntity::class,
        WatchProgressEntity::class,
        RecentChannelEntity::class,
        ProgrammeEntity::class,
        // v6 (B5): what is known about titles beyond their rows.
        TitleFactsEntity::class,
        // v8: groups gone from every list.
        HiddenGroupEntity::class,
    ],
    version = 8,
    exportSchema = true,
    autoMigrations = [
        // v2: Xtream account columns, channel kind/streamId/containerExt/rating, watch_progress.
        AutoMigration(from = 1, to = 2),
        // v3: serverTimezone, channel addedAt, richer watch_progress, recent_channels.
        AutoMigration(from = 2, to = 3),
        // v4: XMLTV programmes table, playlists.epgUpdatedAt.
        AutoMigration(from = 3, to = 4),
    ],
)
abstract class LumoraDatabase : RoomDatabase() {
    abstract fun playlists(): PlaylistDao
    abstract fun channels(): ChannelDao
    abstract fun progress(): ProgressDao
    abstract fun programmes(): ProgrammeDao
    abstract fun facts(): TitleFactsDao
    abstract fun hiddenGroups(): HiddenGroupDao

    companion object {
        fun create(context: Context): LumoraDatabase =
            Room.databaseBuilder(context, LumoraDatabase::class.java, "lumora.db")
                // Always, also where Room's own choice is the old journal (a phone or TV with little memory): that one has a single
                // connection, so on the owner's TV every page waited behind the one before it, and all of them behind an import
                // (2026-12-26: "Connections: 1 active, 0 idle, 0 available").
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                .addCallback(object : RoomDatabase.Callback() {
                    // A long playlist's rows go into seven sorted indexes: with SQLite's 2 MB it wrote and read the same pages over
                    // and over (measured with 150,000 rows, 2026-12-26: half the time with 16). The writing connection's only.
                    override fun onOpen(db: SupportSQLiteDatabase) = db.execSQL("PRAGMA cache_size = -16000")
                })
                .build()

        /**
         * v5: resume points per profile. watch_progress is keyed by (playlistId, url): a Stremio
         * title's key is the same in every profile, so one person's progress showed in all of them.
         * A row with no playlist takes its details row's (or a channel with the same url's), else 0.
         * Also playlists.epgOverride (a guide address of the user's own).
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `watch_progress_new` (`url` TEXT NOT NULL, `positionMs` INTEGER NOT NULL, " +
                        "`durationMs` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `playlistId` INTEGER NOT NULL, " +
                        "`title` TEXT, `subtitle` TEXT, `poster` TEXT, `detailsChannelId` INTEGER, PRIMARY KEY(`playlistId`, `url`))"
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO watch_progress_new
                        (url, positionMs, durationMs, updatedAt, playlistId, title, subtitle, poster, detailsChannelId)
                    SELECT p.url, p.positionMs, p.durationMs, p.updatedAt,
                        COALESCE(
                            p.playlistId,
                            (SELECT c.playlistId FROM channels c WHERE c.id = p.detailsChannelId),
                            (SELECT c.playlistId FROM channels c WHERE c.url = p.url LIMIT 1),
                            0
                        ),
                        p.title, p.subtitle, p.poster, p.detailsChannelId
                    FROM watch_progress p
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE watch_progress")
                db.execSQL("ALTER TABLE watch_progress_new RENAME TO watch_progress")
                db.execSQL("ALTER TABLE playlists ADD COLUMN `epgOverride` TEXT")
            }
        }

        /**
         * v6 (R3-02), ADDITIVE ONLY: the title_facts table (B5) and channels.titleKey (P33), with
         * their indices. Nothing is copied, rewritten or dropped: facts and title keys fill in from
         * the next refresh and every meta fetched. Each statement matches app/schemas/.../6.json's
         * createSql exactly (Room compares the result with the entities on open), and
         * MigrationV6Test runs these very strings against 5.json and checks the result against
         * 6.json. No DEFAULT on titleKey: Room compares a column's default only when the entity
         * declares one.
         */
        val SQL_5_6: List<String> = listOf(
            "CREATE TABLE IF NOT EXISTS `title_facts` (`owner` INTEGER NOT NULL, `url` TEXT NOT NULL, " +
                "`imdbId` TEXT, `year` INTEGER, `yearEnd` INTEGER, `genres` TEXT, `description` TEXT, " +
                "`runtimeMin` INTEGER, `imdbRating` TEXT, `certification` TEXT, `status` TEXT, `awards` TEXT, " +
                "`country` TEXT, `releasedMs` INTEGER, `nextAirMs` INTEGER, `lastAirMs` INTEGER, `people` TEXT, " +
                "`depth` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`owner`, `url`))",
            "CREATE INDEX IF NOT EXISTS `index_title_facts_imdbId` ON `title_facts` (`imdbId`)",
            "ALTER TABLE `channels` ADD COLUMN `titleKey` TEXT",
            "CREATE INDEX IF NOT EXISTS `index_channels_playlistId_kind_titleKey` ON `channels` (`playlistId`, `kind`, `titleKey`)",
        )

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (sql in SQL_5_6) db.execSQL(sql)
            }
        }

        /**
         * v7: a long IPTV playlist's pages without reading the whole list for each row (the owner, 2026-12-26: a minute from
         * Stremio to IPTV and back). 200,000 rows: the newest 251 ms -> 1, the best rated 238 -> 1, the categories 628 -> 149,
         * the favourites 600 -> 1 (nine such questions on one page), a category opened 564 -> 4.
         * Nothing is taken away: one column more, worked out from the rating that is there, and the indexes made anew.
         */
        internal val SQL_6_7 = listOf(
            "ALTER TABLE `channels` ADD COLUMN `score` REAL",
            "UPDATE `channels` SET `score` = CAST(`rating` AS REAL) WHERE `rating` IS NOT NULL AND `rating` != ''",
            "DROP INDEX IF EXISTS `index_channels_playlistId_kind_groupTitle`",
            "CREATE INDEX IF NOT EXISTS `index_channels_playlistId_kind_groupTitle_position` ON `channels` (`playlistId`, `kind`, `groupTitle`, `position`)",
            "CREATE INDEX IF NOT EXISTS `index_channels_playlistId_url` ON `channels` (`playlistId`, `url`)",
            "CREATE INDEX IF NOT EXISTS `index_channels_playlistId_kind_addedAt_position` ON `channels` (`playlistId` ASC, `kind` ASC, `addedAt` DESC, `position` ASC)",
            "CREATE INDEX IF NOT EXISTS `index_channels_playlistId_kind_score_position` ON `channels` (`playlistId` ASC, `kind` ASC, `score` DESC, `position` ASC)",
        )

        internal const val SQL_7_8 =
            "CREATE TABLE IF NOT EXISTS `hidden_groups` (`playlistId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `name` TEXT NOT NULL, PRIMARY KEY(`playlistId`, `kind`, `name`))"

        /** v8: filled from the settings at the app's start (CategoryPrefs.mirror). */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL(SQL_7_8)
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (sql in SQL_6_7) db.execSQL(sql)
            }
        }
    }
}
