package com.nightstand.app

import android.os.Bundle
import androidx.pdf.SandboxedPdfLoader
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import coil3.disk.DiskCache
import okio.Path.Companion.toOkioPath
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.nightstand.app.data.MangaPdfCache
import com.nightstand.app.data.PapersStore
import com.nightstand.app.data.RssStore
import com.nightstand.app.data.NativeTtsEngines
import com.nightstand.app.data.ServerConfig
import com.nightstand.app.ui.NightstandApp
import com.nightstand.app.ui.theme.NightstandTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        runCatching { SandboxedPdfLoader.startInitialization(applicationContext) }
        SingletonImageLoader.setSafe { ctx ->
            ImageLoader.Builder(ctx)
                .diskCache {
                    DiskCache.Builder()
                        .directory(ctx.cacheDir.resolve("coil3_disk_cache").toOkioPath())
                        .maxSizeBytes(100L * 1024 * 1024)
                        .build()
                }
                .build()
        }
        Thread { runCatching { MangaPdfCache.purgeStaleCopies(applicationContext) } }.start()
        ServerConfig.init(applicationContext)
        NativeTtsEngines.init(applicationContext)
        RssStore.init(applicationContext)
        PapersStore.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            val darkTheme = when (ServerConfig.themeModeKey) {
                "light" -> false
                "dark" -> true
                else -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            NightstandTheme(darkTheme = darkTheme, dynamicColor = ServerConfig.dynamicColor, einkMode = ServerConfig.ereaderMode) {
                NightstandApp()
            }
        }
    }
}
