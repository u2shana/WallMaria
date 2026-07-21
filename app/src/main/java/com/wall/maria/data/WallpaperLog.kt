package com.wall.maria.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "wallpaper_logs")
data class WallpaperLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val fileName: String,
    val fileUri: String,
    val applyTarget: String, // "主屏幕", "锁定屏幕", "主屏幕与锁定屏幕"
    val status: String // "成功", "失败: <错误消息>"
)
