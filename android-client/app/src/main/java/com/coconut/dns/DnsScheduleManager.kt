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
    }

    val scheduleFlow: Flow<DnsScheduleEntity?> = scheduleDao.getScheduleFlow()

    /**
     * Determines whether the current local time falls inside the scheduled protection window.
     * Handles crossing midnight (e.g. 23:00 to 06:00).
     */
    fun isInsideScheduleWindow(
        startHour: Int = 23,
        startMinute: Int = 0,
        endHour: Int = 6,
        endMinute: Int = 0,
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
     * Calculates the exact epoch milliseconds for the next transition boundary.
     */
    fun calculateNextBoundaryEpochMillis(
        startHour: Int = 23,
        startMinute: Int = 0,
        endHour: Int = 6,
        endMinute: Int = 0,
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
        scheduleDao.getSchedule() ?: DnsScheduleEntity(
            startHour = 23,
            startMinute = 0,
            endHour = 6,
            endMinute = 0,
            enabled = true
        ).also { scheduleDao.insertOrUpdate(it) }
    }

    suspend fun isConfiguredWindowActive(): Boolean = withContext(Dispatchers.IO) {
        val s = getScheduleOrDefault()
        // Night Lock is permanently mandatory; never bypassable even if DB flag was toggled off
        isInsideScheduleWindow(s.startHour, s.startMinute, s.endHour, s.endMinute)
    }

    suspend fun updateScheduleWindow(
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int
    ) = withContext(Dispatchers.IO) {
        val updated = DnsScheduleEntity(
            id = 1,
            enabled = true, // Night Lock is permanently enabled
            startHour = startHour.coerceIn(0, 23),
            startMinute = startMinute.coerceIn(0, 59),
            endHour = endHour.coerceIn(0, 23),
            endMinute = endMinute.coerceIn(0, 59),
            lastEvaluatedAtEpochMillis = System.currentTimeMillis()
        )
        scheduleDao.insertOrUpdate(updated)
        SyncManager.getInstance(appContext).enqueueDnsSchedule(updated)
        reconcileSchedule()
    }

    /**
     * Reconciles schedule enforcement state using the configured start/end window.
     * Night Lock is permanently mandatory and always armed.
     */
    suspend fun reconcileSchedule(enforceBoundary: Boolean = true): Boolean = withContext(Dispatchers.IO) {
        var schedule = getScheduleOrDefault()
        if (!schedule.enabled) {
            schedule = schedule.copy(enabled = true)
            scheduleDao.insertOrUpdate(schedule)
        }
        val now = System.currentTimeMillis()
        scheduleDao.updateLastEvaluated(now)

        val isInside = isInsideScheduleWindow(
            startHour = schedule.startHour,
            startMinute = schedule.startMinute,
            endHour = schedule.endHour,
            endMinute = schedule.endMinute
        )

        com.coconut.policy.LemonPolicyCoordinator.getInstance(appContext).reconcile("schedule_reconcile")
        armNextAlarm(schedule.startHour, schedule.startMinute, schedule.endHour, schedule.endMinute)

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

    private fun cancelNextAlarm() {
        val intent = Intent(appContext, DnsScheduleReceiver::class.java).apply {
            action = ACTION_SCHEDULE_BOUNDARY
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            PENDING_INTENT_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    suspend fun setScheduleEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        // Night Lock is permanently mandatory; always keep enabled = true
        val current = getScheduleOrDefault()
        val updated = current.copy(enabled = true, lastEvaluatedAtEpochMillis = System.currentTimeMillis())
        scheduleDao.insertOrUpdate(updated)
        SyncManager.getInstance(appContext).enqueueDnsSchedule(updated)
        reconcileSchedule()
    }
}
