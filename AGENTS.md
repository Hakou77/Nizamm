# AGENTS.md — Nizam (نِظام) · تعليمات تشغيلية مختصرة

**اقرأ أولاً:** `docs/00_BUILD_PLAN.md` — المرجع الوحيد والكامل للمنتج والمعمارية والخطط والحالة والثغرات وقواعد التعاون (مكتفٍ ذاتياً؛ يمكن لصقه في محادثة جديدة بلا مجلد الكود). لا توجد ملفات خطط أخرى؛ لا تُنشئ خططاً موازية. حدّث `docs/00_BUILD_PLAN.md` فقط (§3 حالة المراحل، §6 التتبّع، §8 التحقق/الاختبارات/الثغرات/APK)، مع `README.md` إن تغيّر عدد الاختبارات/الملخص.
**حدّ اللصق (Arena):** سحابة 120,000 حرف؛ محلي 32,000 حرف للرسالة (64,000 للطلب). أبقِ `docs/00_BUILD_PLAN.md` ≤~31,000 حرف UTF-16 (حالياً 30,976)؛ أي إضافة تستلزم تقليصاً مقابلها.

## سياق سريع

- **نِظام**: تطبيق أندرويد مجاني، بلا إعلانات، يعمل دون إنترنت — «مُنفِّذ تأطير للوقت يحترم بيولوجيا الإنسان، متمركز حول الصلوات، يراعي الطاقة». المستخدم يخطّط يومه؛ التطبيق يحرس الإطار (الصلوات كمراسٍ، فجوات، كتل يدوية، إيقاع تركيز متواصل مع اقتراحات راحة اختيارية 5د/25د و18د بعد 3 وسقف 90–120، وضع تركيز حر، وضع شحن صباحي، قوالب يدوية، مراجعة أسبوع قراءة فقط، استيراد/تصدير محلي).
- المساحة: `C:\Users\Hako\Desktop\04 - مشاريع وأدوات\01 - nizam` (ويندوز/PowerShell، **ليس مستودع git** — بلا commits/pushes). **ردّ بالعربية**؛ الواجهة عربية أولاً وRTL افتراضياً (`res/values` عربي، `res/values-en` إنجليزي؛ شاشات Compose بنصوص عربية مباشرة).
- **أولوية المستخدم:** صقل وتحسين الموجود + إكمال الواجهات الموعودة (~~P6~~ ✅ قوائم التحقق، ~~P7~~ ✅ استيراد/تصدير/مشاركة، ~~P8~~ ✅ صقل عربي/اتجاهات/جلسات) — المرحلة 3 **مكتملة برمجياً**. **توسعة الصلاة منخفضة الأولوية** (لا ولايات، لا صوت أذان، لا ميزات صلاة إضافية إلا إن طلبها المستخدم صراحة): لديه تطبيق صلوات مخصص؛ خلاف ~دقيقتين يُدار بإزاحات ±60 وإحداثيات يدوية.
- **آخر APK للمستخدم:** `C:\Users\Hako\Desktop\nizam-p2-debug.apk` (نسخة واحدة فقط من `app\build\outputs\apk\debug\app-debug.apk` بعد P8 — 2026-12-20؛ debug؛ 10,388,253 بايت). بعد أي تغيير كود: أعد البناء وانسخ فوقها (لا تُبقِ نسخاً إضافية).

## القواعد الحمراء (ملخص؛ التفصيل والعقود في §2 من المرجع)

1. **لا ذكاء اصطناعي ولا أتمتة تخطيط/مهام/قوالب**: كل إنشاء/نقل/تطبيق قالب/بدء جلسة بقرار صريح؛ اليوم الفارغ يبقى فارغاً؛ لا اقتراحات.
2. **لا `INTERNET`** في المانيفست/APK المدموج؛ لا سحابة/مزامنة/تحليلات/Firebase/Play Services/إبلاغ أعطال/GPS (الموقع خط/طول يدويان).
3. مجاني، بلا إعلانات، قليل الاعتماديات.
4. **لا DND ولا `ACCESS_NOTIFICATION_POLICY`**؛ وضع الشحن يسمح دائماً بالاتصال والطوارئ والرسائل والساعة وSystemUI والتطبيق نفسه.
5. **كل المنطق في `:core`** (Kotlin/JVM نقي، بلا `android.*`، JUnit 5، `Instant`/`Clock` محقونان، لا `Thread.sleep`)؛ `:app` عرض/تنفيذ بلا سياسة؛ **`NizamRepository` مسار الكتابة الوحيد**.
6. **عقود لا تُكسر:** `tick` لا يُغلق بسبب فجوة (`resumeAfterSuspension` وحده → `INTEGRITY_GAP`)؛ `RhythmEvent`: `ShortBreakSuggested`/`BigBreakSuggested` اقتراحات اختيارية لا توقف التركيز ولا تُنتج `OverrideEvent` ولا دين راحات (`breaksDue=breaksTaken=0`)؛ الإنهاء المبكر الوحيد `endBlockEarly()` → `OverrideEvent`؛ السقف للعمل لا للتعافي؛ `BlockValidator.validate()` نقي/للقراءة فقط؛ `PrayerDay` + منطقة زمنية صريحة + إزاحات ±60 بعد الحساب الفلكي؛ `createBlock` يرفض التقاطع و`deleteBlock` يعيد المهام ذرّياً؛ الأسبوع يبدأ السبت؛ وضع التركيز: `completeAtTarget()` وحده → `TARGET_REACHED` (طور `FOCUS`، بلا تجاوز)، الهدف بتركيز صافٍ، `SessionRecord.taskId` قابل للـnull مع `label`، سقف 120، بلا إيقاف/تخطي/إنشاء كتل.
7. **أي تغيير كيانات Room** يتطلب رفع `version` و`SCHEMA_VERSION` + هجرة جديدة (SQLite قد يحتاج إعادة بناء للجدول) + مخطط مُصدَّر `N+1.json` + مطابقة SQL.
8. **بعد كل تغيير:** تحقق كامل، ألصق `TOTAL tests=... failures=... errors=...`، اذكر الإصلاحات، وحدّث `docs/00_BUILD_PLAN.md` (و`README.md` للعدد) ونسخة الـ APK.

## خريطة ملفات مختصرة

- `:core` (`core/src/main/kotlin/com/nizam/core/`): `prayer/` (PrayerModels, PrayerEngine) · `energy/` (EnergyModule: EnergyProfile, DayBlock, BlockValidator) · `rhythm/` (RhythmEnforcer, RhythmSession, FocusMode) · `charging/` (ChargingMode) · `planning/` (Planning, Templates, WeekReview, WeekReviewExport, WeekTrends) · `wird/` (Wird, HijriCalendar, WirdLedger, WirdPolicy, WirdStats, WirdReminders) · `data/` (Domain, ExportImport, Checklists). اختبارات في `core/src/test/kotlin/com/nizam/core/` (منها `wird/`: WirdPolicyTest، WirdCreditTest، WirdStatsTest).
- `:app` (`app/src/main/java/com/nizam/app/`): `data/` (NizamDatabase Room v6 + الهجرات، NizamRepository، UserPrefs DataStore للتفضيلات الجديدة) · `prayer/PrayerAlarms.kt` · `rhythm/` (RhythmService؛ BreakPromptActivity بقيت بلا استدعاء) · `charging/` (ChargingEnforcement, ChargingBlockActivity) · `wird/` (WirdPrefs, WirdAlarms + WirdReminderReceiver) · `share/ShareIntakeActivity.kt` · `ui/` (MainActivity, TodayScreen, FocusScreen, TemplatesScreen, WeekReviewScreen, SettingsScreen, ChargingModeScreen, WirdUi, ChecklistUi, ImportExportScreen, CommonUi: WhyInfoLine/BioWhy/EarlyExitReasonPicker) · `NizamApp.kt` (BootReceiver, ChargingWindowWorker). مخططات Room: `app/schemas/com.nizam.app.data.NizamDatabase/1.json…6.json`.
- التفاصيل الكاملة لكل وحدة/شاشة/عقد في §4 من المرجع.

## البناء والاختبار (PowerShell)

```powershell
$tools = "$env:LOCALAPPDATA\Temp\opencode\nizam-tools"
$jdk = (Get-ChildItem "$tools\jdk" -Directory | Select-Object -First 1).FullName
$env:JAVA_HOME = $jdk; $env:ANDROID_HOME = "$tools\android-sdk"; $env:ANDROID_USER_HOME = "$tools\android-home"; $env:GRADLE_USER_HOME = "$tools\gradle-home"; $env:Path = "$jdk\bin;$env:Path"
# مهم: المسار يحتوي عربية/مسافات فيكسر gradlew.bat (GradleWrapperMain) → اربطه بقرص مؤقت:
subst Z: "C:\Users\Hako\Desktop\04 - مشاريع وأدوات\01 - nizam"
Set-Location "Z:\"
.\gradlew.bat :core:test :app:assembleDebug :app:lintDebug --rerun-tasks --console=plain *> "$tools\build.log"
Write-Output "gradle exit=$LASTEXITCODE"
Get-Content "$tools\build.log" | Select-String -Pattern "^e: |error:|FAILED|What went wrong|BUILD|Unresolved" | Select-Object -First 40 | ForEach-Object { $_.Line }
$total = 0; $fail = 0; $err = 0
Get-ChildItem "Z:\core\build\test-results\test" -Filter *.xml | ForEach-Object { [xml]$x = Get-Content $_.FullName; $total += [int]$x.testsuite.tests; $fail += [int]$x.testsuite.failures; $err += [int]$x.testsuite.errors; "{0}: tests={1} failures={2} errors={3}" -f $x.testsuite.name, $x.testsuite.tests, $x.testsuite.failures, $x.testsuite.errors }
Write-Output "TOTAL tests=$total failures=$fail errors=$err"
```

- إن غابت `$tools`: استخدم JDK 21 + Android SDK 35 المرفقين بـ Android Studio (Gradle wrapper مضمّن). `--rerun-tasks` يمنع نتائج قديمة. (قرص `Z:` يبقى مربوطاً حتى `subst Z: /D` أو إعادة التشغيل.)
- تقرير lint النصي: `app\build\intermediates\lint_intermediate_text_report\debug\lintReportDebug\lint-results-debug.txt` (آخره: `0 errors, 40 warnings`).
- APK: `app\build\outputs\apk\debug\app-debug.apk`؛ الصلاحيات: `& "$tools\android-sdk\build-tools\35.0.0\aapt2.exe" dump permissions <apk>`.
- صنف اختبار واحد: `.\gradlew.bat :core:test --tests "com.nizam.core.planning.PlanningTest"`.
- بدون Android SDK: kotlinc مع `$tools\adhan-1.2.1.jar` وJUnit console `$tools\junit-platform-console-standalone-1.11.3.jar` (لطباعة العربية `-Dstdout.encoding=UTF-8`).

## الحالة المتحققة (2026-12-20)

- `BUILD SUCCESSFUL in 5m 49s` · **`:core:test` 182 اختباراً / 0 فشل / 0 أخطاء** (17 صنفاً؛ WeekTrendsTest 6؛ WeekReviewExportTest 6؛ ChecklistsTest 12، WirdPolicyTest 20، WirdCreditTest 9، WirdStatsTest 8) · lint **0 أخطاء / 40 تحذيراً** · APK **10,388,253 بايت** (SHA-256 `B422D704…`) · Room **v6** (14 كياناً، `6.json` كما هو؛ `MIGRATION_5_6`) · بلا `INTERNET` وبلا `ACCESS_NOTIFICATION_POLICY` (`ACCESS_NETWORK_STATE` من WorkManager).
- المنجز: المزامنة، إزالة DND، الإعدادات + الطاقة (Room v2)، P2 التقويم/الإدخال اليدوي/السحب، P3 جلسات الإيقاع + التجاوزات (v3) + الصقل، P4 القوالب (v4) + مراجعة الأسبوع، P5 وضع التركيز الحر (v5)، المرحلة 1 — الصدق واللغة والراحة اليومية (2026-12-18، بلا هجرة Room)، **تعديل 2026-12-19 — الراحة اقتراح اختياري (بلا هجرة Room)**: لا `SHORT_BREAK`/`BIG_BREAK` ولا `BreakOverrun`؛ `ShortBreakSuggested(5)`/`BigBreakSuggested(18)` + `EyeRuleDue` عند 25/50/75… والتركيز متصل حتى السقف (90د = 90د فعلية)؛ `RhythmSession.record` → `breaksDue=breaksTaken=0`؛ إشعارات اقتراح عادية بلا full-screen؛ أُزيلت بطاقة «الراحات المحفوظة» ونصوص «إلزامية»؛ عُدِّلت اختبارات الإيقاع/التركيز/الجلسات للمعنى الجديد، **والمرحلة 2/P9 كاملة (2026-12-19): `core/wird/` + Room v6 (`MIGRATION_5_6`، 4 جداول، `6.json`) + `:app/wird/` (تنبيهات) + واجهات الوِرد (اليوم/التركيز/الإعدادات/المراجعة) + نصوص ar/en؛ 37 اختباراً جديداً**، **وP6 كاملة (2026-12-20، بلا هجرة Room): `core/data/Checklists.kt` + `ChecklistsTest` 12 (170) + `ChecklistDao` موسّع + دوال checklists و`estimateAccuracyBetween` في `NizamRepository` + `ui/ChecklistUi.kt` (حوار قوائم المهمة، بطاقة القوائم اليومية، بطاقة التقدير/الفعلي) مربوطة في اليوم والمراجعة و`MainActivity`؛ تأشير العناصر لا يُكمل المهمة**، **وP7 كاملة (2026-12-20، بلا هجرة Room): `core/planning/WeekReviewExport.kt` (Markdown لمراجعة الأسبوع + `tasksCsv` RFC-4180) + `WeekReviewExportTest` 6 (176) + `TaskDao.pendingEnergyReview/updateEnergy` (v6 كما هو) + `pendingEnergyReviewTasks`/`setTaskEnergy`/`exportWeekReviewMarkdown`/`exportTasksCsv` في `NizamRepository` + `ui/ImportExportScreen.kt` (طابور مراجعة الطاقة، استيراد Markdown/نص مشارَك، تصدير اليوم/المراجعة/CSV مع معاينة ومشاركة/نسخ) + زر في `SettingsScreen` + `AppScreen.IMPORT_EXPORT`/`EXTRA_SHARED_TEXT`/`handleSharedText` في `MainActivity` + `ShareIntakeActivity` يوجّه النص المشارَك للمعاينة قبل الحفظ؛ حُذف `share_imported`**، **وP8 كاملة (2026-12-20، بلا هجرة Room): `core/planning/WeekTrends.kt` (WeekDelta/compare/formatDeltaAr/formatSessionLabel/formatSessionDurationAr) + `WeekTrendsTest` 6 (182) + `TaskDao.byIds`/`taskTitlesByIds` (v6 كما هو) + `WeekReviewScreen` (زر «تصدير MD» → ImportExportScreen بالمعاينة، بطاقة «مقارنة بالأسبوع الماضي»، بطاقة «جلسات التركيز») + `RhythmCard` شريط تقدم و`tnum` + `DragHandle` وصف وصول + `FocusScreen` `tnum` ووصف التقدم + `MainActivity` (`prevWeekStats`/`weekSessions`/`weekSessionTaskTitles`/`onExportMarkdown`) + 4 مفاتيح strings ar/en**.`,
- مختبر على الجهاز: نسخة P2 فقط أعطاها المستخدم انطباع «يعمل بشكل ممتاز»؛ P3/P4/P5 والمرحلة 1 وتعديل الراحة والمرحلة 2/P9 (هجرة 5→6، تذكيرات الوِرد) وP6 وP7 وP8 والخدمات/الهجرات/الحاجب/الأذان لم تُختبر منفردة؛ لا اختبارات instrumented (`androidTest` فارغ)؛ لا بناء release/R8؛ تعاقب إشعارات أندرويد 16 بند تجربة يدوية. التفاصيل والثغرات في §8 من المرجع.

## مزالق وممارسات

- `\b` في regex جافا ASCII فقط — لا تستخدمه بجوار نص عربي (استخدم look-arounds لحروف).
- front-matter في Markdown يجب أن يُغلق صراحة؛ regex مربعات الاختيار يقارن بـ`"x"` (لا مسافة).
- `adhan` يُرجع ضوضاء ميلي ثانية → `PrayerEngine` يقتطع للدقيقة.
- Room Flows باردة؛ التحميلات اللحظية في المستودع تستخدم DAO suspend.
- **لا `material-icons-extended`** — رموز نصية (`＋`، `⠿`، `🕌`، `−`، `⋮⋮`). ألوان الشاشات: خلفية `0xFF0B1512`، سطح `0xFF12241D`، أساسي `0xFF64D2A0`، تمييز `0xFFB7E4D0`؛ RTL عبر `RtlRoot`؛ `darkColorScheme`.
- أرقام عربية-هندية تُقبل عبر `ManualEntry.normalizeDigits` قبل تحليل الوقت/الأرقام.
- `:app` ليس مكاناً لمنطق القرار — نادِ مساعدات `:core`.
- عند إضافة متطلب: صفّ في §6 من المرجع + تحديث §8 (تحقق/ثغرات/عدد اختبارات) + `README.md` إن لزم.

## الخطوات التالية (بالترتيب؛ التفصيل في §3 و§9–§10 من المرجع)

**الحالة الآن:** المنجز هو P0–P5 + المرحلة 1 + تعديل الراحة + **المرحلة 2/P9 كاملة (2026-12-19)** + **P6 كاملة (2026-12-20)** + **P7 كاملة (2026-12-20)** + **P8 كاملة (2026-12-20)** (Room v6 بلا تغيير، 182 اختباراً). **المرحلة 3 مكتملة برمجياً**.

1. **المرحلة 3 (أولوية المستخدم)** — ~~P6~~ ✅؛ ~~P7~~ ✅؛ ~~P8~~ ✅؛ الباقي **تحقّق على الجهاز** (اتجاهات الأسبوع وقائمة الجلسات وتصدير MD من المراجعة، ثبات `tnum` في المؤقت، مقبض السحب `⠿` ووصف الوصول).
2. **المرحلة 4 (اختيارية — بطلب صريح فقط)** — انظر §10 من المرجع.
3. **منخفض الأولوية — فقط إن طلبه المستخدم:** توسعة الصلاة (ولايات، إزاحة عامة، `adhan.ogg`، معالجة `EXTRA_FOCUS_PRAYER/DATE`، إزالة `runBlocking` في `AdhanReceiver`/`WirdAlarms`).
4. تحقّق على الجهاز من P3/P4/P5 والمرحلة 1 وتعديل الراحة والمرحلة 2/P9 (الهجرة 5→6، تذكيرات الوِرد، استمرار الجلسات بلا توقف عند 25د، القوالب، المراجعة، التركيز 90د = 90د، الحاجب، الشحن، تفضيلات DataStore، Undo، لافتة الأذان، فحص الصلاحيات) وP6 (قوائم التحقق، بطاقة القوائم اليومية، بطاقة التقدير/الفعلي) وP7 (شاشة الاستيراد/التصدير، مراجعة الطاقة للمستورد، توجيه المشاركة، تصدير Markdown/CSV) وP8 (اتجاهات الأسبوع، قائمة الجلسات، تصدير MD من المراجعة، ثبات `tnum`، مقبض السحب).
5. بعد كل تغيير: تحقق كامل وألصق `TOTAL tests=... failures=... errors=...` وحدّث الـ APK والمرجع.
