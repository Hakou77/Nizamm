# نِظام · Nizam

**A free, offline, ad-free Android app: a biology-respecting, prayer-anchored, energy-aware time-boxing enforcer.**

Nizam does not plan your day. You plan your day. Nizam holds the frame — the five prayers as fixed anchors, your own blocks between them, and the biological rules that make deep work survive contact with a human nervous system.

```
prayers  = fixed anchors       →  you drag your tasks into the gaps
energy   = your profile        →  Nizam warns, never moves
rhythm   = focus · optional breaks →  Nizam suggests rest, never forces it
morning  = charging mode       →  sunlight, walk, podcast, family. No screen.
data     = yours, on the disk  →  Markdown/CSV in and out, no cloud, no INTERNET permission
routines = templates you save  →  applied only when you tap; never automatic
review   = your week in numbers →  planned vs actual, focus, exit decisions; no score
focus    = what you're doing now →  pomodoro with no block or weekly plan needed
```

## Start here

📄 **[docs/00_BUILD_PLAN.md](docs/00_BUILD_PLAN.md)** — the **single, self-contained** reference (Arabic): product vision, red lines and API contracts, architecture and module reference, phase status, roadmap P0–P9 and phases 1–4, proof, traceability, risks, verified state (170 tests, Room v6, APK 10,338,525 bytes), known gaps, and a ready-to-paste prompt for a new chat (can be pasted without the code folder).
📄 **[docs/generated/demo-output.txt](docs/generated/demo-output.txt)** — real output from the real code: prayer times for Tizi Ouzou, the enforcer event log, a Markdown export.
🤖 **[AGENTS.md](AGENTS.md)** — short operational guide for coding agents (points to the unified reference; Windows build toolchain).

## Current status

Implemented and verified: **P0–P5 + Phase 1 + optional-break update + Phase 2/P9 complete (wird layer, Room v6, 2026-12-19) + P6 complete (manual checklists & estimate-vs-actual, 2026-12-20) + P7 complete (offline import/export/share & energy review, 2026-12-20) + P8 complete (week-over-week trends, focus sessions list, export button from review, Arabic/RTL polish, 2026-12-20)** (182 unit tests, APK 10,388,253 bytes). Breaks are optional suggestions; focus keeps running through them and continuing is never an override. Wird reminders are ordinary notifications; commitments are credited only by explicit acts or finished focus sessions. Checklists are manual only: checking every item never completes the task. Imports and share intents land in the inbox with energy review pending; exports (day Markdown, week review Markdown, tasks CSV) are generated on-device with no internet or storage permission. The weekly review compares only recorded numbers with the previous week and lists this week's focus sessions — no score, streak, or advice.
**Not implemented yet:** Phase 4 (optional, only on explicit request). Phase 2 (P9), P6, P7 and P8 are built but not yet device-tested.

## Layout

| Path | What |
|---|---|
| `core/` | Pure Kotlin/JVM. **Cannot** import `android.*` — prayer engine, energy/block logic, rhythm enforcer & session ledger & focus mode, charging window, planning (manual entry, timeline, templates, weekly review), wird layer (Hijri calendar, ledger, policy, stats, reminders), data (checklists + estimate accuracy) + import/export. 182 unit tests. |
| `app/` | Android shell: Room v6, AlarmManager adhan, foreground rhythm service, charging-mode blocker, wird reminder receiver, Compose RTL UI. |
| `tools/demo/` | Runnable proof (`Main.kt`) that prints a real day. |

## Build

The Gradle wrapper is committed (Gradle 8.10.2, AGP 8.7.3, Kotlin 2.1.0). Any JDK 17–21 works, including Android Studio's bundled JBR.

```bash
./gradlew :core:test          # 182 JVM tests, no Android SDK needed
./gradlew :app:assembleDebug  # debug APK in app/build/outputs/apk/debug/ (needs Android SDK 35)
```

## The rules that are not negotiable

1. A deep-work block stops at the ultradian cap (90–120 min). The recovery break after it is never truncated; the cap constrains work only.
2. Breaks (5 min every 25 min of focus, 18 min after three cycles) are optional suggestions: focus never pauses for them, and continuing to work is never recorded as an override. Only ending a block early is recorded as an override (with its chosen reason).
3. Checking a checklist item never completes a task. You decide that separately.
4. A high-energy task in a low-energy window produces a warning, not a move.
5. No AI writes your tasks, blocks, or templates. An empty day stays empty; templates apply only when you tap.
6. Emergency calls always work — even in charging mode, even if everything else is locked.
7. No INTERNET permission, no DND, no cloud, no ads.

## License / distribution intent

Free, ad-free, offline. Designed to be distributable as a direct APK or on F-Droid; no Google Play Services, no Firebase, no analytics. Prayer times are astronomical calculations — verify against your local mosque and use the manual offsets.
