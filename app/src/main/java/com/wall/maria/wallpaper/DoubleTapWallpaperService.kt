package com.wall.maria.wallpaper

import android.app.WallpaperColors
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.ViewConfiguration
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.wall.maria.data.AppDatabase
import com.wall.maria.data.WallpaperRepository
import com.wall.maria.utils.ChangeResult
import com.wall.maria.utils.ChangeTrigger
import com.wall.maria.utils.WallpaperChangeExecutor
import com.wall.maria.utils.WallpaperHelper
import com.wall.maria.utils.WallpaperMinuteTimer
import com.wall.maria.utils.WallpaperNotificationHelper
import com.wall.maria.utils.WallpaperRenderPolicy
import com.wall.maria.utils.WallpaperTransitionPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DoubleTapWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = DoubleTapEngine()

    private inner class DoubleTapEngine : Engine() {
        private val mainHandler = Handler(Looper.getMainLooper())
        private val choreographer = Choreographer.getInstance()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val repository by lazy {
            WallpaperRepository(AppDatabase.getDatabase(this@DoubleTapWallpaperService).wallpaperDao())
        }
        private val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val touchSlop = ViewConfiguration.get(this@DoubleTapWallpaperService).scaledTouchSlop

        private var preferences: SharedPreferences? = null
        private var visible = false
        private var surfaceReady = false
        private var destroyed = false
        private var frameScheduled = false
        private var stateInvalidated = true
        private var desiredState = WallpaperHelper.getLiveWallpaperState(this@DoubleTapWallpaperService)
        private var decodedBitmap: Bitmap? = null
        private var outgoingBitmap: Bitmap? = null
        private var decodedColors: WallpaperColors? = null
        private var presentedColors: WallpaperColors? = null
        private var decodedColorsRevision = NO_REVISION
        private var notifiedColorsRevision = NO_REVISION
        private var decodedRevision = NO_REVISION
        private var decodeFailedRevision = NO_REVISION
        private var decodedWidth = 0
        private var decodedHeight = 0
        private var needsPresent = true
        private var transitionStartNanos = NO_TIME
        private var transitionActive = false
        private var renderGeneration = 0L
        private var decodeJob: Job? = null
        private var changeJob: Job? = null
        private var timerCatchUpJob: Job? = null
        private var lastTapTime = 0L
        private var lastTouchUpTime = 0L
        private var lastTouchWasDrag = false
        private var lastReportedTapTime = 0L
        private var downX = 0f
        private var downY = 0f
        private var dragging = false
        private var screenOnReceiverRegistered = false

        private val screenOnReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != Intent.ACTION_SCREEN_ON) return
                postToMain {
                    if (destroyed || !visible) return@postToMain
                    needsPresent = true
                    scheduleFrame(replacePending = true)
                    catchUpOverdueTimer()
                }
            }
        }

        private val stateListener =
            SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                postToMain {
                    stateInvalidated = true
                    needsPresent = true
                    refreshDesiredState()
                    if (surfaceReady) {
                        val frame = surfaceHolder.surfaceFrame
                        if (frame.width() > 0 && frame.height() > 0) {
                            ensureDecoded(frame.width(), frame.height())
                        }
                    }
                    scheduleFrame(replacePending = true)
                }
            }

        private val frameCallback = Choreographer.FrameCallback { frameTimeNanos ->
            frameScheduled = false
            if (destroyed || !visible) return@FrameCallback

            if (stateInvalidated) refreshDesiredState()
            if (surfaceReady) {
                val frame = surfaceHolder.surfaceFrame
                if (frame.width() > 0 && frame.height() > 0) {
                    ensureDecoded(frame.width(), frame.height())
                    if (needsPresent && isBitmapReady(frame.width(), frame.height())) {
                        presentFrame(frameTimeNanos)
                    }
                }
            }
            if (WallpaperRenderPolicy.shouldContinueFrameLoop(transitionActive)) {
                scheduleFrame()
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            preferences = WallpaperHelper.registerLiveWallpaperStateListener(
                this@DoubleTapWallpaperService,
                stateListener
            )
            ContextCompat.registerReceiver(
                this@DoubleTapWallpaperService,
                screenOnReceiver,
                IntentFilter(Intent.ACTION_SCREEN_ON),
                ContextCompat.RECEIVER_EXPORTED
            )
            screenOnReceiverRegistered = true
            desiredState = WallpaperHelper.getLiveWallpaperState(this@DoubleTapWallpaperService)
            stateInvalidated = false
        }

        override fun onDestroy() {
            destroyed = true
            frameScheduled = false
            choreographer.removeFrameCallback(frameCallback)
            mainHandler.removeCallbacksAndMessages(null)
            preferences?.let {
                WallpaperHelper.unregisterLiveWallpaperStateListener(it, stateListener)
            }
            if (screenOnReceiverRegistered) {
                unregisterReceiver(screenOnReceiver)
                screenOnReceiverRegistered = false
            }
            decodeJob?.cancel()
            changeJob?.cancel()
            timerCatchUpJob?.cancel()
            scope.cancel()
            decodedBitmap?.recycle()
            outgoingBitmap?.recycle()
            decodedBitmap = null
            outgoingBitmap = null
            decodedColors = null
            presentedColors = null
            super.onDestroy()
        }

        @RequiresApi(Build.VERSION_CODES.O_MR1)
        override fun onComputeColors(): WallpaperColors? = presentedColors

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            this.visible = visible
            if (visible) {
                needsPresent = true
                scheduleFrame(replacePending = true)
                catchUpOverdueTimer()
            } else {
                frameScheduled = false
                choreographer.removeFrameCallback(frameCallback)
            }
        }

        override fun onSurfaceChanged(
            holder: SurfaceHolder,
            format: Int,
            width: Int,
            height: Int
        ) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceReady = holder.surface.isValid && width > 0 && height > 0
            invalidateDecodedBitmap()
            needsPresent = true
            scheduleFrame(replacePending = true)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            surfaceReady = false
            decodeJob?.cancel()
            frameScheduled = false
            choreographer.removeFrameCallback(frameCallback)
            super.onSurfaceDestroyed(holder)
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            needsPresent = true
            scheduleFrame(replacePending = true)
        }

        override fun onTouchEvent(event: MotionEvent) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val movedX = event.x - downX
                    val movedY = event.y - downY
                    val threshold = touchSlop.toFloat()
                    if (movedX * movedX + movedY * movedY > threshold * threshold) {
                        dragging = true
                    }
                }
                MotionEvent.ACTION_UP -> {
                    lastTouchUpTime = event.eventTime
                    lastTouchWasDrag = dragging
                    if (!dragging) recordTap(event.eventTime)
                    dragging = false
                }
                MotionEvent.ACTION_CANCEL -> dragging = false
            }
            super.onTouchEvent(event)
        }

        override fun onCommand(
            action: String?,
            x: Int,
            y: Int,
            z: Int,
            extras: Bundle?,
            resultRequested: Boolean
        ): Bundle? {
            if (action == android.app.WallpaperManager.COMMAND_TAP) {
                val now = android.os.SystemClock.uptimeMillis()
                val followsDrag = lastTouchWasDrag && now - lastTouchUpTime in 0L..250L
                if (!followsDrag) recordTap(now)
            }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        private fun recordTap(timestamp: Long) {
            if (timestamp - lastReportedTapTime < 80L) return
            lastReportedTapTime = timestamp
            if (timestamp - lastTapTime in 80L..350L) {
                lastTapTime = 0L
                changeWallpaperImmediately()
            } else {
                lastTapTime = timestamp
            }
        }

        private fun changeWallpaperImmediately() {
            if (changeJob?.isActive == true) return
            changeJob = scope.launch {
                val result = withContext(Dispatchers.IO) {
                    WallpaperChangeExecutor.applyNext(
                        this@DoubleTapWallpaperService,
                        repository,
                        ChangeTrigger.DOUBLE_TAP
                    )
                }
                if (result is ChangeResult.Applied) {
                    val config = repository.getConfig()
                    if (config.isChangeNotificationEnabled) {
                        WallpaperNotificationHelper.show(
                            this@DoubleTapWallpaperService,
                            result.fileName,
                            ChangeTrigger.DOUBLE_TAP
                        )
                    }
                }
            }
        }

        private fun catchUpOverdueTimer() {
            if (timerCatchUpJob?.isActive == true) return
            timerCatchUpJob = scope.launch {
                val config = withContext(Dispatchers.IO) { repository.getConfig() }
                val claimStartedAtMillis = WallpaperMinuteTimer.claimIfDue(
                    context = this@DoubleTapWallpaperService,
                    config = config
                )
                if (claimStartedAtMillis == null) return@launch

                val result = withContext(Dispatchers.IO) {
                    WallpaperChangeExecutor.applyNext(
                        context = this@DoubleTapWallpaperService,
                        repository = repository,
                        trigger = ChangeTrigger.AUTO,
                        expectedTimerScheduleVersion = config.timerScheduleVersion
                    )
                }
                val latestConfig = withContext(Dispatchers.IO) { repository.getConfig() }
                if (
                    latestConfig.timerScheduleVersion == config.timerScheduleVersion &&
                    latestConfig.isAutoChangeEnabled &&
                    !latestConfig.folderUri.isNullOrEmpty()
                ) {
                    WallpaperMinuteTimer.completeAfterAttempt(
                        context = this@DoubleTapWallpaperService,
                        intervalMinutes = latestConfig.timerIntervalMinutes,
                        scheduleVersion = config.timerScheduleVersion,
                        claimStartedAtMillis = claimStartedAtMillis,
                        replacePendingWork = true
                    )
                }
                if (result is ChangeResult.Applied && latestConfig.isChangeNotificationEnabled) {
                    WallpaperNotificationHelper.show(
                        this@DoubleTapWallpaperService,
                        result.fileName,
                        ChangeTrigger.AUTO
                    )
                }
            }
        }

        private fun refreshDesiredState() {
            val latest = WallpaperHelper.getLiveWallpaperState(this@DoubleTapWallpaperService)
            if (latest != desiredState) {
                desiredState = latest
                invalidateDecodedBitmap(keepForTransition = true)
                needsPresent = true
            }
            stateInvalidated = false
        }

        private fun ensureDecoded(width: Int, height: Int) {
            val uri = desiredState.imageUri
            if (uri == null) {
                if (decodedRevision != desiredState.revision ||
                    decodedWidth != width || decodedHeight != height
                ) {
                    decodedRevision = desiredState.revision
                    decodedColors = null
                    decodedColorsRevision = desiredState.revision
                    decodeFailedRevision = desiredState.revision
                    decodedWidth = width
                    decodedHeight = height
                }
                return
            }
            if (isBitmapReady(width, height) || decodeJob?.isActive == true) return

            val request = desiredState
            val generation = ++renderGeneration
            decodeJob?.cancel()
            decodeJob = scope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    val bitmap = WallpaperHelper.renderBitmap(
                        this@DoubleTapWallpaperService,
                        Uri.parse(uri),
                        width,
                        height,
                        request.fitMode
                    )
                    val colors = if (
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && bitmap != null
                    ) {
                        runCatching { WallpaperColors.fromBitmap(bitmap) }.getOrNull()
                    } else {
                        null
                    }
                    bitmap to colors
                }
                val bitmap = decoded.first
                if (!isActive) {
                    bitmap?.recycle()
                    return@launch
                }
                if (destroyed || generation != renderGeneration || request != desiredState) {
                    bitmap?.recycle()
                    return@launch
                }
                decodedBitmap?.recycle()
                decodedBitmap = bitmap
                decodedColors = decoded.second
                decodedColorsRevision = request.revision
                decodedRevision = request.revision
                decodeFailedRevision = if (bitmap == null) request.revision else NO_REVISION
                decodedWidth = width
                decodedHeight = height
                needsPresent = true
                scheduleFrame(replacePending = true)
            }
        }

        private fun presentFrame(frameTimeNanos: Long) {
            var canvas: Canvas? = null
            val bitmap = decodedBitmap
            var success = false
            try {
                canvas = surfaceHolder.lockCanvas()
                if (canvas != null) {
                    canvas.drawColor(Color.BLACK)
                    if (transitionActive) {
                        if (transitionStartNanos == NO_TIME) {
                            transitionStartNanos = frameTimeNanos
                        }
                        val elapsedMs = (frameTimeNanos - transitionStartNanos) / 1_000_000L
                        val frame = WallpaperTransitionPolicy.frameAt(elapsedMs)
                        drawBitmap(canvas, outgoingBitmap, frame.outgoingAlpha)
                        drawBitmap(canvas, bitmap, frame.incomingAlpha)
                        if (frame.finished) {
                            outgoingBitmap?.recycle()
                            outgoingBitmap = null
                            transitionActive = false
                            transitionStartNanos = NO_TIME
                        }
                    } else {
                        drawBitmap(canvas, bitmap, 255)
                    }
                    success = true
                }
            } catch (_: Exception) {
                success = false
            } finally {
                if (canvas != null) {
                    runCatching { surfaceHolder.unlockCanvasAndPost(canvas) }
                }
            }
            if (success) {
                needsPresent = transitionActive
                if (!transitionActive) notifyWallpaperColorsIfNeeded()
            }
        }

        private fun notifyWallpaperColorsIfNeeded() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1 ||
                decodedColorsRevision != desiredState.revision ||
                notifiedColorsRevision == desiredState.revision
            ) {
                return
            }
            val colors = decodedColors ?: return
            presentedColors = colors
            notifiedColorsRevision = desiredState.revision
            notifyColorsChanged()
        }

        private fun drawBitmap(canvas: Canvas, bitmap: Bitmap?, alpha: Int) {
            if (bitmap == null || bitmap.isRecycled || alpha <= 0) return
            drawPaint.alpha = alpha
            canvas.drawBitmap(bitmap, 0f, 0f, drawPaint)
        }

        private fun isBitmapReady(width: Int, height: Int): Boolean {
            return decodedRevision == desiredState.revision &&
                decodedWidth == width &&
                decodedHeight == height &&
                (desiredState.imageUri == null ||
                    decodedBitmap?.isRecycled == false ||
                    decodeFailedRevision == desiredState.revision)
        }

        private fun invalidateDecodedBitmap(keepForTransition: Boolean = false) {
            decodeJob?.cancel()
            renderGeneration++
            if (keepForTransition) {
                if (decodedBitmap != null) {
                    outgoingBitmap?.recycle()
                    outgoingBitmap = decodedBitmap
                }
                transitionActive = outgoingBitmap != null
            } else {
                decodedBitmap?.recycle()
                outgoingBitmap?.recycle()
                outgoingBitmap = null
                transitionActive = false
            }
            transitionStartNanos = NO_TIME
            decodedBitmap = null
            decodedColors = null
            decodedColorsRevision = NO_REVISION
            decodedRevision = NO_REVISION
            decodeFailedRevision = NO_REVISION
            decodedWidth = 0
            decodedHeight = 0
        }

        private fun scheduleFrame(
            delayMillis: Long = 0L,
            replacePending: Boolean = false
        ) {
            if (destroyed || !visible) {
                return
            }
            if (replacePending && frameScheduled) {
                choreographer.removeFrameCallback(frameCallback)
                frameScheduled = false
            }
            if (frameScheduled) return
            frameScheduled = true
            if (delayMillis > 0L) {
                choreographer.postFrameCallbackDelayed(frameCallback, delayMillis)
            } else {
                choreographer.postFrameCallback(frameCallback)
            }
        }

        private fun postToMain(block: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
        }
    }

    private companion object {
        const val NO_REVISION = Long.MIN_VALUE
        const val NO_TIME = Long.MIN_VALUE
    }
}
