package com.sheepclass.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.ui.SheepClassApp
import com.sheepclass.app.ui.theme.SheepClassTheme
import com.sheepclass.app.ui.theme.resolveIsDarkTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as SheepClassApplication).container
        setContent {
            val settings by container.settingsRepository.settingsFlow.collectAsState(initial = AppSettings())
            val isDark = resolveIsDarkTheme(settings.themeMode, isSystemInDarkTheme())

            DisposableEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                )
                onDispose {}
            }

            SheepClassTheme(
                themeMode = settings.themeMode,
                themePalette = settings.themePalette
            ) {
                SheepClassApp(container = container)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as SheepClassApplication).container.isAppInForeground.value = true
    }

    override fun onStop() {
        (application as SheepClassApplication).container.isAppInForeground.value = false
        super.onStop()
    }
}
