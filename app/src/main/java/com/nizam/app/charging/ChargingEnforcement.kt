package com.nizam.app.charging

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.view.accessibility.AccessibilityEvent
import androidx.core.app.NotificationCompat
import com.nizam.app.R
import com.nizam.app.data.NizamDatabase
import com.nizam.app.data.Mappers.toDomain
import com.nizam.app.data.UserPrefs
import com.nizam.core.charging.AppDecision
import com.nizam.core.charging.ChargingModeController
import com.nizam.core.charging.ChargingPolicy
import com.nizam.core.charging.ChargingStatus
import com.nizam.core.prayer.PrayerEngine
import com.nizam.core.prayer.PrayerSettings
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.LocalDate

/**
 * MODULE 3 (Android shell) — MORNING CHARGING MODE.
 *
 * Three execution surfaces, one decision (made in :core by [ChargingModeController]):
 *
 *  1. [ChargingModeService]  — foreground service that owns the window and the
 *     persistent notification. (No Do-Not-Disturb: the user does not want it.)
 *  2. [AppBlockerAccessibilityService] — sees which app came to the foreground and
 *     opens the blocker screen for blocked packages.
 *  3. [UsageStatsFallback] — polling path for users who refuse Accessibility. Same
 *     decision function, weaker enforcement (it cannot be instant), and the UI says so.
 *
 * SAFETY INVARIANTS (do not remove):
 *  - telephony / emergency / alarm packages are always allowed, decided in :core;
 *  - the blocker screen cannot be dismissed with Back or Home;
 *  - the only exit is a 10-second hold, and it is logged as an OverrideEvent.
 */
class ChargingModeService : Service() {

    companion object {
        private const val CHANNEL = "charging_mode"
        private const val NOTIF_ID = 42
        fun start(context: Context) {
            context.startForegroundService(Intent(context, ChargingModeService::class.java))
        }
        fun stop(context: Context) {
            context.stopService(Intent(context, ChargingModeService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        val remaining = runCatching { remainingMinutes() }.getOrDefault(40)
        startForeground(NOTIF_ID, buildNotification(remainingMinutes = remaining))
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_charging), NotificationManager.IMPORTANCE_LOW),
        )
    }

    private fun remainingMinutes(): Int = runBlocking {
        val settings = NizamDatabase.get(applicationContext).settings().prayer()?.toDomain()
            ?: PrayerSettings()
        val prefs = UserPrefs(applicationContext).read()
        val controller = ChargingModeController(
            policy = ChargingPolicy(extraAllowedPackages = prefs.extraAllowedPackages),
            ownPackageName = packageName,
        )
        val today = LocalDate.now(settings.timeZone)
        val day = PrayerEngine(settings).day(today)
        val wakeOverride = UserPrefs.resolveWakeOverride(today, settings.timeZone, prefs)
        controller.windowFor(day, wakeOverride).remaining(Instant.now()).toMinutes().toInt().coerceAtLeast(1)
    }

    private fun buildNotification(remainingMinutes: Int): Notification {
        val actions = ChargingModeController().actions().flatten().take(3)
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_sun)
            .setContentTitle(getString(R.string.charging_title))
            .setContentText(getString(R.string.charging_notification_text, remainingMinutes))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0,
                    Intent(this, ChargingBlockActivity::class.java)
                        .putExtra(ChargingBlockActivity.EXTRA_FROM_NOTIFICATION, true),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        actions.forEach { action ->
            builder.addAction(0, getString(actionLabel(action)), null)
        }
        return builder.build()
    }

    private fun actionLabel(action: com.nizam.core.charging.ChargingAction): Int = when (action) {
        com.nizam.core.charging.ChargingAction.SUNLIGHT -> R.string.charging_action_sunlight
        com.nizam.core.charging.ChargingAction.WALK -> R.string.charging_action_walk
        com.nizam.core.charging.ChargingAction.PODCAST -> R.string.charging_action_podcast
        com.nizam.core.charging.ChargingAction.FAMILY_CALL -> R.string.charging_action_family
    }
}

/**
 * The decision is delegated to :core. This service contains no policy at all.
 */
class AppBlockerAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString() ?: return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (packageName == this.packageName) return

        val decision = decisionFor(packageName)
        if (decision is AppDecision.Block) {
            val intent = Intent(this, ChargingBlockActivity::class.java)
                .putExtra(ChargingBlockActivity.EXTRA_BLOCKED_PACKAGE, packageName)
                .putExtra(ChargingBlockActivity.EXTRA_REASON_AR, decision.reasonAr)
                .putExtra(ChargingBlockActivity.EXTRA_REASON_EN, decision.reasonEn)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(intent)
        }
    }

    private fun decisionFor(packageName: String): AppDecision = runBlocking {
        val ctx = this@AppBlockerAccessibilityService
        val settings = NizamDatabase.get(ctx).settings().prayer()?.toDomain() ?: PrayerSettings()
        val prefs = UserPrefs(ctx).read()
        val controller = ChargingModeController(
            policy = ChargingPolicy(extraAllowedPackages = prefs.extraAllowedPackages),
            ownPackageName = ctx.packageName,
        )
        val today = LocalDate.now(settings.timeZone)
        val day = PrayerEngine(settings).day(today)
        val wakeOverride = UserPrefs.resolveWakeOverride(today, settings.timeZone, prefs)
        controller.evaluate(packageName, day, Instant.now(), wakeOverride)
    }

    override fun onInterrupt() = Unit
}

/**
 * Play-policy-safe fallback: no Accessibility service, just UsageStats polling while
 * the charging window is active. Weaker (cannot intercept instantly) but honest, and
 * it is what makes the app distributable on Google Play without an accessibility
 * declaration. Documented trade-off; see docs/00_BUILD_PLAN.md §7.
 */
class UsageStatsFallback(private val context: Context) {
    fun foregroundPackage(): String? {
        val manager = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        val events = manager.queryEvents(now - 10_000, now)
        val event = android.app.usage.UsageEvents.Event()
        var last: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == android.app.usage.UsageEvents.Event.MOVE_TO_FOREGROUND) {
                last = event.packageName
            }
        }
        return last
    }

    fun isActive(settings: PrayerSettings, now: Instant = Instant.now()): Boolean = runBlocking {
        val prefs = UserPrefs(context).read()
        val controller = ChargingModeController(
            policy = ChargingPolicy(extraAllowedPackages = prefs.extraAllowedPackages),
            ownPackageName = context.packageName,
        )
        val today = LocalDate.now(settings.timeZone)
        val day = PrayerEngine(settings).day(today)
        val wakeOverride = UserPrefs.resolveWakeOverride(today, settings.timeZone, prefs)
        controller.status(day, now, wakeOverride) == ChargingStatus.ACTIVE
    }
}
