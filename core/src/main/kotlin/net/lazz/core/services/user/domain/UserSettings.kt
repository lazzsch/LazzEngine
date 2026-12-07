package net.lazz.core.services.user.domain

class UserSettings(
    private var language: String? = null,
    private var chatEnabled: Boolean = true
) {

    init {
        language = normalize(language)
    }

    // ================= LANGUAGE =================

    fun getLanguage(): String {
        return language ?: "pt_br"
    }

    fun setLanguage(language: String) {
        this.language = normalize(language)
    }

    fun isLanguageDefined(): Boolean {
        return language != null
    }

    private fun normalize(value: String?): String? {
        return value
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }
    }

    // ================= CHAT =================

    fun isChatEnabled(): Boolean = chatEnabled

    fun setChatEnabled(value: Boolean) {
        this.chatEnabled = value
    }
}
