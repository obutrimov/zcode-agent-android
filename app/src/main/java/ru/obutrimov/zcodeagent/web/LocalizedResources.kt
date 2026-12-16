package ru.obutrimov.zcodeagent.web

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import ru.obutrimov.zcodeagent.settings.AppLanguage
import ru.obutrimov.zcodeagent.settings.SessionSettings
import ru.obutrimov.zcodeagent.settings.appLocaleTag

/**
 * Ресурсы на языке приложения; пересобираются при смене настройки или конфигурации системы.
 * Локаль процесса не меняется: страница чата остаётся на языке системы.
 */
@Composable
fun localizedResources(base: Context, preference: AppLanguage): Resources {
    val configuration = LocalConfiguration.current
    val tag = appLocaleTag(preference, configuration.locales.toLanguageTags().split(","))
    return remember(configuration, tag) {
        base.createConfigurationContext(configuration.withLocale(tag)).resources
    }
}

/**
 * Контекст с ресурсами языка приложения для уведомлений и других не-Compose текстов.
 * Настройка берётся из [SessionSettings]; до чтения хранилища — язык системы.
 */
fun localizedContext(base: Context): Context =
    localizedContext(base, SessionSettings.current?.appLanguage ?: AppLanguage.SYSTEM)

/** Контекст с ресурсами явного языка приложения. */
fun localizedContext(base: Context, preference: AppLanguage): Context {
    val configuration = base.resources.configuration
    val tag = appLocaleTag(preference, configuration.locales.toLanguageTags().split(","))
    return base.createConfigurationContext(configuration.withLocale(tag))
}

private fun Configuration.withLocale(tag: String): Configuration =
    Configuration(this).apply { setLocales(LocaleList.forLanguageTags(tag)) }