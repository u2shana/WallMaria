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
    private const val KEY_IN_FLIGHT_AT_MILLIS = "in_flight_at_millis"
    private val minimumInFlightRecoveryMillis = TimeUnit.MINUTES.toMillis(5L)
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
            val storedDueAtMillis = preferences.getLong(KEY_NEXT_DUE_AT_MILLIS, 0L)
                .takeIf { it > 0L }
                ?: (System.currentTimeMillis() + intervalMillis(intervalMinutes)).also { dueAt ->
                    preferences.edit().putLong(KEY_NEXT_DUE_AT_MILLIS, dueAt).commit()
                }
            val inFlightAtMillis = preferences.getLong(KEY_IN_FLIGHT_AT_MILLIS, 0L)
            if (inFlightAtMillis > 0L) {
                maxOf(
                    storedDueAtMillis,
                    inFlightAtMillis + inFlightRecoveryMillis(intervalMinutes)
                )
            } else {
                storedDueAtMillis
            }
        }
        enqueue(
            context = context,
            dueAtMillis = dueAtMillis,
            scheduleVersion = scheduleVersion,
            policy = ExistingWorkPolicy.APPEND_OR_REPLACE
        )
    }

    fun completeAfterAttempt(
        context: Context,
        intervalMinutes: Int,
        scheduleVersion: Long,
        claimStartedAtMillis: Long,
        completedAtMillis: Long = System.currentTimeMillis(),
        replacePendingWork: Boolean = false
    ) {
        val dueAtMillis = synchronized(stateLock) {
            val preferences = context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
            if (preferences.getLong(KEY_SCHEDULE_VERSION, INVALID_VERSION) != scheduleVersion) {
                return
            }
            if (preferences.getLong(KEY_IN_FLIGHT_AT_MILLIS, 0L) != claimStartedAtMillis) {
                return
            }
            val nextDueAtMillis = nextDueAfterCompletion(completedAtMillis, intervalMinutes)
            preferences.edit()
                .putLong(KEY_NEXT_DUE_AT_MILLIS, nextDueAtMillis)
                .putLong(KEY_IN_FLIGHT_AT_MILLIS, 0L)
                .commit()
            nextDueAtMillis
        }
        enqueue(
            context = context,
            dueAtMillis = dueAtMillis,
            scheduleVersion = scheduleVersion,
            policy = if (replacePendingWork) {
                ExistingWorkPolicy.REPLACE
            } else {
                ExistingWorkPolicy.APPEND_OR_REPLACE
            }
        )
    }

    fun claimIfDue(
        context: Context,
        config: WallpaperConfig,
        nowMillis: Long = System.currentTimeMillis(),
        initializeMissingAsDue: Boolean = false
    ): Long? {
        if (!config.canRunMinuteTimer()) return null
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
                    .putLong(KEY_IN_FLIGHT_AT_MILLIS, 0L)
                    .commit()
            }
            val inFlightAtMillis = preferences.getLong(KEY_IN_FLIGHT_AT_MILLIS, 0L)
            if (inFlightAtMillis > 0L) {
                val recoveryWindow = inFlightRecoveryMillis(config.timerIntervalMinutes)
                if (nowMillis - inFlightAtMillis < recoveryWindow) return null
                preferences.edit().putLong(KEY_IN_FLIGHT_AT_MILLIS, 0L).commit()
            }
            if (nowMillis < dueAtMillis) return null

            // Reserve the run before doing I/O. The due time is a recovery fallback;
            // normal completion replaces it with completion time + interval.
            preferences.edit()
                .putLong(
                    KEY_NEXT_DUE_AT_MILLIS,
                    nowMillis + intervalMillis(config.timerIntervalMinutes)
                )
                .putLong(KEY_IN_FLIGHT_AT_MILLIS, nowMillis)
                .commit()
            return nowMillis
        }
    }

    fun normalizeInterval(minutes: Int): Int = minutes.coerceAtLeast(MIN_INTERVAL_MINUTES)

    fun nextScheduleVersion(current: Long): Long {
        return if (current == Long.MAX_VALUE) 1L else current + 1L
    }

    internal fun nextDueAfterCompletion(completedAtMillis: Long, intervalMinutes: Int): Long {
        return completedAtMillis + intervalMillis(intervalMinutes)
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
                .putLong(KEY_IN_FLIGHT_AT_MILLIS, 0L)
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
                .putLong(KEY_IN_FLIGHT_AT_MILLIS, 0L)
                .commit()
        }
    }

    private fun intervalMillis(intervalMinutes: Int): Long {
        return TimeUnit.MINUTES.toMillis(normalizeInterval(intervalMinutes).toLong())
    }

    private fun inFlightRecoveryMillis(intervalMinutes: Int): Long {
        return maxOf(minimumInFlightRecoveryMillis, intervalMillis(intervalMinutes) * 2L)
    }

    private fun cancelLegacyTimer(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(LEGACY_PERIODIC_WORK_NAME)
    }

    private const val INVALID_VERSION = Long.MIN_VALUE
}
