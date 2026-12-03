package com.aishorts.studio.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

private val ObsidianColorScheme = darkColorScheme(
  primary = GoldPrimary,
  onPrimary = Color(0xFF181200),
  primaryContainer = GoldContainer,
  onPrimaryContainer = Color(0xFFFFE7A3),
  secondary = CyanSecondary,
  onSecondary = Color(0xFF00202B),
  secondaryContainer = CyanContainer,
  onSecondaryContainer = Color(0xFFC5F1FF),
  tertiary = CrimsonTertiary,
  background = ObsidianBg,
  onBackground = TextPrimary,
  surface = ObsidianSurface,
  onSurface = TextPrimary,
  surfaceVariant = ObsidianSurfaceHigh,
  onSurfaceVariant = TextSecondary,
  surfaceContainerLow = ObsidianSurface,
  surfaceContainer = ObsidianSurfaceHigh,
  surfaceContainerHigh = ObsidianSurfaceHighest,
  outline = ObsidianBorder,
  outlineVariant = ObsidianBorder,
)

private val LightColorScheme = lightColorScheme(
  primary = LightPrimary,
  primaryContainer = LightContainer,
  secondary = LightSecondary,
  tertiary = LightTertiary,
)

val StudioShapes = Shapes(
  small = RoundedCornerShape(10.dp),
  medium = RoundedCornerShape(16.dp),
  large = RoundedCornerShape(22.dp),
  extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun AIShortsStudioTheme(
  darkTheme: Boolean = true,
  dynamicColor: Boolean = false,
  content: @Composable () -> Unit,
) {
  val colorScheme =
    when {
      dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
        val context = LocalContext.current
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
      }
      darkTheme -> ObsidianColorScheme
      else -> LightColorScheme
    }

  MaterialTheme(
    colorScheme = colorScheme,
    typography = Typography,
    shapes = StudioShapes,
    content = content,
  )
}
