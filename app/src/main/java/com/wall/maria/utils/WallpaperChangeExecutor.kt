package com.wall.maria.utils

import android.content.Context
import com.wall.maria.data.WallpaperConfig
import com.wall.maria.data.WallpaperLog
import com.wall.maria.data.WallpaperRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class ChangeTrigger(val logLabel: String) {
    MANUAL("点击更换"),
    AUTO("定时自动"),
    UNLOCK("解锁后自动"),
    DOUBLE_TAP("桌面双击")
}

sealed interface ChangeResult {
    data class Applied(val fileName: String, val fileUri: String) : ChangeResult
    data object Skipped : ChangeResult
    data object NoImages : ChangeResult
    data class Failed(val fileName: String, val reason: String? = null) : ChangeResult
}

object WallpaperChangeExecutor {
    private val mutex = Mutex()

    suspend fun applyNext(
        context: Context,
        repository: WallpaperRepository,
        trigger: ChangeTrigger,
        expectedTimerScheduleVersion: Long? = null
    ): ChangeResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val config = repository.getConfig()
            val timerVersionChanged = trigger == ChangeTrigger.AUTO &&
                expectedTimerScheduleVersion != null &&
                config.timerScheduleVersion != expectedTimerScheduleVersion
            if (timerVersionChanged || !isEnabled(config, trigger) || config.folderUri.isNullOrEmpty()) {
                return@withContext ChangeResult.Skipped
            }

            try {
                // AUTO used to force-refresh the whole SAF tree every run; after Doze wake that
                // scan alone can delay the visible change by seconds. Prefer cache/TTL.
                val candidates = if (
                    trigger == ChangeTrigger.DOUBLE_TAP || trigger == ChangeTrigger.UNLOCK
                ) {
                    WallpaperCatalog.getCachedCandidates(context, config.folderUri)
                } else {
                    WallpaperCatalog.getCandidates(context, config.folderUri)
                }
                if (candidates.isEmpty()) {
                    repository.insertLog(
                        WallpaperLog(
                            fileName = "无",
                            fileUri = "",
                            applyTarget = getTargetName(config.applyTarget),
                            status = "失败: 选定文件夹中没有找到任何图片"
                        )
                    )
                    return@withContext ChangeResult.NoImages
                }

                val selection = WallpaperSelector.selectNext(candidates, config)
                    ?: return@withContext ChangeResult.NoImages
                val candidate = selection.candidate
                val success = WallpaperHelper.applyWallpaper(
                    context = context,
                    imageUri = android.net.Uri.parse(candidate.uri),
                    target = config.applyTarget,
                    fitMode = config.fitMode
                )

                if (success) {
                    repository.updateAppliedWallpaper(
                        uri = candidate.uri,
                        name = candidate.name,
                        shufflePlayedUris = selection.shufflePlayedUris
                    )
                    repository.insertLog(
                        WallpaperLog(
                            fileName = candidate.name,
                            fileUri = candidate.uri,
                            applyTarget = getTargetName(config.applyTarget),
                            status = "成功 (${trigger.logLabel})"
                        )
                    )
                    ChangeResult.Applied(candidate.name, candidate.uri)
                } else {
                    repository.insertLog(
                        WallpaperLog(
                            fileName = candidate.name,
                            fileUri = candidate.uri,
                            applyTarget = getTargetName(config.applyTarget),
                            status = "失败: 应用壁纸时发生错误 (${trigger.logLabel})"
                        )
                    )
                    ChangeResult.Failed(candidate.name)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                repository.insertLog(
                    WallpaperLog(
                        fileName = "自动应用异常",
                        fileUri = "",
                        applyTarget = getTargetName(config.applyTarget),
                        status = "失败: ${e.localizedMessage ?: "未知错误"}"
                    )
                )
                ChangeResult.Failed("未命名图片", e.localizedMessage)
            }
        }
    }

    suspend fun applySpecific(
        context: Context,
        repository: WallpaperRepository,
        uri: android.net.Uri,
        name: String
    ): ChangeResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val config = repository.getConfig()
            val success = WallpaperHelper.applyWallpaper(
                context,
                uri,
                config.applyTarget,
                config.fitMode
            )
            val nextPlayed = if (config.changeOrder == WallpaperConfig.ORDER_SHUFFLE) {
                WallpaperSelector.markAsPlayed(config.shufflePlayedUris, uri.toString())
            } else {
                config.shufflePlayedUris
            }
            if (success) {
                repository.updateAppliedWallpaper(
                    uri = uri.toString(),
                    name = name,
                    shufflePlayedUris = nextPlayed
                )
                repository.insertLog(
                    WallpaperLog(
                        fileName = name,
                        fileUri = uri.toString(),
                        applyTarget = getTargetName(config.applyTarget),
                        status = "成功 (指定设置)"
                    )
                )
                ChangeResult.Applied(name, uri.toString())
            } else {
                repository.insertLog(
                    WallpaperLog(
                        fileName = name,
                        fileUri = uri.toString(),
                        applyTarget = getTargetName(config.applyTarget),
                        status = "失败 (指定设置错误)"
                    )
                )
                ChangeResult.Failed(name)
            }
        }
    }

    private fun isEnabled(config: WallpaperConfig, trigger: ChangeTrigger): Boolean {
        return when (trigger) {
            ChangeTrigger.MANUAL -> true
            ChangeTrigger.AUTO -> config.isAutoChangeEnabled
            ChangeTrigger.UNLOCK -> config.isUnlockChangeEnabled
            ChangeTrigger.DOUBLE_TAP -> config.isDoubleTapChangeEnabled
        }
    }

    private fun getTargetName(target: Int): String {
        return when (target) {
            WallpaperConfig.APPLY_HOME -> "仅主屏幕"
            WallpaperConfig.APPLY_LOCK -> "仅锁定屏幕"
            else -> "主屏幕与锁定屏幕"
        }
    }
}
