package ru.obutrimov.zcodeagent.web

/** Имена файлов артефактов в кэше. */
object ArtifactFiles {

    private const val FALLBACK = "artifact"
    private const val MAX_NAME_LENGTH = 128

    /**
     * Убирает путь (оба разделителя) и управляющие символы, ограничивает длину; пустое и особое имя заменяет
     * безопасным. Имя приходит от страницы и не должно выйти за каталог артефактов.
     */
    fun cleanName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
        val cleaned = buildString {
            for (char in base) if (!char.isISOControl()) append(char)
        }.trim()
        val limited = cleaned.take(MAX_NAME_LENGTH)
        return if (limited.isBlank() || limited == "." || limited == "..") FALLBACK else limited
    }
}