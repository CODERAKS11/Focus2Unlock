package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [FocusSessionEntity::class, BlockCycleEntity::class, BlockedAppEntity::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun focusSessionDao(): FocusSessionDao
    abstract fun blockCycleDao(): BlockCycleDao
    abstract fun blockedAppDao(): BlockedAppDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN cycleId INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS block_cycles (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        windowStartMillis INTEGER NOT NULL,
                        windowEndMillis INTEGER NOT NULL,
                        requiredFocusSeconds INTEGER NOT NULL,
                        focusedSeconds INTEGER NOT NULL,
                        rewardEarnedSeconds INTEGER NOT NULL,
                        rewardUsedSeconds INTEGER NOT NULL,
                        rewardEndsAtMillis INTEGER NOT NULL,
                        stateName TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS blocked_apps (
                        packageName TEXT NOT NULL PRIMARY KEY,
                        displayLabel TEXT NOT NULL,
                        isBlocked INTEGER NOT NULL,
                        addedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "facedown_focus.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}
