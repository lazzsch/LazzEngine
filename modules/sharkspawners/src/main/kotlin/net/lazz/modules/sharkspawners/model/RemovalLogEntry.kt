package net.lazz.modules.sharkspawners.model

data class RemovalLogEntry(
    val worldName: String,
    val mobType: String,
    val chunkX: Int,
    val chunkZ: Int,
    val blockX: Int,
    val blockY: Int,
    val blockZ: Int,
    val timestamp: Long
) {

    fun toMap(): Map<String, Any> {
        return linkedMapOf(
            "world" to worldName,
            "mob" to mobType,
            "chunk_x" to chunkX,
            "chunk_z" to chunkZ,
            "block_x" to blockX,
            "block_y" to blockY,
            "block_z" to blockZ,
            "timestamp" to timestamp
        )
    }

    companion object {
        fun fromMap(raw: Map<*, *>): RemovalLogEntry? {
            val worldName = readString(raw, "world", "worldName")
            val mobType = readString(raw, "mob", "mobType", "type")

            if (worldName.isBlank() || mobType.isBlank()) {
                return null
            }

            return RemovalLogEntry(
                worldName = worldName,
                mobType = mobType,
                chunkX = readInt(raw, "chunk_x", "chunkX"),
                chunkZ = readInt(raw, "chunk_z", "chunkZ"),
                blockX = readInt(raw, "block_x", "blockX"),
                blockY = readInt(raw, "block_y", "blockY"),
                blockZ = readInt(raw, "block_z", "blockZ"),
                timestamp = readLong(raw, "timestamp", "time")
            )
        }

        private fun readString(raw: Map<*, *>, vararg keys: String): String {
            for (key in keys) {
                val value = raw[key]?.toString()?.trim().orEmpty()
                if (value.isNotEmpty()) {
                    return value
                }
            }
            return ""
        }

        private fun readInt(raw: Map<*, *>, vararg keys: String): Int {
            for (key in keys) {
                val value = raw[key]
                val number = when (value) {
                    is Number -> value.toInt()
                    else -> value?.toString()?.toIntOrNull()
                }

                if (number != null) {
                    return number
                }
            }

            return 0
        }

        private fun readLong(raw: Map<*, *>, vararg keys: String): Long {
            for (key in keys) {
                val value = raw[key]
                val number = when (value) {
                    is Number -> value.toLong()
                    else -> value?.toString()?.toLongOrNull()
                }

                if (number != null) {
                    return number
                }
            }

            return System.currentTimeMillis()
        }
    }
}
