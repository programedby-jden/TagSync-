package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

val SpaceGroteskFontFamily = FontFamily(Font(R.font.space_grotesk, FontWeight.Normal))
val PlusJakartaSansFontFamily = FontFamily(Font(R.font.plus_jakarta_sans, FontWeight.Normal))
val JetBrainsMonoFontFamily = FontFamily(Font(R.font.jetbrains_mono, FontWeight.Normal))
val VazirmatnFontFamily = FontFamily(Font(R.font.vazirmatn, FontWeight.Normal))

fun buildTagSyncTypography(isPersian: Boolean): Typography {
  val displayFamily = if (isPersian) VazirmatnFontFamily else SpaceGroteskFontFamily
  val bodyFamily = if (isPersian) VazirmatnFontFamily else PlusJakartaSansFontFamily
  val labelFamily = if (isPersian) VazirmatnFontFamily else JetBrainsMonoFontFamily

  return Typography(
    displaySmall =
      TextStyle(
        fontFamily = displayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = if (isPersian) 44.sp else 38.sp,
        letterSpacing = if (isPersian) 0.sp else (-0.5).sp,
      ),
    headlineMedium =
      TextStyle(
        fontFamily = displayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = if (isPersian) 34.sp else 30.sp,
        letterSpacing = if (isPersian) 0.sp else (-0.25).sp,
      ),
    headlineSmall =
      TextStyle(
        fontFamily = displayFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = if (isPersian) 30.sp else 26.sp,
      ),
    titleLarge =
      TextStyle(
        fontFamily = displayFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = if (isPersian) 28.sp else 24.sp,
      ),
    titleMedium =
      TextStyle(
        fontFamily = bodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = if (isPersian) 24.sp else 22.sp,
      ),
    titleSmall =
      TextStyle(
        fontFamily = bodyFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = if (isPersian) 22.sp else 20.sp,
      ),
    bodyLarge =
      TextStyle(
        fontFamily = bodyFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = if (isPersian) 24.sp else 22.sp,
      ),
    bodyMedium =
      TextStyle(
        fontFamily = bodyFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = if (isPersian) 20.sp else 18.sp,
      ),
    bodySmall =
      TextStyle(
        fontFamily = bodyFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = if (isPersian) 18.sp else 16.sp,
      ),
    labelLarge =
      TextStyle(
        fontFamily = bodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
      ),
    labelMedium =
      TextStyle(
        fontFamily = labelFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = if (isPersian) 16.sp else 14.sp,
        letterSpacing = if (isPersian) 0.sp else 0.4.sp,
      ),
    labelSmall =
      TextStyle(
        fontFamily = labelFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = if (isPersian) 15.sp else 12.sp,
        letterSpacing = if (isPersian) 0.sp else 0.5.sp,
      ),
  )
}

val TagSyncTypography = buildTagSyncTypography(isPersian = false)
