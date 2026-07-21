package com.wall.maria.utils

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat

object WallpaperNotificationHelper {
    private const val CHANNEL_ID = "wallpaper_changer_channel"
    private const val NOTIFICATION_ID = 1024

    fun show(context: Context, fileName: String, trigger: ChangeTrigger) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "壁纸更换通知",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "更新壁纸时展示背景通知"
                    setShowBadge(false)
                }
            )
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setContentTitle("壁纸已更换")
            .setContentText("${trigger.logLabel}: $fileName")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }
}
