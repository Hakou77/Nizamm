package com.nizam.app.share

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.nizam.app.ui.MainActivity

/**
 * Plain-text share target: opens the Import/Export screen pre-filled with the
 * shared text so the user reviews it explicitly before saving into the inbox.
 * No automatic splitting, energy guessing, or scheduling.
 */
class ShareIntakeActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        if (intent?.action != Intent.ACTION_SEND || text.isBlank()) {
            finish()
            return
        }
        val forward = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_SHARED_TEXT, text)
        }
        startActivity(forward)
        finish()
    }
}
