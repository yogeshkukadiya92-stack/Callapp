package com.callflow.app.ui.theme

import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

// Semantic aliases keep every existing screen in sync with the selected palette.
val Navy: Color @Composable get() = MaterialTheme.colorScheme.onBackground
val Indigo: Color @Composable get() = MaterialTheme.colorScheme.primary
val IndigoSoft: Color @Composable get() = MaterialTheme.colorScheme.primaryContainer
val Emerald: Color @Composable get() = MaterialTheme.colorScheme.tertiary
val WarmBackground: Color @Composable get() = MaterialTheme.colorScheme.background
val Slate: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val Border: Color @Composable get() = MaterialTheme.colorScheme.outline

private val CallFlowDarkColors = darkColorScheme(
    primary = Color(0xFF6366F1), onPrimary = Color.White, primaryContainer = Color(0xFF1E2540), onPrimaryContainer = Color(0xFFA5B4FC),
    secondary = Color(0xFF6366F1), onSecondary = Color.White, secondaryContainer = Color(0xFF1E2540), onSecondaryContainer = Color(0xFFA5B4FC),
    tertiary = Color(0xFF10B981), onTertiary = Color(0xFF022C22), tertiaryContainer = Color(0xFF064E3B), onTertiaryContainer = Color(0xFF6EE7B7),
    background = Color(0xFF0D111A), onBackground = Color(0xFFF8FAFC), surface = Color(0xFF151B26), onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF1E2536), onSurfaceVariant = Color(0xFF94A3B8), outline = Color(0xFF263043), outlineVariant = Color(0xFF232B3C),
    surfaceDim = Color(0xFF0D111A), surfaceBright = Color(0xFF273248),
    surfaceContainerLowest = Color(0xFF0B0E14), surfaceContainerLow = Color(0xFF111622),
    surfaceContainer = Color(0xFF151B26), surfaceContainerHigh = Color(0xFF1E2536), surfaceContainerHighest = Color(0xFF273248),
    error = Color(0xFFFB7185), onError = Color(0xFF4C0519), errorContainer = Color(0xFF881337), onErrorContainer = Color(0xFFFFE4E6),
)

private val CallFlowLightColors = androidx.compose.material3.lightColorScheme(
    primary = Color(0xFF4F46E5), onPrimary = Color.White, primaryContainer = Color(0xFFE8E7FF), onPrimaryContainer = Color(0xFF312E81),
    secondary = Color(0xFF4F46E5), onSecondary = Color.White, secondaryContainer = Color(0xFFE8E7FF), onSecondaryContainer = Color(0xFF312E81),
    tertiary = Color(0xFF047857), onTertiary = Color.White, tertiaryContainer = Color(0xFFD1FAE5), onTertiaryContainer = Color(0xFF064E3B),
    background = Color(0xFFF4F6FA), onBackground = Color(0xFF172033), surface = Color.White, onSurface = Color(0xFF172033),
    surfaceVariant = Color(0xFFEEF1F7), onSurfaceVariant = Color(0xFF526075), outline = Color(0xFF8590A3), outlineVariant = Color(0xFFD8DFE9),
    surfaceDim = Color(0xFFE1E6EF), surfaceBright = Color.White,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF8FAFD),
    surfaceContainer = Color(0xFFF0F3F8), surfaceContainerHigh = Color(0xFFE9EDF5), surfaceContainerHighest = Color(0xFFE1E6F0),
    error = Color(0xFFB4233C), onError = Color.White, errorContainer = Color(0xFFFFE4E8), onErrorContainer = Color(0xFF710E24),
)

internal fun callFlowColorScheme(darkTheme: Boolean) = if (darkTheme) CallFlowDarkColors else CallFlowLightColors

private val CallFlowTypography = Typography(
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 24.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
)
private val CallFlowShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun CallFlowTheme(darkTheme: Boolean? = null, content: @Composable () -> Unit) {
    val mode = rememberThemeMode()
    val dark = darkTheme ?: (mode == com.callflow.app.data.session.ThemeMode.DARK)
    val colors = callFlowColorScheme(dark)
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        androidx.compose.runtime.SideEffect {
            view.context.findActivity()?.let { activity ->
                activity.enableEdgeToEdge(
                    statusBarStyle = if (dark) androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        else androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = if (dark) androidx.activity.SystemBarStyle.dark(colors.background.toArgb())
                        else androidx.activity.SystemBarStyle.light(colors.background.toArgb(), colors.background.toArgb()),
                )
            }
        }
    }
    MaterialTheme(colorScheme = colors, typography = CallFlowTypography, shapes = CallFlowShapes) {
        androidx.compose.material3.Surface(color = colors.background, contentColor = colors.onBackground, content = content)
    }
}

@Composable
fun rememberThemeMode(): com.callflow.app.data.session.ThemeMode {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = androidx.compose.runtime.remember(context.applicationContext) { com.callflow.app.data.session.ThemePreferences(context) }
    var mode by androidx.compose.runtime.remember(store) { androidx.compose.runtime.mutableStateOf(store.currentMode) }
    androidx.compose.runtime.DisposableEffect(store) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> mode = store.currentMode }
        store.preferences.registerOnSharedPreferenceChangeListener(listener)
        mode = store.currentMode
        onDispose { store.preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return mode
}

private tailrec fun android.content.Context.findActivity(): androidx.activity.ComponentActivity? = when (this) {
    is androidx.activity.ComponentActivity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Native date/time pickers must follow the app choice even when Android uses another theme. */
fun themedDialogContext(context: android.content.Context): android.content.Context = android.view.ContextThemeWrapper(
    context,
    if (com.callflow.app.data.session.ThemePreferences(context).currentMode == com.callflow.app.data.session.ThemeMode.LIGHT)
        com.callflow.app.R.style.Theme_CallFlow_Picker_Light else com.callflow.app.R.style.Theme_CallFlow_Picker_Dark,
)
