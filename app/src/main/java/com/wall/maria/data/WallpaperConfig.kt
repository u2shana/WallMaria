package com.wall.maria.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "config")
data class WallpaperConfig(
    @PrimaryKey val id: Int = 1,
    val folderUri: String? = null,
    val folderName: String? = null,
    val timerIntervalMinutes: Int = 15, // Default is 15 minutes
    /** Changes whenever the minute timer is restarted, stopped, or its source changes. */
    val timerScheduleVersion: Long = 0L,
    val applyTarget: Int = APPLY_BOTH, // Default is both
    val isAutoChangeEnabled: Boolean = false,
    val lastAppliedWallpaperUri: String? = null,
    val lastAppliedWallpaperName: String? = null,
    val changeOrder: Int = ORDER_SHUFFLE,
    val fitMode: Int = FIT_CENTER_CROP,
    val isUnlockChangeEnabled: Boolean = false,
    val isDoubleTapChangeEnabled: Boolean = false,
    val isChangeNotificationEnabled: Boolean = false,
    val shufflePlayedUris: String = "[]"
) {
    companion object {
        const val APPLY_BOTH = 0
        const val APPLY_HOME = 1
        const val APPLY_LOCK = 2

        const val ORDER_SHUFFLE = 0
        const val ORDER_NAME_ASC = 1
        const val ORDER_NAME_DESC = 2
        const val ORDER_MODIFIED_ASC = 3
        const val ORDER_MODIFIED_DESC = 4

        const val FIT_CENTER_CROP = 0
        const val FIT_INSIDE = 1
        const val FIT_STRETCH = 2
    }
}
