package com.nizam.app.wird

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.nizam.app.NizamApp
import com.nizam.app.R
import com.nizam.app.rhythm.RhythmService
import com.nizam.app.ui.MainActivity
import com.nizam.core.prayer.PrayerEngine
import com.nizam.core.wird.AnchoredWird
import com.nizam.core.wird.QuotaWird
import com.nizam.core.wird.WirdDelivery
import com.nizam.core.wird.WirdOccurrence
import com.nizam.core.wird.WirdReminderKey
import com.nizam.core.wird.WirdReminders
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.LocalDate

/**
 * Ordinary reminders on channel `wird`.
 * Never uses `setAlarmClock`, full-screen intents, or DND.
 * Past occurrences are ignored on boot/re-arm by `WirdReminders.upcoming`.
 */
object WirdAlarms {

    const val CHANNEL_WIRD = "wird"
    const val ACTION_WIRD_REMINDER = "com.nizam.app.WIRD_REMINDER"
    const val EXTRA_WIRD_ID = "wird_id"
    const val EXTRA_DATE = "wird_date"
    const val EXTRA_TRIGGER_AT = "wird_trigger_at"

    private const val PREFS = "wird_alarms"
    private const val KEY_REQUEST_CODES = "scheduled_request_codes"

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_WIRD,
                context.getString(R.string.channel_wird),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
    }

    fun schedule(context: Context, daysAhead: Long = 3) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        ensureChannel(context)

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val oldCodes = prefs.getStringSet(KEY_REQUEST_CODES, emptySet()).orEmpty()
        oldCodes.mapNotNull { it.toIntOrNull() }.forEach { code ->
            manager.cancel(
                PendingIntent.getBroadcast(
                    context,
                    code,
                    Intent(context, WirdReminderReceiver::class.java).setAction(ACTION_WIRD_REMINDER),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        }

        val app = context.applicationContext as? NizamApp ?: return
        val upcoming = runBlocking {
            val policy = app.repository.wirdPolicy(Instant.now())
            val engine = PrayerEngine(app.repository.settings)
            val delivered = WirdPrefs(context).deliveredKeys()
            WirdReminders.upcoming(
                policy = policy,
                through = policy.today.plusDays(daysAhead),
                delivered = delivered,
                dayFor = { date -> engine.day(date) },
            )
        }

        val newCodes = mutableSetOf<String>()
        upcoming.forEach { occurrence ->
            val requestCode = requestCodeFor(occurrence.key)
            val intent = Intent(context, WirdReminderReceiver::class.java)
                .setAction(ACTION_WIRD_REMINDER)
                .putExtra(EXTRA_WIRD_ID, occurrence.key.wirdId)
                .putExtra(EXTRA_DATE, occurrence.key.date.toString())
                .putExtra(EXTRA_TRIGGER_AT, occurrence.at.toEpochMilli())
            val pi = PendingIntent.getBroadcast(
                context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            manager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                occurrence.at.toEpochMilli(),
                pi,
            )
            newCodes += requestCode.toString()
        }
        prefs.edit().putStringSet(KEY_REQUEST_CODES, newCodes).apply()
    }

    private fun requestCodeFor(key: WirdReminderKey): Int =
        30_000 + ("${key.wirdId}|${key.date}".hashCode() and 0x0FFF_FFFF)
}

class WirdReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WirdAlarms.ACTION_WIRD_REMINDER) return
        val wirdId = intent.getStringExtra(WirdAlarms.EXTRA_WIRD_ID) ?: return
        val date = intent.getStringExtra(WirdAlarms.EXTRA_DATE)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return
        val triggerMs = intent.getLongExtra(WirdAlarms.EXTRA_TRIGGER_AT, 0L)
        if (triggerMs <= 0L) return

        val app = context.applicationContext as? NizamApp ?: return
        WirdAlarms.ensureChannel(context)

        val key = WirdReminderKey(wirdId, date)
        val event = WirdOccurrence(key, Instant.ofEpochMilli(triggerMs))
        val phase = RhythmService.state.value?.phase

        runBlocking {
            val prefs = WirdPrefs(context)
            val policy = app.repository.wirdPolicy(Instant.now())
            val engine = PrayerEngine(app.repository.settings)
            val alreadyDelivered = key in prefs.deliveredKeys()
            val delivery = WirdReminders.delivery(
                policy = policy,
                event = event,
                alreadyDelivered = alreadyDelivered,
                phase = phase,
                dayFor = { d -> engine.day(d) },
            )
            if (delivery == WirdDelivery.SKIP) return@runBlocking
            val wird = policy.ledger.commitment(wirdId) ?: return@runBlocking
            if (!prefs.claim(key, pruneBefore = policy.today.minusDays(7))) return@runBlocking

            val text = when (wird) {
                is AnchoredWird -> context.getString(R.string.wird_reminder_text_anchored)
                is QuotaWird -> {
                    val progress = policy.quotaProgress(wird)
                    if (progress == null) context.getString(R.string.wird_reminder_text_anchored)
                    else context.getString(
                        R.string.wird_reminder_text_quota,
                        progress.distinctDays,
                        progress.effectiveTarget,
                        progress.remainingDaysInCycle,
                    )
                }
            }

            // Opens FocusScreen prefilled with this commitment — never auto-starts.
            val startNowIntent = PendingIntent.getActivity(
                context,
                key.hashCode(),
                Intent(context, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_OPEN_FOCUS_WIRD_ID, wird.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val notification = NotificationCompat.Builder(context, WirdAlarms.CHANNEL_WIRD)
                .setSmallIcon(R.drawable.ic_prayer)
                .setContentTitle(context.getString(R.string.wird_reminder_title, wird.name))
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setSilent(delivery == WirdDelivery.SILENT)
                .setAutoCancel(true)
                .setContentIntent(startNowIntent)
                .addAction(0, context.getString(R.string.wird_action_start_now), startNowIntent)
                .build()

            context.getSystemService(NotificationManager::class.java)
                ?.notify(4_000 + (key.hashCode() and 0x00FF_FFFF), notification)
        }

        WirdAlarms.schedule(context)
    }
}
