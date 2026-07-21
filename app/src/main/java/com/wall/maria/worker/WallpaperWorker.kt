package com.wall.maria.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.wall.maria.data.AppDatabase
import com.wall.maria.data.WallpaperRepository
import com.wall.maria.utils.ChangeResult
import com.wall.maria.utils.ChangeTrigger
import com.wall.maria.utils.WallpaperChangeExecutor
import com.wall.maria.utils.WallpaperNotificationHelper

class WallpaperWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val database = AppDatabase.getDatabase(applicationContext)
        val repository = WallpaperRepository(database.wallpaperDao())
        val trigger = runCatching {
            ChangeTrigger.valueOf(inputData.getString(KEY_TRIGGER) ?: ChangeTrigger.UNLOCK.name)
        }.getOrDefault(ChangeTrigger.UNLOCK)

        // Automatic minute-based changes are owned exclusively by WallpaperMinuteWorker.
        if (trigger == ChangeTrigger.AUTO) return Result.success()

        return when (val result = WallpaperChangeExecutor.applyNext(
            applicationContext,
            repository,
            trigger
        )) {
            is ChangeResult.Applied -> {
                if (repository.getConfig().isChangeNotificationEnabled) {
                    WallpaperNotificationHelper.show(applicationContext, result.fileName, trigger)
                }
                Result.success()
            }
            else -> Result.success()
        }
    }

    companion object {
        const val KEY_TRIGGER = "change_trigger"
    }
}
