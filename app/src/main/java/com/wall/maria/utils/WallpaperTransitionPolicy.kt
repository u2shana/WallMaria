package com.wall.maria.utils

data class WallpaperTransitionFrame(
    val outgoingAlpha: Int,
    val incomingAlpha: Int,
    val finished: Boolean
)

object WallpaperTransitionPolicy {
    const val TOTAL_DURATION_MS = 1_000L
    private const val HALF_DURATION_MS = TOTAL_DURATION_MS / 2L

    fun frameAt(elapsedMs: Long): WallpaperTransitionFrame {
        val elapsed = elapsedMs.coerceAtLeast(0L)
        return when {
            elapsed < HALF_DURATION_MS -> {
                val outgoing = 255 - ((elapsed * 255L) / HALF_DURATION_MS).toInt()
                WallpaperTransitionFrame(outgoing, 0, finished = false)
            }
            elapsed < TOTAL_DURATION_MS -> {
                val incoming = (((elapsed - HALF_DURATION_MS) * 255L) / HALF_DURATION_MS)
                    .toInt()
                WallpaperTransitionFrame(0, incoming, finished = false)
            }
            else -> WallpaperTransitionFrame(0, 255, finished = true)
        }
    }
}
