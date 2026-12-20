package com.nizam.app.rhythm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nizam.app.charging.RtlRoot
import kotlinx.coroutines.delay

/**
 * Full-screen 20-20-20 prompt: look 20 feet away for 20 seconds.
 * It stays for the full 20 seconds on purpose — a dismissible reminder is decoration,
 * a timed one is enforcement.
 */
class BreakPromptActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
        setContent {
            RtlRoot { EyeRuleScreen(title, text, onFinished = { finish() }) }
        }
    }
}

@Composable
private fun EyeRuleScreen(title: String, text: String, onFinished: () -> Unit) {
    var remaining by remember { mutableIntStateOf(20) }
    LaunchedEffect(Unit) {
        while (remaining > 0) {
            delay(1_000)
            remaining--
        }
        onFinished()
    }
    Column(
        modifier = Modifier.fillMaxSize().background(Color(0xFF0E1B17)).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title.ifBlank { "٢٠-٢٠-٢٠" },
            color = Color(0xFFB7E4D0),
            fontSize = 28.sp,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "$remaining",
            color = Color.White,
            fontSize = 96.sp,
        )
        Text(
            text = text.ifBlank { "انظر إلى نقطة بعيدة (٦ أمتار) لمدة ٢٠ ثانية" },
            color = Color(0xFFB7E4D0),
            fontSize = 20.sp,
            textAlign = TextAlign.Center,
        )
    }
}
