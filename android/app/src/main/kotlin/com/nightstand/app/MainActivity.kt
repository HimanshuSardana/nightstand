package com.nightstand.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.nightstand.app.data.ServerConfig
import com.nightstand.app.ui.NightstandApp
import com.nightstand.app.ui.theme.NightstandTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ServerConfig.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            NightstandTheme(dynamicColor = ServerConfig.dynamicColor) {
                NightstandApp()
            }
        }
    }
}
