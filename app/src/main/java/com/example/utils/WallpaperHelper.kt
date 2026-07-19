package com.example.utils

import android.app.WallpaperManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.documentfile.provider.DocumentFile
import com.example.data.WallpaperConfig

object WallpaperHelper {
    
    fun listImageFiles(context: Context, treeUriStr: String): List<DocumentFile> {
        val treeUri = Uri.parse(treeUriStr)
        val parentDir = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
        
        val imageFiles = mutableListOf<DocumentFile>()
        findImagesInDir(parentDir, imageFiles)
        return imageFiles
    }
    
    private fun findImagesInDir(dir: DocumentFile, resultList: MutableList<DocumentFile>) {
        if (!dir.isDirectory) return
        val files = dir.listFiles()
        for (file in files) {
            if (file.isDirectory) {
                findImagesInDir(file, resultList)
            } else {
                val mimeType = file.type
                val name = file.name?.lowercase() ?: ""
                
                val isImage = (mimeType != null && mimeType.startsWith("image/")) ||
                        name.endsWith(".jpg") || name.endsWith(".jpeg") ||
                        name.endsWith(".png") || name.endsWith(".webp") ||
                        name.endsWith(".bmp")
                
                if (isImage) {
                    resultList.add(file)
                }
            }
        }
    }

    fun applyWallpaper(context: Context, imageUri: Uri, target: Int): Boolean {
        return try {
            val wallpaperManager = WallpaperManager.getInstance(context)
            
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                if (target == WallpaperConfig.APPLY_BOTH) {
                    // Open stream for system screen
                    context.contentResolver.openInputStream(imageUri)?.use { stream ->
                        wallpaperManager.setStream(stream, null, true, WallpaperManager.FLAG_SYSTEM)
                    }
                    // Open stream for lock screen
                    context.contentResolver.openInputStream(imageUri)?.use { stream ->
                        wallpaperManager.setStream(stream, null, true, WallpaperManager.FLAG_LOCK)
                    }
                } else {
                    context.contentResolver.openInputStream(imageUri)?.use { stream ->
                        val flag = if (target == WallpaperConfig.APPLY_HOME) {
                            WallpaperManager.FLAG_SYSTEM
                        } else {
                            WallpaperManager.FLAG_LOCK
                        }
                        wallpaperManager.setStream(stream, null, true, flag)
                    }
                }
            } else {
                context.contentResolver.openInputStream(imageUri)?.use { stream ->
                    wallpaperManager.setStream(stream)
                }
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
}
