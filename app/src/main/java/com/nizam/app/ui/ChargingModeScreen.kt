package com.nizam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nizam.core.charging.ChargingAction

/**
 * Morning "charging mode" screen. Deliberately boring: no feed, no numbers to chase,
 * no tasks. Only the four things the routine is allowed to offer.
 */
@Composable
fun ChargingModeScreen(
    reasonAr: String,
    reasonEn: String,
    holdProgress: Float,
    wakeAnchorLabel: String = "الفجر",
    windowMinutes: Int = 40,
    sunlightTextAr: String? = null,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
) {
    val bg = Color(0xFF0E1B17)
    val accent = Color(0xFFB7E4D0)
    Column(
        modifier = Modifier.fillMaxSize().background(bg).padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("وضع الشحن", color = accent, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "أول $windowMinutes دقيقة بعد $wakeAnchorLabel ليست للعمل ولا للشاشة.\nاشحن الجسم قبل أن تصرف العقل.",
            color = accent,
            fontSize = 18.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))
        WhyInfoLine(label = "قاعدة وضع الشحن الصباحي", explanation = BioWhy.CHARGING)
        Spacer(Modifier.height(18.dp))

        ChargingAction.entries.forEach { action ->
            val labelOverride = if (action == ChargingAction.SUNLIGHT && !sunlightTextAr.isNullOrBlank()) {
                sunlightTextAr
            } else {
                action.ar
            }
            ActionRow(label = labelOverride, optional = action.optional)
            Spacer(Modifier.height(12.dp))
        }

        if (reasonAr.isNotBlank()) {
            Spacer(Modifier.height(16.dp))
            Text(reasonAr, color = Color(0xFFFFD8A8), fontSize = 20.sp, textAlign = TextAlign.Center)
            if (reasonEn.isNotBlank()) Text(reasonEn, color = Color(0x66FFFFFF), fontSize = 12.sp)
        }

        Spacer(Modifier.height(32.dp))

        // Escape hatch: 10 seconds of continuous pressure, never a single tap.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .background(Color(0x14FFFFFF), RoundedCornerShape(16.dp))
                .pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        onHoldStart()
                        tryAwaitRelease()
                        onHoldEnd()
                    })
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (holdProgress > 0f) "أكمل الضغط للخروج (${(10 * (1 - holdProgress)).toInt()} ث)"
                    else "اضغط مطوّلاً ١٠ ثوانٍ للخروج",
                    color = Color(0x99FFFFFF),
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { holdProgress },
                    modifier = Modifier.fillMaxWidth(0.7f),
                    color = accent,
                    trackColor = Color(0x22FFFFFF),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "الخروج مسجّل — لن يُعاتبك التطبيق، لكنك ستراه في مراجعة الأسبوع.",
            color = Color(0x55FFFFFF),
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ActionRow(label: String, optional: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0x12FFFFFF), RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = Color.White, fontSize = 17.sp, modifier = Modifier.weight(1f))
        if (optional) {
            Text("اختياري", color = Color(0x66FFFFFF), fontSize = 12.sp)
        }
    }
}
