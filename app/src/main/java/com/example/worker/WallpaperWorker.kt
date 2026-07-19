package com.example.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.AppDatabase
import com.example.data.WallpaperConfig
import com.example.data.WallpaperLog
import com.example.data.WallpaperRepository
import com.example.utils.WallpaperHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class WallpaperWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val database = AppDatabase.getDatabase(applicationContext)
        val repository = WallpaperRepository(database.wallpaperDao())
        
        val config = repository.getConfig()
        val folderUriStr = config.folderUri
        
        if (folderUriStr.isNullOrEmpty() || !config.isAutoChangeEnabled) {
            return@withContext Result.success()
        }
        
        try {
            val images = WallpaperHelper.listImageFiles(applicationContext, folderUriStr)
            if (images.isEmpty()) {
                repository.insertLog(
                    WallpaperLog(
                        fileName = "无",
                        fileUri = "",
                        applyTarget = getTargetName(config.applyTarget),
                        status = "失败: 选定文件夹中没有找到任何图片"
                    )
                )
                return@withContext Result.success()
            }
            
            // Pick a random image
            val randomImage = images.random()
            val uri = randomImage.uri
            val name = randomImage.name ?: "未命名图片"
            
            // Apply
            val success = WallpaperHelper.applyWallpaper(applicationContext, uri, config.applyTarget)
            
            if (success) {
                // Update config
                repository.saveConfig(
                    config.copy(
                        lastAppliedWallpaperUri = uri.toString(),
                        lastAppliedWallpaperName = name
                    )
                )
                
                // Insert log
                repository.insertLog(
                    WallpaperLog(
                        fileName = name,
                        fileUri = uri.toString(),
                        applyTarget = getTargetName(config.applyTarget),
                        status = "成功 (定时自动)"
                    )
                )
                
                // Show notification to user
                showNotification(name)
            } else {
                repository.insertLog(
                    WallpaperLog(
                        fileName = name,
                        fileUri = uri.toString(),
                        applyTarget = getTargetName(config.applyTarget),
                        status = "失败: 应用壁纸时发生错误"
                    )
                )
            }
            
            Result.success()
        } catch (e: Exception) {
            repository.insertLog(
                WallpaperLog(
                    fileName = "自动应用异常",
                    fileUri = "",
                    applyTarget = getTargetName(config.applyTarget),
                    status = "失败: ${e.localizedMessage ?: "未知错误"}"
                )
            )
            Result.failure()
        }
    }
    
    private fun getTargetName(target: Int): String {
        return when (target) {
            WallpaperConfig.APPLY_HOME -> "主屏幕"
            WallpaperConfig.APPLY_LOCK -> "锁定屏幕"
            else -> "主屏幕与锁定屏幕"
        }
    }
    
    private fun showNotification(fileName: String) {
        val channelId = "wallpaper_changer_channel"
        val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "壁纸更换通知",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "更新壁纸时展示背景通知"
            }
            notificationManager.createNotificationChannel(channel)
        }
        
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setContentTitle("壁纸已自动为您更换")
            .setContentText("最新壁纸: $fileName")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
            
        notificationManager.notify(1024, notification)
    }
}
