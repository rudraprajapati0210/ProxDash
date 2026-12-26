package com.proxdash.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import com.proxdash.data.PaletteChoice
import com.proxdash.data.ThemeChoice

@Composable
internal fun glassButtonColors(): ButtonColors = ButtonDefaults.buttonColors(
    containerColor = MaterialTheme.colorScheme.primaryContainer,
    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
internal fun GlassButton(onClick: () -> Unit, enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit) {
    Button(onClick = onClick, enabled = enabled, colors = glassButtonColors(), content = content)
}

private val light = lightColorScheme(
    primary = Color(0xFF5556A0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE2E1FF),
    onPrimaryContainer = Color(0xFF24235F),
    secondary = Color(0xFF805569),
    secondaryContainer = Color(0xFFFFD9E7),
    background = Color(0xFFFFF8FC),
    onBackground = Color(0xFF29232B),
    surface = Color(0xFFFFF8FC),
    surfaceContainer = Color(0xFFF5EBF4),
    surfaceContainerHigh = Color(0xFFEEE4EE),
    onSurface = Color(0xFF29232B),
    onSurfaceVariant = Color(0xFF5B535E),
)

private val dark = darkColorScheme(
    primary = Color(0xFFC4C3FF),
    onPrimary = Color(0xFF2D2C70),
    primaryContainer = Color(0xFF434387),
    onPrimaryContainer = Color(0xFFE3E1FF),
    secondary = Color(0xFFEAB3CA),
    secondaryContainer = Color(0xFF623A4D),
    background = Color(0xFF17131B),
    onBackground = Color(0xFFECE5EC),
    surface = Color(0xFF17131B),
    surfaceContainer = Color(0xFF29242D),
    surfaceContainerHigh = Color(0xFF342E38),
    onSurface = Color(0xFFECE5EC),
    onSurfaceVariant = Color(0xFFC9C0CB),
)

@Composable
fun ProxDashTheme(choice: ThemeChoice, palette: PaletteChoice = PaletteChoice.VERY_PERI, content: @Composable () -> Unit) {
    val darkMode = when (choice) {
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK, ThemeChoice.AMOLED -> true
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
    }
    val matrix = palette == PaletteChoice.MATRIX
    val context = LocalContext.current
    val dynamic = palette == PaletteChoice.MATERIAL_YOU && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val scheme = if (matrix) darkColorScheme(
        primary = Color(0xFF55F27D), onPrimary = Color(0xFF00270D),
        primaryContainer = Color(0xFF124C27), onPrimaryContainer = Color(0xFFC7FFD2),
        secondary = Color(0xFF8CEFA5), background = Color(0xFF050B07),
        onBackground = Color(0xFFE3F9E7), surface = Color(0xFF09120C),
        surfaceContainer = Color(0xFF102018), surfaceContainerHigh = Color(0xFF173023),
        onSurface = Color(0xFFE3F9E7), onSurfaceVariant = Color(0xFFA6CBAF))
    else if (dynamic) {
        if (darkMode) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else paletteScheme(if (palette == PaletteChoice.MATERIAL_YOU) PaletteChoice.VERY_PERI else palette, darkMode)
    val finalScheme = if (choice == ThemeChoice.AMOLED) scheme.copy(background = Color.Black, surface = Color.Black,
        surfaceContainerLowest = Color.Black) else scheme
    val panelAlpha = if (darkMode || matrix) 0.70f else 0.66f
    val airyScheme = finalScheme.copy(
        primaryContainer = finalScheme.primaryContainer.copy(alpha = 0.78f),
        secondaryContainer = finalScheme.secondaryContainer.copy(alpha = 0.78f),
        surfaceVariant = finalScheme.surfaceVariant.copy(alpha = panelAlpha),
        surfaceContainerLowest = finalScheme.surfaceContainerLowest.copy(alpha = panelAlpha),
        surfaceContainerLow = finalScheme.surfaceContainerLow.copy(alpha = panelAlpha),
        surfaceContainer = finalScheme.surfaceContainer.copy(alpha = panelAlpha),
        surfaceContainerHigh = finalScheme.surfaceContainerHigh.copy(alpha = panelAlpha),
        surfaceContainerHighest = finalScheme.surfaceContainerHighest.copy(alpha = panelAlpha),
    )
    MaterialTheme(colorScheme = airyScheme, content = content)
}

private fun paletteScheme(palette: PaletteChoice, darkMode: Boolean): androidx.compose.material3.ColorScheme {
    if (palette == PaletteChoice.VERY_PERI) return if (darkMode) dark else light
    val primary: Color
    val primaryOn: Color
    val container: Color
    val containerOn: Color
    val surface: Color
    val surfaceHigh: Color
    val secondary: Color
    when (palette) {
        PaletteChoice.ULTRA_VIOLET -> {
            primary = Color(if (darkMode) 0xFFD6C4F4 else 0xFF5F4B8B)
            primaryOn = Color(if (darkMode) 0xFF382651 else 0xFFFFFFFF)
            container = Color(if (darkMode) 0xFF493662 else 0xFFEADDF6)
            containerOn = Color(if (darkMode) 0xFFF0E4FF else 0xFF2B1B45)
            surface = Color(if (darkMode) 0xFF19141E else 0xFFFCF8FF)
            surfaceHigh = Color(if (darkMode) 0xFF302938 else 0xFFF2EAF7)
            secondary = Color(if (darkMode) 0xFFFFB9B1 else 0xFF9F3F4D)
        }
        PaletteChoice.CLASSIC_BLUE -> {
            primary = Color(if (darkMode) 0xFFA6D0F6 else 0xFF0F4C81)
            primaryOn = Color(if (darkMode) 0xFF003455 else 0xFFFFFFFF)
            container = Color(if (darkMode) 0xFF164C70 else 0xFFD3E9FB)
            containerOn = Color(if (darkMode) 0xFFD8EDFF else 0xFF002B4D)
            surface = Color(if (darkMode) 0xFF101923 else 0xFFF7FBFF)
            surfaceHigh = Color(if (darkMode) 0xFF283746 else 0xFFE8F2FB)
            secondary = Color(if (darkMode) 0xFFF5DF4D else 0xFF665700)
        }
        PaletteChoice.VIVA_MAGENTA -> {
            primary = Color(if (darkMode) 0xFFFFB1C3 else 0xFFA51E40)
            primaryOn = Color(if (darkMode) 0xFF620020 else 0xFFFFFFFF)
            container = Color(if (darkMode) 0xFF7D1737 else 0xFFFFD9E0)
            containerOn = Color(if (darkMode) 0xFFFFD9E0 else 0xFF5B001D)
            surface = Color(if (darkMode) 0xFF211419 else 0xFFFFF8F8)
            surfaceHigh = Color(if (darkMode) 0xFF392830 else 0xFFF9E9EB)
            secondary = Color(if (darkMode) 0xFFFFC6A6 else 0xFF865032)
        }
        else -> {
            primary = Color(if (darkMode) 0xFFE6C2B2 else 0xFF765344)
            primaryOn = Color(if (darkMode) 0xFF43281E else 0xFFFFFFFF)
            container = Color(if (darkMode) 0xFF5D3D31 else 0xFFF3DDD2)
            containerOn = Color(if (darkMode) 0xFFF8DED1 else 0xFF3E2319)
            surface = Color(if (darkMode) 0xFF1E1916 else 0xFFFFFAF7)
            surfaceHigh = Color(if (darkMode) 0xFF382E29 else 0xFFF4EDE8)
            secondary = Color(if (darkMode) 0xFFFFB4A6 else 0xFF9A3E36)
        }
    }
    val base = if (darkMode) dark else light
    return base.copy(primary = primary, onPrimary = primaryOn, primaryContainer = container,
        onPrimaryContainer = containerOn, secondary = secondary,
        secondaryContainer = container, onSecondaryContainer = containerOn,
        background = surface, surface = surface, surfaceVariant = surfaceHigh,
        surfaceContainer = surfaceHigh, surfaceContainerHigh = surfaceHigh)
}
