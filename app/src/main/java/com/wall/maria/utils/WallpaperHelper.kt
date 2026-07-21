package com.wall.maria.utils

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import androidx.documentfile.provider.DocumentFile
import com.wall.maria.data.WallpaperConfig
import com.wall.maria.wallpaper.DoubleTapWallpaperService
import kotlin.math.max
import kotlin.math.min

data class LiveWallpaperState(
    val imageUri: String?,
    val fitMode: Int,
    val revision: Long
)

object WallpaperHelper {
    private const val LIVE_WALLPAPER_PREFS = "live_wallpaper_state"
    private const val KEY_IMAGE_URI = "image_uri"
    private const val KEY_FIT_MODE = "fit_mode"
    private const val KEY_REVISION = "revision"

    private val liveStateLock = Any()

    fun registerLiveWallpaperStateListener(
        context: Context,
        listener: SharedPreferences.OnSharedPreferenceChangeListener
    ): SharedPreferences {
        val preferences = context.getSharedPreferences(LIVE_WALLPAPER_PREFS, Context.MODE_PRIVATE)
        preferences.registerOnSharedPreferenceChangeListener(listener)
        return preferences
    }

    fun unregisterLiveWallpaperStateListener(
        preferences: SharedPreferences,
        listener: SharedPreferences.OnSharedPreferenceChangeListener
    ) {
        preferences.unregisterOnSharedPreferenceChangeListener(listener)
    }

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

    fun toCandidate(file: DocumentFile): WallpaperCandidate {
        return WallpaperCandidate(
            uri = file.uri.toString(),
            name = file.name ?: "未命名图片",
            lastModified = file.lastModified()
        )
    }

    fun applyWallpaper(
        context: Context,
        imageUri: Uri,
        target: Int,
        fitMode: Int
    ): Boolean {
        return try {
            val wallpaperManager = WallpaperManager.getInstance(context)

            val liveWallpaperHandlesHome = target != WallpaperConfig.APPLY_LOCK &&
                isDoubleTapWallpaperActive(context)
            if (liveWallpaperHandlesHome) {
                // Start the visible home-screen change before the slower lock-screen update.
                prepareLiveWallpaper(context, imageUri.toString(), fitMode)
            }
            val needsStaticHome = target != WallpaperConfig.APPLY_LOCK && !liveWallpaperHandlesHome
            val needsStaticLock = target != WallpaperConfig.APPLY_HOME
            if (needsStaticHome || needsStaticLock) {
                val (width, height) = getScreenSize(context)
                val bitmap = renderBitmap(context, imageUri, width, height, fitMode)
                    ?: return false
                try {
                    if (needsStaticHome) {
                        wallpaperManager.setBitmap(
                            bitmap,
                            null,
                            true,
                            WallpaperManager.FLAG_SYSTEM
                        )
                    }
                    if (needsStaticLock) {
                        wallpaperManager.setBitmap(
                            bitmap,
                            null,
                            true,
                            WallpaperManager.FLAG_LOCK
                        )
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun applyLockWallpaper(context: Context, imageUri: Uri, fitMode: Int): Boolean {
        return try {
            val (width, height) = getScreenSize(context)
            val bitmap = renderBitmap(context, imageUri, width, height, fitMode)
                ?: return false
            try {
                applyLockBitmap(context, bitmap)
            } finally {
                bitmap.recycle()
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun applyLockBitmap(context: Context, bitmap: Bitmap): Boolean {
        return try {
            WallpaperManager.getInstance(context).setBitmap(
                bitmap,
                null,
                true,
                WallpaperManager.FLAG_LOCK
            )
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun prepareLiveWallpaper(
        context: Context,
        imageUri: String?,
        fitMode: Int
    ) {
        val preferences = context.getSharedPreferences(LIVE_WALLPAPER_PREFS, Context.MODE_PRIVATE)
        synchronized(liveStateLock) {
            val currentRevision = preferences.getLong(KEY_REVISION, 0L)
            val nextRevision = if (currentRevision == Long.MAX_VALUE) 1L else currentRevision + 1L
            preferences.edit()
                .apply {
                    if (imageUri == null) remove(KEY_IMAGE_URI) else putString(KEY_IMAGE_URI, imageUri)
                    putInt(KEY_FIT_MODE, fitMode)
                    putLong(KEY_REVISION, nextRevision)
                }
                .commit()
        }
    }

    fun getLiveWallpaperState(context: Context): LiveWallpaperState {
        val preferences = context.getSharedPreferences(LIVE_WALLPAPER_PREFS, Context.MODE_PRIVATE)
        return LiveWallpaperState(
            imageUri = preferences.getString(KEY_IMAGE_URI, null),
            fitMode = preferences.getInt(KEY_FIT_MODE, WallpaperConfig.FIT_CENTER_CROP),
            revision = preferences.getLong(KEY_REVISION, 0L)
        )
    }

    fun isDoubleTapWallpaperActive(context: Context): Boolean {
        val info = WallpaperManager.getInstance(context).wallpaperInfo ?: return false
        val expected = ComponentName(context, DoubleTapWallpaperService::class.java)
        return info.packageName == expected.packageName && info.serviceName == expected.className
    }

    fun renderBitmap(
        context: Context,
        imageUri: Uri,
        width: Int,
        height: Int,
        fitMode: Int
    ): Bitmap? {
        if (width <= 0 || height <= 0) return null
        val source = decodeSampledBitmap(context, imageUri, width, height) ?: return null
        return try {
            val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            canvas.drawColor(Color.BLACK)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            val sourceRect = Rect(0, 0, source.width, source.height)
            val destination = destinationRect(source.width, source.height, width, height, fitMode)
            canvas.drawBitmap(source, sourceRect, destination, paint)
            output
        } finally {
            source.recycle()
        }
    }

    internal fun destinationRect(
        sourceWidth: Int,
        sourceHeight: Int,
        targetWidth: Int,
        targetHeight: Int,
        fitMode: Int
    ): RectF {
        if (fitMode == WallpaperConfig.FIT_STRETCH) {
            return RectF(0f, 0f, targetWidth.toFloat(), targetHeight.toFloat())
        }

        val widthScale = targetWidth.toFloat() / sourceWidth
        val heightScale = targetHeight.toFloat() / sourceHeight
        val scale = if (fitMode == WallpaperConfig.FIT_INSIDE) {
            min(widthScale, heightScale)
        } else {
            max(widthScale, heightScale)
        }
        val scaledWidth = sourceWidth * scale
        val scaledHeight = sourceHeight * scale
        val left = (targetWidth - scaledWidth) / 2f
        val top = (targetHeight - scaledHeight) / 2f
        return RectF(left, top, left + scaledWidth, top + scaledHeight)
    }

    private fun getScreenSize(context: Context): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            return bounds.width() to bounds.height()
        }
        val metrics = context.resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
    }

    private fun decodeSampledBitmap(
        context: Context,
        uri: Uri,
        targetWidth: Int,
        targetHeight: Int
    ): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
                calculateSampleSize(
                    info.size.width,
                    info.size.height,
                    targetWidth,
                    targetHeight
                ).takeIf { it > 1 }?.let(decoder::setTargetSampleSize)
            }
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateSampleSize(
                bounds.outWidth,
                bounds.outHeight,
                targetWidth,
                targetHeight
            )
        }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }

    private fun calculateSampleSize(
        sourceWidth: Int,
        sourceHeight: Int,
        targetWidth: Int,
        targetHeight: Int
    ): Int {
        var sampleSize = 1
        while (sourceWidth / (sampleSize * 2) >= targetWidth &&
            sourceHeight / (sampleSize * 2) >= targetHeight
        ) {
            sampleSize *= 2
        }
        return sampleSize
    }
}
