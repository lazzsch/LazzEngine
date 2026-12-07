package net.lazz.modules.voxypoints.service

import net.lazz.core.services.user.User
import net.lazz.core.services.user.UserService
import net.lazz.modules.voxypoints.model.PurchaseEntry
import net.lazz.modules.voxypoints.model.VoxyPointsData
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

class PointsManager(
    private val userService: UserService
) {

    fun getData(user: User): VoxyPointsData {
        return user.getOrThrow()
    }

    fun getBalance(user: User): Int {
        return getData(user).balance
    }

    fun getHistory(user: User): List<PurchaseEntry> {
        return getData(user).transactions.mapNotNull { transaction ->
            runCatching { PurchaseEntry.fromTransaction(transaction) }.getOrNull()
        }
    }

    fun addPoints(
        user: User,
        amount: Int,
        reason: String = "Admin"
    ): Int? {
        if (amount <= 0) return null

        val data = getData(user)
        data.balance += amount
        data.transactions.add(buildTransaction("give", amount, reason))
        userService.save(user)
        return data.balance
    }

    fun removePoints(
        user: User,
        amount: Int,
        reason: String = "Admin"
    ): Int? {
        if (amount <= 0) return null

        val data = getData(user)
        if (data.balance < amount) return null

        data.balance -= amount
        data.transactions.add(buildTransaction("remove", amount, reason))
        userService.save(user)
        return data.balance
    }

    fun purchase(
        user: User,
        amount: Int,
        reason: String = "Compra"
    ): Int? {
        return removePoints(user, amount, reason)
    }

    fun formatPoints(
        points: Int,
        withText: Boolean
    ): String {
        return if (withText) {
            formatPointsWithText(points.toLong())
        } else {
            formatPointsWithoutText(points.toDouble())
        }
    }

    private fun buildTransaction(
        type: String,
        amount: Int,
        reason: String
    ): String {
        return "$type;$amount;${Instant.now().epochSecond};$reason"
    }

    private fun formatPointsWithText(points: Long): String {
        val negative = points < 0
        val absValue = abs(points)

        val symbols = DecimalFormatSymbols(Locale.US)
        symbols.groupingSeparator = '.'

        val df = DecimalFormat("#,##0", symbols)
        val prefix = if (negative) "-" else ""
        return "$prefix${df.format(absValue)} voxy's points"
    }

    private fun formatPointsWithoutText(value: Double): String {
        val suffixes = arrayOf("", "k", "M", "B", "T", "Q")
        val negative = value < 0
        val absValue = abs(value)

        if (absValue < 1000) {
            return (if (negative) "-" else "") + DecimalFormat("0").format(absValue)
        }

        val index = (log10(absValue) / 3).toInt().coerceIn(0, suffixes.lastIndex)
        val scaledValue = absValue / 1000.0.pow(index.toDouble())

        val df = DecimalFormat("0.00")
        var formattedValue = df.format(scaledValue).replace(',', '.')

        if (formattedValue.contains('.')) {
            formattedValue = formattedValue.replace(Regex("0*$"), "").replace(Regex("\\.$"), "")
        }

        return (if (negative) "-" else "") + formattedValue + suffixes[index]
    }
}
