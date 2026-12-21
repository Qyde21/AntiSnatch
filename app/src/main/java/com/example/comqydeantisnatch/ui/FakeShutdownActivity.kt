package com.example.comqydeantisnatch.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.comqydeantisnatch.AntiSnatchTheme

class FakeShutdownActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )

        try {
            IntrusionLogger.setIntrusionActive(this, true)
            IntrusionLogger.logEvent(this, "FakeShutdown", "Thief attempted to power off device. Triggered fake shutdown.")
            SnatchCam.captureIntruderPhoto(this, "fake_shutdown")
        } catch (_: Exception) {}

        setContent {
            AntiSnatchTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = "Powering off...",
                            color = Color.DarkGray,
                            fontSize = 16.sp
                        )
                    }
                }
            }
        }
    }
}
