package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "config")
data class WallpaperConfig(
    @PrimaryKey val id: Int = 1,
    val folderUri: String? = null,
    val folderName: String? = null,
    val timerIntervalMinutes: Int = 15, // Default is 15 minutes
    val applyTarget: Int = APPLY_BOTH, // Default is both
    val isAutoChangeEnabled: Boolean = false,
    val lastAppliedWallpaperUri: String? = null,
    val lastAppliedWallpaperName: String? = null
) {
    companion object {
        const val APPLY_BOTH = 0
        const val APPLY_HOME = 1
        const val APPLY_LOCK = 2
    }
}
