package com.wall.maria.utils

import android.content.Context
import android.os.SystemClock
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Keeps the last SAF directory walk available while refreshing stale data off the change path. */
object WallpaperCatalog {
    private const val CACHE_TTL_MS = 60 * 60 * 1000L
    private const val PREFS_NAME = "wallpaper_catalog_snapshot"
    private const val KEY_FOLDER_URI = "folder_uri"
    private const val KEY_IMAGES = "images"
    private val refreshMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var refreshJob: Job? = null

    @Volatile
    private var cache: CacheEntry? = null
    @Volatile
    private var activeFolderUri: String? = null

    suspend fun getImages(
        context: Context,
        folderUri: String,
        forceRefresh: Boolean = false
    ): List<DocumentFile> {
        activeFolderUri = folderUri
        val now = SystemClock.elapsedRealtime()
        val current = cache
        if (!forceRefresh && current?.folderUri == folderUri) {
            if (now - current.scannedAtMs >= CACHE_TTL_MS) {
                refreshInBackground(context, folderUri)
            }
            return current.images
        }
        return refresh(context, folderUri)
    }

    suspend fun getCandidates(
        context: Context,
        folderUri: String,
        forceRefresh: Boolean = false
    ): List<WallpaperCandidate> {
        return getImages(context, folderUri, forceRefresh).map(WallpaperHelper::toCandidate)
    }

    /** Returns only the last saved snapshot. This path never walks the SAF tree. */
    fun getCachedCandidates(context: Context, folderUri: String): List<WallpaperCandidate> {
        val current = cache
        if (current?.folderUri == folderUri) {
            return current.images.map(WallpaperHelper::toCandidate)
        }

        val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (preferences.getString(KEY_FOLDER_URI, null) != folderUri) return emptyList()
        val array = runCatching { JSONArray(preferences.getString(KEY_IMAGES, "[]")) }
            .getOrDefault(JSONArray())
        return buildList(array.length()) {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val uri = item.optString("uri")
                if (uri.isNotEmpty()) {
                    add(
                        WallpaperCandidate(
                            uri = uri,
                            name = item.optString("name", "未命名图片"),
                            lastModified = item.optLong("lastModified", 0L)
                        )
                    )
                }
            }
        }
    }

    fun invalidate(folderUri: String? = null) {
        if (folderUri == null || cache?.folderUri == folderUri) {
            cache = null
            if (folderUri == null || activeFolderUri == folderUri) activeFolderUri = null
        }
    }

    private suspend fun refresh(context: Context, folderUri: String): List<DocumentFile> {
        return refreshMutex.withLock {
            val images = WallpaperHelper.listImageFiles(context.applicationContext, folderUri)
            if (activeFolderUri == folderUri) {
                cache = CacheEntry(folderUri, images, SystemClock.elapsedRealtime())
                persistSnapshot(context.applicationContext, folderUri, images)
            }
            images
        }
    }

    private fun persistSnapshot(
        context: Context,
        folderUri: String,
        images: List<DocumentFile>
    ) {
        val array = JSONArray()
        images.forEach { file ->
            array.put(
                JSONObject().apply {
                    put("uri", file.uri.toString())
                    put("name", file.name ?: "未命名图片")
                    put("lastModified", file.lastModified())
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FOLDER_URI, folderUri)
            .putString(KEY_IMAGES, array.toString())
            .apply()
    }

    private fun refreshInBackground(context: Context, folderUri: String) {
        synchronized(this) {
            if (refreshJob?.isActive == true) return
            refreshJob = scope.launch {
                try {
                    refresh(context, folderUri)
                } finally {
                    synchronized(this@WallpaperCatalog) { refreshJob = null }
                }
            }
        }
    }

    private data class CacheEntry(
        val folderUri: String,
        val images: List<DocumentFile>,
        val scannedAtMs: Long
    )
}
