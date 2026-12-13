package io.github.offlineglass.config

/** Module UI choice and the source of truth for supported target navigation labels. */
enum class ManagerLanguage(val value: String, val menuLabel: String) {
    CHINESE("zh", "中文 / Chinese"),
    ENGLISH("en", "English / 英文"),
    PORTUGUESE("pt-BR", "Português"),
    RUSSIAN("ru", "Русский"),
    GERMAN("de", "Deutsch"),
    FRENCH("fr", "Français");
    companion object {
        fun fromValue(value: String?) = entries.firstOrNull { it.value == value } ?: CHINESE
    }
}
