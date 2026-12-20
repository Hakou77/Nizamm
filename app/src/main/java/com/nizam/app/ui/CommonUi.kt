package com.nizam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nizam.core.rhythm.EarlyExitReason

/**
 * Expandable "لماذا؟" line explaining a biological rule calmly without lecturing.
 */
@Composable
fun WhyInfoLine(
    label: String,
    explanation: String,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF0E1B17), RoundedCornerShape(10.dp))
            .clickable { expanded = !expanded }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = Color(0xFFB7E4D0), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(
                if (expanded) "إخفاء ▲" else "لماذا؟ ▼",
                color = Color(0xFF64D2A0),
                fontSize = 11.sp,
            )
        }
        if (expanded) {
            Text(explanation, color = Color(0xCCFFFFFF), fontSize = 11.sp, lineHeight = 16.sp)
        }
    }
}

/**
 * Optional reason chips shown when ending a block/focus session early.
 * Leaving for prayer is never treated as a violation.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EarlyExitReasonPicker(
    selected: EarlyExitReason?,
    onSelect: (EarlyExitReason?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "سبب الخروج (اختياري — الخروج للصلاة ليس مخالفة)",
            color = Color(0xFFB7E4D0),
            fontSize = 12.sp,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            EarlyExitReason.entries.forEach { reason ->
                FilterChip(
                    selected = selected == reason,
                    onClick = { onSelect(if (selected == reason) null else reason) },
                    label = { Text(reason.labelAr, fontSize = 12.sp) },
                )
            }
        }
    }
}

/** Shared concise biological rationales shown behind expandable "لماذا؟" lines. */
object BioWhy {
    const val POMODORO = "اقتراح راحة 5 دقائق كل 25 دقيقة تركيز يعين الانتباه إن أردت؛ إن كنت في سياق التركيز فأكمل — القرار لك ولا يُحتسب عليك شيء."
    const val ULTRADIAN_CAP = "الإيقاع فوق اليومي (90–120 دقيقة) يحدّ ذروة اليقظة الطبيعية؛ إكمال العمل بعده يرفع الأخطاء ويهدر الطاقة."
    const val EYE_20_20_20 = "النظر إلى مسافة 20 قدماً لمدة 20 ثانية يرخي العضلة الهدبية للعين ويقلّل إجهاد التركيز القريب على الشاشة."
    const val POSTURE = "تعديل الجلسة كل 20 دقيقة يمنع شدّ الرقبة والكتفين وتراجع التنفّس الذي يزيد الشعور بالإرهاق."
    const val COFFEE = "شرب القهوة بعد بداية الكتلة الأولى (وليس فور الاستيقاظ ولا بعد الحدّ اليدوي) يحترم ارتفاع الكورتيزول الصباحي ويحمي النوم."
    const val RECOVERY_15 = "راحة 15 دقيقة بعد انتهاء الكتلة العميقة تفرّغ العبء المعرفي قبل فتح كتلة عميقة جديدة؛ والعمل السطحي يبقى مسموحاً."
    const val CHARGING = "إبعاد الشاشات في أول النافذة الصباحية مع ضوء النهار والحركة يضبط الساعة البيولوجية ويمنع استهلاك الانتباه قبل بداية اليوم."
}
