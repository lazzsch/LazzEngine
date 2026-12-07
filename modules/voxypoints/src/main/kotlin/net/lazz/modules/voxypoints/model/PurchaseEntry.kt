package net.lazz.modules.voxypoints.model

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class PurchaseEntry(
    val amount: Int,
    val isAddition: Boolean,
    val reason: String,
    val timestamp: LocalDateTime
) {

    companion object {
        fun fromTransaction(transaction: String): PurchaseEntry {
            val parts = transaction.split(";", limit = 4)
            require(parts.size == 4) { "Invalid transaction format: $transaction" }

            val type = parts[0].trim().lowercase()
            val amount = parts[1].toIntOrNull()
                ?: throw IllegalArgumentException("Invalid amount in transaction: $transaction")
            val epoch = parts[2].toLongOrNull()
                ?: throw IllegalArgumentException("Invalid timestamp in transaction: $transaction")

            return PurchaseEntry(
                amount = amount,
                isAddition = type == "add" || type == "give",
                reason = parts[3],
                timestamp = LocalDateTime.ofInstant(Instant.ofEpochSecond(epoch), ZoneOffset.UTC)
            )
        }
    }

    override fun toString(): String {
        val action = if (isAddition) "+" else "-"
        val formattedTimestamp = timestamp.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
        return "$formattedTimestamp [$reason]: $action$amount"
    }
}
