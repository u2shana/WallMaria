package com.wall.maria.data

import kotlinx.coroutines.flow.Flow

class WallpaperRepository(private val dao: WallpaperDao) {
    val configFlow: Flow<WallpaperConfig?> = dao.getConfigFlow()
    val logsFlow: Flow<List<WallpaperLog>> = dao.getLogsFlow()

    suspend fun getConfig(): WallpaperConfig {
        return dao.getConfig() ?: WallpaperConfig()
    }

    suspend fun saveConfig(config: WallpaperConfig) {
        dao.saveConfig(config)
    }

    suspend fun updateAppliedWallpaper(uri: String, name: String, shufflePlayedUris: String) {
        dao.updateAppliedWallpaper(uri, name, shufflePlayedUris)
    }

    suspend fun insertLog(log: WallpaperLog) {
        dao.insertLog(log)
    }

    suspend fun clearLogs() {
        dao.clearLogs()
    }
}
