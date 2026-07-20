package com.example.utils

object WallpaperRenderPolicy {
    const val FRAME_HEARTBEAT_DELAY_MS = 500L
    const val WAKE_FRAME_GAP_NANOS = 1_000_000_000L

    fun resumedAfterPause(lastFrameNanos: Long, currentFrameNanos: Long): Boolean {
        return lastFrameNanos > 0L &&
            currentFrameNanos - lastFrameNanos >= WAKE_FRAME_GAP_NANOS
    }
}
