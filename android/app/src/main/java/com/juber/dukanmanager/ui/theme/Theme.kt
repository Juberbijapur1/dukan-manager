package com.juber.dukanmanager.ui.theme

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * DukanManager ke rang — UI_SPEC.md section 1 ki exact palette.
 * Dark navy + neon green; dhoop me padhne layak high contrast (WCAG AAA lakshya).
 * Sunlight mode: halki theme (Settings se toggle) — bahar kaam karne walon ke liye.
 */
val NavyBackground = Color(0xFF0B1426)   // Navy Deep
val PanelSurface = Color(0xFF14213D)     // Navy Card
val SurfaceRaised = Color(0xFF1C2E50)    // Navy Lift — inputs, bottom bar
val PanelBorder = Color(0xFF2A3F66)      // Navy Line
val NeonGreen = Color(0xFF39FF88)        // Accent Primary
val GreenDeep = Color(0xFF22C46A)        // Accent Pressed
val InkOnGreen = Color(0xFF06100A)       // Green button par text
val TextPrimary = Color(0xFFF5F8FF)      // Ivory White
val TextMuted = Color(0xFFB8C7E0)        // Mist (min 7:1 on Surface)
val TextDisabled = Color(0xFF6B7FA3)     // Slate — sirf disabled ke liye
val WarnAmber = Color(0xFFFFB020)        // Low stock / chetaavni
val DangerRed = Color(0xFFFF4D5E)        // Signal Red
val InfoCyan = Color(0xFF4DD8FF)         // GST chips + AI (Shop Sahayak) accent
val InfoBlue = InfoCyan                  // purana naam — kuch screens istemal karti hain

// Sunlight mode ke rang (UI_SPEC: bg #F4F7FC, surface white, text navy, accent #00A852)
val SunBackground = Color(0xFFF4F7FC)
val SunSurface = Color(0xFFFFFFFF)
val SunText = Color(0xFF0B1426)
val SunAccent = Color(0xFF00A852)

/**
 * UI_SPEC section 2 ki typography scale — kuch bhi 14sp se neeche nahi.
 * amount-hero (40sp) = displayLarge, amount-large (28sp) = headlineMedium,
 * heading-1 (24sp) = headlineSmall, heading-2 (20sp) = titleLarge,
 * amount-row (20sp) = titleMedium, body-lg (18sp) = bodyLarge,
 * body (16sp) = bodyMedium, label (14sp) = labelLarge.
 */
private fun dukanTypography(accent: Color): Typography {
    val base = Typography()
    return Typography(
        displayLarge = TextStyle(
            fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
            fontSize = 40.sp, lineHeight = 46.sp,
        ),
        headlineMedium = base.headlineMedium.copy(
            fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp,
        ),
        headlineSmall = base.headlineSmall.copy(
            fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp,
        ),
        titleLarge = base.titleLarge.copy(
            fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp,
        ),
        titleMedium = base.titleMedium.copy(
            fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp,
        ),
        bodyLarge = base.bodyLarge.copy(
            fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 18.sp, lineHeight = 26.sp,
        ),
        bodyMedium = base.bodyMedium.copy(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 22.sp),
        bodySmall = base.bodySmall.copy(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 18.sp),
        labelLarge = base.labelLarge.copy(
            fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp,
        ),
    )
}

private val DukanColors = darkColorScheme(
    primary = NeonGreen,
    onPrimary = InkOnGreen,
    primaryContainer = GreenDeep,
    secondary = InfoCyan,
    background = NavyBackground,
    onBackground = TextPrimary,
    surface = PanelSurface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceRaised,
    onSurfaceVariant = TextMuted,
    outline = PanelBorder,
    error = DangerRed,
    onError = Color.White,
)

private val SunlightColors = lightColorScheme(
    primary = SunAccent,
    onPrimary = Color.White,
    secondary = InfoCyan,
    background = SunBackground,
    onBackground = SunText,
    surface = SunSurface,
    onSurface = SunText,
    surfaceVariant = Color(0xFFE8EEF7),
    onSurfaceVariant = Color(0xFF3D4E6B),
    outline = Color(0xFFC3D2E8),
    error = DangerRed,
    onError = Color.White,
)

/**
 * Sunlight mode ki sthiti — Settings se toggle hoti hai, SharedPreferences me rehti hai.
 * MainActivity ise collect karke theme badalta hai.
 */
object ThemeState {
    private const val PREFS = "dukan_settings"
    private const val KEY_SUNLIGHT = "sunlight_mode"

    val sunlight = MutableStateFlow(false)

    fun init(context: Context) {
        sunlight.value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_SUNLIGHT, false)
    }

    fun setSunlight(context: Context, value: Boolean) {
        sunlight.value = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SUNLIGHT, value).apply()
    }
}

@Composable
fun DukanManagerTheme(
    sunlightMode: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (sunlightMode) SunlightColors else DukanColors,
        typography = dukanTypography(if (sunlightMode) SunAccent else NeonGreen),
        content = content,
    )
}
