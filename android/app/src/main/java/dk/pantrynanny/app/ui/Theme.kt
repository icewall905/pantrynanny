package dk.pantrynanny.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dk.pantrynanny.app.data.ThemeMode

// Dark: same palette as the web app (web/src/index.css, dark theme): clean neutrals, one fresh green.
private val PantryDark = darkColorScheme(
    primary = Color(0xFF2FD283),
    onPrimary = Color(0xFF00210F),
    primaryContainer = Color(0xFF0F2E1F),
    onPrimaryContainer = Color(0xFF9CF3C4),
    secondary = Color(0xFF86918C),
    onSecondary = Color(0xFF0A0E0C),
    secondaryContainer = Color(0xFF1D2622),
    onSecondaryContainer = Color(0xFFC3CCC7),
    tertiary = Color(0xFF53B1FD),
    onTertiary = Color(0xFF00213D),
    tertiaryContainer = Color(0xFF0B2F4D),
    onTertiaryContainer = Color(0xFFCFE5FF),
    background = Color(0xFF0A0E0C),
    onBackground = Color(0xFFEEF3F0),
    surface = Color(0xFF0A0E0C),
    onSurface = Color(0xFFEEF3F0),
    surfaceVariant = Color(0xFF1D2622),
    onSurfaceVariant = Color(0xFFC3CCC7),
    surfaceContainerLowest = Color(0xFF070A09),
    surfaceContainerLow = Color(0xFF0F1412),
    surfaceContainer = Color(0xFF121815),
    surfaceContainerHigh = Color(0xFF18201C),
    surfaceContainerHighest = Color(0xFF1D2622),
    surfaceDim = Color(0xFF0A0E0C),
    surfaceBright = Color(0xFF262F2B),
    inverseSurface = Color(0xFFEEF3F0),
    inverseOnSurface = Color(0xFF121815),
    inversePrimary = Color(0xFF079455),
    outline = Color(0xFF3A4540),
    outlineVariant = Color(0xFF222B27),
    error = Color(0xFFFF7A6E),
    onError = Color(0xFF2A1210),
    errorContainer = Color(0xFF451915),
    onErrorContainer = Color(0xFFFFDAD6),
)

// Light: M3 tonal set generated around the PN green (primary #006D3F).
private val PantryLight = lightColorScheme(
    primary = Color(0xFF006D3F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF94F7BC),
    onPrimaryContainer = Color(0xFF002110),
    secondary = Color(0xFF4F6354),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD1E8D5),
    onSecondaryContainer = Color(0xFF0C1F13),
    tertiary = Color(0xFF3B6470),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFBEEAF7),
    onTertiaryContainer = Color(0xFF001F27),
    background = Color(0xFFF6FBF4),
    onBackground = Color(0xFF171D19),
    surface = Color(0xFFF6FBF4),
    onSurface = Color(0xFF171D19),
    surfaceVariant = Color(0xFFDCE5DB),
    onSurfaceVariant = Color(0xFF404943),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0F5EE),
    surfaceContainer = Color(0xFFEAEFE9),
    surfaceContainerHigh = Color(0xFFE4EAE3),
    surfaceContainerHighest = Color(0xFFDFE4DD),
    surfaceDim = Color(0xFFD6DBD5),
    surfaceBright = Color(0xFFF6FBF4),
    inverseSurface = Color(0xFF2C322E),
    inverseOnSurface = Color(0xFFEDF2EC),
    inversePrimary = Color(0xFF77DAA1),
    outline = Color(0xFF717972),
    outlineVariant = Color(0xFFC0C9C1),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

/** Semantic colours that Material's scheme has no slot for; one set per light/dark. */
@Immutable
data class PantryColors(
    val add: Color,
    val remove: Color,
    val warn: Color,
    /** "Good deal" green for offers. */
    val deal: Color,
    /** Ends soon / running out. */
    val urgent: Color,
    /** Favourite heart. */
    val favourite: Color,
)

private val DarkTokens = PantryColors(
    add = Color(0xFF12B76A),
    remove = Color(0xFFF04438),
    warn = Color(0xFFFDB022),
    deal = Color(0xFFA3E635),
    urgent = Color(0xFFFBBF24),
    favourite = Color(0xFFE11D48),
)

private val LightTokens = PantryColors(
    add = Color(0xFF067647),
    remove = Color(0xFFD92D20),
    warn = Color(0xFFB54708),
    deal = Color(0xFF3F6900),
    urgent = Color(0xFFB45309),
    favourite = Color(0xFFE11D48),
)

val LocalPantryColors = staticCompositionLocalOf { DarkTokens }

/** Extra colour tokens: `MaterialTheme.pantry.deal` etc. */
val MaterialTheme.pantry: PantryColors
    @Composable @ReadOnlyComposable get() = LocalPantryColors.current

// Kept as names so existing screens compile; they now follow light/dark.
val AddColor: Color @Composable @ReadOnlyComposable get() = LocalPantryColors.current.add
val RemoveColor: Color @Composable @ReadOnlyComposable get() = LocalPantryColors.current.remove
val WarnColor: Color @Composable @ReadOnlyComposable get() = LocalPantryColors.current.warn

@Composable
@ReadOnlyComposable
fun dealColor(): Color = LocalPantryColors.current.deal

@Composable
@ReadOnlyComposable
fun urgentColor(): Color = LocalPantryColors.current.urgent

@Composable
@ReadOnlyComposable
fun favouriteColor(): Color = LocalPantryColors.current.favourite

/** Corner radii shared by the design components (LifeHub look). */
object PantryRadius {
    val pill = 6.dp
    val icon = 12.dp
    val info = 16.dp
    val card = 20.dp
    val sheet = 24.dp
    val field = 28.dp
}

private val PantryShapes = Shapes(
    extraSmall = RoundedCornerShape(PantryRadius.pill),
    small = RoundedCornerShape(PantryRadius.icon),
    medium = RoundedCornerShape(PantryRadius.info),
    large = RoundedCornerShape(PantryRadius.card),
    extraLarge = RoundedCornerShape(PantryRadius.field),
)

private val base = Typography()
private val PantryType = Typography(
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
)

/** Whether [mode] resolves to dark right now. */
@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.System -> isSystemInDarkTheme()
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}

/**
 * Light, dark or system, with Material You (wallpaper colours) on Android 12+ when [dynamicColor].
 * The PN green schemes are the fallback. Semantic extras live in [LocalPantryColors].
 */
@Composable
fun PantryTheme(
    themeMode: ThemeMode = ThemeMode.System,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = isDark(themeMode)
    val context = LocalContext.current
    val scheme: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> PantryDark
        else -> PantryLight
    }
    CompositionLocalProvider(LocalPantryColors provides if (dark) DarkTokens else LightTokens) {
        MaterialTheme(colorScheme = scheme, shapes = PantryShapes, typography = PantryType, content = content)
    }
}
