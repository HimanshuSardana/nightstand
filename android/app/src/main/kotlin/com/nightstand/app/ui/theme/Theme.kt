package com.nightstand.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.nightstand.app.R
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NightstandTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    einkMode: Boolean = false,
    refreshKey: Int = 0,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        einkMode && darkTheme -> einkDarkScheme()
        einkMode -> einkLightScheme()
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            remember(darkTheme, refreshKey) {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
        }
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        shapes = if (einkMode) ZeroShapes else NightstandShapes,
        typography = NightstandTypography,
        content = content,
    )
}

private val DmSans = FontFamily(
    Font(R.font.dm_sans_regular, FontWeight.Normal),
    Font(R.font.dm_sans_medium, FontWeight.Medium),
    Font(R.font.dm_sans_bold, FontWeight.Bold),
)

private val NightstandTypography: Typography = Typography().run {
    Typography(
        displayLarge = displayLarge.copy(fontFamily = DmSans),
        displayMedium = displayMedium.copy(fontFamily = DmSans),
        displaySmall = displaySmall.copy(fontFamily = DmSans),
        headlineLarge = headlineLarge.copy(fontFamily = DmSans, fontWeight = FontWeight.SemiBold),
        headlineMedium = headlineMedium.copy(fontFamily = DmSans, fontWeight = FontWeight.SemiBold),
        headlineSmall = headlineSmall.copy(fontFamily = DmSans, fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(fontFamily = DmSans, fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontFamily = DmSans),
        titleSmall = titleSmall.copy(fontFamily = DmSans),
        bodyLarge = bodyLarge.copy(fontFamily = DmSans),
        bodyMedium = bodyMedium.copy(fontFamily = DmSans),
        bodySmall = bodySmall.copy(fontFamily = DmSans),
        labelLarge = labelLarge.copy(fontFamily = DmSans),
        labelMedium = labelMedium.copy(fontFamily = DmSans),
        labelSmall = labelSmall.copy(fontFamily = DmSans),
    )
}


// Material 3 Expressive shape scale: rounder than the default (4/8/12/16/28).
private val NightstandShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private fun einkLightScheme() = lightColorScheme().copy(
    primary = androidx.compose.ui.graphics.Color.Black,
    onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = androidx.compose.ui.graphics.Color.Black,
    onPrimaryContainer = androidx.compose.ui.graphics.Color.White,
    secondary = androidx.compose.ui.graphics.Color(0xFF333333),
    onSecondary = androidx.compose.ui.graphics.Color.White,
    secondaryContainer = androidx.compose.ui.graphics.Color(0xFFD9D9D9),
    onSecondaryContainer = androidx.compose.ui.graphics.Color.Black,
    tertiary = androidx.compose.ui.graphics.Color(0xFF555555),
    onTertiary = androidx.compose.ui.graphics.Color.White,
    tertiaryContainer = androidx.compose.ui.graphics.Color(0xFFE0E0E0),
    onTertiaryContainer = androidx.compose.ui.graphics.Color.Black,
    background = androidx.compose.ui.graphics.Color.White,
    onBackground = androidx.compose.ui.graphics.Color.Black,
    surface = androidx.compose.ui.graphics.Color.White,
    onSurface = androidx.compose.ui.graphics.Color.Black,
    surfaceVariant = androidx.compose.ui.graphics.Color(0xFFE8E8E8),
    onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFF444444),
    surfaceTint = androidx.compose.ui.graphics.Color.White,
    surfaceContainerLowest = androidx.compose.ui.graphics.Color.White,
    surfaceContainerLow = androidx.compose.ui.graphics.Color(0xFFF2F2F2),
    surfaceContainer = androidx.compose.ui.graphics.Color(0xFFEDEDED),
    surfaceContainerHigh = androidx.compose.ui.graphics.Color(0xFFE8E8E8),
    surfaceContainerHighest = androidx.compose.ui.graphics.Color(0xFFD9D9D9),
    outline = androidx.compose.ui.graphics.Color(0xFF777777),
    outlineVariant = androidx.compose.ui.graphics.Color(0xFFAAAAAA),
)

private fun einkDarkScheme() = darkColorScheme().copy(
    primary = androidx.compose.ui.graphics.Color.White,
    onPrimary = androidx.compose.ui.graphics.Color.Black,
    primaryContainer = androidx.compose.ui.graphics.Color.White,
    onPrimaryContainer = androidx.compose.ui.graphics.Color.Black,
    secondary = androidx.compose.ui.graphics.Color(0xFFCCCCCC),
    onSecondary = androidx.compose.ui.graphics.Color.Black,
    secondaryContainer = androidx.compose.ui.graphics.Color(0xFF2E2E2E),
    onSecondaryContainer = androidx.compose.ui.graphics.Color.White,
    tertiary = androidx.compose.ui.graphics.Color(0xFFAAAAAA),
    onTertiary = androidx.compose.ui.graphics.Color.Black,
    tertiaryContainer = androidx.compose.ui.graphics.Color(0xFF262626),
    onTertiaryContainer = androidx.compose.ui.graphics.Color.White,
    background = androidx.compose.ui.graphics.Color.Black,
    onBackground = androidx.compose.ui.graphics.Color.White,
    surface = androidx.compose.ui.graphics.Color.Black,
    onSurface = androidx.compose.ui.graphics.Color.White,
    surfaceVariant = androidx.compose.ui.graphics.Color(0xFF1A1A1A),
    onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFFBBBBBB),
    surfaceTint = androidx.compose.ui.graphics.Color.Black,
    surfaceContainerLowest = androidx.compose.ui.graphics.Color.Black,
    surfaceContainerLow = androidx.compose.ui.graphics.Color(0xFF111111),
    surfaceContainer = androidx.compose.ui.graphics.Color(0xFF1A1A1A),
    surfaceContainerHigh = androidx.compose.ui.graphics.Color(0xFF212121),
    surfaceContainerHighest = androidx.compose.ui.graphics.Color(0xFF2E2E2E),
    outline = androidx.compose.ui.graphics.Color(0xFF888888),
    outlineVariant = androidx.compose.ui.graphics.Color(0xFF555555),
)

private val ZeroShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(0.dp),
    medium = RoundedCornerShape(0.dp),
    large = RoundedCornerShape(0.dp),
    extraLarge = RoundedCornerShape(0.dp),
)
