package com.example.nightjournal.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [JournalEntry::class, ActivityButton::class, BenchmarkRun::class],
    version = 5,
    exportSchema = false
)
abstract class JournalDatabase : RoomDatabase() {

    abstract fun journalDao(): JournalDao
    abstract fun benchmarkDao(): BenchmarkDao

    companion object {
        @Volatile
        private var INSTANCE: JournalDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE journal_entries ADD COLUMN voiceNotePath TEXT"
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE journal_entries ADD COLUMN transcribedText TEXT"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("DROP TABLE IF EXISTS voice_notes")
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS activity_buttons (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        label TEXT NOT NULL,
                        emoji TEXT NOT NULL DEFAULT '',
                        color TEXT NOT NULL DEFAULT '#6366F1',
                        sortOrder INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS benchmark_runs (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        timestamp TEXT NOT NULL,
                        operation TEXT NOT NULL,
                        model TEXT NOT NULL,
                        inputChars INTEGER NOT NULL DEFAULT 0,
                        outputChars INTEGER NOT NULL DEFAULT 0,
                        wallMs INTEGER NOT NULL DEFAULT 0,
                        ttftMs INTEGER NOT NULL DEFAULT 0,
                        tokensPerSec REAL NOT NULL DEFAULT 0,
                        coldStartMs INTEGER NOT NULL DEFAULT 0,
                        peakDeltaPssKb INTEGER NOT NULL DEFAULT 0,
                        batteryDrainUAh INTEGER NOT NULL DEFAULT -1,
                        thermalStatus INTEGER NOT NULL DEFAULT 0,
                        availMemMb INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
            }
        }

        fun getInstance(context: Context): JournalDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    JournalDatabase::class.java,
                    "night_journal.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
