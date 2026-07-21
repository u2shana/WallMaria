package com.wall.maria

import android.Manifest
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.wall.maria.data.WallpaperConfig
import com.wall.maria.data.WallpaperLog
import com.wall.maria.ui.WallpaperViewModel
import com.wall.maria.ui.theme.MyApplicationTheme
import com.wall.maria.wallpaper.DoubleTapWallpaperService
import kotlinx.coroutines.flow.collectLatest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0)
                ) {
                    WallpaperChangerScreen(
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
fun WallpaperChangerScreen(
    modifier: Modifier = Modifier,
    viewModel: WallpaperViewModel = viewModel()
) {
    val context = LocalContext.current
    val config by viewModel.configState.collectAsStateWithLifecycle()
    val logs by viewModel.logsState.collectAsStateWithLifecycle()
    val scannedWallpapers by viewModel.scannedWallpapers.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navigationBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val snackbarHostState = remember { SnackbarHostState() }
    
    // Log visibility toggle
    var showLogs by remember { mutableStateOf(false) }
    var showWallpaperLibrary by rememberSaveable { mutableStateOf(false) }
    var intervalText by rememberSaveable { mutableStateOf("15") }
    LaunchedEffect(config?.timerIntervalMinutes) {
        config?.timerIntervalMinutes?.let { intervalText = it.toString() }
    }

    // Result contract for selecting directory from Storage Access Framework (SAF)
    val openDocumentTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            val documentFile = DocumentFile.fromTreeUri(context, uri)
            val name = documentFile?.name ?: "已选文件夹"
            viewModel.onFolderSelected(uri, name)
        }
    }

    // Permission launcher for Android 13+ POST_NOTIFICATIONS
    val requestPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val liveWallpaperLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.syncDoubleTapWallpaperState()
    }

    // Collecting viewModel events
    LaunchedEffect(viewModel.uiEvent) {
        viewModel.uiEvent.collectLatest { event ->
            when (event) {
                is WallpaperViewModel.UserEvent.ShowSnackbar -> {
                    snackbarHostState.showSnackbar(
                        message = event.message,
                        duration = SnackbarDuration.Short
                    )
                }
                WallpaperViewModel.UserEvent.LaunchDoubleTapWallpaperSetup -> {
                    val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                        putExtra(
                            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                            ComponentName(context, DoubleTapWallpaperService::class.java)
                        )
                    }
                    runCatching { liveWallpaperLauncher.launch(intent) }
                        .onFailure {
                            viewModel.toggleDoubleTapChange(false)
                            snackbarHostState.showSnackbar("系统无法打开动态壁纸设置")
                        }
                }
            }
        }
    }

    BackHandler(enabled = showWallpaperLibrary) {
        showWallpaperLibrary = false
    }

    if (showWallpaperLibrary) {
        WallpaperLibraryScreen(
            modifier = modifier,
            config = config,
            wallpapers = scannedWallpapers,
            isScanning = isScanning,
            viewModel = viewModel,
            onBack = { showWallpaperLibrary = false }
        )
        return@WallpaperChangerScreen
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF351F49), // Deep Plum
                        Color(0xFF1E1029), // Rich Eggplant
                        Color(0xFF121316)  // Midnight Graphite
                    )
                )
            )
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = statusBarHeight + 16.dp,
                end = 16.dp,
                bottom = navigationBarHeight + 16.dp
            )
        ) {
            // 1. Beautiful Header Title in Glassmorphism Style
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start
                ) {
                    Column {
                        Text(
                            text = "随机壁纸",
                            color = Color(0xFFD0BCFF),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "WallMaria",
                            color = Color.White,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // 2. Active Wallpaper Display Card
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = Color.White.copy(alpha = 0.08f)
                    ),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (config?.lastAppliedWallpaperUri != null) {
                            AsyncImage(
                                model = Uri.parse(config?.lastAppliedWallpaperUri),
                                contentDescription = "当前壁纸预览",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = when (config?.fitMode) {
                                    WallpaperConfig.FIT_INSIDE -> ContentScale.Fit
                                    WallpaperConfig.FIT_STRETCH -> ContentScale.FillBounds
                                    else -> ContentScale.Crop
                                }
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))
                                        )
                                    )
                            )
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(20.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(bottom = 6.dp)
                                ) {
                                    // Custom Live Preview pill tag
                                    Box(
                                        modifier = Modifier
                                            .background(
                                                color = Color(0xFFD0BCFF),
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "LIVE PREVIEW",
                                            color = Color(0xFF381E72),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 9.sp
                                        )
                                    }
                                    
                                    val fileName = config?.lastAppliedWallpaperName ?: "Wallpaper.jpg"
                                    Text(
                                        text = fileName,
                                        color = Color.White.copy(alpha = 0.6f),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                
                                Text(
                                    text = "当前应用: ${config?.lastAppliedWallpaperName ?: "未命名"}",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "应用范围: ${getTargetName(config?.applyTarget ?: WallpaperConfig.APPLY_BOTH)}",
                                    color = Color.White.copy(alpha = 0.8f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.White.copy(alpha = 0.04f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(24.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = "无壁纸",
                                        tint = Color(0xFFD0BCFF),
                                        modifier = Modifier.size(48.dp)
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                         text = "请配置您的壁纸文件夹以开始轮播",
                                         color = Color.White.copy(alpha = 0.8f),
                                         textAlign = TextAlign.Center,
                                         style = MaterialTheme.typography.bodyMedium,
                                         fontWeight = FontWeight.Medium
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                         text = "我们将定时为您自动更新精美壁纸",
                                         color = Color.White.copy(alpha = 0.5f),
                                         textAlign = TextAlign.Center,
                                         style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Folder Config Panel
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = Color.White.copy(alpha = 0.08f)
                    ),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Text(
                            text = "配置壁纸库路径",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFD0BCFF)
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        val folderPath = config?.folderName
                        val hasFolder = !config?.folderUri.isNullOrEmpty()

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = Color.White.copy(alpha = 0.05f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (hasFolder) Icons.Default.Home else Icons.Default.Warning,
                                    contentDescription = "文件夹状态",
                                    tint = if (hasFolder) Color(0xFFD0BCFF) else Color(0xFFFFB4AB),
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = folderPath ?: "尚未配置壁纸文件夹路径",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (hasFolder) Color.White else Color(0xFFFFB4AB),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { openDocumentTreeLauncher.launch(null) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFD0BCFF),
                                    contentColor = Color(0xFF381E72)
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(text = "选择文件夹", fontWeight = FontWeight.Bold)
                                }
                            }

                            if (hasFolder) {
                                FilledTonalIconButton(
                                    onClick = { viewModel.scanFolder(config?.folderUri ?: "") },
                                    modifier = Modifier.size(44.dp),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = Color.White.copy(alpha = 0.1f),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    if (isScanning) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                            color = Color(0xFFD0BCFF)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = "扫描刷新",
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (hasFolder) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "系统共查找到 ${scannedWallpapers.size} 张适配壁纸",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.6f)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            FilledTonalButton(
                                onClick = { showWallpaperLibrary = true },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = Color.White.copy(alpha = 0.08f),
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Icons.Default.List, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("打开壁纸内容预览")
                            }
                        }
                    }
                }
            }

            // 4. Manual Change & Targets Control
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = Color.White.copy(alpha = 0.08f)
                    ),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Text(
                            text = "壁纸应用与更换",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFD0BCFF)
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        // Target Selector Row (Single select tabs/chips)
                        Text(
                            text = "选择更换的壁纸目标屏幕：",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.6f)
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val targets = listOf(
                                WallpaperConfig.APPLY_BOTH to "双屏幕",
                                WallpaperConfig.APPLY_HOME to "主屏幕",
                                WallpaperConfig.APPLY_LOCK to "锁定屏"
                            )

                            targets.forEach { (targetId, label) ->
                                val selected = (config?.applyTarget ?: WallpaperConfig.APPLY_BOTH) == targetId
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.setApplyTarget(targetId) },
                                    label = { Text(label, color = if (selected) Color(0xFF381E72) else Color.White) },
                                    leadingIcon = if (selected) {
                                        { Icon(imageVector = Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color(0xFF381E72)) }
                                    } else null,
                                    modifier = Modifier.weight(1f),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFFD0BCFF),
                                        containerColor = Color.White.copy(alpha = 0.06f),
                                        selectedLeadingIconColor = Color(0xFF381E72),
                                        labelColor = Color.White
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = Color.White.copy(alpha = 0.1f),
                                        selectedBorderColor = Color.Transparent,
                                        borderWidth = 1.dp,
                                        selectedBorderWidth = 0.dp
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = "更换顺序",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.6f)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        val orderOptions = listOf(
                            WallpaperConfig.ORDER_SHUFFLE to "随机洗牌",
                            WallpaperConfig.ORDER_NAME_ASC to "名称正序",
                            WallpaperConfig.ORDER_NAME_DESC to "名称倒序",
                            WallpaperConfig.ORDER_MODIFIED_ASC to "修改时间正序",
                            WallpaperConfig.ORDER_MODIFIED_DESC to "修改时间倒序"
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            orderOptions.chunked(3).forEach { rowOptions ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    rowOptions.forEach { (order, label) ->
                                        val selected = (config?.changeOrder ?: WallpaperConfig.ORDER_SHUFFLE) == order
                                        ChoiceChip(
                                            selected = selected,
                                            label = label,
                                            modifier = Modifier.weight(1f),
                                            onClick = { viewModel.setChangeOrder(order) }
                                        )
                                    }
                                    repeat(3 - rowOptions.size) { Spacer(modifier = Modifier.weight(1f)) }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "图片适配模式",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.6f)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                WallpaperConfig.FIT_CENTER_CROP to "居中",
                                WallpaperConfig.FIT_INSIDE to "适应",
                                WallpaperConfig.FIT_STRETCH to "拉伸"
                            ).forEach { (mode, label) ->
                                val selected = (config?.fitMode ?: WallpaperConfig.FIT_CENTER_CROP) == mode
                                ChoiceChip(
                                    selected = selected,
                                    label = label,
                                    modifier = Modifier.weight(1f),
                                    onClick = { viewModel.setFitMode(mode) }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                            onClick = { viewModel.changeWallpaperNow() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            enabled = !config?.folderUri.isNullOrEmpty(),
                            shape = RoundedCornerShape(26.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFD0BCFF),
                                contentColor = Color(0xFF381E72),
                                disabledContainerColor = Color.White.copy(alpha = 0.05f),
                                disabledContentColor = Color.White.copy(alpha = 0.3f)
                            )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "更换",
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "立即更换",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // 5. Automatic Timer Settings
            item {
                Card(
                     modifier = Modifier.fillMaxWidth(),
                     shape = RoundedCornerShape(24.dp),
                     colors = CardDefaults.cardColors(
                         containerColor = Color.White.copy(alpha = 0.08f)
                     ),
                     border = BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)),
                     elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "定时更换",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFD0BCFF)
                                )
                                Text(
                                    text = "关闭或开启后台定时更新",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.5f)
                                )
                            }
                            Switch(
                                checked = config?.isAutoChangeEnabled ?: false,
                                onCheckedChange = { checked ->
                                    viewModel.toggleAutoChange(checked)
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color(0xFF381E72),
                                    checkedTrackColor = Color(0xFFD0BCFF),
                                    uncheckedThumbColor = Color.White.copy(alpha = 0.6f),
                                    uncheckedTrackColor = Color.White.copy(alpha = 0.1f)
                                )
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = "自定义更换间隔",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.6f)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val parsedInterval = intervalText.toIntOrNull()
                            OutlinedTextField(
                                value = intervalText,
                                onValueChange = { value ->
                                    if (value.length <= 6 && value.all(Char::isDigit)) {
                                        intervalText = value
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                suffix = { Text("分钟") },
                                 isError = parsedInterval != null && parsedInterval < 1,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        parsedInterval?.let(viewModel::setTimerInterval)
                                    }
                                ),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = Color(0xFFD0BCFF),
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                                    focusedSuffixColor = Color.White.copy(alpha = 0.7f),
                                    unfocusedSuffixColor = Color.White.copy(alpha = 0.5f)
                                )
                            )
                            Button(
                                onClick = {
                                    parsedInterval?.let(viewModel::setTimerInterval)
                                },
                                 enabled = parsedInterval != null && parsedInterval >= 1,
                                modifier = Modifier.height(56.dp),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFD0BCFF),
                                    contentColor = Color(0xFF381E72)
                                )
                            ) {
                                Text("应用", fontWeight = FontWeight.Bold)
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                             text = "请输入正整数分钟。后台执行时间可能受系统省电策略影响。",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.55f)
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 16.dp),
                            color = Color.White.copy(alpha = 0.1f)
                        )

                        ToggleSettingRow(
                            title = "屏幕解锁后更换",
                            checked = config?.isUnlockChangeEnabled ?: false,
                            onCheckedChange = { checked ->
                                if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                viewModel.toggleUnlockChange(checked)
                            }
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        ToggleSettingRow(
                            title = "双击桌面空白处更换",
                            checked = config?.isDoubleTapChangeEnabled ?: false,
                            onCheckedChange = viewModel::toggleDoubleTapChange
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        ToggleSettingRow(
                            title = "更换完成通知",
                            checked = config?.isChangeNotificationEnabled ?: true,
                            onCheckedChange = { checked ->
                                if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                viewModel.toggleChangeNotifications(checked)
                            }
                        )
                    }
                }
            }

            // 6. Execution Logs (Collapsible Card Accordion)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = Color.White.copy(alpha = 0.08f)
                    ),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize()
                    ) {
                        // Collapsible Header Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showLogs = !showLogs }
                                .padding(20.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.List,
                                    contentDescription = "日志",
                                    tint = Color(0xFFD0BCFF)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "更换历史记录 (${logs.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFD0BCFF)
                                )
                            }
                            Icon(
                                imageVector = if (showLogs) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = "展开收起",
                                tint = Color.White.copy(alpha = 0.6f)
                            )
                        }

                        if (showLogs) {
                            HorizontalDivider(
                                color = Color.White.copy(alpha = 0.1f),
                                modifier = Modifier.padding(horizontal = 20.dp)
                            )

                            if (logs.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "暂无更换历史日志记录",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White.copy(alpha = 0.5f)
                                    )
                                }
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = { viewModel.clearLogHistory() },
                                            colors = ButtonDefaults.textButtonColors(
                                                contentColor = Color(0xFFFFB4AB)
                                            )
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Delete,
                                                contentDescription = "清除",
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(text = "清除日志", fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    logs.forEach { log ->
                                        LogItemRow(log = log)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Floating Snackbar host
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = navigationBarHeight + 16.dp)
        )
    }
}

@Composable
fun WallpaperLibraryScreen(
    modifier: Modifier = Modifier,
    config: WallpaperConfig?,
    wallpapers: List<DocumentFile>,
    isScanning: Boolean,
    viewModel: WallpaperViewModel,
    onBack: () -> Unit
) {
    LaunchedEffect(config?.folderUri) {
        config?.folderUri?.let(viewModel::scanFolder)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF351F49), Color(0xFF1E1029), Color(0xFF121316))
                )
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "返回", tint = Color.White)
            }
            Text(
                text = "壁纸内容 (${wallpapers.size})",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            IconButton(
                onClick = { config?.folderUri?.let(viewModel::scanFolder) },
                enabled = !isScanning
            ) {
                if (isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = Color(0xFFD0BCFF)
                    )
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = "重新扫描", tint = Color.White)
                }
            }
        }

        if (wallpapers.isEmpty() && !isScanning) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("文件夹中没有图片", color = Color.White.copy(alpha = 0.6f))
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.navigationBars),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                gridItems(
                    items = wallpapers,
                    key = { it.uri.toString() }
                ) { image ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.7f)
                            .clickable { viewModel.applySpecificWallpaper(image) },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                        colors = CardDefaults.cardColors(
                            containerColor = Color.White.copy(alpha = 0.06f)
                        )
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            AsyncImage(
                                model = image.uri,
                                contentDescription = image.name,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            Text(
                                text = image.name ?: "未命名",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.BottomCenter)
                                    .background(Color.Black.copy(alpha = 0.65f))
                                    .padding(horizontal = 6.dp, vertical = 5.dp),
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ToggleSettingRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = Color.White
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF381E72),
                checkedTrackColor = Color(0xFFD0BCFF),
                uncheckedThumbColor = Color.White.copy(alpha = 0.6f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.1f)
            )
        )
    }
}

@Composable
fun ChoiceChip(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = if (selected) Color(0xFFD0BCFF) else Color.White.copy(alpha = 0.05f),
        contentColor = if (selected) Color(0xFF381E72) else Color.White,
        shape = RoundedCornerShape(18.dp),
        border = if (selected) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)),
        modifier = modifier.height(36.dp)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun LogItemRow(log: WallpaperLog) {
    val isSuccess = log.status.startsWith("成功")
    Surface(
        color = Color.White.copy(alpha = 0.04f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Status Dot
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(
                        color = if (isSuccess) Color(0xFF81C784) else Color(0xFFE57373),
                        shape = RoundedCornerShape(4.dp)
                    )
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = log.fileName,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = "屏幕: ${log.applyTarget}  •  状态: ${log.status}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.6f)
                )
            }
            Text(
                text = formatTimestamp(log.timestamp),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.5f)
            )
        }
    }
}

private fun formatTimestamp(timestamp: Long): String {
    val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    return sdf.format(Date(timestamp))
}

private fun getTargetName(target: Int): String {
    return when (target) {
        WallpaperConfig.APPLY_HOME -> "仅主屏幕"
        WallpaperConfig.APPLY_LOCK -> "仅锁定屏幕"
        else -> "主屏幕与锁定屏幕"
    }
}
