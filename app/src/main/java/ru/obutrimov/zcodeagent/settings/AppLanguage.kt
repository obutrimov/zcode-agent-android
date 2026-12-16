package ru.obutrimov.zcodeagent.settings

/** Язык текстов приложения: явный выбор либо первый поддержанный язык системы. */
enum class AppLanguage(
    /** Тег языка для ресурсов; у SYSTEM пуст — язык определяется системой. */
    val tag: String,
) {
    SYSTEM(""),
    RU("ru"),
    EN("en");

    /** Имя в хранилище настроек. */
    val storageName: String
        get() = name.lowercase()

    companion object {
        /** Значение по имени из хранилища; пустое и незнакомое имя дают SYSTEM. */
        fun of(storageName: String?): AppLanguage =
            entries.firstOrNull { it.storageName == storageName } ?: SYSTEM
    }
}

/** Язык приложения: явный выбор либо первый язык системы из поддержанных; иначе английский. */
fun appLocaleTag(preference: AppLanguage, systemTags: List<String>): String =
    when (preference) {
        AppLanguage.RU -> "ru"
        AppLanguage.EN -> "en"
        AppLanguage.SYSTEM -> systemTags.firstNotNullOfOrNull { tag ->
            when (tag.substringBefore('-').lowercase()) {
                "ru" -> "ru"
                "en" -> "en"
                else -> null
            }
        } ?: "en"
    }