package com.juber.dukanmanager

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.juber.dukanmanager.ui.DukanManagerApp
import com.juber.dukanmanager.ui.theme.DukanManagerTheme
import com.juber.dukanmanager.ui.theme.ThemeState

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeState.init(this)
        setContent {
            val sunlight by ThemeState.sunlight.collectAsState()
            DukanManagerTheme(sunlightMode = sunlight) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    DukanManagerApp()
                }
            }
        }
    }
}
