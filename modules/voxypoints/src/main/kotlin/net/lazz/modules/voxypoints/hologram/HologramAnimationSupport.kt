package net.lazz.modules.voxypoints.hologram

import net.lazz.core.services.module.api.ModuleAPI
import java.util.Locale

object HologramAnimationSupport {

    private val fallbackAnimationNames = listOf(
        "CIRCLE",
        "BOUNCE",
        "SPIRAL",
        "SPIRAL_TORNADO",
        "WAVE",
        "EIGHT_LOOP",
        "CHAOS_ORBIT",
        "TELEPORT_BLINK",
        "FLOATING_STAR",
        "POSSESSED_ROTATION",
        "DARK_PORTAL_SPIRAL",
        "VOID_RISE",
        "RITUAL_SUMMON"
    )

    fun availableAnimationNames(): List<String> {
        return runCatching {
            val values = when (val raw = ModuleAPI.call("voxynpc", "getAnimationNames")) {
                is Iterable<*> -> raw.mapNotNull { it?.toString() }
                is Array<*> -> raw.mapNotNull { it?.toString() }
                else -> emptyList()
            }

            values
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        }.getOrDefault(emptyList())
            .ifEmpty { fallbackAnimationNames }
    }

    fun resolveAnimationName(raw: String): String? {
        val normalized = normalizeAnimationKey(raw)
        if (normalized.isEmpty()) {
            return null
        }

        return availableAnimationNames().firstOrNull {
            normalizeAnimationKey(it) == normalized
        }?.uppercase(Locale.ROOT)
    }

    fun formatAnimationName(value: String): String {
        return normalizeAnimationKey(value)
            .lowercase(Locale.ROOT)
            .replace('_', ' ')
            .replaceFirstChar { char ->
                if (char.isLowerCase()) char.titlecase(Locale.ROOT) else char.toString()
            }
    }

    fun normalizeAnimationKey(value: String): String {
        return value.trim()
            .replace(Regex("[\\s-]+"), "_")
            .uppercase(Locale.ROOT)
    }
}
