package com.wall.maria.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [WallpaperConfig::class, WallpaperLog::class], version = 4, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun wallpaperDao(): WallpaperDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "wallpaper_database"
                )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .fallbackToDestructiveMigration()
                .build()
                INSTANCE = instance
                instance
            }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE config ADD COLUMN changeOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE config ADD COLUMN fitMode INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE config ADD COLUMN isUnlockChangeEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE config ADD COLUMN isDoubleTapChangeEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE config ADD COLUMN shufflePlayedUris TEXT NOT NULL DEFAULT '[]'")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE config ADD COLUMN isChangeNotificationEnabled INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE config ADD COLUMN timerScheduleVersion INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
