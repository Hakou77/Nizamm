package com.nizam.app.rhythm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.nizam.app.NizamApp
import com.nizam.app.R
import com.nizam.app.data.UserPrefs
import com.nizam.app.data.UserPrefsData
import com.nizam.app.ui.MainActivity
import com.nizam.core.data.Ids
import com.nizam.core.energy.BlockKind
import com.nizam.core.prayer.PrayerEngine
import com.nizam.core.prayer.PrayerSettings
import com.nizam.core.rhythm.BlockRuntime
import com.nizam.core.rhythm.CloseReason
import com.nizam.core.rhythm.EarlyExitReason
import com.nizam.core.rhythm.FocusMode
import com.nizam.core.rhythm.RhythmEnforcer
import com.nizam.core.rhythm.RhythmEvent
import com.nizam.core.rhythm.RhythmPhase
import com.nizam.core.rhythm.RhythmPolicy
import com.nizam.core.rhythm.RhythmSession
import com.nizam.core.rhythm.RhythmSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * MODULE 3 (Android shell) — the only long-lived component.
 *
 * It owns a single [RhythmEnforcer] instance and drives it from a 1 Hz loop. All
 * *decisions* remain in :core; this class only turns events into notifications,
 * sounds and full-screen prompts, and makes sure the process is not killed while a
 * block is running (foreground service + wake lock during breaks).
 *
 * Timer integrity: the start instant, block id, kind and the task the user chose
 * are persisted. If Android kills the process, the next incarnation rebuilds the
 * [BlockRuntime] from those values and asks [RhythmEnforcer.resumeAfterSuspension]
 * — never `tick` — so a gap larger than the tolerance closes the block as an
 * integrity gap instead of silently continuing.
 *
 * Focus mode: an ad-hoc session with no day block. The user writes what they
 * are doing and picks a net-focus target (25/50/90); the same enforcer runs
 * pomodoro cycles and only *suggests* optional breaks (focus never pauses for
 * them). A focus session gets the maximum allowed ultradian cap (120 min) so a
 * 90-minute net target is reachable; the cap stays inside the 90–120 rule and
 * the target is still counted in focus seconds only.
 *
 * Session measurement: when a block closes (cap, target, early exit or integrity
 * gap), [RhythmSession] builds the [com.nizam.core.data.SessionRecord] and
 * optional [com.nizam.core.data.OverrideEvent]; the repository inserts them and
 * credits `Task.actualFocusSeconds` for the chosen task in one transaction.
 */
class RhythmService : Service() {

    companion object {
        const val ACTION_START = "start"
        const val ACTION_STOP = "stop"
        const val EXTRA_BLOCK_ID = "block_id"
        const val EXTRA_KIND = "kind"
        const val EXTRA_FIRST_DEEP = "first_deep"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_TARGET_MINUTES = "target_minutes"
        const val EXTRA_FOCUS_LABEL = "focus_label"
        const val EXTRA_EXIT_REASON = "exit_reason"

        private const val CHANNEL_ONGOING = "rhythm_ongoing"
        private const val CHANNEL_PROMPTS = "rhythm_prompts"
        private const val CHANNEL_ADHAN_GENTLE = "rhythm_adhan_gentle"
        private const val NOTIF_ONGOING = 1
        private const val NOTIF_COFFEE = 11
        private const val NOTIF_EYE = 12
        private const val NOTIF_POSTURE = 13
        private const val NOTIF_BIG_BREAK = 14
        private const val NOTIF_SHORT_BREAK = 15
        private const val NOTIF_CAP = 16
        private const val NOTIF_ADHAN_BANNER = 19
        private const val PREFS = "rhythm"
        private const val KEY_STARTED_AT = "started_at"
        private const val KEY_BLOCK_ID = "block_id"
        private const val KEY_KIND = "kind"
        private const val KEY_FIRST_DEEP = "first_deep"
        private const val KEY_TASK_ID = "task_id"
        private const val KEY_TARGET_MINUTES = "target_minutes"
        private const val KEY_FOCUS_LABEL = "focus_label"

        private val _state = MutableStateFlow<RhythmSnapshot?>(null)
        val state = _state.asStateFlow()

        private val _focusInfo = MutableStateFlow<FocusInfo?>(null)
        val focusInfo = _focusInfo.asStateFlow()

        private val _lastResult = MutableStateFlow<FocusResult?>(null)
        val lastResult = _lastResult.asStateFlow()

        private val _adhanBanner = MutableStateFlow<String?>(null)
        val adhanBanner = _adhanBanner.asStateFlow()

        fun dismissAdhanBanner() {
            _adhanBanner.value = null
        }

        private val _events = MutableSharedFlow<RhythmEvent>(extraBufferCapacity = 32)
        val events = _events.asSharedFlow()

        fun start(
            context: Context,
            blockId: String,
            kind: BlockKind,
            isFirstDeep: Boolean,
            taskId: String? = null,
        ) {
            val intent = Intent(context, RhythmService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_BLOCK_ID, blockId)
                putExtra(EXTRA_KIND, kind.name)
                putExtra(EXTRA_FIRST_DEEP, isFirstDeep)
                putExtra(EXTRA_TASK_ID, taskId)
            }
            context.startForegroundService(intent)
        }

        /** Starts an ad-hoc focus session that is independent of day blocks. */
        fun startFocus(
            context: Context,
            label: String,
            targetMinutes: Int,
            taskId: String? = null,
        ) {
            val intent = Intent(context, RhythmService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TARGET_MINUTES, targetMinutes)
                putExtra(EXTRA_FOCUS_LABEL, label)
                putExtra(EXTRA_TASK_ID, taskId)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context, reason: EarlyExitReason? = null) {
            val intent = Intent(context, RhythmService::class.java).setAction(ACTION_STOP)
            if (reason != null) intent.putExtra(EXTRA_EXIT_REASON, reason.name)
            context.startService(intent)
        }
    }

    /** What the current ad-hoc focus session is about (null for block sessions). */
    data class FocusInfo(val label: String, val targetMinutes: Int)

    /** Summary of the last finished focus session, shown once on the focus screen. */
    data class FocusResult(
        val label: String,
        val targetMinutes: Int,
        val focusMinutes: Long,
        val reason: CloseReason,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var enforcer = RhythmEnforcer()
    private var loop: Job? = null

    private var runtime: BlockRuntime? = null
    private var selectedTaskId: String? = null
    private var targetMinutes: Int = 0
    private var focusLabel: String? = null
    private var prefsData: UserPrefsData = UserPrefsData()
    private val notifiedPrayers = mutableSetOf<String>()
    private val sessionEvents = mutableListOf<RhythmEvent>()
    private var finishing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannels()
        when (intent?.action) {
            ACTION_STOP -> {
                val current = enforcer.snapshot()
                if (runtime == null && current.blockId == null) {
                    clearSessionState()
                    stopForegroundCompat()
                    stopSelf()
                    return START_NOT_STICKY
                }
                val exitReason = intent.getStringExtra(EXTRA_EXIT_REASON)
                    ?.let { name -> runCatching { EarlyExitReason.valueOf(name) }.getOrNull() }
                val snapshot = enforcer.endBlockEarly()
                val reason = publishEvents() ?: CloseReason.USER_ENDED
                finishSession(snapshot, reason, exitReason)
                return START_NOT_STICKY
            }

            ACTION_START -> {
                startForeground(NOTIF_ONGOING, ongoingNotification(enforcer.snapshot()))
                if (isBlockActive()) {
                    // Never start a second enforcer block or overwrite a persisted one.
                    updateOngoing(enforcer.snapshot())
                    return START_STICKY
                }
                if (restorePersistedBlock()) {
                    // A previous process died with an active block: close it honestly
                    // instead of letting a new tap overwrite the evidence.
                    return START_STICKY
                }
                prefsData = loadPrefsSnapshot()
                val requestedTarget = intent.getIntExtra(EXTRA_TARGET_MINUTES, 0)
                val requestedLabel = intent.getStringExtra(EXTRA_FOCUS_LABEL)
                    ?.trim()?.takeIf { it.isNotEmpty() }
                if (requestedTarget > 0) {
                    val valid = runCatching { FocusMode.validateTarget(requestedTarget) }.isSuccess
                    if (!valid) {
                        clearSessionState()
                        stopForegroundCompat()
                        stopSelf()
                        return START_NOT_STICKY
                    }
                    targetMinutes = requestedTarget
                    focusLabel = requestedLabel ?: "تركيز"
                    enforcer = focusEnforcer()
                    beginBlock(
                        blockId = "focus-${Ids.new()}",
                        kind = BlockKind.DEEP_WORK,
                        firstDeep = false,
                        taskId = intent.getStringExtra(EXTRA_TASK_ID),
                    )
                } else {
                    val blockId = intent.getStringExtra(EXTRA_BLOCK_ID) ?: "block"
                    val kind = runCatching {
                        BlockKind.valueOf(intent.getStringExtra(EXTRA_KIND) ?: "")
                    }.getOrDefault(BlockKind.DEEP_WORK)
                    val firstDeep = intent.getBooleanExtra(EXTRA_FIRST_DEEP, false)
                    val taskId = intent.getStringExtra(EXTRA_TASK_ID)
                    targetMinutes = 0
                    focusLabel = null
                    enforcer = blockEnforcer()
                    beginBlock(blockId, kind, firstDeep, taskId)
                }
                startLoop()
                return START_STICKY
            }

            else -> {
                // Restarted by the system without an intent: resume honestly.
                startForeground(NOTIF_ONGOING, ongoingNotification(enforcer.snapshot()))
                if (!restorePersistedBlock()) {
                    stopForegroundCompat()
                    stopSelf()
                    return START_NOT_STICKY
                }
                return START_STICKY
            }
        }
    }

    private fun loadPrefsSnapshot(): UserPrefsData =
        runCatching {
            val store = (application as? NizamApp)?.userPrefs ?: UserPrefs(applicationContext)
            runBlocking(Dispatchers.IO) { store.read() }
        }.getOrDefault(UserPrefsData())

    private fun currentPrayerSettings(): PrayerSettings =
        (application as? NizamApp)?.repository?.settings ?: PrayerSettings()

    private fun blockEnforcer(): RhythmEnforcer = RhythmEnforcer(
        policy = RhythmPolicy(
            coffeeCutoffTime = prefsData.coffeeCutoffTime,
            timeZone = currentPrayerSettings().timeZone,
        ),
    )

    private fun focusEnforcer(): RhythmEnforcer = RhythmEnforcer(
        policy = RhythmPolicy(
            deepWorkCap = Duration.ofMinutes(120),
            coffeeCutoffTime = prefsData.coffeeCutoffTime,
            timeZone = currentPrayerSettings().timeZone,
        ),
    )

    private fun isBlockActive(): Boolean {
        val phase = enforcer.snapshot().phase
        // The enforcer no longer pauses in SHORT_BREAK/BIG_BREAK phases; focus runs
        // until the cap and breaks are optional suggestions.
        return runtime != null || phase == RhythmPhase.FOCUS
    }

    private fun beginBlock(blockId: String, kind: BlockKind, firstDeep: Boolean, taskId: String?) {
        val startedAt = Instant.now()
        val rt = BlockRuntime(
            blockId = blockId,
            kind = kind,
            startedAt = startedAt,
            isFirstDeepBlockOfDay = firstDeep,
        )
        runtime = rt
        selectedTaskId = taskId
        notifiedPrayers.clear()
        _adhanBanner.value = null
        sessionEvents.clear()
        if (targetMinutes > 0) {
            _lastResult.value = null
            _focusInfo.value = FocusInfo(focusLabel ?: "تركيز", targetMinutes)
        } else {
            _focusInfo.value = null
            _lastResult.value = null
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putLong(KEY_STARTED_AT, startedAt.toEpochMilli())
            .putString(KEY_BLOCK_ID, blockId)
            .putString(KEY_KIND, kind.name)
            .putBoolean(KEY_FIRST_DEEP, firstDeep)
            .putString(KEY_TASK_ID, taskId)
            .putInt(KEY_TARGET_MINUTES, targetMinutes)
            .putString(KEY_FOCUS_LABEL, focusLabel)
            .apply()
        enforcer.startBlock(rt)
        publishEvents()
        val snapshot = enforcer.snapshot(startedAt)
        _state.value = snapshot
        updateOngoing(snapshot)
    }

    /**
     * Rebuilds an active block from persisted state after process death, then
     * delegates the gap decision to [RhythmEnforcer.resumeAfterSuspension] so the
     * `tick` vs `resumeAfterSuspension` contract stays intact (only the latter
     * closes as INTEGRITY_GAP).
     */
    private fun restorePersistedBlock(): Boolean {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val startedAtMs = prefs.getLong(KEY_STARTED_AT, 0L)
        if (startedAtMs <= 0L) return false
        val blockId = prefs.getString(KEY_BLOCK_ID, null) ?: "block"
        val kind = runCatching {
            BlockKind.valueOf(prefs.getString(KEY_KIND, BlockKind.DEEP_WORK.name) ?: "")
        }.getOrDefault(BlockKind.DEEP_WORK)
        selectedTaskId = prefs.getString(KEY_TASK_ID, null)
        targetMinutes = prefs.getInt(KEY_TARGET_MINUTES, 0)
        focusLabel = prefs.getString(KEY_FOCUS_LABEL, null)
        prefsData = loadPrefsSnapshot()
        if (targetMinutes > 0) {
            enforcer = focusEnforcer()
            _focusInfo.value = FocusInfo(focusLabel ?: "تركيز", targetMinutes)
        } else {
            enforcer = blockEnforcer()
            _focusInfo.value = null
        }
        val rt = BlockRuntime(
            blockId = blockId,
            kind = kind,
            startedAt = Instant.ofEpochMilli(startedAtMs),
            isFirstDeepBlockOfDay = false,
        )
        runtime = rt
        sessionEvents.clear()
        // Rehydrate, discard the synthetic start events (coffee already had its
        // chance), then ask the suspension hook to decide whether the gap is honest.
        enforcer.startBlock(rt)
        enforcer.drainEvents()
        val snapshot = enforcer.resumeAfterSuspension()
        _state.value = snapshot
        val closeReason = publishEvents()
        if (snapshot.phase == RhythmPhase.BLOCK_ENDED) {
            finishSession(snapshot, closeReason ?: CloseReason.INTEGRITY_GAP)
        } else {
            updateOngoing(snapshot)
            startLoop()
        }
        return true
    }

    private fun startLoop() {
        loop?.cancel()
        loop = scope.launch {
            while (isActive) {
                val snapshot = enforcer.tick()
                _state.value = snapshot
                val closeReason = publishEvents()
                checkMidFocusAdhan(snapshot)
                updateOngoing(snapshot)
                if (snapshot.phase == RhythmPhase.BLOCK_ENDED) {
                    finishSession(snapshot, closeReason ?: CloseReason.CAP_REACHED)
                    break
                }
                if (targetMinutes > 0 && FocusMode.targetReached(snapshot, targetMinutes)) {
                    val done = enforcer.completeAtTarget()
                    _state.value = done
                    val reason = publishEvents() ?: CloseReason.TARGET_REACHED
                    updateOngoing(done)
                    finishSession(done, reason)
                    break
                }
                delay(1_000L)
            }
        }
    }

    private fun checkMidFocusAdhan(snapshot: RhythmSnapshot) {
        if (!prefsData.adhanMidFocusBanner || snapshot.phase != RhythmPhase.FOCUS) return
        val startedAt = runtime?.startedAt ?: return
        val now = Instant.now()
        val settings = currentPrayerSettings()
        val day = PrayerEngine(settings).day(LocalDate.now(settings.timeZone))
        day.prayers().forEach { prayer ->
            if (!startedAt.isBefore(prayer.at)) return@forEach
            val elapsed = Duration.between(prayer.at, now).seconds
            if (elapsed in 0L..180L) {
                val key = "${day.date}:${prayer.id.name}"
                if (notifiedPrayers.add(key)) {
                    val text = getString(R.string.adhan_mid_focus_banner, prayer.id.arabicName)
                    _adhanBanner.value = text
                    notifyGentleAdhan(text)
                }
            }
        }
    }

    private fun notifyGentleAdhan(text: String) {
        val intent = PendingIntent.getActivity(
            this, NOTIF_ADHAN_BANNER, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ADHAN_GENTLE)
            .setSmallIcon(R.drawable.ic_prayer)
            .setContentTitle(getString(R.string.adhan_mid_focus_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(intent)
            .build()
        getSystemService(NotificationManager::class.java)?.notify(NOTIF_ADHAN_BANNER, notification)
    }

    /** Drains queued enforcer events, keeping them for the session ledger; returns the close reason if the block ended. */
    private fun publishEvents(): CloseReason? {
        var closed: CloseReason? = null
        enforcer.drainEvents().forEach { event ->
            sessionEvents += event
            if (event is RhythmEvent.BlockClosed) closed = event.reason
            _events.tryEmit(event)
            when (event) {
                is RhythmEvent.CoffeeReminderDue -> notifyPrompt(
                    notifId = NOTIF_COFFEE,
                    title = getString(R.string.prompt_coffee_title),
                    text = getString(R.string.prompt_coffee_text),
                )

                is RhythmEvent.EyeRuleDue -> notifyPrompt(
                    notifId = NOTIF_EYE,
                    title = getString(R.string.prompt_eye_title),
                    text = getString(R.string.prompt_eye_text, event.feet, event.seconds),
                )
                // Break suggestions below are gentle heads-up notifications only:
                // no full-screen intent, focus keeps running and needs no action.

                is RhythmEvent.PostureCheckDue -> notifyPrompt(
                    notifId = NOTIF_POSTURE,
                    title = getString(R.string.prompt_posture_title),
                    text = getString(R.string.prompt_posture_text),
                )

                is RhythmEvent.BigBreakSuggested -> notifyPrompt(
                    notifId = NOTIF_BIG_BREAK,
                    title = getString(R.string.prompt_big_break_title, event.minutes),
                    text = getString(R.string.prompt_big_break_text),
                )

                is RhythmEvent.ShortBreakSuggested -> notifyPrompt(
                    notifId = NOTIF_SHORT_BREAK,
                    title = getString(R.string.prompt_short_break_title, event.minutes),
                    text = getString(R.string.prompt_short_break_text),
                )

                is RhythmEvent.BlockCapReached -> notifyPrompt(
                    notifId = NOTIF_CAP,
                    title = getString(R.string.prompt_cap_title),
                    text = getString(R.string.prompt_cap_text),
                )

                is RhythmEvent.BlockClosed -> Unit // persisted in finishSession
                is RhythmEvent.FocusStarted -> Unit
            }
        }
        return closed
    }

    private fun finishSession(
        snapshot: RhythmSnapshot,
        closeReason: CloseReason,
        exitReason: EarlyExitReason? = null,
    ) {
        if (finishing) return
        finishing = true
        loop?.cancel()
        loop = null
        val rt = runtime
        val taskId = selectedTaskId
        val label = focusLabel
        val target = targetMinutes
        val endedAt = sessionEvents.filterIsInstance<RhythmEvent.BlockClosed>()
            .lastOrNull()?.at ?: Instant.now()
        val record = rt?.let {
            RhythmSession.record(
                runtime = it,
                taskId = taskId,
                snapshot = snapshot,
                closeReason = closeReason,
                events = sessionEvents,
                endedAt = endedAt,
                label = label,
            )
        }
        val override = RhythmSession.overrideFor(
            closeReason = closeReason,
            at = endedAt,
            note = RhythmSession.exitNote(exitReason, label ?: rt?.blockId),
        )
        if (target > 0) {
            _lastResult.value = FocusResult(
                label = label ?: "تركيز",
                targetMinutes = target,
                focusMinutes = snapshot.focusTotal.toMinutes(),
                reason = closeReason,
            )
        }
        val repo = (application as? NizamApp)?.repository
        scope.launch {
            if (repo != null) {
                runCatching {
                    record?.let {
                        repo.recordSession(it)
                        repo.recordMeasuredActFromSession(it)
                    }
                    override?.let { repo.recordOverride(it) }
                }.onFailure { Log.w("Nizam", "session persist failed", it) }
            } else if (record != null) {
                Log.i("Nizam", "finished session ${record.id} focus=${record.focusSeconds}s")
            }
            clearSessionState()
            _state.value = null
            finishing = false
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun clearSessionState() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().clear().apply()
        runtime = null
        selectedTaskId = null
        targetMinutes = 0
        focusLabel = null
        sessionEvents.clear()
        notifiedPrayers.clear()
        _adhanBanner.value = null
        _focusInfo.value = null
    }

    private fun updateOngoing(snapshot: RhythmSnapshot) {
        getSystemService(NotificationManager::class.java)
            ?.notify(NOTIF_ONGOING, ongoingNotification(snapshot))
    }

    private fun ongoingNotification(snapshot: RhythmSnapshot): Notification {
        val minutes = snapshot.phaseRemaining.toMinutes()
        val seconds = (snapshot.phaseRemaining.seconds % 60).toInt()
        val title = when (snapshot.phase) {
            RhythmPhase.FOCUS -> getString(R.string.ongoing_focus, minutes, seconds)
            RhythmPhase.SHORT_BREAK -> getString(R.string.ongoing_short_break, minutes, seconds)
            RhythmPhase.BIG_BREAK -> getString(R.string.ongoing_big_break, minutes, seconds)
            else -> getString(R.string.app_name)
        }
        val text = if (targetMinutes > 0) {
            getString(
                R.string.ongoing_focus_progress,
                focusLabel ?: getString(R.string.app_name),
                snapshot.focusTotal.toMinutes().toInt(),
                targetMinutes,
            )
        } else {
            getString(
                R.string.ongoing_subtitle,
                snapshot.focusTotal.toMinutes(),
                snapshot.cap.toMinutes(),
            )
        }
        val (progressMax, progressValue) = if (targetMinutes > 0) {
            targetMinutes to snapshot.focusTotal.toMinutes().toInt().coerceIn(0, targetMinutes)
        } else {
            snapshot.cap.toMinutes().toInt().coerceAtLeast(1) to
                snapshot.capRemaining.toMinutes().toInt()
        }
        return NotificationCompat.Builder(this, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(progressMax, progressValue, false)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()
    }

    private fun notifyPrompt(notifId: Int, title: String, text: String) {
        // All rhythm prompts (including break suggestions) are ordinary heads-up
        // notifications: no full-screen intent, no alarm clock, no forced takeover.
        val intent = PendingIntent.getActivity(
            this, notifId, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_PROMPTS)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(intent)
            .build()
        getSystemService(NotificationManager::class.java)?.notify(notifId, notification)
    }

    private fun ensureChannels() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ONGOING, getString(R.string.channel_ongoing), NotificationManager.IMPORTANCE_LOW),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PROMPTS, getString(R.string.channel_prompts), NotificationManager.IMPORTANCE_HIGH),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ADHAN_GENTLE, getString(R.string.channel_adhan_gentle), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
        else @Suppress("DEPRECATION") stopForeground(true)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
