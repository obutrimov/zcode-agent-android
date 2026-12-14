package ru.obutrimov.zcodeagent.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundPolicyTest {

    private val sound = "content://media/internal/audio/media/31"

    @Test
    fun blankSettingIsSystemDefault() {
        assertEquals("", SoundPolicy.normalize("   "))
        assertEquals(sound, SoundPolicy.normalize(" $sound "))
    }

    @Test
    fun systemDefaultKeepsBaseChannelId() {
        assertEquals("task_done", SoundPolicy.channelId("task_done", ""))
    }

    @Test
    fun chosenSoundGetsItsOwnChannelId() {
        val id = SoundPolicy.channelId("task_done", sound)
        assertTrue("id не отличается от исходного: $id", id.startsWith("task_done_"))
        assertEquals("тот же звук даёт тот же id", id, SoundPolicy.channelId("task_done", sound))
        assertEquals("пробелы вокруг звука дают тот же id", id, SoundPolicy.channelId("task_done", " $sound "))
        assertNotEquals(
            "другой звук даёт другой id",
            id,
            SoundPolicy.channelId("task_done", "content://media/internal/audio/media/32"),
        )
    }
}
