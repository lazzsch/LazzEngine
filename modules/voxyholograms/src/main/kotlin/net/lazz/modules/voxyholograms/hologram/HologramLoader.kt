package net.lazz.modules.voxyholograms.hologram

import net.lazz.modules.voxyholograms.line.LineImpl
import net.lazz.modules.voxyholograms.line.TextLine

enum class HologramLoader(
    val load: (Hologram) -> Unit,
    val teleport: (Hologram) -> Unit
) {

    SINGLETON(
        load = { hologram ->
            if (hologram.lines.size > 1) {
                throw RuntimeException("Hologram '${hologram.id}' has more than 1 line.")
            }

            val line = hologram.lines[0] as LineImpl<*>
            line.setCurrentLocation(hologram.location.clone())
        },
        teleport = { hologram ->
            val line = hologram.lines[0] as LineImpl<*>
            line.setCurrentLocation(hologram.location.clone())
            hologram.pvt.seeingPlayers.forEach(line::teleport)
        }
    ),

    TEXT_SEQUENTIAL(
        load = { hologram ->
            textSequential(hologram, add = true)
        },
        teleport = { hologram ->
            textSequential(hologram, add = false)
            // TODO: When teleporting, the holograms unexpectedly become distant. Understand why.
        }
    ),

    TEXT_BLOCK_STANDARD(
        load = { hologram ->
            layoutTextBlockStandard(hologram, teleport = false)
        },
        teleport = { hologram ->
            layoutTextBlockStandard(hologram, teleport = true)
        }
    ),
    ;
}

private const val LINE_HEIGHT = 0.28
private const val TALL_LINE_HEIGHT = 0.6
private const val EXTRA_TOP_PADDING = 0.32

private fun layoutTextBlockStandard(hologram: Hologram, teleport: Boolean) {
    val lines = hologram.lines.filterIsInstance<LineImpl<*>>()
    if (lines.isEmpty()) {
        return
    }

    val topPadding = calculateTopPadding(lines)
    var cursor = hologram.location.clone().add(0.0, topPadding, 0.0)

    lines.forEachIndexed { index, line ->
        val nextLine = lines.getOrNull(index + 1)

        line.setCurrentLocation(cursor.clone())

        if (teleport) {
            hologram.pvt.seeingPlayers.forEach(line::teleport)
        }

        val step = maxOf(layoutStep(line), nextLine?.let(::layoutStep) ?: 0.0)
        cursor = cursor.subtract(0.0, step, 0.0)
    }
}

private fun calculateTopPadding(lines: List<LineImpl<*>>): Double {
    if (lines.size <= 1) {
        return 0.0
    }

    return when (lines.first().type) {
        LineImpl.Type.ITEM_LINE,
        LineImpl.Type.BLOCK_LINE -> EXTRA_TOP_PADDING
        else -> 0.0
    }
}

private fun layoutStep(line: LineImpl<*>): Double {
    return when (line.type) {
        LineImpl.Type.ITEM_LINE,
        LineImpl.Type.BLOCK_LINE -> TALL_LINE_HEIGHT
        LineImpl.Type.TEXT_LINE,
        LineImpl.Type.CLICKABLE_TEXT_LINE,
        LineImpl.Type.EXTERNAL -> LINE_HEIGHT
    }
}

private fun teleportStandard(hologram: Hologram, destY: Double, tempLine: LineImpl<*>) {
    val dest = hologram.location.clone()
    dest.y = destY
    tempLine.setCurrentLocation(dest)
    hologram.pvt.seeingPlayers.forEach(tempLine::teleport)
}

private fun textSequential(hologram: Hologram, add: Boolean) {
    val cloned = hologram.location.clone()

    for (line in hologram.lines) {
        when (line.type) {
            LineImpl.Type.TEXT_LINE,
            LineImpl.Type.CLICKABLE_TEXT_LINE -> {
                val textLine = line as TextLine
                textLine.setCurrentLocation(cloned.clone())

                if (!add) {
                    hologram.pvt.seeingPlayers.forEach(textLine::teleport)
                }

                cloned.z += 0.175 * textLine.value.length
            }

            else -> {
                throw RuntimeException(
                    "This method load supports only TextLine & ClickableTextLine."
                )
            }
        }
    }
}
