package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

@Database(
    entities = [
        SongEntity::class,
        PlaylistEntity::class,
        PlaylistSongCrossRef::class,
        PlaybackHistoryEntity::class,
        SpotifyAffinityEntity::class,
        CustomLyricsEntity::class,
        SongOverrideEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class MusicDatabase : RoomDatabase() {
    abstract fun musicDao(): MusicDao

    companion object {
        /**
         * Add one Migration per schema change, then bump `version` above.
         * Example for a new column added in version 8:
         *
         * val MIGRATION_7_8 = object : Migration(7, 8) {
         *     override fun migrate(db: SupportSQLiteDatabase) {
         *         db.execSQL("ALTER TABLE songs ADD COLUMN playCount INTEGER NOT NULL DEFAULT 0")
         *     }
         * }
         * and list it in MIGRATIONS.
         */
        val MIGRATIONS: Array<Migration> = arrayOf()

        @Volatile
        private var INSTANCE: MusicDatabase? = null

        fun getDatabase(context: Context): MusicDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    MusicDatabase::class.java,
                    "pulse_music_db"
                )
                    .addMigrations(*MIGRATIONS)
                    // Only databases from the early pre-release versions (1-6) may be reset.
                    // From version 7 onward user data (playlists, favorites, edits, lyrics)
                    // is preserved: every schema change MUST ship with a Migration below.
                    .fallbackToDestructiveMigrationFrom(1, 2, 3, 4, 5, 6)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
