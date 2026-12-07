package net.lazz.modules.sharkautopickup.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.menu.ModuleDetailMenu
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.sharkautopickup.service.AutoPickupService
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

class ConfigOptionsMenu(
    private val service: AutoPickupService
) {

    companion object {
        private const val SLOT_DEBUG = 13

        private const val SLOT_RELOAD_CONFIG = 20
        private const val SLOT_STATUS = 22
        private const val SLOT_RELOAD_LANGUAGES = 24

        private const val SLOT_PICKUP_FEATURE = 30
        private const val SLOT_SELL_FEATURE = 32
    }

    fun open(player: Player, moduleId: String, manager: ModuleService) {
        val coreMessages = CoreMessageResolver(manager.plugin)
        val controls = coreMessages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "sharkautopickup_config",
            title = service.getMessage(player.uniqueId, "config_menu.title"),
            items = emptyList(),
            player = player,
            rows = 6,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$moduleId"),
            backMenuAction = { ModuleDetailMenu(manager).open(player, moduleId) },
            closeName = controls.closeName,
            pageName = controls.pageName,
            prevPageName = controls.prevPageName,
            nextPageName = controls.nextPageName,
            backMenuName = controls.backMenuName,
            prevPageLore = controls.prevPageLore,
            nextPageLore = controls.nextPageLore,
            closeLore = controls.closeLore,
            backMenuLore = controls.backMenuLore
        )

        registerButtons(menu, player)
        renderMenu(menu, player)

        menu.open()
    }

    // ================= REGISTER =================

    private fun registerButtons(
        menu: SmartInventory,
        player: Player
    ) {
        menu.setCustomItem(SLOT_DEBUG, buildDebugItem(player)) {
            handleToggleDebug(menu, player)
        }

        menu.setCustomItem(SLOT_RELOAD_CONFIG, buildReloadConfigItem(player)) {
            handleReloadConfig(menu, player)
        }

        menu.setCustomItem(SLOT_RELOAD_LANGUAGES, buildReloadLanguagesItem(player)) {
            handleReloadLanguages(menu, player)
        }

        menu.setCustomItem(SLOT_STATUS, buildStatusItem(player))

        menu.setCustomItem(SLOT_PICKUP_FEATURE, buildPickupFeatureItem(player)) {
            handleTogglePickupFeature(menu, player)
        }

        menu.setCustomItem(SLOT_SELL_FEATURE, buildSellFeatureItem(player)) {
            handleToggleSellFeature(menu, player)
        }
    }

    // ================= RENDER =================

    private fun renderMenu(
        menu: SmartInventory,
        player: Player
    ) {
        menu.updateItem(SLOT_DEBUG, buildDebugItem(player))
        menu.updateItem(SLOT_RELOAD_CONFIG, buildReloadConfigItem(player))
        menu.updateItem(SLOT_RELOAD_LANGUAGES, buildReloadLanguagesItem(player))
        menu.updateItem(SLOT_STATUS, buildStatusItem(player))
        menu.updateItem(SLOT_PICKUP_FEATURE, buildPickupFeatureItem(player))
        menu.updateItem(SLOT_SELL_FEATURE, buildSellFeatureItem(player))
    }

    // ================= ACTIONS =================

    private fun handleToggleDebug(
        menu: SmartInventory,
        player: Player
    ) {
        val enabled = service.toggleDebug()

        player.sendMessage(
            service.getMessage(
                player.uniqueId,
                if (enabled) {
                    "config_menu.messages.debug_enabled"
                } else {
                    "config_menu.messages.debug_disabled"
                }
            )
        )

        renderMenu(menu, player)
    }

    private fun handleReloadConfig(
        menu: SmartInventory,
        player: Player
    ) {
        player.sendMessage(
            service.getMessage(player.uniqueId, "config_menu.messages.config_reloading")
        )

        service.reloadConfigAsync {
            player.sendMessage(
                service.getMessage(player.uniqueId, "config_menu.messages.config_reload_success")
            )
            renderMenu(menu, player)
        }
    }

    private fun handleReloadLanguages(
        menu: SmartInventory,
        player: Player
    ) {
        player.sendMessage(
            service.getMessage(player.uniqueId, "config_menu.messages.lang_reloading")
        )

        service.reloadLanguagesAsync {
            player.sendMessage(
                service.getMessage(player.uniqueId, "config_menu.messages.lang_reload_success")
            )
            renderMenu(menu, player)
        }
    }

    private fun handleTogglePickupFeature(
        menu: SmartInventory,
        player: Player
    ) {
        val enabled = service.togglePickupFeature()

        player.sendMessage(
            service.getMessage(
                player.uniqueId,
                if (enabled) {
                    "config_menu.messages.pickup_feature_enabled"
                } else {
                    "config_menu.messages.pickup_feature_disabled"
                }
            )
        )

        renderMenu(menu, player)
    }

    private fun handleToggleSellFeature(
        menu: SmartInventory,
        player: Player
    ) {
        if (!service.isPickupFeatureEnabled()) {
            player.sendMessage(
                service.getMessage(player.uniqueId, "config_menu.messages.sell_requires_pickup")
            )
            renderMenu(menu, player)
            return
        }

        val enabled = service.toggleSellFeature()

        player.sendMessage(
            service.getMessage(
                player.uniqueId,
                if (enabled) {
                    "config_menu.messages.sell_feature_enabled"
                } else {
                    "config_menu.messages.sell_feature_disabled"
                }
            )
        )

        renderMenu(menu, player)
    }

    // ================= ITEMS =================

    private fun buildStatusItem(player: Player): ItemStack {
        return item(
            material = Material.PAPER,
            name = service.getMessage(player.uniqueId, "config_menu.status.name"),
            lore = service.getMessageList(
                player.uniqueId,
                "config_menu.status.lore",
                "debug" to state(player, service.isDebugEnabled()),
                "pickup" to state(player, service.isPickupFeatureEnabled()),
                "sell" to state(player, service.isSellFeatureEnabled()),
                "economy" to availability(player, service.hasEconomyHook()),
                "shopgui" to availability(player, service.hasSellHook())
            )
        )
    }

    private fun buildDebugItem(player: Player): ItemStack {
        val enabled = service.isDebugEnabled()

        return item(
            material = if (enabled) Material.COMPARATOR else Material.REPEATER,
            name = service.getMessage(player.uniqueId, "config_menu.debug.name"),
            lore = service.getMessageList(
                player.uniqueId,
                if (enabled) {
                    "config_menu.debug.lore.enabled"
                } else {
                    "config_menu.debug.lore.disabled"
                },
                "state" to state(player, enabled)
            )
        )
    }

    private fun buildReloadConfigItem(player: Player): ItemStack {
        return item(
            material = Material.WRITABLE_BOOK,
            name = service.getMessage(player.uniqueId, "config_menu.reload_config.name"),
            lore = service.getMessageList(
                player.uniqueId,
                "config_menu.reload_config.lore"
            )
        )
    }

    private fun buildReloadLanguagesItem(player: Player): ItemStack {
        return item(
            material = Material.ENCHANTED_BOOK,
            name = service.getMessage(player.uniqueId, "config_menu.reload_languages.name"),
            lore = service.getMessageList(
                player.uniqueId,
                "config_menu.reload_languages.lore"
            )
        )
    }

    private fun buildPickupFeatureItem(player: Player): ItemStack {
        val enabled = service.isPickupFeatureEnabled()

        return item(
            material = if (enabled) Material.HOPPER else Material.BARRIER,
            name = service.getMessage(player.uniqueId, "config_menu.pickup_feature.name"),
            lore = service.getMessageList(
                player.uniqueId,
                if (enabled) {
                    "config_menu.pickup_feature.lore.enabled"
                } else {
                    "config_menu.pickup_feature.lore.disabled"
                },
                "state" to state(player, enabled)
            )
        )
    }

    private fun buildSellFeatureItem(player: Player): ItemStack {
        val pickupEnabled = service.isPickupFeatureEnabled()
        val enabled = service.isSellFeatureEnabled()

        val loreKey = when {
            !pickupEnabled -> "config_menu.sell_feature.lore.blocked"
            enabled -> "config_menu.sell_feature.lore.enabled"
            else -> "config_menu.sell_feature.lore.disabled"
        }

        val material = when {
            !pickupEnabled -> Material.GRAY_DYE
            enabled -> Material.EMERALD
            else -> Material.REDSTONE
        }

        return item(
            material = material,
            name = service.getMessage(player.uniqueId, "config_menu.sell_feature.name"),
            lore = service.getMessageList(
                player.uniqueId,
                loreKey,
                "state" to state(player, enabled)
            )
        )
    }

    // ================= HELPERS =================

    private fun state(player: Player, enabled: Boolean): String {
        return service.getMessage(
            player.uniqueId,
            if (enabled) {
                "config_menu.state.enabled"
            } else {
                "config_menu.state.disabled"
            }
        )
    }

    private fun availability(player: Player, enabled: Boolean): String {
        return service.getMessage(
            player.uniqueId,
            if (enabled) {
                "config_menu.state.available"
            } else {
                "config_menu.state.unavailable"
            }
        )
    }

    private fun item(
        material: Material,
        name: String,
        lore: List<String>
    ): ItemStack {
        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(name)
            meta.lore = lore
            itemMeta = meta
        }
    }
}
