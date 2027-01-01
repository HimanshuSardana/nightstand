package com.nightstand.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import com.nightstand.app.data.BooksStore
import com.nightstand.app.data.MangaDownloadStore
import com.nightstand.app.data.MangaStatsStore
import com.nightstand.app.data.MangaStarStore
import com.nightstand.app.data.PapersStore
import com.nightstand.app.data.ReadingStatsStore
import com.nightstand.app.data.RssStore
import com.nightstand.app.data.NativeTtsEngines
import com.nightstand.app.data.ServerConfig
import com.nightstand.app.ui.NightstandApp
import com.nightstand.app.ui.theme.NightstandTheme
import com.nightstand.app.widget.StatsWidgetProvider
import com.nightstand.app.widget.WidgetTarget

class MainActivity : ComponentActivity() {
    private val themeRevision = mutableIntStateOf(0)
    private val widgetTarget = mutableStateOf<WidgetTarget?>(null)
    private var wallpaperReceiver: BroadcastReceiver? = null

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
        ServerConfig.init(applicationContext)
        BooksStore.init(applicationContext)
        ReadingStatsStore.init(applicationContext)
        MangaStatsStore.init(applicationContext)
        MangaDownloadStore.init(applicationContext)
        MangaStarStore.init(applicationContext)
        Thread { runCatching { MangaPdfCache.purgeStaleCopies(applicationContext) } }.start()
        NativeTtsEngines.init(applicationContext)
        RssStore.init(applicationContext)
        PapersStore.init(applicationContext)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            widgetTarget.value = WidgetTarget.fromIntent(intent)
            intent.removeExtra(WidgetTarget.EXTRA_TYPE)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (ServerConfig.dynamicColor) themeRevision.intValue++
            }
        }
        wallpaperReceiver = receiver
        val wallpaperFilter = IntentFilter(Intent.ACTION_WALLPAPER_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, wallpaperFilter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(receiver, wallpaperFilter)
        }
        setContent {
            val darkTheme = when (ServerConfig.themeModeKey) {
                "light" -> false
                "dark" -> true
                else -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            NightstandTheme(
                darkTheme = darkTheme,
                dynamicColor = ServerConfig.dynamicColor,
                einkMode = ServerConfig.ereaderMode,
                refreshKey = themeRevision.intValue,
            ) {
                NightstandApp(
                    widgetTarget = widgetTarget.value,
                    onWidgetTargetHandled = { widgetTarget.value = null },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (ServerConfig.dynamicColor) themeRevision.intValue++
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        WidgetTarget.fromIntent(intent)?.let { widgetTarget.value = it }
        intent.removeExtra(WidgetTarget.EXTRA_TYPE)
    }

    override fun onPause() {
        super.onPause()
        runCatching { StatsWidgetProvider.refreshAll(applicationContext) }
    }

    override fun onDestroy() {
        wallpaperReceiver?.let { runCatching { unregisterReceiver(it) } }
        wallpaperReceiver = null
        super.onDestroy()
    }
}
