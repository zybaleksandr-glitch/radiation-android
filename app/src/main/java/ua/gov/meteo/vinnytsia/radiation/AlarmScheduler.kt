package ua.gov.meteo.vinnytsia.radiation

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

object AlarmScheduler {
    private const val REQUEST_CODE = 4101

    fun scheduleNextReminder(context: Context): String {
        val config = AppConfig(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        if (!config.soundEnabled) {
            cancelReminder(context)
            return "Фонові нагадування вимкнено."
        }

        val nextSlot = ScheduleHelper.getNextReminderSlot(Instant.now())
        val triggerInstant = nextSlot.utcSlot.minus(5, ChronoUnit.MINUTES)
        val triggerMillis = triggerInstant.toEpochMilli()

        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("slot_time", nextSlot.slotLocal.format(DateTimeFormatter.ofPattern("HH:mm")))
            putExtra("slot_date", nextSlot.slotLocal.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")))
            putExtra("slot_key", nextSlot.utcSlotKey)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val showIntent = Intent(context, MainActivity::class.java)
        val showPendingIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE + 1,
            showIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }

        if (canExact) {
            val clockInfo = AlarmManager.AlarmClockInfo(triggerMillis, showPendingIntent)
            alarmManager.setAlarmClock(clockInfo, pendingIntent)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
        }

        val kyivTrigger = triggerInstant.atZone(ScheduleHelper.kyivZone)
        return "Наступний сигнал: ${kyivTrigger.format(DateTimeFormatter.ofPattern("HH:mm dd.MM.yyyy"))}"
    }

    fun cancelReminder(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
    }
}
