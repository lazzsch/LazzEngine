package net.lazz.modules.voxypoints.model

import net.lazz.modules.voxypoints.hologram.HologramAnimationSupport
import org.bukkit.Material
import java.util.Locale
import kotlin.math.abs

enum class VoxyPointsHologramLineType {
    TEXT,
    ITEM,
    BLOCK
}

data class VoxyPointsHologramLine(
    var type: VoxyPointsHologramLineType = VoxyPointsHologramLineType.TEXT,
    var text: String? = null,
    var material: String? = null,
    var animation: String? = null,
    var small: Boolean = false,
    var spacing: Double = 0.0
) {

    fun toConfigValue(): Any? {
        val hasSpacing = abs(spacing) > 0.000001
        val hasAnimation = normalizedAnimationValue() != null
        return when (type) {
            VoxyPointsHologramLineType.TEXT -> {
                if (!hasSpacing) {
                    text.orEmpty()
                } else {
                    linkedMapOf<String, Any?>(
                        "type" to "text",
                        "text" to text.orEmpty(),
                        "spacing" to spacing
                    )
                }
            }
            VoxyPointsHologramLineType.ITEM -> linkedMapOf<String, Any?>(
                "type" to "item",
                "material" to normalizedMaterial("PAPER")
            )
                .apply {
                    if (hasSpacing) {
                        put("spacing", spacing)
                    }
                    if (hasAnimation) {
                        normalizedAnimationValue()?.let { put("animation", it) }
                }
            }
            VoxyPointsHologramLineType.BLOCK -> linkedMapOf<String, Any?>(
                "type" to "block",
                "material" to normalizedMaterial("STONE"),
                "small" to small
            ).apply {
                if (hasSpacing) {
                    put("spacing", spacing)
                }
                text?.trim()?.takeIf { it.isNotEmpty() }?.let { put("text", it) }
                normalizedAnimationValue()?.let { put("animation", it) }
            }
        }
    }

    fun summary(): String {
        return when (type) {
            VoxyPointsHologramLineType.TEXT -> buildString {
                append(text?.trim().takeIfNotBlank() ?: "(empty text)")
                if (abs(spacing) > 0.000001) {
                    append(" | ")
                    append(spacingLabel())
                }
            }
            VoxyPointsHologramLineType.ITEM -> buildString {
                append(normalizedMaterial("PAPER"))
                val currentAnimation = normalizedAnimationValue()?.let(HologramAnimationSupport::formatAnimationName)
                if (currentAnimation != null) {
                    append(" | ")
                    append(currentAnimation)
                }
                if (abs(spacing) > 0.000001) {
                    append(" | ")
                    append(spacingLabel())
                }
            }
            VoxyPointsHologramLineType.BLOCK -> buildString {
                append(normalizedMaterial("STONE"))
                if (small) {
                    append(" (small)")
                }
                val caption = text?.trim().takeIfNotBlank()
                if (caption != null) {
                    append(" - ")
                    append(caption)
                }
                val currentAnimation = normalizedAnimationValue()?.let(HologramAnimationSupport::formatAnimationName)
                if (currentAnimation != null) {
                    append(" | ")
                    append(currentAnimation)
                }
                if (abs(spacing) > 0.000001) {
                    append(" | ")
                    append(spacingLabel())
                }
            }
        }
    }

    fun previewMaterial(): Material {
        val fallback = when (type) {
            VoxyPointsHologramLineType.TEXT -> Material.PAPER
            VoxyPointsHologramLineType.ITEM -> Material.PAPER
            VoxyPointsHologramLineType.BLOCK -> Material.STONE
        }
        return Material.matchMaterial(normalizedMaterial(fallback.name)) ?: fallback
    }

    fun typeLabel(): String {
        return when (type) {
            VoxyPointsHologramLineType.TEXT -> "text"
            VoxyPointsHologramLineType.ITEM -> "item"
            VoxyPointsHologramLineType.BLOCK -> "block"
        }
    }

    fun normalizedMaterial(fallback: String): String {
        return material
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.uppercase(Locale.ROOT)
            ?: fallback.uppercase(Locale.ROOT)
    }

    companion object {
        fun fromRaw(raw: Any?): VoxyPointsHologramLine? {
            return when (raw) {
                null -> null
                is String -> VoxyPointsHologramLine(
                    type = VoxyPointsHologramLineType.TEXT,
                    text = raw
                )
                is Map<*, *> -> fromMap(raw)
                else -> VoxyPointsHologramLine(
                    type = VoxyPointsHologramLineType.TEXT,
                    text = raw.toString()
                )
            }
        }

        fun defaultText(text: String = "&6VoxyPoints NPC"): VoxyPointsHologramLine {
            return VoxyPointsHologramLine(
                type = VoxyPointsHologramLineType.TEXT,
                text = text
            )
        }

        fun defaultItem(): VoxyPointsHologramLine {
            return VoxyPointsHologramLine(
                type = VoxyPointsHologramLineType.ITEM,
                material = "PAPER",
                spacing = 0.0
            )
        }

        fun defaultBlock(): VoxyPointsHologramLine {
            return VoxyPointsHologramLine(
                type = VoxyPointsHologramLineType.BLOCK,
                text = "&7Clique aqui",
                material = "STONE",
                small = false,
                animation = null,
                spacing = 0.0
            )
        }

        private fun fromMap(raw: Map<*, *>): VoxyPointsHologramLine {
            val type = when (raw.stringValue("type", "kind", "lineType")?.lowercase(Locale.ROOT)) {
                "item" -> VoxyPointsHologramLineType.ITEM
                "block" -> VoxyPointsHologramLineType.BLOCK
                else -> VoxyPointsHologramLineType.TEXT
            }

            val material = raw.stringValue("material", "materialName", "itemMaterial", "blockMaterial", "id")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.uppercase(Locale.ROOT)
            val small = raw.booleanValue("small")
            val textValue = raw.stringValue("text", "value", "content", "line")
            val nameValue = raw.stringValue("name", "displayName", "title")
            val animationValue = raw.stringValue("animation", "anim", "effect")
                ?.let(HologramAnimationSupport::normalizeAnimationKey)
            val spacing = raw.numberValue("spacing", "lineSpacing", "offset", "gap")
                ?.toDouble()
                ?: 0.0

            return when (type) {
                VoxyPointsHologramLineType.TEXT -> VoxyPointsHologramLine(
                    type = type,
                    text = textValue ?: nameValue,
                    spacing = spacing
                )
                VoxyPointsHologramLineType.ITEM -> VoxyPointsHologramLine(
                    type = type,
                    material = material,
                    animation = animationValue,
                    spacing = spacing
                )
                VoxyPointsHologramLineType.BLOCK -> VoxyPointsHologramLine(
                    type = type,
                    text = textValue ?: nameValue,
                    material = material,
                    animation = animationValue,
                    small = small,
                    spacing = spacing
                )
            }
        }

        private fun Map<*, *>.stringValue(vararg keys: String): String? {
            for (key in keys) {
                val value = this[key] ?: continue
                val text = value.toString().trim()
                if (text.isNotEmpty()) return text
            }
            return null
        }

        private fun Map<*, *>.numberValue(vararg keys: String): Number? {
            for (key in keys) {
                val value = this[key] ?: continue
                when (value) {
                    is Number -> return value
                    else -> value.toString().toDoubleOrNull()?.let { return it }
                }
            }
            return null
        }

        private fun Map<*, *>.booleanValue(vararg keys: String): Boolean {
            for (key in keys) {
                val value = this[key] ?: continue
                return when (value) {
                    is Boolean -> value
                    else -> value.toString().trim().toBooleanStrictOrNull()
                        ?: value.toString().trim().equals("yes", true)
                }
            }
            return false
        }

        private fun Map<*, *>.listValue(vararg keys: String): List<Any?> {
            for (key in keys) {
                val value = this[key] ?: continue
                return when (value) {
                    is List<*> -> value.toList()
                    is Array<*> -> value.toList()
                    is Iterable<*> -> value.toList()
                    else -> listOf(value)
                }
            }
            return emptyList()
        }

        private fun String?.takeIfNotBlank(): String? {
            val text = this?.trim() ?: return null
            return text.takeIf { it.isNotEmpty() }
        }

    }

    private fun normalizedAnimationValue(): String? {
        return animation
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(HologramAnimationSupport::normalizeAnimationKey)
    }

    fun spacingLabel(): String {
        return formatSpacing(spacing)
    }

    private fun formatSpacing(value: Double): String {
        return if (abs(value) < 0.000001) {
            "0.00"
        } else {
            String.format(Locale.US, "%+.2f", value)
        }
    }
}
