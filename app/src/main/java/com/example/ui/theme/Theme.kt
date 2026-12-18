package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Immutable
data class TagSyncSemanticColors(
  val synced: Color,
  val incomplete: Color,
  val unscanned: Color,
  val noMatch: Color,
)

val LocalTagSyncColors =
  staticCompositionLocalOf {
    TagSyncSemanticColors(
      synced = SyncedEmerald,
      incomplete = AmberAccent,
      unscanned = SkyInfo,
      noMatch = CoralAlert,
    )
  }

private val DarkColorScheme =
  darkColorScheme(
    primary = TealGlow,
    onPrimary = Color(0xFF042F2E),
    primaryContainer = TealContainerDark,
    onPrimaryContainer = Color(0xFF99F6E4),
    secondary = AmberAccent,
    onSecondary = Color(0xFF2E1A00),
    secondaryContainer = AmberContainerDark,
    onSecondaryContainer = Color(0xFFFDE68A),
    tertiary = IndigoElectric,
    onTertiary = Color(0xFF131642),
    tertiaryContainer = IndigoContainerDark,
    onTertiaryContainer = Color(0xFFE0E7FF),
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = MidnightSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = MidnightSurfaceContainer,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = MidnightSurface,
    surfaceContainer = MidnightSurfaceContainer,
    surfaceContainerHigh = MidnightSurfaceHigh,
    surfaceContainerHighest = Color(0xFF283252),
    outline = SlateBorderDark,
    outlineVariant = Color(0xFF1E2640),
    error = CoralAlert,
    onError = Color(0xFF3F0914),
  )

private val LightColorScheme =
  lightColorScheme(
    primary = TealDeep,
    onPrimary = Color.White,
    primaryContainer = TealContainerLight,
    onPrimaryContainer = Color(0xFF042F2E),
    secondary = AmberDeep,
    onSecondary = Color.White,
    secondaryContainer = AmberContainerLight,
    onSecondaryContainer = Color(0xFF451A03),
    tertiary = IndigoDeep,
    onTertiary = Color.White,
    tertiaryContainer = IndigoContainerLight,
    onTertiaryContainer = Color(0xFF1E1B4B),
    background = PaperBg,
    onBackground = TextPrimaryLight,
    surface = WhiteSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = SoftSlateContainer,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = WhiteSurface,
    surfaceContainerLow = PaperBg,
    surfaceContainer = SoftSlateContainer,
    surfaceContainerHigh = SoftSlateHigh,
    surfaceContainerHighest = Color(0xFFD8E0F0),
    outline = SlateBorderLight,
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFE11D48),
    onError = Color.White,
  )

val TagSyncShapes =
  Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
  )

@Composable
fun TagSyncTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  dynamicColor: Boolean = false,
  isPersian: Boolean = false,
  content: @Composable () -> Unit,
) {
  val colorScheme =
    when {
      dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
        val context = LocalContext.current
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
      }
      darkTheme -> DarkColorScheme
      else -> LightColorScheme
    }

  val semanticColors =
    if (darkTheme) {
      TagSyncSemanticColors(
        synced = SyncedEmerald,
        incomplete = AmberAccent,
        unscanned = SkyInfo,
        noMatch = CoralAlert,
      )
    } else {
      TagSyncSemanticColors(
        synced = Color(0xFF059669),
        incomplete = Color(0xFFD97706),
        unscanned = Color(0xFF0284C7),
        noMatch = Color(0xFFE11D48),
      )
    }

  CompositionLocalProvider(LocalTagSyncColors provides semanticColors) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = buildTagSyncTypography(isPersian = isPersian),
      shapes = TagSyncShapes,
      content = content,
    )
  }
}
