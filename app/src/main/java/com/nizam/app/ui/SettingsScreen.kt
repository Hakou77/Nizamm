package com.nizam.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nizam.app.data.UserPrefsData
import com.nizam.app.data.WakeMode
import com.nizam.core.energy.Energy
import com.nizam.core.energy.EnergyAnchor
import com.nizam.core.energy.EnergyProfile
import com.nizam.core.energy.EnergyWindowSpec
import com.nizam.core.planning.ManualEntry
import com.nizam.core.prayer.HighLatRule
import com.nizam.core.prayer.MadhabChoice
import com.nizam.core.prayer.PrayerDay
import com.nizam.core.prayer.PrayerEngine
import com.nizam.core.prayer.PrayerId
import com.nizam.core.prayer.PrayerMethod
import com.nizam.core.prayer.PrayerSettings
import com.nizam.core.wird.Wird
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/** Current device permission states surfaced honestly in Settings ("فحص الصلاحيات"). */
data class PermissionsStatus(
    val exactAlarmAllowed: Boolean,
    val notificationsAllowed: Boolean,
    val batteryUnrestricted: Boolean,
    val accessibilityEnabled: Boolean,
)

/** Snapshot of everything the settings screen edits; loaded off the main thread. */
data class SettingsSnapshot(
    val settings: PrayerSettings,
    val profile: EnergyProfile,
    val prefs: UserPrefsData,
    val permissions: PermissionsStatus,
    val hijriDayOffset: Int = 0,
    val commitments: List<Wird> = emptyList(),
)

/**
 * Option E — settings screen.
 *
 * The Android layer only renders values and forwards edits. Every rule that
 * matters (what an offset does to a time, how a prayer-anchored window resolves,
 * what counts as a valid coordinate/angle/window) is enforced by :core types:
 * this screen just constructs `PrayerSettings` / `EnergyProfile` and catches
 * their validation errors before saving.
 *
 * Deliberately absent: no GPS lookup, no network geocoding, no "suggested"
 * schedule. Location, method and windows are typed/chosen by the user.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    initial: SettingsSnapshot,
    onSave: (PrayerSettings, EnergyProfile, UserPrefsData) -> Unit,
    onRefreshPermissions: () -> Unit,
    onBack: () -> Unit,
    onHijriOffsetChange: (Int) -> Unit = {},
    onSaveWird: (Wird) -> Unit = {},
    onDeleteWird: (String) -> Unit = {},
    onOpenImportExport: () -> Unit = {},
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    var settings by remember(initial.settings) { mutableStateOf(initial.settings) }
    var latText by remember(initial.settings) { mutableStateOf(initial.settings.latitude.toString()) }
    var lonText by remember(initial.settings) { mutableStateOf(initial.settings.longitude.toString()) }
    var tzText by remember(initial.settings) { mutableStateOf(initial.settings.timeZone.id) }
    var windows by remember(initial.profile) { mutableStateOf(initial.profile.windows.map { it.toDraft() }) }
    var adhanMidFocusBanner by remember(initial.prefs) { mutableStateOf(initial.prefs.adhanMidFocusBanner) }
    var coffeeCutoffText by remember(initial.prefs) {
        mutableStateOf(
            initial.prefs.coffeeCutoffTime?.let {
                ManualEntry.formatClock(it.hour * 60 + it.minute)
            }.orEmpty(),
        )
    }
    var wakeMode by remember(initial.prefs) { mutableStateOf(initial.prefs.wakeMode) }
    var manualWakeText by remember(initial.prefs) {
        mutableStateOf(
            ManualEntry.formatClock(
                initial.prefs.manualWakeTime.hour * 60 + initial.prefs.manualWakeTime.minute,
            ),
        )
    }
    var extraPackages by remember(initial.prefs) { mutableStateOf(initial.prefs.extraAllowedPackages.toList().sorted()) }
    var newPackageText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    // Live preview: valid coordinate/timezone text is folded into a candidate
    // PrayerSettings immediately, so offsets/method/madhab/location are visible
    // before saving. Invalid intermediate typing keeps the last valid settings.
    val previewDay = remember(settings, latText, lonText, tzText) {
        val lat = ManualEntry.normalizeDigits(latText.trim()).replace(',', '.').toDoubleOrNull()
        val lon = ManualEntry.normalizeDigits(lonText.trim()).replace(',', '.').toDoubleOrNull()
        val zone = runCatching { ZoneId.of(ManualEntry.normalizeDigits(tzText.trim())) }.getOrNull()
        val candidate = if (lat != null && lon != null && zone != null) {
            runCatching {
                settings.copy(latitude = lat, longitude = lon, timeZone = zone)
            }.getOrDefault(settings)
        } else {
            settings
        }
        runCatching { PrayerEngine(candidate).day(LocalDate.now(candidate.timeZone)) }.getOrNull()
    }

    fun save() {
        val lat = ManualEntry.normalizeDigits(latText.trim()).replace(',', '.').toDoubleOrNull()
        val lon = ManualEntry.normalizeDigits(lonText.trim()).replace(',', '.').toDoubleOrNull()
        val zone = runCatching { ZoneId.of(ManualEntry.normalizeDigits(tzText.trim())) }.getOrNull()
        if (lat == null || lat !in -89.9..89.9) {
            error = "خط العرض يجب أن يكون رقماً بين ‎-89.9 و 89.9"
            return
        }
        if (lon == null || lon !in -180.0..180.0) {
            error = "خط الطول يجب أن يكون رقماً بين ‎-180 و 180"
            return
        }
        if (zone == null) {
            error = "المنطقة الزمنية غير معروفة — مثال: Africa/Algiers"
            return
        }
        val specs = ArrayList<EnergyWindowSpec>(windows.size)
        windows.forEachIndexed { index, draft ->
            val spec = draft.toSpecOrNull()
            if (spec == null) {
                error = "النافذة ${index + 1}: تحقق من الوقت (HH:mm) والإزاحة (‎-720..720) والمدة (1..1440) والاسم"
                return
            }
            specs += spec
        }
        val coffeeCutoff: LocalTime? = if (coffeeCutoffText.isBlank()) {
            null
        } else {
            val minute = ManualEntry.parseClock(coffeeCutoffText)
            if (minute == null || minute >= 1440) {
                error = "حدّ القهوة يجب أن يكون بصيغة HH:mm (مثال: 14:00) أو فارغاً لإلغائه"
                return
            }
            LocalTime.of(minute / 60, minute % 60)
        }
        val manualWakeMinute = ManualEntry.parseClock(manualWakeText)
        if (wakeMode == WakeMode.MANUAL && (manualWakeMinute == null || manualWakeMinute >= 1440)) {
            error = "وقت الاستيقاظ اليدوي يجب أن يكون بصيغة HH:mm (مثال: 07:00)"
            return
        }
        val manualWakeTime = if (manualWakeMinute != null && manualWakeMinute < 1440) {
            LocalTime.of(manualWakeMinute / 60, manualWakeMinute % 60)
        } else {
            initial.prefs.manualWakeTime
        }
        val newSettings = runCatching {
            settings.copy(latitude = lat, longitude = lon, timeZone = zone)
        }.getOrElse {
            error = "إعدادات غير صالحة: ${it.message.orEmpty()}"
            return
        }
        val newPrefs = initial.prefs.copy(
            adhanMidFocusBanner = adhanMidFocusBanner,
            coffeeCutoffTime = coffeeCutoff,
            wakeMode = wakeMode,
            manualWakeTime = manualWakeTime,
            extraAllowedPackages = extraPackages.map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
        )
        error = null
        onSave(newSettings, EnergyProfile(specs), newPrefs)
    }

    val colors = darkColorScheme(
        primary = Color(0xFF64D2A0),
        onPrimary = Color(0xFF06140F),
        background = Color(0xFF0B1512),
        surface = Color(0xFF12241D),
        onSurface = Color.White,
        onSurfaceVariant = Color(0xFFB7E4D0),
        outline = Color(0xFF4E6B5E),
    )
    MaterialTheme(colorScheme = colors) {
        Column(modifier = Modifier.fillMaxSize().background(Color(0xFF0B1512))) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("رجوع") }
                Text("الإعدادات", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Button(onClick = { save() }) { Text("حفظ") }
            }
            error?.let { message ->
                Text(
                    text = message,
                    color = Color(0xFFFF8A80),
                    fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth()
                        .background(Color(0xFF2A1515))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { PreviewSection(previewDay) }

                item {
                    PermissionsCheckCard(
                        permissions = initial.permissions,
                        onRefresh = onRefreshPermissions,
                        onOpenExactAlarm = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                            .setData(Uri.parse("package:${context.packageName}")),
                                    )
                                }
                            }
                        },
                        onOpenNotifications = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                                )
                            }
                        },
                        onOpenBattery = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                                )
                            }
                        },
                        onOpenAccessibility = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            }
                        },
                    )
                }

                item {
                    Section("الموقع") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = latText,
                                onValueChange = { latText = it },
                                label = { Text("خط العرض") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = lonText,
                                onValueChange = { lonText = it },
                                label = { Text("خط الطول") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        OutlinedTextField(
                            value = tzText,
                            onValueChange = { tzText = it },
                            label = { Text("المنطقة الزمنية") },
                            supportingText = { Text("مثال: Africa/Algiers") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "الإحداثيات تُدخل يدوياً — لا يستخدم التطبيق GPS ولا الإنترنت.",
                            color = Color(0x88FFFFFF),
                            fontSize = 12.sp,
                        )
                    }
                }

                item {
                    Section("طريقة الحساب") {
                        DropdownField(
                            label = "الطريقة",
                            value = settings.method,
                            options = PrayerMethod.entries,
                            optionLabel = { it.arabicName },
                            onSelect = { settings = settings.copy(method = it) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (settings.method == PrayerMethod.CUSTOM) {
                            AngleSlider("زاوية الفجر", settings.customFajrAngle) { v ->
                                settings = settings.copy(customFajrAngle = v)
                            }
                            AngleSlider("زاوية العشاء", settings.customIshaAngle) { v ->
                                settings = settings.copy(customIshaAngle = v)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DropdownField(
                                label = "المذهب (العصر)",
                                value = settings.madhab,
                                options = MadhabChoice.entries,
                                optionLabel = { it.arabicName },
                                onSelect = { settings = settings.copy(madhab = it) },
                                modifier = Modifier.weight(1f),
                            )
                            DropdownField(
                                label = "خطوط العرض العليا",
                                value = settings.highLatitudeRule,
                                options = HighLatRule.entries,
                                optionLabel = { it.arabicName },
                                onSelect = { settings = settings.copy(highLatitudeRule = it) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                item {
                    Section("فروق التوقيت (بالدقائق)") {
                        Text(
                            "لكل صلاة ‎-60 إلى +60 دقيقة. اضغط الرقم لتصفيره.",
                            color = Color(0x88FFFFFF),
                            fontSize = 12.sp,
                        )
                        PrayerId.five.forEach { id ->
                            OffsetRow(
                                label = id.arabicName,
                                value = settings.offsetOf(id),
                                onChange = { minutes -> settings = settings.withOffset(id, minutes) },
                            )
                        }
                    }
                }

                item {
                    Section("الأذان والعرض") {
                        ToggleRow("تنبيه الأذان", settings.adhanEnabled) {
                            settings = settings.copy(adhanEnabled = it)
                        }
                        Text(
                            "التنبيه قبل الأذان: ${settings.preAdhanMinutes} دقيقة",
                            color = Color.White,
                            fontSize = 14.sp,
                        )
                        Slider(
                            value = settings.preAdhanMinutes.toFloat(),
                            onValueChange = { v ->
                                settings = settings.copy(preAdhanMinutes = v.roundToInt().coerceIn(0, 60))
                            },
                            valueRange = 0f..60f,
                            steps = 59,
                        )
                        ToggleRow("إظهار منتصف الليل", settings.showMidnight) {
                            settings = settings.copy(showMidnight = it)
                        }
                        ToggleRow("إظهار الثلث الأخير", settings.showQiyam) {
                            settings = settings.copy(showQiyam = it)
                        }
                        ToggleRow(
                            "لافتة الأذان الهادئة أثناء التركيز",
                            adhanMidFocusBanner,
                        ) { adhanMidFocusBanner = it }
                        Text(
                            "عند دخول وقت صلاة أثناء جلسة تركيز، تظهر لافتة هادئة بلا إيقاف تلقائي وبلا DND.",
                            color = Color(0x88FFFFFF),
                            fontSize = 11.sp,
                        )
                    }
                }

                item {
                    Section("القهوة ووضع الشحن") {
                        OutlinedTextField(
                            value = coffeeCutoffText,
                            onValueChange = { coffeeCutoffText = it },
                            label = { Text("لا تذكير بالقهوة بعد (HH:mm)") },
                            supportingText = { Text("مثال: 14:00 — اتركه فارغاً لإلغاء الحدّ") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        WhyInfoLine("توقيت القهوة", BioWhy.COFFEE)

                        Text("مرساة الاستيقاظ (وضع الشحن)", color = Color(0xFF8FBFA9), fontSize = 12.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WakeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = wakeMode == mode,
                                    onClick = { wakeMode = mode },
                                    label = { Text(mode.labelAr, fontSize = 12.sp) },
                                )
                            }
                        }
                        if (wakeMode == WakeMode.PRAYER) {
                            val wakeOptions = listOf(PrayerId.FAJR, PrayerId.SUNRISE) +
                                PrayerId.five.filter { it != PrayerId.FAJR }
                            DropdownField(
                                label = "المرساة",
                                value = settings.wakeAnchor,
                                options = wakeOptions,
                                optionLabel = { it.arabicName },
                                onSelect = { settings = settings.copy(wakeAnchor = it) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            OutlinedTextField(
                                value = manualWakeText,
                                onValueChange = { manualWakeText = it },
                                label = { Text("وقت الاستيقاظ اليدوي (HH:mm)") },
                                placeholder = { Text("07:00") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        WhyInfoLine("وضع الشحن الصباحي", BioWhy.CHARGING)

                        Text(
                            "تطبيقات مستثناة يدوياً خلال وضع الشحن (مثل المصحف أو الأذكار)",
                            color = Color(0xFF8FBFA9),
                            fontSize = 12.sp,
                        )
                        Text(
                            "الاتصال والطوارئ والرسائل والساعة والنظام ونِظام مسموحة دائماً. أضف اسم الحزمة يدوياً (مثال: com.quran.labs.androidquran) مع بقاء شبكات التواصل محجوبة.",
                            color = Color(0x88FFFFFF),
                            fontSize = 11.sp,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = newPackageText,
                                onValueChange = { newPackageText = it },
                                label = { Text("اسم الحزمة") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = {
                                    val pkg = newPackageText.trim()
                                    if (pkg.isNotEmpty() && pkg !in extraPackages) {
                                        extraPackages = (extraPackages + pkg).sorted()
                                    }
                                    newPackageText = ""
                                },
                            ) { Text("إضافة") }
                        }
                        if (extraPackages.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                extraPackages.forEach { pkg ->
                                    FilterChip(
                                        selected = true,
                                        onClick = { extraPackages = extraPackages - pkg },
                                        label = { Text("$pkg ×", fontSize = 11.sp) },
                                    )
                                }
                            }
                        }

                        WhyInfoLine("دورة 25/5", BioWhy.POMODORO)
                        WhyInfoLine("سقف 90–120 دقيقة", BioWhy.ULTRADIAN_CAP)
                        WhyInfoLine("قاعدة العين 20-20-20", BioWhy.EYE_20_20_20)
                        WhyInfoLine("الوقفة كل 20 دقيقة", BioWhy.POSTURE)
                        WhyInfoLine("تعافي 15 دقيقة", BioWhy.RECOVERY_15)
                    }
                }

                item {
                    Section("ملف الطاقة") {
                        Text(
                            "نوافذ الطاقة تتحرك مع أوقات الصلاة تلقائياً. لكل نافذة مرساة (بعد صلاة أو وقت محدد) ومدة ومستوى طاقة.",
                            color = Color(0x88FFFFFF),
                            fontSize = 12.sp,
                        )
                        windows.forEachIndexed { index, draft ->
                            WindowEditor(
                                index = index,
                                draft = draft,
                                onChange = { updated ->
                                    windows = windows.mapIndexed { i, w -> if (i == index) updated else w }
                                },
                                onRemove = { windows = windows.filterIndexed { i, _ -> i != index } },
                            )
                        }
                        OutlinedButton(
                            onClick = { windows = windows + WindowDraft.new() },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("إضافة نافذة") }
                        ResolvedWindowsPreview(previewDay = previewDay, windows = windows)
                    }
                }

                item {
                    WirdSettingsSection(
                        hijriDayOffset = initial.hijriDayOffset,
                        onHijriOffsetChange = onHijriOffsetChange,
                        commitments = initial.commitments,
                        onSaveWird = onSaveWird,
                        onDeleteWird = onDeleteWird,
                    )
                }

                item {
                    Section("البيانات والمشاركة") {
                        Text(
                            "استيراد Markdown أو نص مشارَك إلى الصندوق، مراجعة طاقة المهام المستوردة، وتصدير اليوم أو مراجعة الأسبوع أو المهام CSV دون إنترنت.",
                            color = Color(0x88FFFFFF),
                            fontSize = 12.sp,
                        )
                        OutlinedButton(
                            onClick = onOpenImportExport,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("الاستيراد والتصدير والمشاركة") }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ sections

@Composable
private fun PermissionsCheckCard(
    permissions: PermissionsStatus,
    onRefresh: () -> Unit,
    onOpenExactAlarm: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenBattery: () -> Unit,
    onOpenAccessibility: () -> Unit,
) {
    Section("فحص الصلاحيات") {
        Text(
            "اختياري — يعرض حالة الصلاحيات بصدق دون إجبار.",
            color = Color(0x88FFFFFF),
            fontSize = 11.sp,
        )
        PermissionRow("المنبّه الدقيق (الأذان)", permissions.exactAlarmAllowed, onOpenExactAlarm)
        PermissionRow("الإشعارات", permissions.notificationsAllowed, onOpenNotifications)
        PermissionRow("البطارية «بلا قيود»", permissions.batteryUnrestricted, onOpenBattery)
        PermissionRow("إمكانية الوصول (حاجز الشحن)", permissions.accessibilityEnabled, onOpenAccessibility)
        TextButton(onClick = onRefresh, contentPadding = PaddingValues(0.dp)) {
            Text("إعادة الفحص", color = Color(0xFF64D2A0), fontSize = 12.sp)
        }
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, onOpen: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, color = Color.White, fontSize = 13.sp)
            Text(
                if (granted) "مفعّلة" else "غير مفعّلة",
                color = if (granted) Color(0xFF64D2A0) else Color(0xFFE8C468),
                fontSize = 11.sp,
            )
        }
        if (!granted) {
            OutlinedButton(
                onClick = onOpen,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) { Text("ضبط", fontSize = 12.sp) }
        }
    }
}

@Composable
private fun PreviewSection(day: PrayerDay?) {
    Section("معاينة اليوم") {
        if (day == null) {
            Text("تعذّر حساب المواقيت بهذه القيم.", color = Color(0xFFFFD8A8), fontSize = 13.sp)
            return@Section
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(day.date.toString(), color = Color(0x88FFFFFF), fontSize = 12.sp)
            Text(day.zone.id, color = Color(0x88FFFFFF), fontSize = 12.sp)
        }
        day.anchors().forEach { moment ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(moment.id.arabicName, color = Color.White, fontSize = 14.sp)
                Text(
                    text = moment.at.atZone(day.zone).toLocalTime().toString().take(5),
                    color = Color(0xFF64D2A0),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Text(
            "تُحسب المواقيت على الجهاز بعد تطبيق الفروق.",
            color = Color(0x88FFFFFF),
            fontSize = 11.sp,
        )
    }
}

/**
 * Shows how the current window drafts resolve to clock times for the preview day,
 * so prayer-anchored windows are visible before saving. Read-only: nothing is
 * generated or adjusted here.
 */
@Composable
private fun ResolvedWindowsPreview(previewDay: PrayerDay?, windows: List<WindowDraft>) {
    Text("النوافذ المحسوبة للمعاينة", color = Color(0xFFB7E4D0), fontSize = 13.sp, fontWeight = FontWeight.Bold)
    if (previewDay == null) {
        Text("تُعرض النوافذ بعد صحة الموقع والمنطقة الزمنية.", color = Color(0x66FFFFFF), fontSize = 11.sp)
        return
    }
    val specs = windows.mapNotNull { it.toSpecOrNull() }
    if (specs.isEmpty()) {
        Text("لا نوافذ صالحة بعد — صحّح الحقول أعلاه أو أضف نافذة.", color = Color(0x66FFFFFF), fontSize = 11.sp)
        return
    }
    val resolved = remember(previewDay, specs) { EnergyProfile(specs).resolve(previewDay) }
    if (resolved.isEmpty()) {
        Text("تعذّر ربط نافذة بمرسى الصلاة المختار.", color = Color(0xFFFFD8A8), fontSize = 11.sp)
        return
    }
    val zone = previewDay.zone
    resolved.forEach { window ->
        val start = window.start.atZone(zone).toLocalTime().toString().take(5)
        val end = window.end.atZone(zone).toLocalTime().toString().take(5)
        val sameDay = window.start.atZone(zone).toLocalDate() == window.end.atZone(zone).toLocalDate()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = window.labelAr.ifBlank { window.labelEn },
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "$start–$end${if (sameDay) "" else " (+1)"} · ${window.energy.ar}",
                color = Color(0xFF8FBFA9),
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .background(Color(0xFF12241D), RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, color = Color(0xFFB7E4D0), fontSize = 17.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun AngleSlider(label: String, value: Double, onChange: (Double) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color.White, fontSize = 14.sp)
            Text(String.format(Locale.US, "%.1f°", value), color = Color(0xFF64D2A0), fontSize = 14.sp)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { raw ->
                val snapped = ((raw * 2f).roundToInt() / 2.0).coerceIn(10.0, 22.0)
                onChange(snapped)
            },
            valueRange = 10f..22f,
            steps = 23,
        )
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun OffsetRow(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White, fontSize = 15.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { onChange((value - 1).coerceAtLeast(-60)) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            ) { Text("−") }
            TextButton(
                onClick = { onChange(0) },
                modifier = Modifier.width(64.dp),
            ) {
                Text(
                    text = if (value > 0) "+$value" else "$value",
                    color = if (value == 0) Color(0x88FFFFFF) else Color(0xFF64D2A0),
                    textAlign = TextAlign.Center,
                    fontSize = 15.sp,
                )
            }
            OutlinedButton(
                onClick = { onChange((value + 1).coerceAtMost(60)) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            ) { Text("+") }
        }
    }
}

@Composable
private fun <T> DropdownField(
    label: String,
    value: T,
    options: List<T>,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = modifier) {
        Text(label, color = Color(0xFF8FBFA9), fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(optionLabel(value), color = Color.White, fontSize = 14.sp, maxLines = 1)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(optionLabel(option)) },
                        onClick = {
                            onSelect(option)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ energy profile editor

private enum class AnchorKind(val label: String) {
    AFTER_PRAYER("بعد صلاة"),
    CLOCK("وقت محدد"),
}

private data class WindowDraft(
    val anchorKind: AnchorKind,
    val clockText: String,
    val prayer: PrayerId,
    val offsetText: String,
    val durationText: String,
    val energy: Energy,
    val labelAr: String,
    val labelEn: String,
) {
    fun toSpecOrNull(): EnergyWindowSpec? {
        val duration = ManualEntry.normalizeDigits(durationText.trim()).toIntOrNull()
            ?.takeIf { it in 1..1440 } ?: return null
        val anchor = when (anchorKind) {
            AnchorKind.CLOCK -> {
                val clock = ManualEntry.normalizeDigits(clockText.trim())
                val time = runCatching { LocalTime.parse(clock.padStart(5, '0')) }.getOrNull()
                    ?: return null
                EnergyAnchor.Clock(time)
            }
            AnchorKind.AFTER_PRAYER -> {
                val offset = ManualEntry.normalizeDigits(offsetText.trim()).toIntOrNull()
                    ?.takeIf { it in -720..720 } ?: return null
                EnergyAnchor.AfterPrayer(prayer, offset)
            }
        }
        if (labelAr.isBlank() && labelEn.isBlank()) return null
        return runCatching {
            EnergyWindowSpec(anchor, duration, energy, labelAr.trim(), labelEn.trim())
        }.getOrNull()
    }

    companion object {
        fun new() = WindowDraft(
            anchorKind = AnchorKind.AFTER_PRAYER,
            clockText = "08:00",
            prayer = PrayerId.FAJR,
            offsetText = "45",
            durationText = "60",
            energy = Energy.MEDIUM,
            labelAr = "نافذة جديدة",
            labelEn = "New window",
        )
    }
}

private fun EnergyWindowSpec.toDraft(): WindowDraft = when (val a = anchor) {
    is EnergyAnchor.Clock -> WindowDraft(
        anchorKind = AnchorKind.CLOCK,
        clockText = a.time.toString(),
        prayer = PrayerId.FAJR,
        offsetText = "0",
        durationText = durationMinutes.toString(),
        energy = energy,
        labelAr = labelAr,
        labelEn = labelEn,
    )
    is EnergyAnchor.AfterPrayer -> WindowDraft(
        anchorKind = AnchorKind.AFTER_PRAYER,
        clockText = "08:00",
        prayer = a.id,
        offsetText = a.offsetMinutes.toString(),
        durationText = durationMinutes.toString(),
        energy = energy,
        labelAr = labelAr,
        labelEn = labelEn,
    )
}

@Composable
private fun WindowEditor(
    index: Int,
    draft: WindowDraft,
    onChange: (WindowDraft) -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .background(Color(0xFF0E1B17), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("نافذة ${index + 1}", color = Color(0xFFB7E4D0), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = onRemove) { Text("حذف", color = Color(0xFFFF8A80)) }
        }
        DropdownField(
            label = "المرساة",
            value = draft.anchorKind,
            options = AnchorKind.entries,
            optionLabel = { it.label },
            onSelect = { onChange(draft.copy(anchorKind = it)) },
            modifier = Modifier.fillMaxWidth(),
        )
        when (draft.anchorKind) {
            AnchorKind.CLOCK -> OutlinedTextField(
                value = draft.clockText,
                onValueChange = { onChange(draft.copy(clockText = it)) },
                label = { Text("الوقت (HH:mm)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            AnchorKind.AFTER_PRAYER -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DropdownField(
                        label = "الصلاة",
                        value = draft.prayer,
                        options = PrayerId.five,
                        optionLabel = { it.arabicName },
                        onSelect = { onChange(draft.copy(prayer = it)) },
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = draft.offsetText,
                        onValueChange = { onChange(draft.copy(offsetText = it)) },
                        label = { Text("الإزاحة (دقائق)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft.durationText,
                onValueChange = { onChange(draft.copy(durationText = it)) },
                label = { Text("المدة (دقائق)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            DropdownField(
                label = "الطاقة",
                value = draft.energy,
                options = Energy.entries,
                optionLabel = { it.ar },
                onSelect = { onChange(draft.copy(energy = it)) },
                modifier = Modifier.weight(1f),
            )
        }
        OutlinedTextField(
            value = draft.labelAr,
            onValueChange = { onChange(draft.copy(labelAr = it)) },
            label = { Text("الاسم بالعربية") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = draft.labelEn,
            onValueChange = { onChange(draft.copy(labelEn = it)) },
            label = { Text("Label (English)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
