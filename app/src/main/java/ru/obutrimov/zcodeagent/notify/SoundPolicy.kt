package ru.obutrimov.zcodeagent.notify

/** Звук уведомлений о событиях: настройка — URI системного звука, пустая строка — системный звук по умолчанию. */
object SoundPolicy {

    /** Настройка без обрезающих пробелов: пусто — системный звук по умолчанию. */
    fun normalize(setting: String): String = setting.trim()

    /**
     * Канал события под выбранный звук. Звук созданного канала платформа не меняет, а удалённый канал с тем же id
     * возвращается с прежними настройками, поэтому каждому звуку — свой id.
     */
    fun channelId(base: String, sound: String): String {
        // Звук приводится к тому же виду, что и настройка каналов: иначе канал создался бы под одним значением,
        // а уведомление пошло бы с id другого.
        val value = normalize(sound)
        return if (value.isEmpty()) base else base + "_" + value.hashCode().toUInt().toString(16)
    }
}
