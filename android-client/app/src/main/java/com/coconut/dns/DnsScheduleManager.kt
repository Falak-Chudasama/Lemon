package com.coconut.dns

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.coconut.data.AppDatabase
import com.coconut.data.DnsScheduleEntity
import com.coconut.sync.SyncManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.Calendar

class DnsScheduleManager(private val context: Context) {
    private val appContext = context.applicationContext
    private val db = AppDatabase.get(appContext)
    private val scheduleDao = db.dnsScheduleDao()
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    companion object {
        const val ACTION_SCHEDULE_BOUNDARY = "com.coconut.action.DNS_SCHEDULE_BOUNDARY"
        const val PENDING_INTENT_REQUEST_CODE = 4040

        // Night Lock is PERMANENTLY FIXED to 11:00 PM – 6:00 AM forever.
        const val NIGHT_LOCK_START_HOUR = 23
        const val NIGHT_LOCK_START_MINUTE = 0
        const val NIGHT_LOCK_END_HOUR = 6
        const val NIGHT_LOCK_END_MINUTE = 0
        const val NIGHT_LOCK_WINDOW_LABEL = "11:00 PM – 6:00 AM"

        fun formatTime12H(hour24: Int, minute: Int): String {
            val period = if (hour24 < 12) "AM" else "PM"
            val hour12 = when {
                hour24 == 0 -> 12
                hour24 > 12 -> hour24 - 12
                else -> hour24
            }
            return if (minute == 0) "$hour12:00 $period" else "%d:%02d %s".format(hour12, minute, period)
        }

        fun formatWindow12H(startHour: Int, startMinute: Int, endHour: Int, endMinute: Int): String {
            return "${formatTime12H(startHour, startMinute)} – ${formatTime12H(endHour, endMinute)}"
        }

        fun isInsidePermanentNightLock(calendar: Calendar = Calendar.getInstance()): Boolean {
            val curMin = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
            val startMin = NIGHT_LOCK_START_HOUR * 60 + NIGHT_LOCK_START_MINUTE
            val endMin = NIGHT_LOCK_END_HOUR * 60 + NIGHT_LOCK_END_MINUTE
            return curMin >= startMin || curMin < endMin
        }
    }

    val scheduleFlow: Flow<DnsScheduleEntity?> = scheduleDao.getScheduleFlow()

    /**
     * Determines whether the given local time falls inside the window.
     * Handles crossing midnight (e.g. 23:00 to 06:00).
     */
    fun isInsideScheduleWindow(
        startHour: Int = NIGHT_LOCK_START_HOUR,
        startMinute: Int = NIGHT_LOCK_START_MINUTE,
        endHour: Int = NIGHT_LOCK_END_HOUR,
        endMinute: Int = NIGHT_LOCK_END_MINUTE,
        calendar: Calendar = Calendar.getInstance()
    ): Boolean {
        val currentMinutes = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        val startMinutes = startHour * 60 + startMinute
        val endMinutes = endHour * 60 + endMinute

        return if (startMinutes > endMinutes) {
            currentMinutes >= startMinutes || currentMinutes < endMinutes
        } else if (startMinutes < endMinutes) {
            currentMinutes in startMinutes until endMinutes
        } else {
            false
        }
    }

    /**
     * Calculates the exact epoch milliseconds for the next Night Lock boundary (11:00 PM or 6:00 AM).
     */
    fun calculateNextBoundaryEpochMillis(
        startHour: Int = NIGHT_LOCK_START_HOUR,
        startMinute: Int = NIGHT_LOCK_START_MINUTE,
        endHour: Int = NIGHT_LOCK_END_HOUR,
        endMinute: Int = NIGHT_LOCK_END_MINUTE,
        nowCalendar: Calendar = Calendar.getInstance()
    ): Long {
        val isInside = isInsideScheduleWindow(startHour, startMinute, endHour, endMinute, nowCalendar)

        val target = Calendar.getInstance(nowCalendar.timeZone).apply {
            timeInMillis = nowCalendar.timeInMillis
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        if (isInside) {
            target.set(Calendar.HOUR_OF_DAY, endHour)
            target.set(Calendar.MINUTE, endMinute)
            if (target.timeInMillis <= nowCalendar.timeInMillis) {
                target.add(Calendar.DAY_OF_YEAR, 1)
            }
        } else {
            target.set(Calendar.HOUR_OF_DAY, startHour)
            target.set(Calendar.MINUTE, startMinute)
            if (target.timeInMillis <= nowCalendar.timeInMillis) {
                target.add(Calendar.DAY_OF_YEAR, 1)
            }
        }

        return target.timeInMillis
    }

    fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun requestExactAlarmPermission(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${activity.packageName}")
            }
            activity.startActivity(intent)
        }
    }

    suspend fun getScheduleOrDefault(): DnsScheduleEntity = withContext(Dispatchers.IO) {
        val permanent = DnsScheduleEntity(
            id = 1,
            startHour = NIGHT_LOCK_START_HOUR,
            startMinute = NIGHT_LOCK_START_MINUTE,
            endHour = NIGHT_LOCK_END_HOUR,
            endMinute = NIGHT_LOCK_END_MINUTE,
            enabled = true
        )
        val existing = scheduleDao.getSchedule()
        if (existing == null || !existing.enabled ||
            existing.startHour != NIGHT_LOCK_START_HOUR ||
            existing.startMinute != NIGHT_LOCK_START_MINUTE ||
            existing.endHour != NIGHT_LOCK_END_HOUR ||
            existing.endMinute != NIGHT_LOCK_END_MINUTE
        ) {
            val healed = permanent.copy(lastEvaluatedAtEpochMillis = existing?.lastEvaluatedAtEpochMillis ?: 0L)
            scheduleDao.insertOrUpdate(healed)
            healed
        } else {
            existing
        }
    }

    suspend fun isConfiguredWindowActive(): Boolean = withContext(Dispatchers.IO) {
        getScheduleOrDefault()
        // Night Lock is permanently locked to 11:00 PM – 6:00 AM
        isInsidePermanentNightLock()
    }

    suspend fun updateScheduleWindow(
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int
    ) = withContext(Dispatchers.IO) {
        // Night Lock window is permanently immutable (11:00 PM – 6:00 AM).
        val fixed = DnsScheduleEntity(
            id = 1,
            enabled = true,
            startHour = NIGHT_LOCK_START_HOUR,
            startMinute = NIGHT_LOCK_START_MINUTE,
            endHour = NIGHT_LOCK_END_HOUR,
            endMinute = NIGHT_LOCK_END_MINUTE,
            lastEvaluatedAtEpochMillis = System.currentTimeMillis()
        )
        scheduleDao.insertOrUpdate(fixed)
        SyncManager.getInstance(appContext).enqueueDnsSchedule(fixed)
        reconcileSchedule()
    }

    suspend fun reconcileSchedule(enforceBoundary: Boolean = true): Boolean = withContext(Dispatchers.IO) {
        getScheduleOrDefault()
        val now = System.currentTimeMillis()
        scheduleDao.updateLastEvaluated(now)

        val isInside = isInsidePermanentNightLock()

        com.coconut.policy.LemonPolicyCoordinator.getInstance(appContext).reconcile("schedule_reconcile")
        armNextAlarm(NIGHT_LOCK_START_HOUR, NIGHT_LOCK_START_MINUTE, NIGHT_LOCK_END_HOUR, NIGHT_LOCK_END_MINUTE)

        DomainQueueManager(appContext).applyMaturedRequests()
        isInside
    }

    private fun armNextAlarm(startHour: Int, startMinute: Int, endHour: Int, endMinute: Int) {
        val nextBoundaryMillis = calculateNextBoundaryEpochMillis(startHour, startMinute, endHour, endMinute)
        val intent = Intent(appContext, DnsScheduleReceiver::class.java).apply {
            action = ACTION_SCHEDULE_BOUNDARY
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            PENDING_INTENT_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextBoundaryMillis, pendingIntent)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextBoundaryMillis, pendingIntent)
                }
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextBoundaryMillis, pendingIntent)
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextBoundaryMillis, pendingIntent)
        }
    }

    suspend fun setScheduleEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        val fixed = DnsScheduleEntity(
            id = 1,
            enabled = true,
            startHour = NIGHT_LOCK_START_HOUR,
            startMinute = NIGHT_LOCK_START_MINUTE,
            endHour = NIGHT_LOCK_END_HOUR,
            endMinute = NIGHT_LOCK_END_MINUTE,
            lastEvaluatedAtEpochMillis = System.currentTimeMillis()
        )
        scheduleDao.insertOrUpdate(fixed)
        SyncManager.getInstance(appContext).enqueueDnsSchedule(fixed)
        reconcileSchedule()
    }
}
