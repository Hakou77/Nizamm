package com.nizam.app

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.nizam.app.charging.ChargingModeService
import com.nizam.app.data.Mappers.toDomain
import com.nizam.app.data.NizamDatabase
import com.nizam.app.data.NizamRepository
import com.nizam.app.data.UserPrefs
import com.nizam.app.prayer.PrayerAlarms
import com.nizam.app.wird.WirdAlarms
import com.nizam.core.charging.ChargingModeController
import com.nizam.core.charging.ChargingPolicy
import com.nizam.core.charging.ChargingStatus
import com.nizam.core.prayer.PrayerEngine
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class NizamApp : Application() {

    lateinit var repository: NizamRepository
        private set

    lateinit var userPrefs: UserPrefs
        private set

    override fun onCreate() {
        super.onCreate()
        repository = NizamRepository(NizamDatabase.get(this))
        userPrefs = UserPrefs(this)
        PrayerAlarms.ensureChannels(this)
        WirdAlarms.ensureChannel(this)

        runBlocking {
            repository.loadSettings()
            repository.bindAdhanScheduler { settings -> PrayerAlarms.schedule(this@NizamApp, settings) }
            repository.bindWirdScheduler { WirdAlarms.schedule(this@NizamApp) }
            repository.scheduleAdhans()
            repository.scheduleWirdReminders()
        }

        // Cheap, battery-friendly guard: every 15 minutes check whether the charging
        // window has opened/closed and start/stop the foreground service accordingly.
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "charging-window-guard",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ChargingWindowWorker>(15, TimeUnit.MINUTES).build(),
        )
    }
}

class ChargingWindowWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val settings = runBlocking {
            NizamDatabase.get(applicationContext).settings().prayer()?.toDomain()
        } ?: com.nizam.core.prayer.PrayerSettings()
        val prefs = runBlocking { UserPrefs(applicationContext).read() }

        val controller = ChargingModeController(
            policy = ChargingPolicy(extraAllowedPackages = prefs.extraAllowedPackages),
            ownPackageName = applicationContext.packageName,
        )
        val engine = PrayerEngine(settings)
        val today = LocalDate.now(settings.timeZone)
        val day = engine.day(today)
        val wakeOverride = UserPrefs.resolveWakeOverride(today, settings.timeZone, prefs)
        return when (controller.status(day, Instant.now(), wakeOverride)) {
            ChargingStatus.ACTIVE -> {
                ChargingModeService.start(applicationContext)
                Result.success()
            }
            else -> {
                ChargingModeService.stop(applicationContext)
                Result.success()
            }
        }
    }
}

/** After a reboot everything that was promised must be re-armed. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            -> {
                val app = context.applicationContext as NizamApp
                kotlinx.coroutines.runBlocking {
                    app.repository.scheduleAdhans()
                    app.repository.scheduleWirdReminders()
                }
            }
        }
    }
}
