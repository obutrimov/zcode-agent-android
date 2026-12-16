package ru.obutrimov.zcodeagent.notify

import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.obutrimov.zcodeagent.settings.SessionNotice

/** Чистые описания каналов сессии и приоритет: все три вида, без Android-окружения. */
class SessionChannelSpecTest {

    @Test
    fun quietUsesNewDefaultChannelWithoutSoundVibrationAndBadge() {
        val spec = sessionNotificationSpec(SessionNotice.QUIET)

        assertEquals("новый id тихого канала", "session_quiet", spec.channel.id)
        assertEquals(
            "тихое — обычная важность: секция Alerting над событиями",
            NotificationManager.IMPORTANCE_DEFAULT,
            spec.channel.importance,
        )
        assertFalse("без звука", spec.channel.sound)
        assertFalse("без вибрации", spec.channel.vibration)
        assertFalse("без бейджа", spec.channel.badge)
        assertEquals(
            "приоритет строки сессии — PRIORITY_MAX",
            NotificationCompat.PRIORITY_MAX,
            spec.priority,
        )
    }

    @Test
    fun regularKeepsItsChannelAndSound() {
        val spec = sessionNotificationSpec(SessionNotice.REGULAR)

        assertEquals("session_regular", spec.channel.id)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, spec.channel.importance)
        assertTrue("обычное звучит", spec.channel.sound)
        assertFalse("вибрация по умолчанию выключена", spec.channel.vibration)
        assertTrue("бейдж по умолчанию включён", spec.channel.badge)
        assertEquals(
            "приоритет строки сессии — PRIORITY_MAX",
            NotificationCompat.PRIORITY_MAX,
            spec.priority,
        )
    }

    @Test
    fun noneKeepsItsMinChannelWithoutSoundVibrationAndBadge() {
        val spec = sessionNotificationSpec(SessionNotice.NONE)

        assertEquals("session_silent", spec.channel.id)
        assertEquals(NotificationManager.IMPORTANCE_MIN, spec.channel.importance)
        assertFalse("без звука", spec.channel.sound)
        assertFalse("без вибрации", spec.channel.vibration)
        assertFalse("без бейджа", spec.channel.badge)
        assertEquals(
            "приоритет строки сессии — PRIORITY_MAX",
            NotificationCompat.PRIORITY_MAX,
            spec.priority,
        )
    }
}