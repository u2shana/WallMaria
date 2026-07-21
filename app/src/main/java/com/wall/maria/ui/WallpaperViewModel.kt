package com.wall.maria.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wall.maria.data.AppDatabase
import com.wall.maria.data.WallpaperConfig
import com.wall.maria.data.WallpaperLog
import com.wall.maria.data.WallpaperRepository
import com.wall.maria.service.UnlockMonitorService
import com.wall.maria.utils.ChangeResult
import com.wall.maria.utils.ChangeTrigger
import com.wall.maria.utils.WallpaperChangeExecutor
import com.wall.maria.utils.WallpaperCatalog
import com.wall.maria.utils.WallpaperHelper
import com.wall.maria.utils.WallpaperMinuteTimer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WallpaperViewModel(application: Application) : AndroidViewModel(application) {
    private val database = AppDatabase.getDatabase(application)
    private val repository = WallpaperRepository(database.wallpaperDao())

    val configState: StateFlow<WallpaperConfig?> = repository.configFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val logsState: StateFlow<List<WallpaperLog>> = repository.logsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _scannedWallpapers = MutableStateFlow<List<DocumentFile>>(emptyList())
    val scannedWallpapers: StateFlow<List<DocumentFile>> = _scannedWallpapers.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _uiEvent = MutableSharedFlow<UserEvent>()
    val uiEvent: SharedFlow<UserEvent> = _uiEvent.asSharedFlow()

    sealed interface UserEvent {
        data class ShowSnackbar(val message: String) : UserEvent
        data object LaunchDoubleTapWallpaperSetup : UserEvent
    }

    init {
        viewModelScope.launch {
            var lastUnlockEnabled: Boolean? = null
            var minuteTimerRestored = false
            repository.configFlow.collect { config ->
                if (config == null) return@collect

                if (!minuteTimerRestored) {
                    WallpaperMinuteTimer.restore(getApplication(), config)
                    minuteTimerRestored = true
                }

                val unlockEnabled = config.isUnlockChangeEnabled
                if (lastUnlockEnabled != unlockEnabled) {
                    UnlockMonitorService.setEnabled(getApplication(), unlockEnabled)
                    lastUnlockEnabled = unlockEnabled
                }

                if (!config.folderUri.isNullOrEmpty() &&
                    scannedWallpapers.value.isEmpty() &&
                    !_isScanning.value
                ) {
                    scanFolder(config.folderUri)
                }
            }
        }
    }

    fun onFolderSelected(uri: Uri, folderName: String?) {
        val context = getApplication<Application>()
        try {
            // Request persistable permission so we can read it in the background worker
            val takeFlags: Int = Intent.FLAG_GRANT_READ_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, takeFlags)

            viewModelScope.launch {
                val currentConfig = repository.getConfig()
                val updatedConfig = currentConfig.copy(
                    folderUri = uri.toString(),
                    folderName = folderName ?: "壁纸文件夹",
                    lastAppliedWallpaperUri = null,
                    lastAppliedWallpaperName = null,
                    shufflePlayedUris = "[]",
                    timerScheduleVersion = if (currentConfig.isAutoChangeEnabled) {
                        WallpaperMinuteTimer.nextScheduleVersion(currentConfig.timerScheduleVersion)
                    } else {
                        currentConfig.timerScheduleVersion
                    }
                )
                repository.saveConfig(updatedConfig)
                
                _uiEvent.emit(UserEvent.ShowSnackbar("成功选择文件夹: ${updatedConfig.folderName}"))
                scanFolder(uri.toString())
                
                if (updatedConfig.isAutoChangeEnabled) {
                    WallpaperMinuteTimer.restart(context, updatedConfig)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            viewModelScope.launch {
                _uiEvent.emit(UserEvent.ShowSnackbar("无法授权访问文件夹，请确保您选择了一个正常的系统目录。"))
            }
        }
    }

    fun scanFolder(uriStr: String) {
        viewModelScope.launch {
            _isScanning.value = true
            val context = getApplication<Application>()
            val images = withContext(Dispatchers.IO) {
                try {
                    WallpaperCatalog.getImages(context, uriStr, forceRefresh = true)
                } catch (e: Exception) {
                    e.printStackTrace()
                    emptyList()
                }
            }
            _scannedWallpapers.value = images
            _isScanning.value = false
        }
    }

    fun setTimerInterval(minutes: Int) {
        viewModelScope.launch {
            val currentConfig = repository.getConfig()
            val validMinutes = WallpaperMinuteTimer.normalizeInterval(minutes)
            val updatedConfig = currentConfig.copy(
                timerIntervalMinutes = validMinutes,
                timerScheduleVersion = WallpaperMinuteTimer.nextScheduleVersion(
                    currentConfig.timerScheduleVersion
                )
            )
            repository.saveConfig(updatedConfig)

            if (updatedConfig.isAutoChangeEnabled && !updatedConfig.folderUri.isNullOrEmpty()) {
                WallpaperMinuteTimer.restart(getApplication(), updatedConfig)
                _uiEvent.emit(UserEvent.ShowSnackbar("刷新周期已配置为 ${validMinutes} 分钟"))
            } else {
                WallpaperMinuteTimer.stop(getApplication())
                _uiEvent.emit(UserEvent.ShowSnackbar("刷新周期设置为 ${validMinutes} 分钟"))
            }
        }
    }

    fun setChangeOrder(order: Int) {
        viewModelScope.launch {
            val currentConfig = repository.getConfig()
            repository.saveConfig(
                currentConfig.copy(changeOrder = order, shufflePlayedUris = "[]")
            )
            _uiEvent.emit(UserEvent.ShowSnackbar("更换顺序已更新"))
        }
    }

    fun setFitMode(mode: Int) {
        viewModelScope.launch {
            val currentConfig = repository.getConfig()
            repository.saveConfig(currentConfig.copy(fitMode = mode))
            WallpaperHelper.prepareLiveWallpaper(
                getApplication(),
                currentConfig.lastAppliedWallpaperUri,
                mode
            )
            _uiEvent.emit(UserEvent.ShowSnackbar("图片适配模式已更新"))
        }
    }

    fun toggleUnlockChange(enabled: Boolean) {
        viewModelScope.launch {
            val currentConfig = repository.getConfig()
            if (enabled && currentConfig.folderUri.isNullOrEmpty()) {
                _uiEvent.emit(UserEvent.ShowSnackbar("请先配置壁纸文件夹"))
                return@launch
            }
            // Service start/stop is driven only by configFlow when the flag actually changes.
            repository.saveConfig(currentConfig.copy(isUnlockChangeEnabled = enabled))
            _uiEvent.emit(
                UserEvent.ShowSnackbar(if (enabled) "解锁后更换已开启" else "解锁后更换已关闭")
            )
        }
    }

    fun toggleDoubleTapChange(enabled: Boolean) {
        viewModelScope.launch {
            val currentConfig = repository.getConfig()
            if (enabled && currentConfig.folderUri.isNullOrEmpty()) {
                _uiEvent.emit(UserEvent.ShowSnackbar("请先配置壁纸文件夹"))
                return@launch
            }
            repository.saveConfig(currentConfig.copy(isDoubleTapChangeEnabled = enabled))
            if (enabled) {
                WallpaperHelper.prepareLiveWallpaper(
                    getApplication(),
                    currentConfig.lastAppliedWallpaperUri,
                    currentConfig.fitMode
                )
                if (WallpaperHelper.isDoubleTapWallpaperActive(getApplication())) {
                    _uiEvent.emit(UserEvent.ShowSnackbar("桌面双击更换已开启"))
                } else {
                    _uiEvent.emit(UserEvent.LaunchDoubleTapWallpaperSetup)
                }
            } else {
                _uiEvent.emit(UserEvent.ShowSnackbar("桌面双击更换已关闭"))
            }
        }
    }

    fun toggleChangeNotifications(enabled: Boolean) {
        viewModelScope.launch {
            val currentConfig = repository.getConfig()
            repository.saveConfig(currentConfig.copy(isChangeNotificationEnabled = enabled))
            _uiEvent.emit(
                UserEvent.ShowSnackbar(if (enabled) "更换通知已开启" else "更换通知已关闭")
            )
        }
    }

    fun syncDoubleTapWallpaperState() {
        viewModelScope.launch {
            val currentConfig = repository.getConfig()
            if (!currentConfig.isDoubleTapChangeEnabled) return@launch
            val active = WallpaperHelper.isDoubleTapWallpaperActive(getApplication())
            if (!active) {
                repository.saveConfig(currentConfig.copy(isDoubleTapChangeEnabled = false))
                _uiEvent.emit(UserEvent.ShowSnackbar("未启用动态壁纸，桌面双击更换已关闭"))
            } else {
                _uiEvent.emit(UserEvent.ShowSnackbar("桌面双击更换已开启"))
            }
        }
    }

    fun setApplyTarget(target: Int) {
        viewModelScope.launch {
            val currentConfig = repository.getConfig()
            val updatedConfig = currentConfig.copy(applyTarget = target)
            repository.saveConfig(updatedConfig)
            _uiEvent.emit(UserEvent.ShowSnackbar("更换目标已设置为: ${getTargetName(target)}"))
        }
    }

    fun toggleAutoChange(enabled: Boolean) {
        viewModelScope.launch {
            val currentConfig = repository.getConfig()
            if (enabled && currentConfig.folderUri.isNullOrEmpty()) {
                _uiEvent.emit(UserEvent.ShowSnackbar("要启用定时更换，请先点击 “选择文件夹”"))
                return@launch
            }

            val updatedConfig = currentConfig.copy(
                isAutoChangeEnabled = enabled,
                timerIntervalMinutes = WallpaperMinuteTimer.normalizeInterval(
                    currentConfig.timerIntervalMinutes
                ),
                timerScheduleVersion = WallpaperMinuteTimer.nextScheduleVersion(
                    currentConfig.timerScheduleVersion
                )
            )
            repository.saveConfig(updatedConfig)

            val context = getApplication<Application>()
            if (enabled) {
                WallpaperMinuteTimer.restart(context, updatedConfig)
                _uiEvent.emit(UserEvent.ShowSnackbar("定时轮播已开启! (轮播间隔: ${updatedConfig.timerIntervalMinutes} 分钟)"))
            } else {
                WallpaperMinuteTimer.stop(context)
                _uiEvent.emit(UserEvent.ShowSnackbar("定时自动更换已关闭"))
            }
        }
    }

    fun changeWallpaperNow() {
        viewModelScope.launch {
            val currentConfig = repository.getConfig()
            if (currentConfig.folderUri.isNullOrEmpty()) {
                _uiEvent.emit(UserEvent.ShowSnackbar("请先配置壁纸文件夹"))
                return@launch
            }

            val context = getApplication<Application>()
            // Same gate as double-tap: ensure our live wallpaper is the active one.
            if (!WallpaperHelper.isDoubleTapWallpaperActive(context)) {
                WallpaperHelper.prepareLiveWallpaper(
                    context,
                    currentConfig.lastAppliedWallpaperUri,
                    currentConfig.fitMode
                )
                _uiEvent.emit(UserEvent.LaunchDoubleTapWallpaperSetup)
                return@launch
            }

            _uiEvent.emit(UserEvent.ShowSnackbar("正在设置下一张..."))
            when (val result = WallpaperChangeExecutor.applyNext(
                context, repository, ChangeTrigger.MANUAL
            )) {
                is ChangeResult.Applied -> {
                    _uiEvent.emit(UserEvent.ShowSnackbar("更换成功: ${result.fileName}"))
                    scanCurrentFolder()
                }
                ChangeResult.NoImages -> _uiEvent.emit(UserEvent.ShowSnackbar("所选文件夹中没有任何图片"))
                ChangeResult.Skipped -> _uiEvent.emit(UserEvent.ShowSnackbar("请先配置壁纸文件夹"))
                is ChangeResult.Failed -> _uiEvent.emit(UserEvent.ShowSnackbar("设置失败，请检查系统壁纸服务"))
            }
        }
    }

    fun applySpecificWallpaper(randomImage: DocumentFile) {
        viewModelScope.launch {
            val uri = randomImage.uri
            val name = randomImage.name ?: "未命名图片"

            _uiEvent.emit(UserEvent.ShowSnackbar("正在将 [ $name ] 设为壁纸..."))

            when (WallpaperChangeExecutor.applySpecific(getApplication(), repository, uri, name)) {
                is ChangeResult.Applied -> _uiEvent.emit(UserEvent.ShowSnackbar("更换成功! 已将 [ $name ] 设定为壁纸。"))
                else -> _uiEvent.emit(UserEvent.ShowSnackbar("设置失败。"))
            }
        }
    }

    private fun scanCurrentFolder() {
        val uri = configState.value?.folderUri ?: return
        scanFolder(uri)
    }

    fun clearLogHistory() {
        viewModelScope.launch {
            repository.clearLogs()
            _uiEvent.emit(UserEvent.ShowSnackbar("日志已全部清除"))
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
