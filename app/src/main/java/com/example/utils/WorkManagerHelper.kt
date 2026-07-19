package com.example.utils

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.worker.WallpaperWorker
import java.util.concurrent.TimeUnit

object WorkManagerHelper {
    private const val WORK_NAME = "PeriodicWallpaperChangerWork"

    fun scheduleWallpaperChanger(context: Context, intervalMinutes: Int) {
        val workManager = WorkManager.getInstance(context)
        
        if (intervalMinutes <= 0) {
            workManager.cancelUniqueWork(WORK_NAME)
            return
        }

        // WorkManager minimum periodic interval is 15 minutes by Android specification
        val minutes = intervalMinutes.coerceAtLeast(15)
        
        val periodicRequest = PeriodicWorkRequestBuilder<WallpaperWorker>(
            minutes.toLong(), TimeUnit.MINUTES
        )
        .build()

        workManager.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            periodicRequest
        )
    }

    fun cancelWallpaperChanger(context: Context) {
        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork(WORK_NAME)
    }
}
