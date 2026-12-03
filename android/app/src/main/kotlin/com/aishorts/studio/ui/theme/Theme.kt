package com.aishorts.studio.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val ObsidianGoldColorScheme = darkColorScheme(
  primary = goldPrimary,
  onPrimary = Color(0xFF1A1400),
  primaryContainer = goldContainer,
  onPrimaryContainer = Color(0xFFFFE58F),
  secondary = blueprintCyanSecondary,
  onSecondary = Color(0xFF00222E),
  secondaryContainer = secondaryContainerObsidian,
  onSecondaryContainer = Color(0xFFC4EEFF),
  tertiary = crimsonTertiary,
  background = obsidianBg,
  onBackground = textOnDark,
  surface = obsidianSurface,
  onSurface = textOnDark,
  surfaceVariant = obsidianSurfaceVariant,
  onSurfaceVariant = subtextOnDark,
)

private val LightColorScheme = lightColorScheme(
  primary = primaryLight,
  primaryContainer = primaryContainerLight,
  secondary = secondaryLight,
  tertiary = tertiaryLight,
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
      darkTheme -> ObsidianGoldColorScheme
      else -> LightColorScheme
    }

  MaterialTheme(
    colorScheme = colorScheme,
    typography = Typography,
    content = content,
  )
}
