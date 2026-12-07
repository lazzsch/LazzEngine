package net.lazz.modules.sharkautopickup.service

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import net.lazz.core.Core
import net.lazz.core.services.file.FileService
import net.lazz.core.services.language.LanguageService
import net.lazz.core.services.smartiventory.SmartInventorySyncRegistry
import net.lazz.core.services.user.UserService
import net.lazz.modules.sharkautopickup.hook.ShopGUISellHook
import net.lazz.modules.sharkautopickup.provider.AutoPickupData
import net.milkbowl.vault.economy.Economy
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.UUID

class AutoPickupService(
    private val plugin: Core,
    private val languageService: LanguageService,
    private val userService: UserService,
    fileService: FileService
) {

    private val moduleId = "sharkautopickup"
    private val logPrefix = "[SharkAutoPickup]"
    private val serializer = LegacyComponentSerializer.legacySection()
    private val config = fileService.getYaml("modules/sharkautopickup/config.yml").ensureDefaults()
    private val pickupFeaturePath = "features.pickup-enabled"
    private val sellFeaturePath = "features.sell-enabled"

    var economy: Economy? = null
        private set

    var sellHook: ShopGUISellHook? = null
        private set

    init {
        normalizeFeatureFlags(save = false)
        reloadHooks(logWarnings = true)
    }

    fun get(uuid: UUID): AutoPickupData {
        return getLoadedData(uuid) ?: AutoPickupData()
    }

    fun hasPickup(uuid: UUID): Boolean =
        isPickupFeatureEnabled() && getLoadedData(uuid)?.pickup == true

    fun hasSell(uuid: UUID): Boolean =
        isSellFeatureEnabled() && getLoadedData(uuid)?.sell == true

    fun setPickup(uuid: UUID, value: Boolean) {
        val data = getLoadedData(uuid) ?: return

        data.pickup = value && isPickupFeatureEnabled()

        if (!data.pickup) {
            data.sell = false
        }
    }

    fun setSell(uuid: UUID, value: Boolean) {
        val data = getLoadedData(uuid) ?: return

        if (value) {
            if (!isSellFeatureEnabled()) {
                data.sell = false
                return
            }

            data.pickup = true
            data.sell = true
        } else {
            data.sell = false
        }
    }

    fun togglePickup(uuid: UUID): Boolean {
        val data = getLoadedData(uuid) ?: return false

        if (!isPickupFeatureEnabled()) {
            data.pickup = false
            data.sell = false
            return false
        }

        data.pickup = !data.pickup
        if (!data.pickup) {
            data.sell = false
        }

        return data.pickup
    }

    fun toggleSell(uuid: UUID): Boolean {
        val data = getLoadedData(uuid) ?: return false

        if (!isSellFeatureEnabled()) {
            data.sell = false
            return false
        }

        if (data.sell) {
            data.sell = false
        } else {
            data.pickup = true
            data.sell = true
        }

        return data.sell
    }

    fun reloadConfigAsync(after: (() -> Unit)? = null) {
        config.reloadAsync {
            normalizeFeatureFlags()
            reloadHooks()
            notifyMenuStateChanged()
            after?.invoke()
        }
    }

    fun reloadLanguagesAsync(after: (() -> Unit)? = null) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
            try {
                languageService.reloadModule(moduleId)
            } finally {
                if (after != null) {
                    Bukkit.getScheduler().runTask(plugin, Runnable {
                        notifyMenuStateChanged()
                        after.invoke()
                    })
                } else {
                    Bukkit.getScheduler().runTask(plugin, Runnable { notifyMenuStateChanged() })
                }
            }
        })
    }

    fun isDebugEnabled(): Boolean {
        return config.get().getBoolean("debug")
    }

    fun isPickupFeatureEnabled(): Boolean {
        return config.get().getBoolean(pickupFeaturePath, true)
    }

    fun isSellFeatureConfiguredEnabled(): Boolean {
        return config.get().getBoolean(sellFeaturePath, true)
    }

    fun isSellFeatureEnabled(): Boolean {
        return isPickupFeatureEnabled() && isSellFeatureConfiguredEnabled()
    }

    fun hasEconomyHook(): Boolean = economy != null

    fun hasSellHook(): Boolean = sellHook != null

    fun toggleDebug(): Boolean {
        val enabled = !isDebugEnabled()
        config.set("debug", enabled).saveAsync()
        notifyMenuStateChanged()
        return enabled
    }

    fun togglePickupFeature(): Boolean {
        return setPickupFeatureEnabled(!isPickupFeatureEnabled())
    }

    fun toggleSellFeature(): Boolean {
        if (!isPickupFeatureEnabled()) {
            return false
        }

        return setSellFeatureEnabled(!isSellFeatureConfiguredEnabled())
    }

    fun setPickupFeatureEnabled(value: Boolean): Boolean {
        config.set(pickupFeaturePath, value)

        if (!value) {
            config.set(sellFeaturePath, false)
        }

        config.saveAsync()
        syncLoadedDataWithFeatureFlags()
        notifyMenuStateChanged()
        return value
    }

    fun setSellFeatureEnabled(value: Boolean): Boolean {
        if (value && !isPickupFeatureEnabled()) {
            return false
        }

        config.set(sellFeaturePath, value).saveAsync()
        syncLoadedDataWithFeatureFlags()
        notifyMenuStateChanged()
        return value
    }

    fun getMenuTitle(player: Player): String {
        return getMessage(player.uniqueId, "menu.title")
    }

    fun getMessage(
        uuid: UUID,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String {
        val user = userService.getLoaded(uuid)
        return user?.getMessage(moduleId, key, *placeholders)
            ?: buildFallbackMessage(key, placeholders)
    }

    fun getMessageList(
        uuid: UUID,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): List<String> {
        val user = userService.getLoaded(uuid)
        return user?.getMessageList(moduleId, key, *placeholders)
            ?: listOf(buildFallbackMessage(key, placeholders))
    }

    fun sendActionBar(
        player: Player,
        key: String,
        vararg placeholders: Pair<String, Any>
    ) {
        sendActionBarRaw(player, getMessage(player.uniqueId, key, *placeholders))
    }

    fun sendActionBarRaw(player: Player, message: String) {
        player.sendActionBar(serializer.deserialize(message))
    }

    fun isBlacklisted(item: ItemStack): Boolean {
        val list = config.get().getStringList("pickup.blacklist")
        val type = item.type.name
        val meta = item.itemMeta

        for (entry in list) {
            val value = entry.trim()

            if (value.equals(type, true)) {
                return true
            }

            if (value.startsWith("name:", true)) {
                val target = color(value.substring(5))
                if (meta?.displayName?.equals(target, true) == true) {
                    return true
                }
            }

            if (value.startsWith("lore:", true)) {
                val target = color(value.substring(5))
                if (meta?.lore?.any { it.equals(target, true) } == true) {
                    return true
                }
            }

            if (value.startsWith("regex:", true)) {
                val regex = value.substring(6).toRegex()
                if (regex.matches(type)) {
                    return true
                }
            }
        }

        return false
    }

    fun debug(message: String) {
        if (isDebugEnabled()) {
            plugin.logger.info("$logPrefix [DEBUG] $message")
        }
    }

    private fun normalizeFeatureFlags(save: Boolean = true) {
        val pickupEnabled = config.get().getBoolean(pickupFeaturePath, true)
        val sellEnabled = config.get().getBoolean(sellFeaturePath, true)

        if (!pickupEnabled && sellEnabled) {
            config.set(sellFeaturePath, false)

            if (save) {
                config.saveAsync()
            } else {
                config.save()
            }
        }

        syncLoadedDataWithFeatureFlags()
    }

    private fun syncLoadedDataWithFeatureFlags() {
        val pickupEnabled = isPickupFeatureEnabled()
        val sellEnabled = isSellFeatureEnabled()

        userService.getAll().forEach { user ->
            val data = runCatching { user.getOrThrow<AutoPickupData>() }.getOrNull() ?: return@forEach
            var changed = false

            if (!pickupEnabled) {
                if (data.pickup || data.sell) {
                    data.pickup = false
                    data.sell = false
                    changed = true
                }
            } else if (!sellEnabled && data.sell) {
                data.sell = false
                changed = true
            }

            if (changed) {
                userService.save(user)
            }
        }
    }

    private fun reloadHooks(logWarnings: Boolean = false) {
        setupVault(logWarnings)
        setupShopGui(logWarnings)
    }

    private fun notifyMenuStateChanged() {
        SmartInventorySyncRegistry.refresh(plugin, "module:$moduleId")
    }

    private fun setupVault(logWarnings: Boolean) {
        val registration = Bukkit.getServicesManager().getRegistration(Economy::class.java)
        economy = registration?.provider

        if (economy == null && logWarnings) {
            warn("Vault economy not found. AutoSell will be disabled.")
        }
    }

    private fun setupShopGui(logWarnings: Boolean) {
        val eco = economy
        val shopGui = Bukkit.getPluginManager().getPlugin("ShopGUIPlus")

        sellHook = if (eco != null && shopGui != null && shopGui.isEnabled) {
            ShopGUISellHook(eco, this)
        } else {
            if (logWarnings) {
                warn("ShopGUIPlus not found or disabled. AutoSell will be disabled.")
            }
            null
        }
    }

    private fun getLoadedData(uuid: UUID): AutoPickupData? {
        val user = userService.getLoaded(uuid) ?: return null
        return runCatching { user.getOrThrow<AutoPickupData>() }.getOrNull()
    }

    private fun buildFallbackMessage(
        key: String,
        placeholders: Array<out Pair<String, Any>>
    ): String {
        var result = "\u00A7cMissing: $key"

        placeholders.forEach { (placeholder, value) ->
            result = result.replace("{$placeholder}", value.toString())
        }

        return result
    }

    private fun color(text: String?): String {
        return text?.replace("&", "\u00A7") ?: ""
    }

    private fun warn(message: String) {
        plugin.logger.warning("$logPrefix $message")
    }
}
