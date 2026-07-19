package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.WallpaperConfig
import com.example.data.WallpaperLog
import com.example.data.WallpaperRepository
import com.example.utils.WallpaperHelper
import com.example.utils.WorkManagerHelper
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
    }

    init {
        viewModelScope.launch {
            repository.configFlow.collect { config ->
                if (config != null && !config.folderUri.isNullOrEmpty()) {
                    if (scannedWallpapers.value.isEmpty() && !_isScanning.value) {
                        scanFolder(config.folderUri)
                    }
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
                    folderName = folderName ?: "壁纸文件夹"
                )
                repository.saveConfig(updatedConfig)
                
                _uiEvent.emit(UserEvent.ShowSnackbar("成功选择文件夹: ${updatedConfig.folderName}"))
                scanFolder(uri.toString())
                
                if (updatedConfig.isAutoChangeEnabled) {
                    WorkManagerHelper.scheduleWallpaperChanger(context, updatedConfig.timerIntervalMinutes)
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
                    WallpaperHelper.listImageFiles(context, uriStr)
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
            val updatedConfig = currentConfig.copy(timerIntervalMinutes = minutes)
            repository.saveConfig(updatedConfig)
            
            if (updatedConfig.isAutoChangeEnabled && !updatedConfig.folderUri.isNullOrEmpty()) {
                WorkManagerHelper.scheduleWallpaperChanger(getApplication(), minutes)
                _uiEvent.emit(UserEvent.ShowSnackbar("刷新周期已配置为 ${minutes} 分钟"))
            } else {
                _uiEvent.emit(UserEvent.ShowSnackbar("刷新周期设置为 ${minutes} 分钟"))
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

            val updatedConfig = currentConfig.copy(isAutoChangeEnabled = enabled)
            repository.saveConfig(updatedConfig)

            val context = getApplication<Application>()
            if (enabled) {
                WorkManagerHelper.scheduleWallpaperChanger(context, updatedConfig.timerIntervalMinutes)
                _uiEvent.emit(UserEvent.ShowSnackbar("定时轮播已开启! (轮播间隔: ${updatedConfig.timerIntervalMinutes} 分钟)"))
            } else {
                WorkManagerHelper.cancelWallpaperChanger(context)
                _uiEvent.emit(UserEvent.ShowSnackbar("定时自动更换已关闭"))
            }
        }
    }

    fun changeWallpaperNow() {
        viewModelScope.launch {
            val currentConfig = repository.getConfig()
            val folderUriStr = currentConfig.folderUri
            if (folderUriStr.isNullOrEmpty()) {
                _uiEvent.emit(UserEvent.ShowSnackbar("请先配置壁纸文件夹!"))
                return@launch
            }

            val images = _scannedWallpapers.value
            if (images.isEmpty()) {
                _isScanning.value = true
                val scanned = withContext(Dispatchers.IO) {
                    WallpaperHelper.listImageFiles(getApplication(), folderUriStr)
                }
                _scannedWallpapers.value = scanned
                _isScanning.value = false
                
                if (scanned.isEmpty()) {
                    _uiEvent.emit(UserEvent.ShowSnackbar("所选文件夹中没有任何图片!"))
                    return@launch
                }
            }

            val randomImage = _scannedWallpapers.value.random()
            val uri = randomImage.uri
            val name = randomImage.name ?: "未命名图片"

            _uiEvent.emit(UserEvent.ShowSnackbar("正在提取并设置新壁纸..."))

            val success = withContext(Dispatchers.IO) {
                WallpaperHelper.applyWallpaper(getApplication(), uri, currentConfig.applyTarget)
            }

            if (success) {
                val updatedConfig = currentConfig.copy(
                    lastAppliedWallpaperUri = uri.toString(),
                    lastAppliedWallpaperName = name
                )
                repository.saveConfig(updatedConfig)

                repository.insertLog(
                    WallpaperLog(
                        fileName = name,
                        fileUri = uri.toString(),
                        applyTarget = getTargetName(currentConfig.applyTarget),
                        status = "成功 (点击随机)"
                    )
                )
                _uiEvent.emit(UserEvent.ShowSnackbar("更换成功: $name"))
            } else {
                repository.insertLog(
                    WallpaperLog(
                        fileName = name,
                        fileUri = uri.toString(),
                        applyTarget = getTargetName(currentConfig.applyTarget),
                        status = "失败 (手动更换错误)"
                    )
                )
                _uiEvent.emit(UserEvent.ShowSnackbar("设置失败，请检查系统壁纸服务。"))
            }
        }
    }

    fun applySpecificWallpaper(randomImage: DocumentFile) {
        viewModelScope.launch {
            val currentConfig = repository.getConfig()
            val uri = randomImage.uri
            val name = randomImage.name ?: "未命名图片"

            _uiEvent.emit(UserEvent.ShowSnackbar("正在将 [ $name ] 设为壁纸..."))

            val success = withContext(Dispatchers.IO) {
                WallpaperHelper.applyWallpaper(getApplication(), uri, currentConfig.applyTarget)
            }

            if (success) {
                val updatedConfig = currentConfig.copy(
                    lastAppliedWallpaperUri = uri.toString(),
                    lastAppliedWallpaperName = name
                )
                repository.saveConfig(updatedConfig)

                repository.insertLog(
                    WallpaperLog(
                        fileName = name,
                        fileUri = uri.toString(),
                        applyTarget = getTargetName(currentConfig.applyTarget),
                        status = "成功 (指定设置)"
                    )
                )
                _uiEvent.emit(UserEvent.ShowSnackbar("更换成功! 已将 [ $name ] 设定为壁纸。"))
            } else {
                repository.insertLog(
                    WallpaperLog(
                        fileName = name,
                        fileUri = uri.toString(),
                        applyTarget = getTargetName(currentConfig.applyTarget),
                        status = "失败 (指定设置错误)"
                    )
                )
                _uiEvent.emit(UserEvent.ShowSnackbar("设置失败。"))
            }
        }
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
