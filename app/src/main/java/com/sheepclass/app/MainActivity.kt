package com.sheepclass.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.sheepclass.app.ui.SheepClassApp
import com.sheepclass.app.ui.theme.SheepClassTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as SheepClassApplication).container
        setContent {
            SheepClassTheme {
                SheepClassApp(container = container)
            }
        }
    }
}
