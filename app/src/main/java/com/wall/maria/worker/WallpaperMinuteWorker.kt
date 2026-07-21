package com.wall.maria.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.wall.maria.data.AppDatabase
import com.wall.maria.data.WallpaperConfig
import com.wall.maria.data.WallpaperRepository
import com.wall.maria.utils.ChangeResult
import com.wall.maria.utils.ChangeTrigger
import com.wall.maria.utils.WallpaperChangeExecutor
import com.wall.maria.utils.WallpaperMinuteTimer
import com.wall.maria.utils.WallpaperNotificationHelper
import kotlinx.coroutines.CancellationException

class WallpaperMinuteWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val repository = WallpaperRepository(
            AppDatabase.getDatabase(applicationContext).wallpaperDao()
        )
        val scheduleVersion = inputData.getLong(KEY_SCHEDULE_VERSION, INVALID_VERSION)
        val initialConfig = repository.getConfig()

        if (!initialConfig.matches(scheduleVersion)) {
            return Result.success()
        }

        val claimed = WallpaperMinuteTimer.claimIfDue(
            context = applicationContext,
            config = initialConfig,
            initializeMissingAsDue = true
        )
        if (!claimed) {
            WallpaperMinuteTimer.scheduleNext(
                context = applicationContext,
                intervalMinutes = initialConfig.timerIntervalMinutes,
                scheduleVersion = scheduleVersion
            )
            return Result.success()
        }

        val result = try {
            WallpaperChangeExecutor.applyNext(
                context = applicationContext,
                repository = repository,
                trigger = ChangeTrigger.AUTO,
                expectedTimerScheduleVersion = scheduleVersion
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            ChangeResult.Failed(fileName = "定时更换")
        }
        val notificationEnabled = runCatching {
            repository.getConfig().isChangeNotificationEnabled
        }.getOrDefault(false)
        if (result is ChangeResult.Applied && notificationEnabled) {
            runCatching {
                WallpaperNotificationHelper.show(
                    applicationContext,
                    result.fileName,
                    ChangeTrigger.AUTO
                )
            }
        }

        val latestConfig = runCatching { repository.getConfig() }.getOrNull()
        if (!isStopped && latestConfig?.matches(scheduleVersion) == true) {
            WallpaperMinuteTimer.scheduleNext(
                context = applicationContext,
                intervalMinutes = latestConfig.timerIntervalMinutes,
                scheduleVersion = scheduleVersion
            )
        }
        return Result.success()
    }

    private fun WallpaperConfig.matches(scheduleVersion: Long): Boolean {
        return scheduleVersion != INVALID_VERSION &&
            timerScheduleVersion == scheduleVersion &&
            isAutoChangeEnabled &&
            !folderUri.isNullOrEmpty()
    }

    companion object {
        const val KEY_SCHEDULE_VERSION = "minute_timer_schedule_version"
        private const val INVALID_VERSION = Long.MIN_VALUE
    }
}
