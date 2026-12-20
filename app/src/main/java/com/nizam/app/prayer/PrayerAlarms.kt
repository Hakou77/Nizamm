package com.nizam.app.prayer

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import com.nizam.app.R
import com.nizam.app.data.Mappers.toDomain
import com.nizam.app.data.NizamDatabase
import com.nizam.app.ui.MainActivity
import com.nizam.core.prayer.PrayerDay
import com.nizam.core.prayer.PrayerEngine
import com.nizam.core.prayer.PrayerId
import com.nizam.core.prayer.PrayerSettings
import kotlinx.coroutines.runBlocking
import java.time.LocalDate

/**
 * Adhan scheduling. Two rules matter here:
 *
 *  1. Exact, not "approximately". Adhan is a fixed-time obligation, so we use
 *     AlarmManager#setAlarmClock, which is exempt from Doze batching and shows the
 *     alarm icon so the user can see the promise the app made.
 *  2. Idempotent. Every (re)schedule cancels and re-derives from the engine, so a
 *     timezone change, a boot or an offset edit cannot double-fire an adhan.
 */
object PrayerAlarms {

    private const val CHANNEL_ADHAN = "adhan"
    private const val CHANNEL_PRE = "adhan_pre"
    private const val REQUEST_BASE = 1000
    private const val PRE_OFFSET_REQUEST_BASE = 2000

    fun schedule(context: Context, settings: PrayerSettings, daysAhead: Long = 3) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val engine = PrayerEngine(settings)
        val zone = settings.timeZone
        val today = LocalDate.now(zone)

        // Cancel the window we are about to rewrite (never touch unrelated alarms).
        for (day in 0..daysAhead) {
            for (id in PrayerId.five) {
                manager.cancel(pendingIntent(context, dayOffset = day.toInt(), prayer = id, requestBase = REQUEST_BASE))
                manager.cancel(pendingIntent(context, dayOffset = day.toInt(), prayer = id, requestBase = PRE_OFFSET_REQUEST_BASE))
            }
        }

        // Adhan switched off: the cancel loop above has already removed the alarms,
        // so nothing is left scheduled (and no alarm icon stays in the status bar).
        if (!settings.adhanEnabled) return

        if (!canScheduleExact(manager)) {
            // Graceful degradation: inexact but still delivered. The UI shows a banner
            // asking for the exact-alarm permission instead of silently lying.
            scheduleInexactFallback(context, manager, engine, today, daysAhead)
            return
        }

        for (day in 0..daysAhead) {
            val prayerDay = engine.day(today.plusDays(day))
            PrayerId.five.forEach { id ->
                val at = prayerDay.instantOf(id)
                if (at.isBefore(java.time.Instant.now())) return@forEach
                val trigger = at.toEpochMilli()
                manager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(
                        trigger,
                        showIntent(context, prayerDay, id),
                    ),
                    pendingIntent(context, day.toInt(), id, REQUEST_BASE, trigger),
                )
                if (settings.preAdhanMinutes > 0) {
                    manager.setAlarmClock(
                        AlarmManager.AlarmClockInfo(
                            trigger - settings.preAdhanMinutes * 60_000L,
                            showIntent(context, prayerDay, id),
                        ),
                        pendingIntent(
                            context, day.toInt(), id, PRE_OFFSET_REQUEST_BASE,
                            trigger - settings.preAdhanMinutes * 60_000L,
                        ),
                    )
                }
            }
        }
    }

    private fun scheduleInexactFallback(
        context: Context,
        manager: AlarmManager,
        engine: PrayerEngine,
        today: LocalDate,
        daysAhead: Long,
    ) {
        for (day in 0..daysAhead) {
            val prayerDay = engine.day(today.plusDays(day))
            PrayerId.five.forEach { id ->
                val at = prayerDay.instantOf(id)
                if (at.isBefore(java.time.Instant.now())) return@forEach
                manager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    at.toEpochMilli(),
                    pendingIntent(context, day.toInt(), id, REQUEST_BASE, at.toEpochMilli()),
                )
            }
        }
    }

    fun canScheduleExact(manager: AlarmManager): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) manager.canScheduleExactAlarms() else true

    fun isExactAlarmAllowed(context: Context): Boolean {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return false
        return canScheduleExact(manager)
    }

    private fun showIntent(context: Context, day: PrayerDay, id: PrayerId): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_BASE + id.ordinal,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_FOCUS_PRAYER, id.name)
                .putExtra(MainActivity.EXTRA_FOCUS_DATE, day.date.toString()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun pendingIntent(
        context: Context,
        dayOffset: Int,
        prayer: PrayerId,
        requestBase: Int,
        triggerAt: Long = 0L,
    ): PendingIntent {
        val requestCode = requestBase + dayOffset * 10 + prayer.ordinal
        val intent = Intent(context, AdhanReceiver::class.java)
            .setAction(ACTION_ADHAN)
            .putExtra(EXTRA_PRAYER, prayer.name)
            .putExtra(EXTRA_PRE, requestBase == PRE_OFFSET_REQUEST_BASE)
            .putExtra(EXTRA_TRIGGER_AT, triggerAt)
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ADHAN,
                context.getString(R.string.channel_adhan),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                // Ship your own adhan file as res/raw/adhan.ogg and uncomment:
                // setSound(Uri.parse("android.resource://${context.packageName}/R.raw.adhan"),
                //     AudioAttributes.Builder()
                //         .setUsage(AudioAttributes.USAGE_ALARM)
                //         .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                //         .build())
                setSound(
                    android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PRE,
                context.getString(R.string.channel_adhan_pre),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
    }

    const val ACTION_ADHAN = "com.nizam.app.ADHAN"
    const val EXTRA_PRAYER = "prayer"
    const val EXTRA_PRE = "pre"
    const val EXTRA_TRIGGER_AT = "trigger_at"
}

class AdhanReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PrayerAlarms.ACTION_ADHAN) return
        val settings = runBlocking {
            NizamDatabase.get(context).settings().prayer()?.toDomain()
        } ?: PrayerSettings()
        PrayerAlarms.ensureChannels(context)
        if (!settings.adhanEnabled) return

        val prayer = runCatching { PrayerId.valueOf(intent.getStringExtra(PrayerAlarms.EXTRA_PRAYER)!!) }
            .getOrNull() ?: return
        val isPre = intent.getBooleanExtra(PrayerAlarms.EXTRA_PRE, false)

        val notification = NotificationCompat.Builder(
            context,
            if (isPre) "adhan_pre" else "adhan",
        )
            .setSmallIcon(R.drawable.ic_prayer)
            .setContentTitle(
                if (isPre) context.getString(R.string.notif_prayer_pre_title, prayer.arabicName)
                else context.getString(R.string.notif_prayer_title, prayer.arabicName),
            )
            .setContentText(context.getString(R.string.notif_prayer_text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, prayer.ordinal,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()

        context.getSystemService(NotificationManager::class.java)
            ?.notify((if (isPre) 200 else 100) + prayer.ordinal, notification)

        // Re-arm the horizon: adhan scheduling is a rolling window, never a one-off.
        PrayerAlarms.schedule(context, settings)
    }
}
