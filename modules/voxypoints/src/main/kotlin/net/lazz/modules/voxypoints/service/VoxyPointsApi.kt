package net.lazz.modules.voxypoints.service

import net.lazz.core.Core
import net.lazz.core.services.module.api.ModuleApiProvider
import net.lazz.core.services.module.api.ModuleCallable
import net.lazz.core.services.module.api.moduleApiKey
import net.lazz.modules.voxypoints.model.ShopProduct
import net.lazz.modules.voxypoints.model.VoxyPointsHologramLine
import org.bukkit.entity.Player

class VoxyPointsApi(
    val plugin: Core,
    private val settings: VoxyPointsSettingsService,
    private val shopManager: PointsShopManager
) : ModuleCallable, ModuleApiProvider<VoxyPointsApi> {

    companion object {
        val KEY = moduleApiKey<VoxyPointsApi>("voxypoints")
    }

    override val apiKey = KEY

    fun isStarted(): Boolean {
        return true
    }

    fun isDebugEnabled(): Boolean {
        return settings.isDebugEnabled()
    }

    fun isVerboseEnabled(): Boolean {
        return settings.isVerboseEnabled()
    }

    fun isShopEnabled(): Boolean {
        return settings.isShopEnabled()
    }

    fun isNpcHologramEnabled(): Boolean {
        return settings.isNpcHologramEnabled()
    }

    fun getStartBalance(): Int {
        return settings.getStartBalance()
    }

    fun setStartBalance(value: Int): Int {
        return settings.setStartBalance(value)
    }

    fun isNpcHologramAvailable(): Boolean {
        return shopManager.isHologramBackendReady()
    }

    fun getNpcLocation(): org.bukkit.Location? {
        return shopManager.getNpcLocation()
    }

    fun getNpcName(): String {
        return settings.getNpcName()
    }

    fun getDefaultLanguage(): String {
        return settings.getDefaultLanguage()
    }

    fun getPlayerLanguage(player: Player): String {
        return shopManager.getPlayerLanguage(player)
    }

    fun setNpcName(value: String): String {
        val name = settings.setNpcName(value)
        shopManager.refreshNpc()
        return name
    }

    fun getNpcSpawnDistance(): Double {
        return settings.getNpcSpawnDistance()
    }

    fun getNpcDespawnDistance(): Double {
        return settings.getNpcDespawnDistance()
    }

    fun setNpcSpawnDistance(value: Double): Double {
        val spawnDistance = settings.setNpcSpawnDistance(value)
        shopManager.refreshNpc()
        return spawnDistance
    }

    fun setNpcDespawnDistance(value: Double): Double {
        val despawnDistance = settings.setNpcDespawnDistance(value)
        shopManager.refreshNpc()
        return despawnDistance
    }

    fun getNpcHologramOffset(): Double {
        return settings.getNpcHologramOffset()
    }

    fun getNpcHologramLanguages(): List<String> {
        return settings.getNpcHologramLanguages()
    }

    fun getNpcHologramLines(language: String): List<Any?> {
        return settings.getNpcHologramLines(language)
    }

    fun getNpcHologramLines(): List<Any?> {
        return settings.getNpcHologramLines()
    }

    fun getNpcHologramLine(language: String, index: Int): VoxyPointsHologramLine? {
        return settings.getNpcHologramLines(language)
            .getOrNull(index)
            ?.let(VoxyPointsHologramLine::fromRaw)
    }

    fun getNpcHologramLine(index: Int): VoxyPointsHologramLine? {
        return getNpcHologramLine(getDefaultLanguage(), index)
    }

    fun getNpcHologramLineCount(language: String): Int {
        return settings.getNpcHologramLineCount(language)
    }

    fun getNpcHologramLineCount(): Int {
        return settings.getNpcHologramLineCount()
    }

    fun getNpcHologramMaxLineCount(): Int {
        return settings.getNpcHologramMaxLineCount()
    }

    fun getNpcHologramRemainingLineCount(language: String): Int {
        return settings.getNpcHologramRemainingLineCount(language)
    }

    fun getNpcHologramRemainingLineCount(): Int {
        return settings.getNpcHologramRemainingLineCount()
    }

    fun getNpcHologramLinesByLanguage(): Map<String, List<Any?>> {
        return settings.getNpcHologramLinesByLanguage()
    }

    fun toggleDebug(): Boolean {
        return settings.toggleDebug()
    }

    fun toggleVerbose(): Boolean {
        return settings.toggleVerbose()
    }

    fun toggleShopEnabled(): Boolean {
        val enabled = settings.toggleShopEnabled()
        shopManager.refreshNpc()
        return enabled
    }

    fun toggleNpcHologramEnabled(): Boolean {
        val enabled = settings.toggleNpcHologramEnabled()
        shopManager.refreshNpcHologram()
        return enabled
    }

    fun setShopEnabled(value: Boolean): Boolean {
        settings.setShopEnabled(value)
        shopManager.refreshNpc()
        return value
    }

    fun setNpcHologramEnabled(value: Boolean): Boolean {
        settings.setNpcHologramEnabled(value)
        shopManager.refreshNpcHologram()
        return value
    }

    fun setNpcHologramOffset(value: Double): Double {
        val offset = settings.setNpcHologramOffset(value)
        shopManager.refreshNpcHologram()
        return offset
    }

    fun adjustNpcHologramOffset(delta: Double): Double {
        val offset = settings.adjustNpcHologramOffset(delta)
        shopManager.refreshNpcHologram()
        return offset
    }

    fun resetNpcHologramOffset(): Double {
        val offset = settings.resetNpcHologramOffset()
        shopManager.refreshNpcHologram()
        return offset
    }

    fun setNpcHologramLines(language: String, lines: List<Any?>): List<Any?> {
        val value = settings.setNpcHologramLines(language, lines)
        shopManager.refreshNpcHologram()
        return value
    }

    fun setNpcHologramLines(lines: List<Any?>): List<Any?> {
        val value = settings.setNpcHologramLines(lines)
        shopManager.refreshNpcHologram()
        return value
    }

    fun addNpcHologramLine(language: String, line: Any?): Int {
        val index = settings.addNpcHologramLine(language, line)
        shopManager.refreshNpcHologram()
        return index
    }

    fun addNpcHologramLine(line: Any?): Int {
        val index = settings.addNpcHologramLine(line)
        shopManager.refreshNpcHologram()
        return index
    }

    fun addNpcHologramLines(language: String, lines: List<Any?>): Int {
        val index = settings.addNpcHologramLines(language, lines)
        if (index >= 0) {
            shopManager.refreshNpcHologram()
        }
        return index
    }

    fun addNpcHologramLines(lines: List<Any?>): Int {
        val index = settings.addNpcHologramLines(lines)
        if (index >= 0) {
            shopManager.refreshNpcHologram()
        }
        return index
    }

    fun updateNpcHologramLine(language: String, index: Int, line: Any?): Boolean {
        val updated = settings.updateNpcHologramLine(language, index, line)
        if (updated) {
            shopManager.refreshNpcHologram()
        }
        return updated
    }

    fun updateNpcHologramLine(index: Int, line: Any?): Boolean {
        val updated = settings.updateNpcHologramLine(index, line)
        if (updated) {
            shopManager.refreshNpcHologram()
        }
        return updated
    }

    fun updateNpcHologramLine(language: String, index: Int, line: VoxyPointsHologramLine): Boolean {
        return updateNpcHologramLine(language, index, line.toConfigValue())
    }

    fun updateNpcHologramLine(index: Int, line: VoxyPointsHologramLine): Boolean {
        return updateNpcHologramLine(index, line.toConfigValue())
    }

    fun removeNpcHologramLine(language: String, index: Int): Any? {
        val removed = settings.removeNpcHologramLine(language, index)
        if (removed != null) {
            shopManager.refreshNpcHologram()
        }
        return removed
    }

    fun removeNpcHologramLine(index: Int): Any? {
        val removed = settings.removeNpcHologramLine(index)
        if (removed != null) {
            shopManager.refreshNpcHologram()
        }
        return removed
    }

    fun moveNpcHologramLine(language: String, fromIndex: Int, toIndex: Int): Boolean {
        val moved = settings.moveNpcHologramLine(language, fromIndex, toIndex)
        if (moved) {
            shopManager.refreshNpcHologram()
        }
        return moved
    }

    fun moveNpcHologramLine(fromIndex: Int, toIndex: Int): Boolean {
        val moved = settings.moveNpcHologramLine(fromIndex, toIndex)
        if (moved) {
            shopManager.refreshNpcHologram()
        }
        return moved
    }

    fun resetNpcHologramLines(language: String): List<Any?> {
        val lines = settings.resetNpcHologramLines(language)
        shopManager.refreshNpcHologram()
        return lines
    }

    fun resetNpcHologramLines(): List<Any?> {
        val lines = settings.resetNpcHologramLines()
        shopManager.refreshNpcHologram()
        return lines
    }

    fun requestInput(
        player: Player,
        prompt: String,
        timeoutTicks: Long = 20L * 60L,
        handler: (Player, String) -> Unit
    ): Boolean {
        return shopManager.requestInput(player, prompt, timeoutTicks, handler)
    }

    fun reloadConfig() {
        shopManager.reload()
    }

    fun reloadLanguages() {
        shopManager.reloadLanguages()
    }

    fun refreshNpc() {
        shopManager.refreshNpc()
    }

    fun shutdown() {
        shopManager.shutdown()
    }

    fun openShop(player: Player) {
        shopManager.openMainMenu(player)
    }

    fun setNpcLocation(player: Player): Boolean {
        return shopManager.setNpcLocation(player)
    }

    fun getProduct(id: String): ShopProduct? {
        return shopManager.getProduct(id)
    }

    fun getProducts(): List<ShopProduct> {
        return shopManager.getProducts()
    }

    override fun call(method: String, vararg args: Any?): Any? {
        return when (method) {
            "isStarted" -> isStarted()
            "isDebugEnabled" -> isDebugEnabled()
            "isVerboseEnabled" -> isVerboseEnabled()
            "isShopEnabled" -> isShopEnabled()
            "isNpcHologramEnabled" -> isNpcHologramEnabled()
            "getStartBalance" -> getStartBalance()
            "setStartBalance" -> setStartBalance(args[0] as Int)
            "isNpcHologramAvailable" -> isNpcHologramAvailable()
            "getNpcLocation" -> getNpcLocation()
            "getNpcName" -> getNpcName()
            "getDefaultLanguage" -> getDefaultLanguage()
            "getPlayerLanguage" -> getPlayerLanguage(args[0] as Player)
            "setNpcName" -> setNpcName(args[0] as String)
            "getNpcSpawnDistance" -> getNpcSpawnDistance()
            "getNpcDespawnDistance" -> getNpcDespawnDistance()
            "setNpcSpawnDistance" -> setNpcSpawnDistance(args[0] as Double)
            "setNpcDespawnDistance" -> setNpcDespawnDistance(args[0] as Double)
            "getNpcHologramOffset" -> getNpcHologramOffset()
            "getNpcHologramLanguages" -> getNpcHologramLanguages()
            "getNpcHologramLines" -> when (args.size) {
                0 -> getNpcHologramLines()
                1 -> getNpcHologramLines(args[0] as String)
                else -> null
            }
            "getNpcHologramLinesByLanguage" -> getNpcHologramLinesByLanguage()
            "getNpcHologramLineCount" -> when (args.size) {
                0 -> getNpcHologramLineCount()
                1 -> getNpcHologramLineCount(args[0] as String)
                else -> null
            }
            "getNpcHologramRemainingLineCount" -> when (args.size) {
                0 -> getNpcHologramRemainingLineCount()
                1 -> getNpcHologramRemainingLineCount(args[0] as String)
                else -> null
            }
            "getNpcHologramMaxLineCount" -> getNpcHologramMaxLineCount()
            "toggleDebug" -> toggleDebug()
            "toggleVerbose" -> toggleVerbose()
            "toggleShopEnabled" -> toggleShopEnabled()
            "toggleNpcHologramEnabled" -> toggleNpcHologramEnabled()
            "setShopEnabled" -> setShopEnabled(args[0] as Boolean)
            "setNpcHologramEnabled" -> setNpcHologramEnabled(args[0] as Boolean)
            "setNpcHologramOffset" -> setNpcHologramOffset(args[0] as Double)
            "adjustNpcHologramOffset" -> adjustNpcHologramOffset(args[0] as Double)
            "resetNpcHologramOffset" -> resetNpcHologramOffset()
            "setNpcHologramLines" -> when (args.size) {
                1 -> setNpcHologramLines(args[0] as List<Any?>)
                2 -> setNpcHologramLines(args[0] as String, args[1] as List<Any?>)
                else -> null
            }
            "addNpcHologramLine" -> when (args.size) {
                1 -> addNpcHologramLine(args[0])
                2 -> addNpcHologramLine(args[0] as String, args[1])
                else -> null
            }
            "addNpcHologramLines" -> when (args.size) {
                1 -> addNpcHologramLines(args[0] as List<Any?>)
                2 -> addNpcHologramLines(args[0] as String, args[1] as List<Any?>)
                else -> null
            }
            "updateNpcHologramLine" -> when (args.size) {
                2 -> updateNpcHologramLine(args[0] as Int, args[1])
                3 -> updateNpcHologramLine(args[0] as String, args[1] as Int, args[2])
                else -> null
            }
            "removeNpcHologramLine" -> when (args.size) {
                1 -> removeNpcHologramLine(args[0] as Int)
                2 -> removeNpcHologramLine(args[0] as String, args[1] as Int)
                else -> null
            }
            "moveNpcHologramLine" -> when (args.size) {
                2 -> moveNpcHologramLine(args[0] as Int, args[1] as Int)
                3 -> moveNpcHologramLine(args[0] as String, args[1] as Int, args[2] as Int)
                else -> null
            }
            "resetNpcHologramLines" -> when (args.size) {
                0 -> resetNpcHologramLines()
                1 -> resetNpcHologramLines(args[0] as String)
                else -> null
            }
            "reloadConfig" -> {
                reloadConfig()
                null
            }
            "reloadLanguages" -> {
                reloadLanguages()
                null
            }
            "refreshNpc" -> {
                refreshNpc()
                null
            }
            "shutdown" -> {
                shutdown()
                null
            }
            "openShop" -> {
                openShop(args[0] as Player)
                null
            }
            "setNpcLocation" -> setNpcLocation(args[0] as Player)
            "getProduct" -> getProduct(args[0] as String)
            "getProducts" -> getProducts()
            else -> null
        }
    }
}
