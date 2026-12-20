# 00_BUILD_PLAN — نِظام (Nizam) · المرجع الوحيد

> **ملاحظة:** المرجع الكامل للمنتج والمعمارية والحالة والخطوات، مكتفٍ ذاتياً للّصق في محادثة جديدة بلا مجلد الكود. حُدّث 2026-12-19 (الراحة اقتراح اختياري + اكتمال المرحلة 2/P9). بعد كل مرحلة حدّث §3 و§6 و§8. **حدّ اللصق:** ≤ ~31,000 حرف UTF-16.

---

## 1) المنتج في سطور

**نِظام** تطبيق أندرويد **مجاني، بلا إعلانات، يعمل دون إنترنت**، للاستخدام الشخصي: «مُنفِّذ تأطير للوقت يحترم بيولوجيا الإنسان، متمركز حول الصلوات، يراعي الطاقة». المستخدم يخطّط يومه بنفسه؛ والتطبيق يحرس الإطار:

- **الصلوات** كمراسٍ ثابتة (الفجر، الشروق، الظهر، العصر، المغرب، العشاء + منتصف الليل والثلث الأخير اختياريان)، وفجوات حرة بينها.
- **كتل يدوية** (عمل عميق، عمل سطحي، راحة، شحن صباحي) ينشئها المستخدم صراحة؛ لا إنشاء تلقائي ولا اقتراحات.
- **إيقاع بيولوجي**: تركيز متواصل مع **اقتراحات راحة اختيارية** (5د كل 25د، و18د بعد 3 دورات، مع 20-20-20) لا توقف التركيز ولا تُحتسب ضد من يكمل عمله؛ سقف العمل العميق 90–120د (افتراضي 100د) للعمل فقط، تعافٍ 15د بعد الكتلة، وقفة كل 20د، تذكير قهوة عند أول كتلة عميقة مع حدّ يدوي.
- **وضع تركيز حر** (P5): جلسة بلا كتلة ولا خطة أسبوع، هدف بتركيز صافٍ 25/50/90 أو مخصص، سقف 120د، تُغلق بـ`TARGET_REACHED` أو `CAP_REACHED`.
- **وضع الشحن الصباحي**: أول 30–45د (افتراضي 40د) بعد مرسى الاستيقاظ ليست للعمل ولا للشاشة؛ حاجز تطبيقات عبر إمكانية الوصول مع سماح دائم للاتصال والطوارئ والرسائل والساعة والنظام والتطبيق، واستثناءات يدوية.
- **قوالب يدوية** لليوم تُطبَّق بنقرة صريحة، **مراجعة أسبوع** قراءة فقط (تبدأ بالسبت، أرقام بلا تقييم)، **استيراد/تصدير محلي** (Markdown/CSV/مشاركة)، **مهام وقوائم تحقق يدوية** (لا تُكمل المهمة تلقائياً).
- **المرحلة 1 (مكتملة)**: منبّهات صادقة، قاموس «مرآة لا قاضٍ»، أسباب خروج للصلاة، تحذير عبور الأذان ولافتته، حدّ قهوة، شمس شتاء صادقة واستثناء المصحف ومرسى الاستيقاظ، Undo وتقليل الاحتكاك واسترجاع المفردات.

**المساحة:** `C:\Users\Hako\Desktop\04 - مشاريع وأدوات\01 - nizam` — ويندوز/PowerShell، **ليس مستودع git** (بلا commits/pushes). الرد بالعربية. الواجهة عربية أولاً وRTL افتراضياً (`res/values` عربي، `res/values-en` إنجليزي؛ شاشات Compose بنصوص عربية مباشرة).

---

## 2) القواعد الحمراء وعقود API (غير قابلة للكسر)

### القواعد الحمراء
1. **لا ذكاء اصطناعي ولا أتمتة إنشاء**: لا إنشاء مهام/كتل/قوائم تحقق تلقائياً، لا اقتراحات، لا قوالب متكررة تلقائية، لا «أفضل مهمة تالية». **اليوم الفارغ يبقى فارغاً.** التذكير الممضى من المستخدم (الأذان، الوِرد) مسموح بلا إنشاء دين/عقوبة/ترحيل ولا خط زمني لما لم يضعه.
2. **لا إنترنت**: ممنوع `INTERNET` في المانيفست/APK؛ لا سحابة/مزامنة/تحليلات/Firebase/Play Services/GPS/إبلاغ أعطال (الموقع خط/طول يدويان).
3. **لا DND ولا `ACCESS_NOTIFICATION_POLICY`** ولا تحكّم بمقاطعات التطبيقات الأخرى. المسموح فقط: تهدئة/تأجيل إشعارات نِظام نفسه غير العاجلة أثناء `FOCUS`.
4. **وضع الشحن يسمح دائماً** بالاتصال والطوارئ والرسائل والساعة وSystemUI و`android` والتطبيق نفسه، مهما كانت الإعدادات، إضافةً إلى `extraAllowedPackages` اليدوية.
5. **كل المنطق في `:core`** (Kotlin/JVM نقي، بلا `android.*`، `Instant`/`Clock`/`ZoneId` محقونان، JUnit 5، بلا `Thread.sleep`)؛ `:app` عرض وتنفيذ بلا سياسة؛ **`NizamRepository` مسار الكتابة الوحيد**.
6. **مرآة لا قاضٍ**: لا سلاسل (streaks)، لا تصفير، لا درجات، لا شارات، لا إشعار «فاتك» أو «لم تستخدم التطبيق منذ…»، لا تقييد لمطلق، ولا ترحيل لنصاب فائت.
7. **لا ترجيح فقهي في الكود**: لا يُستنتج إمضاء نيّة، ولا تُحترم/تُحسم أيام النهي عن الصيام آلياً؛ التطبيق أداة يضبطها المستخدم بإزاحاته (±60د للصلاة، ±2 يوم للهجري) ويوقفها متى شاء.
8. **مجاني، بلا إعلانات، قليل الاعتماديات**؛ لا `material-icons-extended` (رموز نصية: `＋`، `⠿`، `🕌`، `−`، `⋮⋮`).

### عقود API لا تُكسر
- `tick(now)` لا يُغلق بسبب فجوة أبداً؛ **فقط** `resumeAfterSuspension(now)` يُغلق بـ`INTEGRITY_GAP` بعد سماح 5د.
- **التركيز لا يتوقف لراحة**: 25/50/75… → `ShortBreakSuggested`/`BigBreakSuggested` + `EyeRuleDue` والتركيز متصل حتى السقف (زمن التركيز الصافي = زمن الجدار)؛ الإكمال ليس تجاوزاً ولا دين راحات (`breaksDue=breaksTaken=0`)؛ الخروج المبكر الوحيد `endBlockEarly()` → `OverrideEvent(BLOCK_ENDED_EARLY)`؛ السقف للعمل (`recoveryAfterBlock` 15د بعد الكتلة).
- `BlockValidator.validate()`/`validateBlock()` نقيان للقراءة فقط (لا ينقل/يقسم/يسمّي/يحذف).
- `PrayerDay` عقد الاستهلاك الوحيد من محرك الصلاة؛ المنطقة الزمنية صريحة؛ إزاحات ±60د تُطبَّق بعد الحساب الفلكي؛ `adhan` يُقرَّب للدقيقة (`truncatedTo(MINUTES)`).
- `createBlock` يرفض التقاطع؛ `deleteBlock`/`clearDay` يعيدان المهام للصندوق ذرّياً؛ `DayTimeline.build` دمج نقي (`Anchor < Gap < Block`)؛ الأسبوع يبدأ **السبت**.
- **التركيز الحر**: `completeAtTarget(now)` يشترط `phase == FOCUS`؛ أهداف 25/50/90د تُنجز عند 25/50/90د فعلية (الاقتراحات لا توقف التركيز؛ هدف 120د يُغلق عند السقف بـ`CAP_REACHED`)، `SessionRecord.taskId` قابل للـnull مع `label`، لا إيقاف/تخطي/إنشاء كتل.
- **`SessionRecord` و`DayTimeline.build` و`WeekReview.build` لا تُمسّ لأجل الوِرد مستقبلاً** (تُضاف لهما طبقات بجانبهما، لا داخلهما).
- **أي تغيير كيانات Room** يتطلب رفع `version` و`SCHEMA_VERSION` + هجرة جديدة + مخطط مُصدَّر `N+1.json` + مطابقة SQL.

---

## 3) حالة المراحل

| المرحلة | الحالة | ملاحظات |
|---|---|---|
| الأساس + المزامنة + إزالة DND + الإعدادات والطاقة (Room v2) | ✅ | P0/P1 |
| P2 التقويم/الإدخال اليدوي/السحب | ✅ | مختبرة على الجهاز بإعجاب المستخدم |
| P3 جلسات الإيقاع + التجاوزات (Room v3) + الصقل | ✅ | لم تُختبر منفردة على الجهاز |
| P4 القوالب (Room v4) + مراجعة الأسبوع | ✅ | لم تُختبر منفردة على الجهاز |
| P5 وضع التركيز الحر (Room v5) | ✅ | لم يُختبر منفردة على الجهاز |
| **المرحلة 1 — الصدق واللغة والراحة اليومية** | ✅ **2026-12-18** | بلا هجرة Room؛ التفضيلات في DataStore؛ 121 اختباراً |
| **تعديل 2026-12-19 — الراحة اقتراح اختياري** | ✅ | بلا هجرة Room؛ لا `OverrideEvent` ولا دين راحات؛ 121 اختباراً |
| **المرحلة 2 — طبقة الوِرد/العهد (P9، Room v6)** | ✅ **2026-12-19 (Stages 1–5)** | `core/wird/` + 37 اختباراً؛ Room v6 (`MIGRATION_5_6` + `6.json`)؛ `:app/wird/` وواجهات الوِرد |
| **المرحلة 3 — P6 قوائم التحقق اليدوية + التقدير/الفعلي** | ✅ **2026-12-20** | بلا هجرة Room؛ `core/data/Checklists.kt` + `ChecklistsTest` 12 (170)؛ `ChecklistUi` في اليوم والمراجعة |
| **المرحلة 3 — P7 استيراد/تصدير/مشاركة + مراجعة الطاقة** | ✅ **2026-12-20** | بلا هجرة Room؛ `WeekReviewExport` + 6 اختبارات (176)؛ `ImportExportScreen` + توجيه المشاركة |
| **المرحلة 3 — P8 اتجاهات وجلسات التركيز وصقل عربي/RTL** | ✅ **2026-12-20** | بلا هجرة Room؛ `WeekTrends` + 6 اختبارات (182)؛ تصدير MD من المراجعة وقائمة الجلسات |
| المرحلة 4 — اختياريات (إغلاق اليوم، حماية الليل، «إذا… فسأ…»، موجة، إحصاءات مرآة، ودجت، شاشة جلسات…) | ⏳ | لا تبدأ إلا بطلب المستخدم بالاسم |

**دلالة الرموز:** ✅ = منجزة ومتحقَّقة بكود واختبارات؛ ⏳ = **غير منفَّذة إطلاقاً** (لا كود ولا جداول ولا واجهات؛ التصميم في §9–§10 مُخطَّط). المنجز فعلياً: P0–P5 + المرحلة 1 + تعديل الراحة + **المرحلة 2 كاملة (P9، Room v6)** + **P6–P8 (2026-12-20)**؛ آخر تحقق كامل 182 اختباراً.

**الأولوية:** التحقق على الجهاز؛ لا تبدأ اختياريات المرحلة 4 إلا بطلب صريح. **توسعة الصلاة منخفضة الأولوية** (لا ولايات ولا صوت أذان ولا ميزات صلاة إضافية إلا بطلب صريح؛ لدى المستخدم تطبيق صلوات مخصص).

---

## 4) المعمارية والوحدات

### `:core` — `core/src/main/kotlin/com/nizam/core/`
- `prayer/PrayerModels.kt`: `PrayerId` (5 صلوات + SUNRISE + MIDNIGHT + LAST_THIRD)، `MadhabChoice`، `HighLatRule`، `PrayerMethod` (9 طرق منها ALGERIA_MINISTRY 18°/17°)، `PrayerSettings(latitude, longitude, timeZone, method, madhab, highLatitudeRule, manualOffsetsMinutes, customFajrAngle, customIshaAngle, showMidnight, showQiyam, wakeAnchor, adhanEnabled, preAdhanMinutes)`، `PrayerMoment`، `PrayerDay` (instantOf/at/has/anchors/prayers/nextPrayer/currentGap/gaps)، `PrayerGap`.
- `prayer/PrayerEngine.kt`: يغلّف `adhan` (batoulapps)، كاش لكل تاريخ، تطبيق الإزاحات ثم التحقق من الترتيب، `prayerStatus`.
- `energy/EnergyModule.kt`: `Energy`، `BlockKind` (DEEP_WORK/SHALLOW_WORK/REST/CHARGING)، `EnergyAnchor` (Clock/AfterPrayer ±720)، `EnergyWindowSpec` (1..1440د)، `EnergyProfile` (5 نوافذ افتراضية؛ فجوات بلا تخمين)، `DayBlock`، `WarningSeverity`، `PlacementWarning`، `BlockValidator.validateBlock` (BLOCK_OVERLAPS_PRAYER، CROSSES_ADHAN WARN)، `BlockValidator.validate` (ENERGY_MISMATCH_HARD/SOFT، DEEP_WORK_IN_DIP، BLOCK_LONGER_THAN_ULTRADIAN_CAP، BLOCK_OVERLOADED، NO_ESTIMATE)، `TaskEnergyView`.
- `rhythm/RhythmEnforcer.kt`: `RhythmPolicy` (focus 25، shortBreak 5، bigBreak 18، cycles 3، deepWorkCap 100 ضمن 90..120، shallowWorkCap 180، recoveryAfterBlock 15، postureEvery 20، eyeRule 20/20، `coffeeCutoffTime: LocalTime?`، `timeZone`، gapTolerance 5د)، `RhythmPhase`، `BlockRuntime`، `RhythmEvent` (`FocusStarted`، `ShortBreakSuggested`/`BigBreakSuggested`، `EyeRuleDue`، `PostureCheckDue`، `CoffeeReminderDue`، `BlockCapReached`، `BlockClosed`)، `CloseReason`، `RhythmSnapshot` (بلا `breakIsMandatory`)، `RhythmEnforcer` (startBlock/tick/resumeAfterSuspension/endBlockEarly/completeAtTarget/drainEvents/snapshot).
- `rhythm/RhythmSession.kt`: `EarlyExitReason` (**جديد**: FOR_PRAYER «للصلاة»، EMERGENCY «طارئ»، WORK_DONE «اكتمل العمل»، FATIGUE «إرهاق»، NONE «بلا سبب»)، `exitNote`/`parseExitReason`/`summarizeExitReasons`/`formatExitReasonSummary` (**جديد**)، `record` (`breaksDue=breaksTaken=0` للجديد)، `overrideFor`، `closeReasonOf`.
- `rhythm/FocusMode.kt`: `presets` (25/50/90)، حد 10..120، `targetReached`، `validateTarget`؛ الهدف بتركيز صافٍ unobstructed: 50د تُنجز في 50د و90د في 90د دون انتظار راحة (اقتراحات فقط).
- `charging/ChargingMode.kt`: `ChargingAction` (4، اثنان اختياريان)، `SunlightGuidance`، `ChargingStatus`، `ChargingWindow`، `ChargingPolicy(enabled, durationMinutes 30..45، hardLock، escapeHold ≥5ث، alwaysAllowedPackages=SAFE، extraAllowedPackages، allowCamera)`، `AppDecision`، `ChargingModeController` (`sunlightGuidance`، `manualWakeInstant`، `windowFor` بـ`wakeAnchor`، `status`، `evaluate`، escape hold 10ث).
- `planning/Planning.kt`: `ManualEntry` (normalizeDigits، parseClock، parseEstimate، newTask، newBlock، overlappingBlock، nextPosition، formatClock)، `DayTimeline.build`، `TimelineEntry`، الأسبوع من السبت، `WeekPlanner`، `ArabicCalendar`.
- `planning/Templates.kt`: `BlockTemplate`، `BlockTemplates.fromDay/apply` (all-or-nothing، يرفض التقاطع).
- `planning/WeekReview.kt`: `WeekStats` (…، `breaksDue/breaksTaken/breaksKeptRatio` قديمة تُجمع للتوافق لكن لا تُعرض في الواجهة؛ `earlyExitReasons` **جديد**، `totalOverrides`)، `WeekReview.build` (لا يتغير).
- `planning/WeekReviewExport.kt` (**P7**): `WeekReviewExport.weekReviewMarkdown(stats, estimateAccuracy?, wirdStats?, zone, generatedAt)` + `tasksCsv(tasks)` (RFC-4180).
- `planning/WeekTrends.kt` (**P8**): `WeekDelta` + `WeekTrends.compare(current, previous)` (فروق موقّعة بلا تقييم)، `formatDeltaAr`، `formatSessionLabel`، `formatSessionDurationAr`.

- `data/Domain.kt`: `Task` (status OPEN/IN_PROGRESS/DONE/**DROPPED**، estimateMinutes، blockId، tags، actualFocusSeconds، estimateErrorMinutes، energyReviewPending)، `Checklist`/`ChecklistItem` (toggle لا يُكمل المهمة)، `SessionRecord` (taskId nullable، label، focusSeconds، breaksDue/Taken قديمة = 0، overrideReason)، `OverrideEvent` (kind، at، note)، `OverrideKind` (CHARGING_ESCAPE، BLOCK_ENDED_EARLY، BREAK_SKIPPED_BY_KILL، ADHAN_MISSED).
- `data/ExportImport.kt`: `MarkdownExport`/`MarkdownImport`/`CsvCodec`/`ShareTextParser`/`ExportBundle`.
- `data/Checklists.kt` (**P6**): `ChecklistView` (doneCount/totalCount/allItemsChecked؛ لا تُكمل المهمة)، `EstimateAccuracySummary`، `Checklists` (newChecklist/newItem/renameChecklist/renameItem/reindex/summarizeEstimateAccuracy).

### `:app` — `app/src/main/java/com/nizam/app/`
- `data/NizamDatabase.kt`: **Room v6** (`SCHEMA_VERSION = 6`، `MIGRATION_1_2..5_6`)؛ 14 كياناً: السابقة (10) + `standing_commitments`/`wird_pauses`/`wird_acts`/`wird_credits` + `prayer_settings.hijri_day_offset`؛ `WirdDao` + `WirdMappers`؛ مخططات `app/schemas/.../1.json…6.json`؛ لا كيان `Project`. **P6**: `ChecklistDao` موسّع (`deleteChecklistWithItems` ذرّي؛ بلا تغيير مخطط)؛ **P7**: `TaskDao.pendingEnergyReview/updateEnergy`؛ **P8**: `TaskDao.byIds`.
- `data/NizamRepository.kt`: مسار الكتابة الوحيد؛ `archiveTask` (DROPPED + إخراج ذرّي)، `droppedTasks`، `restoreTask`، `deleteBlock` → `DeletedBlockSnapshot`، `restoreBlock`، `clearDay(date)` → snapshots، `restoreDay`، `taskById`، `moveTask`/`placeTask`، `weekReview`؛ **P6**: `checklistsForTasks`/`checklistsForDate`/`createTaskChecklist`/`createDayChecklist`/`renameChecklist`/`deleteChecklist`/`addChecklistItem`/`renameChecklistItem`/`deleteChecklistItem`/`toggleItem` (لا يمسّ `Task.status`)/`estimateAccuracyBetween`؛ **P7**: `pendingEnergyReviewTasks`/`setTaskEnergy` (يمسح `energyReviewPending` بقرار صريح)/`exportWeekReviewMarkdown`/`exportTasksCsv`؛ **P8**: `taskTitlesByIds`.
- `data/UserPrefs.kt` (DataStore `nizam_user_prefs`، لا يمس Room): `UserPrefsData(adhanMidFocusBanner=true، coffeeCutoffTime=14:00، wakeMode=PRAYER، manualWakeTime=07:00، extraAllowedPackages=∅، lastFocusLabel=""، lastFocusTargetMinutes=25، recentTags=[])`، `WakeMode(PRAYER/MANUAL)`، `saveSettingsPrefs`، `saveLastFocus`، `recordTags`، `resolveWakeOverride(date, zone, prefs)`.
- `prayer/PrayerAlarms.kt`: جدولة `setAlarmClock` لخمس صلوات + ما قبل الأذان (3 أيام قادمة، idempotent)؛ **جديد**: `canScheduleExact`، `isExactAlarmAllowed`، `scheduleInexactFallback` (setAndAllowWhileIdle عند غياب الصلاحية)، `AdhanReceiver` (runBlocking ما زال قائماً — تحسين مؤجل).
- `rhythm/RhythmService.kt`: خدمة أمامية 1Hz، تستأنف بعد قتل العملية بـ`resumeAfterSuspension`، تخزن `BlockRuntime` في SharedPreferences؛ تقرأ `UserPrefsData` (runBlocking) وتُمرّر `coffeeCutoffTime`/`timeZone` إلى `RhythmPolicy`؛ `checkMidFocusAdhan` (أثناء FOCUS فقط، خلال 0..180ث، مرة لكل (تاريخ، صلاة)) → `adhanBanner` + إشعار هادئ على قناة `rhythm_adhan_gentle`؛ `stop(context, reason)` يمرّر `EXTRA_EXIT_REASON` → `RhythmSession.exitNote` → `OverrideEvent.note`؛ قنوات rhythm_ongoing (LOW)/rhythm_prompts (HIGH)/rhythm_adhan_gentle (DEFAULT).
- `rhythm/BreakPromptActivity.kt`: شاشة تذكير الراحة (بقيت في الكود/المانيفست لكن لم تعد تُستدعى: كل التنبيهات إشعارات عادية بلا `setFullScreenIntent`).
- `charging/ChargingEnforcement.kt`: خدمة إمكانية الوصول + إشعار الشحن (قناة `charging_mode`، IMPORTANCE_LOW)؛ **جديد**: تمرير `extraAllowedPackages` و`resolveWakeOverride` إلى `ChargingPolicy`/`windowFor`/`evaluate`/`status`.
- `charging/ChargingBlockActivity.kt`: شاشة الحاجز؛ **جديد**: تستعلم `sunlightGuidance` كل 30ث وتمرّر `sunlightTextAr` + اسم مرساة الاستيقاظ + مدة النافذة إلى `ChargingModeScreen`؛ الهروب بضغط 10ث يُسجَّل `OverrideEvent(CHARGING_ESCAPE)`.
- `share/ShareIntakeActivity.kt`: **P7**: يوجّه النص المشارَك إلى `MainActivity` (`EXTRA_SHARED_TEXT`) لفتح شاشة الاستيراد معاينةً قبل الحفظ (بلا حفظ تلقائي).
- `NizamApp.kt`: التطبيق + `BootReceiver` + `ChargingWindowWorker` (WorkManager؛ `ACCESS_NETWORK_STATE` تأتي منه)؛ **جديد**: تمرير `extraAllowedPackages` و`resolveWakeOverride`.
- `ui/MainActivity.kt`: الحالة، التحديث كل 20ث، `onResume` يقرأ الصلاحيات، جمع `RhythmService.adhanBanner` و`userPrefs.flow`، `readPermissionsStatus()`، `openExactAlarmSettings()`، **Undo**: `moveTaskWithUndo`/`deleteTaskWithUndo`/`deleteBlockWithUndo`/`clearDayWithUndo` عبر `UiMessage`، حفظ `lastFocus` عند بدء التركيز، `recordTags`؛ **P7**: `AppScreen.IMPORT_EXPORT`، `EXTRA_SHARED_TEXT`، `handleSharedText`، `openImportExport`؛ **P8**: `prevWeekStats`/`weekSessions`/`weekSessionTaskTitles` وربط التصدير من المراجعة.
- `ui/TodayScreen.kt`: الخط الزمني (مراسٍ/فجوات/كتل)، السحب والإفلات، الصندوق، الحوارات؛ شريط «قد يتأخر الأذان… اضبط الصلاحية»؛ شريط لافتة الأذان؛ `NowHeroCard` («الآن · القادمة…»)؛ `DayHeader` («كتلة جديدة | تركيز الآن» + «تفريغ اليوم» بتأكيد)؛ `GapRow` ينقر فيفتح حوار كتلة معبأً؛ `BlockCard`/`BlockDialog` بألوان الشدة (⛔/⚠/ℹ) بما فيها CROSSES_ADHAN و`validateBlock` حيّاً؛ حوار الإنهاء المبكر مع `EarlyExitReasonPicker`؛ `TaskDialog` مع «وسومك السابقة»؛ حوارات الحذف تذكر التراجع؛ **P8**: `RhythmCard` شريط تقدم ونمط `tnum`، `DragHandle` وصف وصول.
- `ui/CommonUi.kt` (**جديد**): `WhyInfoLine` (سطر «لماذا؟ ▼» قابل للفتح) + `BioWhy` (POMODORO، ULTRADIAN_CAP، EYE_20_20_20، POSTURE، COFFEE، RECOVERY_15، CHARGING) + `EarlyExitReasonPicker`.
- `ui/FocusScreen.kt`: إعداد/تشغيل/إنهاء جلسة التركيز؛ **جديد**: زر «إعادة آخر تسمية: «…» · Nد»، شريط لافتة الأذان، `EarlyExitReasonPicker` في حوار الإنهاء، `WhyInfoLine` للقواعد؛ **P8**: `tnum` للمؤقت ووصف وصول لشريط التقدم.
- `ui/SettingsScreen.kt`: بطاقة «فحص الصلاحيات» (المنبّه الدقيق، الإشعارات، البطارية «بلا قيود»، إمكانية الوصول) + ضبط/فحص؛ مفتاح «لافتة الأذان الهادئة أثناء التركيز»؛ حقل «لا تذكير بالقهوة بعد (HH:mm)»؛ مرساة الاستيقاظ (PRAYER: FAJR/SUNRISE/بقية الصلوات أو MANUAL: HH:mm)؛ إدارة «تطبيقات مستثناة يدوياً خلال وضع الشحن»؛ `WhyInfoLine`؛ حفظ التفضيلات عبر `persistSettings` → DataStore؛ **P7**: زر «الاستيراد والتصدير والمشاركة».
- `ui/WeekReviewScreen.kt`: بطاقات الخطة، المهام، التركيز الفعلي، **«قرارات خروج (N)»** مع ملخص الأسباب («2 للصلاة، 1 طارئ») ومصطلح «انقطاع تتبّع — أُغلق التطبيق»؛ **أُزيلت بطاقة «الراحات المحفوظة»** (تعديل 2026-12-19)؛ **P8**: زر «تصدير MD» → `ImportExportScreen` بالمعاينة، بطاقة «مقارنة بالأسبوع الماضي»، بطاقة «جلسات التركيز».
- `ui/ChargingModeScreen.kt`: تستبدل نص «ضوء الشمس» بنص `SunlightGuidance.textAr` قبل الشروق؛ `WhyInfoLine`.
- `ui/TemplatesScreen.kt`: القوالب.
- الموارد: `res/values/strings.xml` + `res/values-en/strings.xml` (أُضيفت `channel_adhan_gentle`، `adhan_mid_focus_title`، `adhan_mid_focus_banner`؛ **2026-12-19**: `prompt_short_break_*`/`prompt_big_break_*`/`prompt_eye_*` صارت صياغة اقتراح اختياري مع `%1$d`، وحُذفت `prompt_overrun_*` غير المستخدمة)؛ P7: `import_export_title`/`import_export_copied` وحُذف `share_imported`؛ P8: `review_export_md`/`review_trends_title`/`review_sessions_title`/`cd_drag_task`.
- **P9 (2026-12-19):** `wird/WirdPrefs.kt` + `wird/WirdAlarms.kt` (`WirdReminderReceiver`، قناة `wird`)؛ `ui/WirdUi.kt` (`WirdTodayUi/Card` خارج DayTimeline، `WirdWeekReviewCard`، `WirdSettingsSection`)؛ `NizamRepository.wird*` + `hijriDayOffset`؛ ربط `MainActivity` (`EXTRA_OPEN_FOCUS_WIRD_ID`) و`FocusScreen` (`prefill`)؛ `RhythmService` يسجّل MEASURED؛ `NizamApp`/`BootReceiver` يجدولان.
- **P6 (2026-12-20):** `ui/ChecklistUi.kt` (`TaskChecklistDialog`، `DayChecklistsCard`، `EstimateAccuracyCard`)؛ ربط `TodayScreen` (زر ☑ في `TaskLine`/`InboxChip` + بطاقة القوائم اليومية + الحوار)، `WeekReviewScreen` (`EstimateAccuracyCard`)، `MainActivity` (`checklistsByTask`/`dayChecklists`/`estimateAccuracy` + CRUD عبر `launchAction`)؛ 4 مفاتيح strings ar/en.
- **P7 (2026-12-20):** `ui/ImportExportScreen.kt` (طابور «مراجعة الطاقة» بـ`energyReviewPending`، استيراد Markdown/نص مشارَك، تصدير اليوم/مراجعة الأسبوع MD/المهام CSV مع معاينة ومشاركة/نسخ)؛ زر «الاستيراد والتصدير والمشاركة» في `SettingsScreen`؛ `MainActivity` (`AppScreen.IMPORT_EXPORT`، `EXTRA_SHARED_TEXT`، `handleSharedText`، `openImportExport`).
- **P8 (2026-12-20):** `core/planning/WeekTrends.kt` + `WeekTrendsTest` 6؛ اتجاهات الأسبوع وقائمة الجلسات وزر التصدير في `WeekReviewScreen`؛ صقل `RhythmCard`/`DragHandle`/`FocusScreen`؛ ربط `MainActivity` (`prevWeekStats`/`weekSessions`/`weekSessionTaskTitles`/`onExportMarkdown`).

---

## 5) المرحلة 1 — ما نُفّذ (مكتملة 2026-12-18، بلا هجرة Room)

1. **صدق المنبّهات**: `PrayerAlarms.schedule` يسقط إلى `setAndAllowWhileIdle` بلا `SCHEDULE_EXACT_ALARM`؛ شريط في اليوم + بطاقة «فحص الصلاحيات».
2. **قاموس اللغة**: أُزيلت «تجاوز/نزاهة/ثغرة» من الواجهة؛ «انقطاع تتبّع — أُغلق التطبيق»، «قرارات خروج»، «سيُحفظ الوقت الفعلي كما هو»، «معلومة عن تقديرك، لا عنك»؛ `DROPPED` أرشيف محايد؛ `WhyInfoLine`/`BioWhy`.
3. **الخروج للصلاة ليس مخالفة**: `EarlyExitReason` (5 أسباب) في `OverrideEvent.note` عبر `RhythmSession.exitNote`، تُقرأ بـ`parseExitReason` وتُلخَّص في `WeekStats.earlyExitReasons`؛ أزرارها في حوارَي الإنهاء.
4. **لافتة الأذان و`CROSSES_ADHAN`**: WARN في `BlockValidator.validateBlock` عند `start < adhanMinute < end` فقط؛ أثناء FOCUS لافتة «دخل وقت X — القرار لك…» + إشعار على `rhythm_adhan_gentle` إن كان `adhanMidFocusBanner` مفعلاً؛ لا إيقاف تلقائي ولا DND.
5. **حدّ القهوة**: `RhythmPolicy.coffeeCutoffTime` (null = بلا حد، افتراضي 14:00 في DataStore) يُقيَّم بتوقيت `timeZone` للكتلة والتركيز.
6. **شمس الشتاء + المصحف + مرسى الاستيقاظ**: نص قبل `SUNRISE` («ضوء هادئ/ذكر/مشي — الشروق HH:mm») وبعده («ضوء الشمس في العينين…»)؛ `extraAllowedPackages` في DataStore وواجهته ويُمرَّر إلى `ChargingPolicy`؛ `WakeMode` (PRAYER/MANUAL + `manualWakeTime`) و`wakeAnchor` و`resolveWakeOverride`.
7. **تقليل الاحتكاك**: نقر الفجوة → حوار كتلة معبأ؛ «كتلة جديدة | تركيز الآن»؛ بطاقة «الآن»؛ «تفريغ اليوم» بتأكيد + Undo (سنابشات ذرّية)؛ استرجاع آخر تسمية/هدف + «وسومك السابقة».
8. **أندرويد 16 + Project**: قنوات إشعارات منفصلة؛ تعاقب إشعارات أندرويد 16 بند تجربة يدوية؛ لا كيان `Project`.

**اختبارات المرحلة 1 (+10 ⇒ 121):** BlockValidatorTest +2، EnergyProfileTest +1، ChargingModeTest +4، RhythmEnforcerTest +1، RhythmSessionTest +1، WeekReviewTest +1.

### تعديل 2026-12-19 — الراحة اقتراح اختياري (بلا هجرة Room)

لا `SHORT_BREAK`/`BIG_BREAK` ولا `BreakOverrun`: عند 25/50/75… `ShortBreakSuggested(5)`/`BigBreakSuggested(18)` + `EyeRuleDue` والتركيز متصل حتى السقف؛ `RhythmSession.record` → `breaksDue=breaksTaken=0`؛ الاقتراحات إشعارات عادية؛ الإكمال ليس تجاوزاً. العدد 121.

---

## 6) التتبّع (متطلب → تنفيذ → اختبار/تحقق)

| المتطلب | أين نُفّذ | التحقق |
|---|---|---|
| لا إنترنت/لا DND | AndroidManifest + APK | `aapt2 dump permissions`: لا `INTERNET` ولا `ACCESS_NOTIFICATION_POLICY` |
| الصلوات + الإزاحات ±60 + المنطقة الصريحة | core/prayer | PrayerEngineTest 16 |
| الطاقة والتحذيرات النقية | core/energy | BlockValidatorTest 12، EnergyProfileTest 5 |
| الإيقاع: اقتراحات راحة اختيارية (5د كل 25د، 18د بعد 3) + سقف 90–120 | core/rhythm/RhythmEnforcer | RhythmEnforcerTest 21 |
| سجل الجلسات وأسباب الخروج | RhythmSession.kt + RhythmService | RhythmSessionTest 8 |
| التركيز الحر | FocusMode.kt + FocusScreen | FocusModeTest 6 |
| وضع الشحن + الحاجز + الشمس + الاستثناءات | ChargingMode.kt + ChargingEnforcement/BlockActivity | ChargingModeTest 16 |
| التخطيط والخط الزمني والسبت | Planning.kt | PlanningTest 12 |
| القوالب | Templates.kt | TemplatesTest 6 |
| المراجعة الأسبوعية (الخطة والمهام والتركيز + أسباب الخروج) | WeekReview.kt + WeekReviewScreen | WeekReviewTest 8 |
| الاستيراد/التصدير | ExportImport.kt | ExportImportTest 11 |
| تفضيلات المرحلة 1 (DataStore) | UserPrefs.kt (7 مفاتيح) | بناء + مراجعة كود (لا اختبارات instrumented) |
| Room v5 بلا هجرة | NizamDatabase + 5.json | مطابقة `MIGRATION_4_5` سابقاً؛ لم تُمسّ الكيانات في المرحلة 1 ولا Stage 1 |
| Stage 1 من P9 (نموذج الوِرد النقي) | core/wird (6 ملفات) | WirdPolicyTest 20 + WirdCreditTest 9 + WirdStatsTest 8 = 37 |
| Room v6 (P9) | NizamDatabase (MIGRATION_5_6، WirdDao، WirdMappers) + NizamRepository + 6.json | بناء ناجح + مطابقة SQL يدوية؛ لا اختبار هجرة instrumented |
| تنبيهات الوِرد (P9) | app/wird (WirdPrefs، WirdAlarms) + BootReceiver + NizamApp | بناء + مراجعة كود؛ لا اختبارات instrumented |
| واجهات الوِرد (P9) | ui/WirdUi + Today/Focus/Settings/WeekReview/MainActivity | بناء ناجح؛ بانتظار تجربة الجهاز |
| P6 قوائم التحقق اليدوية + التقدير/الفعلي | core/data/Checklists.kt + ChecklistDao/Repository + ui/ChecklistUi + Today/WeekReview/MainActivity | ChecklistsTest 12 (الإجمالي 170)؛ بناء ناجح؛ lint 0/41 |
| P7 استيراد/تصدير/مشاركة + مراجعة الطاقة | core/planning/WeekReviewExport.kt + TaskDao/Repository + ui/ImportExportScreen + ShareIntake/MainActivity/Settings | WeekReviewExportTest 6 (الإجمالي 176)؛ بناء ناجح؛ lint 0/40 |
| P8 اتجاهات الأسبوع وجلسات التركيز وصقل RTL | core/planning/WeekTrends.kt + WeekReviewScreen + Today/Focus/MainActivity | WeekTrendsTest 6 (الإجمالي 182)؛ بناء ناجح؛ lint 0/40 |

---

## 7) البناء والتحقق (PowerShell)

```powershell
$tools = "$env:LOCALAPPDATA\Temp\opencode\nizam-tools"
$jdk = (Get-ChildItem "$tools\jdk" -Directory | Select-Object -First 1).FullName
$env:JAVA_HOME = $jdk; $env:ANDROID_HOME = "$tools\android-sdk"; $env:ANDROID_USER_HOME = "$tools\android-home"; $env:GRADLE_USER_HOME = "$tools\gradle-home"; $env:Path = "$jdk\bin;$env:Path"
# المسار العربي/المسافات يكسر gradlew.bat → قرص مؤقت:
subst Z: "C:\Users\Hako\Desktop\04 - مشاريع وأدوات\01 - nizam"
Set-Location "Z:\"
.\gradlew.bat :core:test :app:assembleDebug :app:lintDebug --rerun-tasks --console=plain *> "$tools\verify.log"
Get-Content "$tools\verify.log" | Select-String -Pattern "^e: |error:|FAILED|What went wrong|BUILD|Unresolved" | Select-Object -First 40 | ForEach-Object { $_.Line }
$total = 0; $fail = 0; $err = 0
Get-ChildItem "Z:\core\build\test-results\test" -Filter *.xml | ForEach-Object { [xml]$x = Get-Content $_.FullName; $total += [int]$x.testsuite.tests; $fail += [int]$x.testsuite.failures; $err += [int]$x.testsuite.errors }
Write-Output "TOTAL tests=$total failures=$fail errors=$err"
```

- APK: `app\build\outputs\apk\debug\app-debug.apk`؛ الصلاحيات: `& "$tools\android-sdk\build-tools\35.0.0\aapt2.exe" dump permissions <apk>`.
- تقرير lint: `app\build\intermediates\lint_intermediate_text_report\debug\lintReportDebug\lint-results-debug.txt`.
- صنف واحد: `.\gradlew.bat :core:test --tests "com.nizam.core.planning.PlanningTest"`.
- إن غابت `$tools`: JDK 21 + Android SDK 35 من Android Studio (Gradle wrapper 8.10.2، AGP 8.7.3، Kotlin 2.1.0).
- نسخة APK للمستخدم (واحدة): `C:\Users\Hako\Desktop\nizam-p2-debug.apk` (مخرَج Gradle يبقى في `app\build\outputs\apk\debug\app-debug.apk`).

---

## 8) الحالة المتحققة (2026-12-20)

- `BUILD SUCCESSFUL in 5m 49s` · **`:core:test` 182 اختباراً / 0 فشل / 0 أخطاء** (17 صنفاً؛ `WeekTrendsTest` و`WeekReviewExportTest` 6 لكلٍّ، `ChecklistsTest` 12، `WirdPolicyTest` 20، `WirdCreditTest` 9، `WirdStatsTest` 8).
- **P8 (2026-12-20، بلا هجرة Room):** `WeekTrends` + 6 اختبارات؛ `TaskDao.byIds`/`taskTitlesByIds`؛ `WeekReviewScreen`: زر «تصدير MD» → `ImportExportScreen` بالمعاينة، بطاقتا الاتجاهات والجلسات؛ `RhythmCard`/`FocusScreen` `tnum` وشريط تقدم؛ `DragHandle` وصف وصول؛ ربط `MainActivity`.
- **P7 (2026-12-20، بلا هجرة Room):** `WeekReviewExport` (Markdown + `tasksCsv`) + 6 اختبارات؛ `TaskDao.pendingEnergyReview/updateEnergy`؛ `Repository` (`pendingEnergyReviewTasks`/`setTaskEnergy`/`exportWeekReviewMarkdown`/`exportTasksCsv`)؛ `ImportExportScreen` (طابور مراجعة الطاقة، استيراد Markdown/نص مشارَك، تصدير اليوم/المراجعة/CSV مع معاينة ومشاركة/نسخ)؛ زر في `SettingsScreen`؛ `ShareIntakeActivity` → `EXTRA_SHARED_TEXT` → `AppScreen.IMPORT_EXPORT` للمعاينة قبل الحفظ.
- **P6 (2026-12-20، بلا هجرة Room):** `Checklists.kt` + 12 اختباراً؛ `ChecklistDao` موسّع؛ دوال checklists و`estimateAccuracyBetween`؛ `ChecklistUi.kt` في اليوم والمراجعة و`MainActivity`؛ تأشير العناصر لا يُكمل المهمة.
- **P9 (2026-12-19):** `core/wird/` + 37 اختباراً؛ Room **v6** (`MIGRATION_5_6`، `6.json`)؛ `:app/wird/` تنبيهات؛ واجهات الوِرد؛ نصوص ar/en.
- lint: **0 أخطاء / 40 تحذيراً** · APK debug: **10,388,253 بايت** (SHA-256 `B422D70401F2FDB3FF779755BEEBCB4F9BEFD49475C1AAEC09BE16657C36477A`) · Room v6 (14 كياناً، `6.json` كما هو) · بلا `INTERNET` وبلا `ACCESS_NOTIFICATION_POLICY`.
- **ما لم يُنفَّذ بعد:** المرحلة 3 (P6–P8) مكتملة برمجياً؛ المرحلة 4 اختيارية بطلب صريح.
- **الثغرات/غير المتحقق:** لا اختبارات instrumented (`androidTest` فارغ)؛ لا بناء release/R8؛ لم تُختبر على الجهاز P3–P5 والمرحلة 1/2/P9 و**P6–P8**؛ `AdhanReceiver` و`WirdAlarms` تستخدمان `runBlocking`؛ `docs/generated/demo-output.txt` قديم؛ التذكير قبل الأذان يسقط في المسار غير الدقيق — تحسين مؤجل.

---

## 9) المرحلة 2 — طبقة الوِرد/العهد (P9، Room v6) — ✅ Stages 1–5 (2026-12-19)

**الفلسفة:** «أحبّ الأعمال إلى الله أدومها وإن قلّ»؛ مقيَّدة بمواعيد ومطلقة بنصاب (3 أيام/الشهر) مع تعدّد النيّات لفعل واحد؛ **قضاء الفرائض خارج الطبقة** (قائمة تحقق يدوية).

### التصميم النقي في `:core/wird/` (بلا `android.*`، `ZoneId` صريح)
- **`sealed interface Wird`**: `AnchoredWird(...)`: `WirdSchedule` Daily|WeekDays|HijriDays(1..30)؛ `WirdRequirement` CheckedOnly|Timed(1..120د) (تُقضى تراكمًا بـMEASURED أو DECLARED)؛ `WirdReminder` AtClock|AfterPrayer(±720د)|PreviousEvening(MAGHRIB/ISHA، 0..180د)؛ `notify` يشترط `reminder`. `QuotaWird(...)`: `WirdCycle` WEEK_SAT(7)|MONTH_GREGORIAN(31)|MONTH_HIJRI(30)، `effectiveTarget=min(targetCount,actualDays)`، `CycleEndReminder(1..7)` يُسكت عند `distinctDays>=effectiveTarget`.
- **`WirdPause(id,commitmentId,fromDate,toDate?)`**: عند الاستئناف تُغلق بـ`today-1` (أو تُحذف) فتبقى أيام السفر PAUSED خارج المقام.
- **`HijriCalendar`**: `HijrahChronology` (أم القرى) + `hijriDayOffset ∈ -2..+2` في `prayer_settings`؛ التواريخ ميلادية.
- **`WirdAct`** (`date,at,kind MEASURED|DECLARED,focusSeconds,sessionId?,note?`): MEASURED يشترط `focusSeconds>0` و`sessionId` فريد؛ DECLARED `focusSeconds==0`. **`WirdCredit(actId,commitmentId,intendedAt)`** PK+CASCADE؛ حذف Wird يزيل ربطه + DECLARED اليتيمة ذرّياً ويُبقي المشتركة وMEASURED.
- **الحالات (مشتقة بلا جدول):** FULFILLED|PENDING (اليوم المفتوح خارج المقام)|EMPTY|PAUSED|NOT_SCHEDULED؛ `WirdDayCell(date,state,hasExtraAct,totalMeasuredSeconds,fulfilledByDeclared)`؛ فعل في يوم موقوف/غير مجدول = hasExtraAct بلا بسط.
- **الإحصاء:** AnchoredWird «دام X من Y (Z موقوفة)»؛ activeDays يستثني PAUSED/NOT_SCHEDULED/PENDING؛ `ratio=null` إن 0؛ measured/declared منفصلان. QuotaWird أيام متميزة؛ فعلان في يوم = يوم؛ لا ترحيل/دين؛ الدورة الجزئية خارج completedCycles/activeCycles.
- **نيةٌ لا تُستنتج:** قائمة العهود غير مؤشّرة إلا المفتوح؛ «أفعال اليوم» تضيف/تسحب إمضاءً؛ `WeekStats.focusSeconds` من sessions فقط.
- **`:app/wird/`:** قناة `wird` عادية؛ مرة لكل (wirdId,date) عبر DataStore (`claim` ذرّي، تقليم 7 أيام)؛ upcoming 3 أيام؛ صامتة في FOCUS وبعيدة عن الأذان ±2د؛ «ابدأ الآن» يفتح FocusScreen معبأً.
- **Room v6:** `SCHEMA_VERSION=6` + `MIGRATION_5_6` + `6.json`؛ 14 كياناً؛ `WirdDao`/`WirdMappers`؛ `hijri_day_offset=0`.
- **الواجهة:** «وِرد اليوم» خارج DayTimeline + «أفعال اليوم»؛ الأوراد والإزاحة في الإعدادات؛ سطرا الوِرد في المراجعة.
- **الاختبارات (+37 ⇒ 158/14 صنفاً):** `WirdPolicyTest` 20، `WirdCreditTest` 9، `WirdStatsTest` 8 (الجداول/الحالات/Quota وفبراير/تعدد النيات/التراكم/المقام/الهجري ±2).

---

## 10) المراحل التالية بعدها

- **المرحلة 3 (P6–P8 ✅ 2026-12-20):** مكتملة برمجياً؛ بانتظار التحقق على الجهاز (اتجاهات الأسبوع، قائمة الجلسات، تصدير MD من المراجعة، ثبات `tnum` ومقبض السحب).
- **المرحلة 4 (اختيارية — بطلب صريح فقط):** «إغلاق اليوم» (60ث + «غداً أبدأ بـ…»)، حماية الليل، «إذا… فسأ…»، «موجة» 10–20د، إحصاءات مرآة، تثبيت الكتلة، حدّ مهام كتحذير، اهتزاز، دجت، شاشة جلسات سابقة، توسعات صلاة (ولايات، صوت، `EXTRA_FOCUS_PRAYER/DATE`، إزالة runBlocking).

---

## 11) برومبت جاهز للّصق في محادثة جديدة

> أنت تعمل على «نِظام» في `C:\Users\Hako\Desktop\04 - مشاريع وأدوات\01 - nizam` (ويندوز/PowerShell، ليس git). اقرأ `docs/00_BUILD_PLAN.md` (المرجع الوحيد) ثم `AGENTS.md`. ردّ بالعربية. احترم القواعد الحمراء (لا إنترنت/DND/أتمتة إنشاء؛ كل المنطق في `:core`؛ `NizamRepository` مسار الكتابة الوحيد؛ عقود §2). الحالة: 182 اختباراً/0 فشل، lint 0/40، APK 10,388,253 بايت، Room v6 (`6.json`)، بلا INTERNET (المرحلة 3 كاملة P6–P8). التالي: تحقّق على الجهاز ثم اختياريات المرحلة 4 بطلب صريح. بعد كل مرحلة شغّل التحقق الكامل (`subst Z:`) وألصق `TOTAL tests=... failures=... errors=...` وحدّث §3/§6/§8 و`README.md` و`AGENTS.md` والـAPK.
