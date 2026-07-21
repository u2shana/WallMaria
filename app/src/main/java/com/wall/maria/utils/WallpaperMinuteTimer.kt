package com.wall.maria.utils

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.wall.maria.data.WallpaperConfig
import com.wall.maria.worker.WallpaperMinuteWorker
import java.util.concurrent.TimeUnit

object WallpaperMinuteTimer {
    const val MIN_INTERVAL_MINUTES = 1

    private const val WORK_NAME = "WallpaperMinuteTimerV1"
    private const val LEGACY_PERIODIC_WORK_NAME = "PeriodicWallpaperChangerWork"
    private const val STATE_PREFS = "wallpaper_minute_timer_state"
    private const val KEY_SCHEDULE_VERSION = "schedule_version"
    private const val KEY_NEXT_DUE_AT_MILLIS = "next_due_at_millis"
    private val stateLock = Any()

    fun restore(context: Context, config: WallpaperConfig) {
        cancelLegacyTimer(context)
        if (config.canRunMinuteTimer()) {
            val dueAtMillis = ensureScheduleState(context, config)
            enqueue(
                context = context,
                dueAtMillis = dueAtMillis,
                scheduleVersion = config.timerScheduleVersion,
                policy = ExistingWorkPolicy.KEEP
            )
        } else {
            stop(context)
        }
    }

    fun restart(context: Context, config: WallpaperConfig) {
        cancelLegacyTimer(context)
        if (!config.canRunMinuteTimer()) {
            stop(context)
            return
        }
        val dueAtMillis = System.currentTimeMillis() + intervalMillis(
            config.timerIntervalMinutes
        )
        writeScheduleState(context, config.timerScheduleVersion, dueAtMillis)
        enqueue(
            context = context,
            dueAtMillis = dueAtMillis,
            scheduleVersion = config.timerScheduleVersion,
            policy = ExistingWorkPolicy.REPLACE
        )
    }

    fun stop(context: Context) {
        synchronized(stateLock) {
            context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
        }
        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork(WORK_NAME)
        workManager.cancelUniqueWork(LEGACY_PERIODIC_WORK_NAME)
    }

    fun scheduleNext(context: Context, intervalMinutes: Int, scheduleVersion: Long) {
        val dueAtMillis = synchronized(stateLock) {
            val preferences = context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
            if (preferences.getLong(KEY_SCHEDULE_VERSION, INVALID_VERSION) != scheduleVersion) {
                return
            }
            preferences.getLong(KEY_NEXT_DUE_AT_MILLIS, 0L).takeIf { it > 0L }
                ?: (System.currentTimeMillis() + intervalMillis(intervalMinutes)).also { dueAt ->
                    preferences.edit().putLong(KEY_NEXT_DUE_AT_MILLIS, dueAt).commit()
                }
        }
        enqueue(
            context = context,
            dueAtMillis = dueAtMillis,
            scheduleVersion = scheduleVersion,
            policy = ExistingWorkPolicy.APPEND_OR_REPLACE
        )
    }

    fun replaceNextAfterCatchUp(
        context: Context,
        intervalMinutes: Int,
        scheduleVersion: Long
    ) {
        val dueAtMillis = synchronized(stateLock) {
            val preferences = context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
            if (preferences.getLong(KEY_SCHEDULE_VERSION, INVALID_VERSION) != scheduleVersion) {
                return
            }
            preferences.getLong(KEY_NEXT_DUE_AT_MILLIS, 0L).takeIf { it > 0L }
                ?: (System.currentTimeMillis() + intervalMillis(intervalMinutes)).also { dueAt ->
                    preferences.edit().putLong(KEY_NEXT_DUE_AT_MILLIS, dueAt).commit()
                }
        }
        enqueue(
            context = context,
            dueAtMillis = dueAtMillis,
            scheduleVersion = scheduleVersion,
            policy = ExistingWorkPolicy.REPLACE
        )
    }

    fun claimIfDue(
        context: Context,
        config: WallpaperConfig,
        nowMillis: Long = System.currentTimeMillis(),
        initializeMissingAsDue: Boolean = false
    ): Boolean {
        if (!config.canRunMinuteTimer()) return false
        synchronized(stateLock) {
            val preferences = context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
            val storedVersion = preferences.getLong(KEY_SCHEDULE_VERSION, INVALID_VERSION)
            var dueAtMillis = preferences.getLong(KEY_NEXT_DUE_AT_MILLIS, 0L)
            if (storedVersion != config.timerScheduleVersion || dueAtMillis <= 0L) {
                // A persisted WorkRequest from an older app version can run before restore().
                dueAtMillis = if (initializeMissingAsDue) {
                    nowMillis
                } else {
                    nowMillis + intervalMillis(config.timerIntervalMinutes)
                }
                preferences.edit()
                    .putLong(KEY_SCHEDULE_VERSION, config.timerScheduleVersion)
                    .putLong(KEY_NEXT_DUE_AT_MILLIS, dueAtMillis)
                    .commit()
            }
            if (nowMillis < dueAtMillis) return false

            val nextDueAtMillis = nextDueAfter(
                previousDueAtMillis = dueAtMillis,
                nowMillis = nowMillis,
                intervalMinutes = config.timerIntervalMinutes
            )
            preferences.edit()
                .putLong(KEY_NEXT_DUE_AT_MILLIS, nextDueAtMillis)
                .commit()
            return true
        }
    }

    fun normalizeInterval(minutes: Int): Int = minutes.coerceAtLeast(MIN_INTERVAL_MINUTES)

    fun nextScheduleVersion(current: Long): Long {
        return if (current == Long.MAX_VALUE) 1L else current + 1L
    }

    internal fun nextDueAfter(
        previousDueAtMillis: Long,
        nowMillis: Long,
        intervalMinutes: Int
    ): Long {
        val intervalMillis = intervalMillis(intervalMinutes)
        if (previousDueAtMillis > nowMillis) return previousDueAtMillis
        val missedIntervals = (nowMillis - previousDueAtMillis) / intervalMillis
        return previousDueAtMillis + (missedIntervals + 1L) * intervalMillis
    }

    private fun WallpaperConfig.canRunMinuteTimer(): Boolean {
        return isAutoChangeEnabled && !folderUri.isNullOrEmpty()
    }

    private fun enqueue(
        context: Context,
        dueAtMillis: Long,
        scheduleVersion: Long,
        policy: ExistingWorkPolicy
    ) {
        val delayMillis = (dueAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<WallpaperMinuteWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(
                Data.Builder()
                    .putLong(WallpaperMinuteWorker.KEY_SCHEDULE_VERSION, scheduleVersion)
                    .build()
            )
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            WORK_NAME,
            policy,
            request
        )
    }

    private fun ensureScheduleState(context: Context, config: WallpaperConfig): Long {
        synchronized(stateLock) {
            val preferences = context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
            val storedVersion = preferences.getLong(KEY_SCHEDULE_VERSION, INVALID_VERSION)
            val storedDueAt = preferences.getLong(KEY_NEXT_DUE_AT_MILLIS, 0L)
            if (storedVersion == config.timerScheduleVersion && storedDueAt > 0L) {
                return storedDueAt
            }
            val dueAtMillis = System.currentTimeMillis() + intervalMillis(
                config.timerIntervalMinutes
            )
            preferences.edit()
                .putLong(KEY_SCHEDULE_VERSION, config.timerScheduleVersion)
                .putLong(KEY_NEXT_DUE_AT_MILLIS, dueAtMillis)
                .commit()
            return dueAtMillis
        }
    }

    private fun writeScheduleState(
        context: Context,
        scheduleVersion: Long,
        dueAtMillis: Long
    ) {
        synchronized(stateLock) {
            context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_SCHEDULE_VERSION, scheduleVersion)
                .putLong(KEY_NEXT_DUE_AT_MILLIS, dueAtMillis)
                .commit()
        }
    }

    private fun intervalMillis(intervalMinutes: Int): Long {
        return TimeUnit.MINUTES.toMillis(normalizeInterval(intervalMinutes).toLong())
    }

    private fun cancelLegacyTimer(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(LEGACY_PERIODIC_WORK_NAME)
    }

    private const val INVALID_VERSION = Long.MIN_VALUE
}
