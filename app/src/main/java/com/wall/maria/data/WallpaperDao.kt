package com.wall.maria.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WallpaperDao {
    @Query("SELECT * FROM config WHERE id = 1 LIMIT 1")
    fun getConfigFlow(): Flow<WallpaperConfig?>

    @Query("SELECT * FROM config WHERE id = 1 LIMIT 1")
    suspend fun getConfig(): WallpaperConfig?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveConfig(config: WallpaperConfig)

    @Query(
        """UPDATE config
           SET lastAppliedWallpaperUri = :uri,
               lastAppliedWallpaperName = :name,
               shufflePlayedUris = :shufflePlayedUris
           WHERE id = 1"""
    )
    suspend fun updateAppliedWallpaper(uri: String, name: String, shufflePlayedUris: String)

    @Query("SELECT * FROM wallpaper_logs ORDER BY timestamp DESC LIMIT 50")
    fun getLogsFlow(): Flow<List<WallpaperLog>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: WallpaperLog)

    @Query("DELETE FROM wallpaper_logs")
    suspend fun clearLogs()
}
