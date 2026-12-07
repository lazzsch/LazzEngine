package net.lazz.modules.voxypoints.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.menu.ModuleDetailMenu
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.voxypoints.VoxyPointsMessages
import net.lazz.modules.voxypoints.menu.hologram.HologramConfigMenu
import net.lazz.modules.voxypoints.service.VoxyPointsApi
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack
import java.util.Locale

class ConfigOptionsMenu(
    private val messages: VoxyPointsMessages,
    private val api: VoxyPointsApi
) {

    companion object {
        private const val SLOT_STATUS = 4
        private const val SLOT_DEBUG = 20
        private const val SLOT_VERBOSE = 22
        private const val SLOT_SHOP = 24
        private const val SLOT_ECONOMY = 30
        private const val SLOT_SHOP_SETTINGS = 32
    }

    fun open(player: Player, moduleId: String, manager: ModuleService) {
        val controls = CoreMessageResolver(manager.plugin).smartInventory(player)

        val menu = SmartInventory(
            holderName = "voxypoints_config",
            title = messages.message(player, "config_menu.title"),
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

        registerItems(menu, player, moduleId, manager)
        val reservedSlots = mutableSetOf(
            SLOT_STATUS,
            SLOT_DEBUG,
            SLOT_VERBOSE,
            SLOT_SHOP,
            SLOT_ECONOMY,
            SLOT_SHOP_SETTINGS
        )
        reservedSlots.addAll(VoxyPointsMenuStyle.footerSlots(menu.rows))

        VoxyPointsMenuStyle.applyBackdrop(menu, reservedSlots)
        renderMenu(menu, player)
        menu.open()
    }

    private fun registerItems(
        menu: SmartInventory,
        player: Player,
        moduleId: String,
        manager: ModuleService
    ) {
        menu.setCustomItem(SLOT_STATUS, { buildStatusItem(player) })

        menu.setCustomItem(SLOT_DEBUG, { buildDebugItem(player) }) {
            val enabled = api.toggleDebug()

            player.sendMessage(
                messages.message(
                    player,
                    if (enabled) "config_menu.messages.debug_enabled" else "config_menu.messages.debug_disabled"
                )
            )

            renderMenu(menu, player)
        }

        menu.setCustomItem(SLOT_VERBOSE, { buildVerboseItem(player) }) {
            val enabled = api.toggleVerbose()

            player.sendMessage(
                messages.message(
                    player,
                    if (enabled) "config_menu.messages.verbose_enabled" else "config_menu.messages.verbose_disabled"
                )
            )

            renderMenu(menu, player)
        }

        menu.setCustomItem(SLOT_SHOP, { buildShopItem(player) }) {
            val enabled = api.toggleShopEnabled()

            player.sendMessage(
                messages.message(
                    player,
                    if (enabled) "config_menu.messages.shop_enabled" else "config_menu.messages.shop_disabled"
                )
            )

            renderMenu(menu, player)
        }

        menu.setCustomItem(SLOT_ECONOMY, { buildEconomySettingsItem(player) }) {
            player.closeInventory()
            Bukkit.getScheduler().runTask(api.plugin, Runnable {
                EconomyConfigMenu(messages, api).open(player, moduleId, manager)
            })
        }

        menu.setCustomItem(SLOT_SHOP_SETTINGS, { buildShopSettingsItem(player) }) {
            player.closeInventory()
            Bukkit.getScheduler().runTask(api.plugin, Runnable {
                ShopConfigMenu(messages, api).open(player, moduleId, manager)
            })
        }

        menu.setControlItem(SmartInventory.SlotType.LEFT_1, { buildReloadConfigItem(player) }) { click ->
            if (click.click != ClickType.SHIFT_LEFT && click.click != ClickType.SHIFT_RIGHT) {
                player.sendMessage(messages.message(player, "config_menu.messages.shift_required"))
                return@setControlItem
            }

            player.sendMessage(messages.message(player, "config_menu.messages.config_reloading"))
            api.reloadConfig()
            player.sendMessage(messages.message(player, "config_menu.messages.config_reload_success"))
        }

        menu.setControlItem(SmartInventory.SlotType.RIGHT_1, { buildReloadLanguagesItem(player) }) { click ->
            if (click.click != ClickType.SHIFT_LEFT && click.click != ClickType.SHIFT_RIGHT) {
                player.sendMessage(messages.message(player, "config_menu.messages.shift_required"))
                return@setControlItem
            }

            player.sendMessage(messages.message(player, "config_menu.messages.lang_reloading"))
            api.reloadLanguages()
            player.sendMessage(messages.message(player, "config_menu.messages.lang_reload_success"))
        }
    }

    private fun renderMenu(
        menu: SmartInventory,
        player: Player
    ) {
        menu.updateItem(SLOT_STATUS, buildStatusItem(player))
        menu.updateItem(SLOT_DEBUG, buildDebugItem(player))
        menu.updateItem(SLOT_VERBOSE, buildVerboseItem(player))
        menu.updateItem(SLOT_SHOP, buildShopItem(player))
        menu.updateItem(SLOT_ECONOMY, buildEconomySettingsItem(player))
        menu.updateItem(SLOT_SHOP_SETTINGS, buildShopSettingsItem(player))
    }

    private fun buildStatusItem(player: Player): ItemStack {
        return item(
            material = Material.PAPER,
            name = messages.message(player, "config_menu.status.name"),
            lore = messages.messageList(
                player,
                "config_menu.status.lore",
                "debug" to state(player, api.isDebugEnabled()),
                "verbose" to state(player, api.isVerboseEnabled()),
                "shop" to state(player, api.isShopEnabled()),
                "start_balance" to formatBalance(api.getStartBalance())
            )
        )
    }

    private fun buildDebugItem(player: Player): ItemStack {
        val enabled = api.isDebugEnabled()

        return item(
            material = if (enabled) Material.COMPARATOR else Material.REPEATER,
            name = messages.message(player, "config_menu.debug.name"),
            lore = messages.messageList(
                player,
                if (enabled) "config_menu.debug.lore.enabled" else "config_menu.debug.lore.disabled",
                "state" to state(player, enabled)
            )
        )
    }

    private fun buildVerboseItem(player: Player): ItemStack {
        val enabled = api.isVerboseEnabled()

        return item(
            material = if (enabled) Material.GLOW_INK_SAC else Material.INK_SAC,
            name = messages.message(player, "config_menu.verbose.name"),
            lore = messages.messageList(
                player,
                if (enabled) "config_menu.verbose.lore.enabled" else "config_menu.verbose.lore.disabled",
                "state" to state(player, enabled)
            )
        )
    }

    private fun buildShopItem(player: Player): ItemStack {
        val enabled = api.isShopEnabled()

        return item(
            material = if (enabled) Material.EMERALD_BLOCK else Material.REDSTONE_BLOCK,
            name = messages.message(player, "config_menu.shop.name"),
            lore = messages.messageList(
                player,
                if (enabled) "config_menu.shop.lore.enabled" else "config_menu.shop.lore.disabled",
                "state" to state(player, enabled)
            )
        )
    }

    private fun buildEconomySettingsItem(player: Player): ItemStack {
        return item(
            material = Material.EMERALD,
            name = messages.message(player, "config_menu.economy_settings.name"),
            lore = messages.messageList(
                player,
                "config_menu.economy_settings.lore",
                "start_balance" to formatBalance(api.getStartBalance())
            )
        )
    }

    private fun buildShopSettingsItem(player: Player): ItemStack {
        return item(
            material = Material.CHEST,
            name = messages.message(player, "config_menu.shop_settings.name"),
            lore = messages.messageList(player, "config_menu.shop_settings.lore")
        )
    }

    private fun buildReloadConfigItem(player: Player): ItemStack {
        return item(
            material = Material.WRITABLE_BOOK,
            name = messages.message(player, "config_menu.reload_config.name"),
            lore = messages.messageList(player, "config_menu.reload_config.lore")
        )
    }

    private fun buildReloadLanguagesItem(player: Player): ItemStack {
        return item(
            material = Material.ENCHANTED_BOOK,
            name = messages.message(player, "config_menu.reload_languages.name"),
            lore = messages.messageList(player, "config_menu.reload_languages.lore")
        )
    }

    private fun state(player: Player, enabled: Boolean): String {
        return messages.message(
            player,
            if (enabled) "config_menu.state.enabled" else "config_menu.state.disabled"
        )
    }

    private fun formatBalance(value: Int): String {
        return String.format(Locale.US, "%,d", value).replace(',', '.')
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
