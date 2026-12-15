package ua.gov.meteo.vinnytsia.radiation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat

class ReminderReceiver : BroadcastReceiver() {

    companion object {
        const val CHANNEL_ID = "radiation_alarm_channel_v1"
        const val NOTIFICATION_ID = 7001

        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                    val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

                    val audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()

                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "Нагадування радіаційного контролю",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "Звукові сигнали за 5 хвилин до контрольного строку"
                        enableVibration(true)
                        vibrationPattern = longArrayOf(0, 500, 300, 500, 300, 500)
                        setSound(alarmUri, audioAttributes)
                        lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
                    }
                    manager.createNotificationChannel(channel)
                }
            }
        }

        fun triggerAlarmNotification(context: Context, title: String, message: String) {
            ensureNotificationChannel(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(message)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setSound(alarmUri)
                .setVibrate(longArrayOf(0, 500, 300, 500, 300, 500))
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setFullScreenIntent(pendingIntent, true)
                .build()

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, notification)

            // Додатково коротко відтворюємо системний сигнал, щоб гарантовано привернути увагу
            try {
                val ringtone = RingtoneManager.getRingtone(context, alarmUri)
                ringtone?.play()
                Handler(Looper.getMainLooper()).postDelayed({
                    try {
                        if (ringtone?.isPlaying == true) ringtone.stop()
                    } catch (_: Exception) {}
                }, 6000)
            } catch (_: Exception) {}
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val config = AppConfig(context)
        val slotKey = intent.getStringExtra("slot_key")
        val slotTime = intent.getStringExtra("slot_time") ?: ""
        val slotDate = intent.getStringExtra("slot_date") ?: ""

        if (config.soundEnabled && (slotKey == null || config.lastRemindedSlotKey != slotKey)) {
            if (slotKey != null) config.lastRemindedSlotKey = slotKey
            triggerAlarmNotification(
                context,
                "Радіаційний контроль — через 5 хв строк!",
                "Підготуйте та відправте звіт станом на $slotTime ($slotDate)"
            )
        }

        // Одразу плануємо наступний контрольний строк
        AlarmScheduler.scheduleNextReminder(context)
    }
}
