package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.model.SapnaThemeStyle

private val TwilightDarkColorScheme = darkColorScheme(
    primary = LotusCoralPrimary,
    onPrimary = Color(0xFF34120B),
    primaryContainer = LotusCoralContainer,
    onPrimaryContainer = OnLotusCoralContainer,
    secondary = MistSageSecondary,
    onSecondary = Color(0xFF122918),
    secondaryContainer = MistSageContainer,
    onSecondaryContainer = OnMistSageContainer,
    tertiary = AmberGoldTertiary,
    onTertiary = Color(0xFF3E2600),
    tertiaryContainer = AmberGoldContainer,
    onTertiaryContainer = OnAmberGoldContainer,
    background = VelvetBackground,
    onBackground = SoftCreamInk,
    surface = VelvetSurface,
    onSurface = SoftCreamInk,
    surfaceVariant = VelvetSurfaceContainer,
    onSurfaceVariant = SoftCreamMuted,
    surfaceContainerLowest = Color(0xFF060506),
    surfaceContainerLow = VelvetSurface,
    surfaceContainer = VelvetSurfaceContainer,
    surfaceContainerHigh = VelvetSurfaceContainerHigh,
    surfaceContainerHighest = Color(0xFF302734),
    outline = VelvetOutline,
    outlineVariant = VelvetOutlineSubtle,
    error = VelvetError,
)

private val MidnightSageColorScheme = darkColorScheme(
    primary = MintPrimary,
    onPrimary = Color(0xFF0E2C19),
    primaryContainer = MintContainer,
    onPrimaryContainer = OnMintContainer,
    secondary = WarmCoralSecondary,
    onSecondary = Color(0xFF3B150C),
    secondaryContainer = WarmCoralContainer,
    onSecondaryContainer = OnWarmCoralContainer,
    tertiary = AmberGoldTertiary,
    onTertiary = Color(0xFF3E2600),
    tertiaryContainer = AmberGoldContainer,
    onTertiaryContainer = OnAmberGoldContainer,
    background = SageDarkBackground,
    onBackground = SageDarkInk,
    surface = SageDarkSurface,
    onSurface = SageDarkInk,
    surfaceVariant = SageDarkSurfaceContainer,
    onSurfaceVariant = SageDarkMuted,
    surfaceContainerLowest = Color(0xFF050B08),
    surfaceContainerLow = SageDarkSurface,
    surfaceContainer = SageDarkSurfaceContainer,
    surfaceContainerHigh = SageDarkSurfaceContainerHigh,
    surfaceContainerHighest = Color(0xFF2B4138),
    outline = SageDarkOutline,
    outlineVariant = Color(0xFF263830),
    error = VelvetError,
)

private val IvoryDawnColorScheme = lightColorScheme(
    primary = TerracottaPrimary,
    onPrimary = Color.White,
    primaryContainer = TerracottaContainer,
    onPrimaryContainer = OnTerracottaContainer,
    secondary = SageSecondary,
    onSecondary = Color.White,
    secondaryContainer = SageContainer,
    onSecondaryContainer = OnSageContainer,
    tertiary = SaffronTertiary,
    onTertiary = Color.White,
    tertiaryContainer = SaffronContainer,
    onTertiaryContainer = OnSaffronContainer,
    background = IvoryBackground,
    onBackground = WarmInk,
    surface = IvorySurface,
    onSurface = WarmInk,
    surfaceVariant = IvorySurfaceContainer,
    onSurfaceVariant = WarmInkMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = IvorySurface,
    surfaceContainer = IvorySurfaceContainer,
    surfaceContainerHigh = IvorySurfaceContainerHigh,
    surfaceContainerHighest = Color(0xFFD9CBB8),
    outline = WarmOutline,
    outlineVariant = Color(0xFFE2D6CA),
    error = LightError,
)

val SapnaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

@Composable
fun SapnaTheme(
    themeStyle: SapnaThemeStyle = SapnaThemeStyle.TWILIGHT_DARK,
    content: @Composable () -> Unit,
) {
    val isLight = themeStyle == SapnaThemeStyle.IVORY_DAWN
    val colorScheme = when (themeStyle) {
        SapnaThemeStyle.TWILIGHT_DARK -> TwilightDarkColorScheme
        SapnaThemeStyle.MIDNIGHT_SAGE -> MidnightSageColorScheme
        SapnaThemeStyle.IVORY_DAWN -> IvoryDawnColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = isLight
            controller.isAppearanceLightNavigationBars = isLight
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SapnaTypography,
        shapes = SapnaShapes,
        content = content,
    )
}
