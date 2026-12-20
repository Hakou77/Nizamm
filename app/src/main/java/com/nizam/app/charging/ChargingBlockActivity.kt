package com.nizam.app.charging

import android.annotation.SuppressLint
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.lifecycleScope
import com.nizam.app.NizamApp
import com.nizam.app.data.UserPrefs
import com.nizam.app.data.WakeMode
import com.nizam.app.ui.ChargingModeScreen
import com.nizam.core.charging.ChargingModeController
import com.nizam.core.charging.ChargingPolicy
import com.nizam.core.charging.SunlightGuidance
import com.nizam.core.data.OverrideEvent
import com.nizam.core.data.OverrideKind
import com.nizam.core.prayer.PrayerEngine
import com.nizam.core.prayer.PrayerSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate

/**
 * The blocker screen. Rules encoded here:
 *  - Back does nothing (no dismiss);
 *  - leaving via Home is possible only if the OS allows it, and the accessibility
 *    service will simply re-open the screen;
 *  - the escape hatch is a 10 second hold, and it is *recorded*.
 */
class ChargingBlockActivity : ComponentActivity() {

    companion object {
        const val EXTRA_BLOCKED_PACKAGE = "blocked_package"
        const val EXTRA_REASON_AR = "reason_ar"
        const val EXTRA_REASON_EN = "reason_en"
        const val EXTRA_FROM_NOTIFICATION = "from_notification"
    }

    private val controller = ChargingModeController(ownPackageName = "com.nizam.app")

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }

        val reasonAr = intent.getStringExtra(EXTRA_REASON_AR).orEmpty()
        val reasonEn = intent.getStringExtra(EXTRA_REASON_EN).orEmpty()
        val blockedPackage = intent.getStringExtra(EXTRA_BLOCKED_PACKAGE).orEmpty()

        setContent {
            RtlRoot {
                var holdProgress by remember { mutableStateOf(0f) }
                var holding by remember { mutableStateOf(false) }
                var sunlightGuidance by remember { mutableStateOf<SunlightGuidance?>(null) }
                var wakeAnchorLabel by remember { mutableStateOf("الفجر") }
                var windowMinutes by remember { mutableStateOf(ChargingPolicy().durationMinutes) }

                LaunchedEffect(Unit) {
                    val app = application as? NizamApp
                    while (true) {
                        if (app != null) {
                            withContext(Dispatchers.IO) {
                                app.repository.loadSettings()
                                val settings = app.repository.settings
                                val prefs = app.userPrefs.read()
                                val day = PrayerEngine(settings).day(LocalDate.now(settings.timeZone))
                                val guidance = controller.sunlightGuidance(day, Instant.now())
                                val label = if (prefs.wakeMode == WakeMode.MANUAL) {
                                    "وقت الاستيقاظ (${prefs.manualWakeTime})"
                                } else {
                                    settings.wakeAnchor.arabicName
                                }
                                Triple(guidance, label, ChargingPolicy().durationMinutes)
                            }.let { (guidance, label, mins) ->
                                sunlightGuidance = guidance
                                wakeAnchorLabel = label
                                windowMinutes = mins
                            }
                        }
                        delay(30_000L)
                    }
                }

                LaunchedEffect(holding) {
                    while (holding) {
                        controller.beginEscape()
                        holdProgress = controller.escapeHoldProgress().toFloat()
                        if (controller.confirmEscape()) {
                            // Recorded in Room (overrides table), not hidden: the user
                            // sees it in the weekly review.
                            persistOverrideAndFinish(blockedPackage)
                            break
                        }
                        delay(100)
                    }
                    if (!holding) {
                        controller.cancelEscape()
                        holdProgress = 0f
                    }
                }

                ChargingModeScreen(
                    reasonAr = reasonAr,
                    reasonEn = reasonEn,
                    holdProgress = holdProgress,
                    wakeAnchorLabel = wakeAnchorLabel,
                    windowMinutes = windowMinutes,
                    sunlightTextAr = sunlightGuidance?.textAr,
                    onHoldStart = { holding = true },
                    onHoldEnd = { holding = false },
                )
            }
        }
    }

    // Back must not dismiss the blocking screen. Calling super would pop the
    // activity, so the missing super call is deliberate (lint is told so here).
    @Suppress("DEPRECATION")
    @SuppressLint("MissingSuperCall")
    @Deprecated("Blocking screen: back must not dismiss")
    override fun onBackPressed() = Unit

    private fun persistOverrideAndFinish(blockedPackage: String) {
        val event = OverrideEvent(
            kind = OverrideKind.CHARGING_ESCAPE,
            at = Instant.now(),
            note = blockedPackage.ifBlank { "charging_mode" },
        )
        val repo = (application as? NizamApp)?.repository
        lifecycleScope.launch {
            if (repo != null) {
                runCatching {
                    withContext(Dispatchers.IO) { repo.recordOverride(event) }
                }.onFailure {
                    android.util.Log.w("Nizam", "override persist failed", it)
                }
            } else {
                android.util.Log.i("Nizam", "charging escape recorded at ${event.at} for ${event.kind}")
            }
            finish()
        }
    }
}

@Composable
fun RtlRoot(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        content = content,
    )
}
