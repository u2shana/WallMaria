package com.wall.maria

import com.wall.maria.utils.WallpaperMinuteTimer
import org.junit.Assert.assertEquals
import org.junit.Test

class WallpaperMinuteTimerTest {
    @Test
    fun intervalAcceptsAnyPositiveMinuteValue() {
        assertEquals(1, WallpaperMinuteTimer.normalizeInterval(-10))
        assertEquals(1, WallpaperMinuteTimer.normalizeInterval(0))
        assertEquals(1, WallpaperMinuteTimer.normalizeInterval(1))
        assertEquals(7, WallpaperMinuteTimer.normalizeInterval(7))
    }

    @Test
    fun scheduleVersionAlwaysAdvances() {
        assertEquals(1L, WallpaperMinuteTimer.nextScheduleVersion(0L))
        assertEquals(42L, WallpaperMinuteTimer.nextScheduleVersion(41L))
        assertEquals(1L, WallpaperMinuteTimer.nextScheduleVersion(Long.MAX_VALUE))
    }

    @Test
    fun nextDueStartsAfterCompletion() {
        val minute = 60_000L
        assertEquals(
            4L * minute + 10_000L,
            WallpaperMinuteTimer.nextDueAfterCompletion(
                completedAtMillis = 3L * minute + 10_000L,
                intervalMinutes = 1
            )
        )
    }
}
