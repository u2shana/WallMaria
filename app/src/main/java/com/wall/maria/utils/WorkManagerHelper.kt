package com.wall.maria.utils

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.wall.maria.worker.WallpaperWorker

object WorkManagerHelper {
    private const val IMMEDIATE_WORK_NAME = "ImmediateWallpaperChangerWork"

    fun enqueueImmediateWallpaperChange(context: Context, trigger: ChangeTrigger) {
        val request = OneTimeWorkRequestBuilder<WallpaperWorker>()
            .setInputData(triggerData(trigger))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    private fun triggerData(trigger: ChangeTrigger): Data {
        return Data.Builder()
            .putString(WallpaperWorker.KEY_TRIGGER, trigger.name)
            .build()
    }
}
