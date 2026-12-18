package com.example.ui.theme

import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import android.view.View
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.example.data.local.AppLanguage
import java.util.Locale

fun AppLanguage.resolveLocale(systemLocale: Locale): Locale =
  when (this) {
    AppLanguage.SYSTEM -> systemLocale
    AppLanguage.ENGLISH -> Locale.forLanguageTag("en")
    AppLanguage.PERSIAN -> Locale.forLanguageTag("fa")
  }

fun createLocalizedContext(baseContext: Context, language: AppLanguage): Context {
  val systemLocale =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      baseContext.resources.configuration.locales[0]
    } else {
      @Suppress("DEPRECATION")
      baseContext.resources.configuration.locale
    }
  val targetLocale = language.resolveLocale(systemLocale)
  val config = Configuration(baseContext.resources.configuration)
  config.setLocale(targetLocale)
  config.setLayoutDirection(targetLocale)
  return baseContext.createConfigurationContext(config)
}

fun applySystemAppLocaleIfSupported(context: Context, language: AppLanguage) {
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    runCatching {
      val localeManager = context.getSystemService(LocaleManager::class.java)
      localeManager?.applicationLocales =
        when (language) {
          AppLanguage.SYSTEM -> LocaleList.getEmptyLocaleList()
          AppLanguage.ENGLISH -> LocaleList.forLanguageTags("en")
          AppLanguage.PERSIAN -> LocaleList.forLanguageTags("fa")
        }
    }
  }
}

@Composable
fun ProvideAppLanguage(
  language: AppLanguage,
  content: @Composable (isPersian: Boolean) -> Unit,
) {
  val baseContext = LocalContext.current
  val baseConfig = LocalConfiguration.current
  val systemLocale =
    remember(baseConfig) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        baseConfig.locales[0]
      } else {
        @Suppress("DEPRECATION")
        baseConfig.locale
      }
    }

  val targetLocale = remember(language, systemLocale) { language.resolveLocale(systemLocale) }
  val isPersian = remember(targetLocale) { targetLocale.language.equals("fa", ignoreCase = true) }

  val localizedConfig =
    remember(baseConfig, targetLocale) {
      Configuration(baseConfig).apply {
        setLocale(targetLocale)
        setLayoutDirection(targetLocale)
      }
    }

  val localizedContext =
    remember(baseContext, localizedConfig) {
      val configContext = baseContext.createConfigurationContext(localizedConfig)
      LocalizedContextWrapper(base = baseContext, localized = configContext)
    }

  val layoutDirection =
    remember(localizedConfig) {
      if (localizedConfig.layoutDirection == View.LAYOUT_DIRECTION_RTL) LayoutDirection.Rtl
      else LayoutDirection.Ltr
    }

  val activityResultRegistryOwner = LocalActivityResultRegistryOwner.current
  val onBackPressedDispatcherOwner = LocalOnBackPressedDispatcherOwner.current

  val providers =
    buildList {
      add(LocalContext provides localizedContext)
      add(LocalConfiguration provides localizedConfig)
      add(LocalLayoutDirection provides layoutDirection)
      activityResultRegistryOwner?.let { add(LocalActivityResultRegistryOwner provides it) }
      onBackPressedDispatcherOwner?.let { add(LocalOnBackPressedDispatcherOwner provides it) }
    }

  CompositionLocalProvider(*providers.toTypedArray()) {
    content(isPersian)
  }
}

private class LocalizedContextWrapper(
  base: Context,
  private val localized: Context,
) : ContextWrapper(base) {
  override fun getResources(): Resources = localized.resources
  override fun getAssets(): AssetManager = localized.assets
}
