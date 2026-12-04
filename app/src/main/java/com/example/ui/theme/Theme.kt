package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class BrutalPalette(
  val isDark: Boolean,
  val hardShadow: Color,
  val cardBorder: Color,
  val accentText: Color,
)

val LocalBrutalPalette =
  staticCompositionLocalOf {
    BrutalPalette(
      isDark = true,
      hardShadow = BorderSteel,
      cardBorder = BorderSteel,
      accentText = ElectricYellow,
    )
  }

private val VoltDarkColorScheme =
  darkColorScheme(
    primary = ElectricYellow,
    onPrimary = PureBlack,
    primaryContainer = ElectricYellowDim,
    onPrimaryContainer = PureBlack,
    secondary = SignalGreen,
    onSecondary = PureBlack,
    secondaryContainer = CharcoalSurface,
    onSecondaryContainer = ChalkWhite,
    tertiary = WarmAmber,
    onTertiary = PureBlack,
    background = VoidBlack,
    onBackground = ChalkWhite,
    surface = CarbonSurface,
    onSurface = ChalkWhite,
    surfaceVariant = CharcoalSurface,
    onSurfaceVariant = MutedSteel,
    outline = ElectricYellow,
    outlineVariant = BorderSteel,
    error = HazardRed,
    onError = ChalkWhite,
  )

private val VoltLightColorScheme =
  lightColorScheme(
    primary = ElectricYellow,
    onPrimary = PureBlack,
    primaryContainer = ElectricYellow,
    onPrimaryContainer = PureBlack,
    secondary = SignalGreen,
    onSecondary = PureBlack,
    secondaryContainer = WarmSand,
    onSecondaryContainer = PureBlack,
    tertiary = WarmAmber,
    onTertiary = PureBlack,
    background = ChalkPaper,
    onBackground = PureBlack,
    surface = PureWhite,
    onSurface = PureBlack,
    surfaceVariant = WarmSand,
    onSurfaceVariant = DarkCharcoal,
    outline = PureBlack,
    outlineVariant = PureBlack,
    error = HazardRed,
    onError = PureWhite,
  )

val VoltShapes =
  Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(0.dp),
    medium = RoundedCornerShape(2.dp),
    large = RoundedCornerShape(2.dp),
    extraLarge = RoundedCornerShape(4.dp),
  )

@Composable
fun VoltNodeTheme(
  darkTheme: Boolean = true,
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) VoltDarkColorScheme else VoltLightColorScheme
  val brutalPalette =
    if (darkTheme) {
      BrutalPalette(
        isDark = true,
        hardShadow = Color(0xFF262626),
        cardBorder = Color(0xFF363636),
        accentText = ElectricYellow,
      )
    } else {
      BrutalPalette(
        isDark = false,
        hardShadow = PureBlack,
        cardBorder = PureBlack,
        accentText = PureBlack,
      )
    }

  CompositionLocalProvider(LocalBrutalPalette provides brutalPalette) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = VoltTypography,
      shapes = VoltShapes,
      content = content,
    )
  }
}
