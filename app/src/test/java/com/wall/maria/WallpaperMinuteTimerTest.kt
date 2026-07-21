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
    fun nextDueKeepsAbsoluteCadenceAfterDelay() {
        val minute = 60_000L
        assertEquals(
            4L * minute,
            WallpaperMinuteTimer.nextDueAfter(
                previousDueAtMillis = minute,
                nowMillis = 3L * minute + 10_000L,
                intervalMinutes = 1
            )
        )
    }

    @Test
    fun nextDueDoesNotMoveAnUnreachedDeadline() {
        assertEquals(
            120_000L,
            WallpaperMinuteTimer.nextDueAfter(
                previousDueAtMillis = 120_000L,
                nowMillis = 90_000L,
                intervalMinutes = 1
            )
        )
    }
}
