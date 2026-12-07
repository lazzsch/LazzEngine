package net.lazz.core.services.module.data

data class ModuleView(
    val id: String,
    val name: String,
    val version: String,
    val enabled: Boolean,
    val hasNew: Boolean = false,
    val depends: List<String> = emptyList(),
    val softDepends: List<String> = emptyList(),
    val state: String = if (enabled) "ENABLED" else "DISCOVERED",
    val dependencies: List<String> = depends,
    val lastError: String? = null,
    val loadTimeMs: Long = -1
)

data class ModuleCommandInfo(
    val name: String,
    val aliases: List<String>,
    val permission: String? = null,
    val subCommandPermissions: Map<String, String> = emptyMap(),
    val cooldown: Long = 0,
    val cooldownBypassPermission: String? = null
)

data class ModuleLoadResult(
    val loaded: Int,
    val errors: Int,
    val found: Int
) {
    val success: Boolean
        get() = loaded > 0 && errors == 0

    val hasNew: Boolean
        get() = loaded > 0

    val empty: Boolean
        get() = found == 0
}

data class ModuleActionResult(
    val success: Boolean,
    val message: String = "",
    val messageKey: String? = null,
    val placeholders: Map<String, Any> = emptyMap()
) {

    companion object {
        fun localized(
            success: Boolean,
            messageKey: String,
            vararg placeholders: Pair<String, Any>,
            message: String = ""
        ): ModuleActionResult {
            return ModuleActionResult(
                success = success,
                message = message,
                messageKey = messageKey,
                placeholders = placeholders.toMap()
            )
        }
    }
}
