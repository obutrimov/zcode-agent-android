package ru.obutrimov.zcodeagent.web

import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.session.ExitKind
import ru.obutrimov.zcodeagent.session.ExitProbe
import ru.obutrimov.zcodeagent.session.LastExit
import ru.obutrimov.zcodeagent.session.PhoneSettings
import ru.obutrimov.zcodeagent.session.RestartCounter
import ru.obutrimov.zcodeagent.session.SharedPreferencesRestartCountStorage
import ru.obutrimov.zcodeagent.settings.AppSettings
import ru.obutrimov.zcodeagent.settings.appLocaleTag

/** Состояние фона для раздела настроек. */
data class BackgroundStatus(
    val batteryExempt: Boolean = false,
    val lastExit: LastExit? = null,
    val cleanerInstalled: Boolean = false,
    val restartsToday: Int = 0,
)

/** Кнопки раздела «Фоновая работа» в порядке показа. */
enum class BackgroundAction(val label: Int) {
    BATTERY_SETTINGS(R.string.settings_battery_settings),
    APP_DETAILS(R.string.settings_app_details),
    CLEANER_AUTOSTART(R.string.settings_cleaner_autostart),
    CLEANER_LOCK_CLEANUP(R.string.settings_cleaner_lock_cleanup),
    CLEANER_PROTECTED(R.string.settings_cleaner_protected),
    REQUEST_EXEMPTION(R.string.menu_battery_optimization),
}

/**
 * Кнопки, которые раздел показывает при данном состоянии: с очистителем — его экраны, без него — системные.
 * «Отключить экономию батареи» стоит всегда и последней (пункт 7.23): при выданном исключении открывает
 * системный список оптимизации, без него — запрашивает исключение.
 */
fun backgroundActions(status: BackgroundStatus): List<BackgroundAction> = buildList {
    if (status.cleanerInstalled) {
        add(BackgroundAction.CLEANER_AUTOSTART)
        add(BackgroundAction.CLEANER_LOCK_CLEANUP)
        add(BackgroundAction.CLEANER_PROTECTED)
    } else {
        add(BackgroundAction.BATTERY_SETTINGS)
        add(BackgroundAction.APP_DETAILS)
    }
    add(BackgroundAction.REQUEST_EXEMPTION)
}

/** Состояние фона из системы: читается при каждом показе раздела, чтобы быть свежим. */
fun readBackgroundStatus(context: Context): BackgroundStatus = BackgroundStatus(
    batteryExempt = context.getSystemService(PowerManager::class.java)
        ?.isIgnoringBatteryOptimizations(context.packageName) == true,
    lastExit = ExitProbe.latest(context),
    cleanerInstalled = PhoneSettings.cleanerInstalled(context),
    restartsToday = RestartCounter(SharedPreferencesRestartCountStorage(context))
        .today(LocalDate.now().toEpochDay()),
)

/** Раздел «Фоновая работа»: экономия энергии, последнее завершение процесса и кнопки системных экранов. */
@Composable
fun BackgroundSection(
    status: BackgroundStatus,
    settings: AppSettings,
    onOpen: (BackgroundAction) -> Unit,
) {
    val lastExit = status.lastExit
    val actions = backgroundActions(status)
    val exitName = stringResource(exitText(lastExit?.kind))
    val configuration = LocalConfiguration.current
    val tag = appLocaleTag(settings.appLanguage, configuration.locales.toLanguageTags().split(","))
    val time = lastExit?.timestampMs?.let {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.forLanguageTag(tag)).format(Date(it))
    }
    val exitLine = if (lastExit != null && time != null) {
        stringResource(R.string.settings_last_exit_at, exitName, time)
    } else {
        stringResource(R.string.settings_last_exit_label, exitName)
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.settings_background_header),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(
                if (status.batteryExempt) {
                    R.string.settings_battery_exempt_yes
                } else {
                    R.string.settings_battery_exempt_no
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(text = exitLine, style = MaterialTheme.typography.bodyMedium)
        if (lastExit?.kind == ExitKind.CLEANER_KILL) {
            Text(
                text = stringResource(R.string.settings_exit_cleaner_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(R.string.settings_restarts_today, status.restartsToday),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (status.cleanerInstalled) {
            Text(
                text = stringResource(R.string.settings_cleaner_header),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        actions.forEach { action ->
            TextButton(onClick = { onOpen(action) }) {
                Text(stringResource(action.label))
            }
        }
    }
}
