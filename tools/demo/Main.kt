package demo

import com.nizam.core.charging.ChargingModeController
import com.nizam.core.charging.ChargingPolicy
import com.nizam.core.charging.ChargingStatus
import com.nizam.core.data.Checklist
import com.nizam.core.data.ChecklistItem
import com.nizam.core.data.ExportBundle
import com.nizam.core.data.MarkdownExport
import com.nizam.core.data.Task
import com.nizam.core.energy.BlockKind
import com.nizam.core.energy.DayBlock
import com.nizam.core.energy.Energy
import com.nizam.core.energy.EnergyProfile
import com.nizam.core.prayer.PrayerEngine
import com.nizam.core.prayer.PrayerSettings
import com.nizam.core.rhythm.BlockRuntime
import com.nizam.core.rhythm.RhythmEnforcer
import com.nizam.core.rhythm.RhythmEvent
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Runnable proof: prints a real day for Tizi Ouzou, a real enforcer event log, and a
 * real Markdown export. Run with `./gradlew :tools:run` or see docs/generated/demo-output.txt.
 */
fun main() {
    val settings = PrayerSettings()
    val zone = settings.timeZone
    val engine = PrayerEngine(settings)
    val date = LocalDate.of(2026, 12, 16)
    val day = engine.day(date)
    val fmt = DateTimeFormatter.ofPattern("HH:mm")

    println("=== 1. PRAYER ENGINE · Tizi Ouzou (36.7169, 4.0497) · $date ===")
    day.anchors().forEach { a ->
        val local = a.at.atZone(zone).toLocalTime()
        println("  ${a.id.name.padEnd(11)} ${fmt.format(local)}   ${a.id.arabicName}")
    }
    println("  gaps: " + day.gaps().joinToString(" | ") {
        "${it.from.id.name}→${it.to.id.name} ${it.duration.toMinutes()}m"
    })

    println()
    println("=== 2. ENERGY PROFILE (prayer-anchored, resolved for this date) ===")
    EnergyProfile.default().resolve(day).forEach { w ->
        println("  ${fmt.format(w.start.atZone(zone))}–${fmt.format(w.end.atZone(zone))}  " +
            "${w.energy.name.padEnd(6)} ${w.labelAr} / ${w.labelEn}")
    }

    println()
    println("=== 3. CHARGING MODE WINDOW ===")
    val charging = ChargingModeController(ChargingPolicy(durationMinutes = 40))
    val window = charging.windowFor(day)
    println("  window: ${fmt.format(window.start.atZone(zone))} → ${fmt.format(window.end.atZone(zone))} (40 min)")
    val probe = listOf("com.android.dialer", "com.instagram.android", "com.nizam.app")
    val midWindow = window.start.plusSeconds(10 * 60)
    probe.forEach { pkg ->
        println("  ${pkg.padEnd(28)} -> ${charging.evaluate(pkg, day, midWindow)}")
    }
    println("  status at 41 min after fajr: " + charging.status(day, window.end.plusSeconds(60)))
    println("  (reference status enum: " + ChargingStatus.ACTIVE + " etc.)")

    println()
    println("=== 4. ULTRADIAN ENFORCER · simulated deep-work block (cap 100 min) ===")
    val t0 = day.instantOf(com.nizam.core.prayer.PrayerId.SUNRISE).plusSeconds(3 * 3600)
    val enforcer = RhythmEnforcer()
    enforcer.startBlock(
        BlockRuntime("blk-morning", BlockKind.DEEP_WORK, t0, Energy.HIGH, isFirstDeepBlockOfDay = true),
    )
    fun stamp(i: Instant) = fmt.format(i.atZone(zone)) + " (T+" + (i.epochSecond - t0.epochSecond) / 60 + "m)"
    fun printEvents(events: List<RhythmEvent>) = events.forEach { e ->
        val detail = when (e) {
            is RhythmEvent.FocusStarted -> "cycle ${e.cycle}"
            is RhythmEvent.ShortBreakStarted -> "until ${fmt.format(e.endsAt.atZone(zone))}"
            is RhythmEvent.BigBreakStarted -> "until ${fmt.format(e.endsAt.atZone(zone))} (no screens)"
            is RhythmEvent.EyeRuleDue -> "${e.feet} ft / ${e.seconds} s"
            is RhythmEvent.BlockCapReached -> "focus ${e.focusTotal.toMinutes()} min"
            is RhythmEvent.BlockClosed -> "reason=${e.reason}"
            is RhythmEvent.CoffeeReminderDue -> "drink it now, not on waking"
            is RhythmEvent.PostureCheckDue -> "4 posture rules"
            is RhythmEvent.BreakOverrun -> "by ${e.by.toMinutes()} min"
        }
        println("  ${stamp(e.at).padEnd(22)} ${e::class.simpleName} — $detail")
    }
    printEvents(enforcer.drainEvents())
    listOf(20L, 25L, 30L, 50L, 55L, 60L, 85L, 90L, 104L).forEach { minute ->
        val snapshot = enforcer.tick(t0.plusSeconds(minute * 60))
        printEvents(enforcer.drainEvents())
        if (minute == 104L) {
            println("  final phase=${snapshot.phase} focus=${snapshot.focusTotal.toMinutes()}m cap=${snapshot.cap.toMinutes()}m")
            println("  canStartNewDeepBlock now? ${snapshot.canStartNewDeepBlock} (recovery until ${snapshot.recoveryEndsAt?.let { stamp(it) }})")
        }
    }

    println()
    println("=== 5. MARKDOWN EXPORT (what the user pastes into Obsidian later) ===")
    val morning = DayBlock(
        id = "blk-morning", date = date, kind = BlockKind.DEEP_WORK, title = "عمل عميق (صباح)",
        startMinuteOfDay = 9 * 60, endMinuteOfDay = 10 * 60 + 40, energy = Energy.HIGH,
    )
    val task1 = Task(
        id = "a1b2c3d4", title = "كتابة الفصل الثالث", energy = Energy.HIGH, estimateMinutes = 50,
        blockId = morning.id, tags = listOf("كتاب"), createdAt = t0, updatedAt = t0,
        actualFocusSeconds = 62 * 60,
    )
    val task2 = Task(
        id = "e5f6a7b8", title = "الرد على البريد", energy = Energy.LOW, estimateMinutes = 25,
        createdAt = t0, updatedAt = t0,
    )
    val checklist = Checklist("c1", "خطوات الفصل", taskId = task1.id, createdAt = t0)
    val items = listOf(
        ChecklistItem("i1", "c1", "المخطط", isDone = true, doneAt = t0, position = 0),
        ChecklistItem("i2", "c1", "المسودة الأولى", isDone = false, position = 1),
    )
    println(
        MarkdownExport.day(
            ExportBundle(
                date = date, zone = zone, blocks = listOf(morning),
                tasks = listOf(task1, task2), checklists = listOf(checklist),
                items = items, generatedAt = t0,
            ),
        ),
    )
}
