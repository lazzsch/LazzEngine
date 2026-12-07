package net.lazz.modules.voxypoints.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.voxypoints.VoxyPointsMessages
import net.lazz.modules.voxypoints.menu.hologram.HologramConfigMenu
import net.lazz.modules.voxypoints.service.VoxyPointsApi
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack
import java.util.Locale

class ShopConfigMenu(
    private val messages: VoxyPointsMessages,
    private val api: VoxyPointsApi
) {

    companion object {
        private const val SLOT_STATUS = 4
        private const val SLOT_NAME = 19
        private const val SLOT_HOLOGRAM = 21
        private const val SLOT_LOCATION = 23
        private const val SLOT_REFRESH_NPC = 25
        private const val SLOT_SPAWN_DISTANCE = 29
        private const val SLOT_HOLOGRAM_SETTINGS = 31
        private const val SLOT_DESPAWN_DISTANCE = 33
    }

    fun open(player: Player, moduleId: String, manager: ModuleService) {
        val controls = CoreMessageResolver(manager.plugin).smartInventory(player)

        val menu = SmartInventory(
            holderName = "voxypoints_shop",
            title = messages.message(player, "config_menu.shop_menu.title"),
            items = emptyList(),
            player = player,
            rows = 6,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$moduleId"),
            backMenuAction = { ConfigOptionsMenu(messages, api).open(player, moduleId, manager) },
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
            SLOT_NAME,
            SLOT_HOLOGRAM,
            SLOT_LOCATION,
            SLOT_REFRESH_NPC,
            SLOT_SPAWN_DISTANCE,
            SLOT_HOLOGRAM_SETTINGS,
            SLOT_DESPAWN_DISTANCE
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

        menu.setCustomItem(SLOT_NAME, { buildNameItem(player) }) {
            promptName(player, moduleId, manager)
        }

        menu.setCustomItem(SLOT_HOLOGRAM, { buildHologramItem(player) }) {
            val enabled = api.toggleNpcHologramEnabled()

            player.sendMessage(
                messages.message(
                    player,
                    if (enabled) "config_menu.messages.hologram_enabled" else "config_menu.messages.hologram_disabled"
                )
            )

            renderMenu(menu, player)
        }

        menu.setCustomItem(SLOT_LOCATION, { buildLocationItem(player) }) {
            saveLocation(player, menu)
        }

        menu.setCustomItem(SLOT_REFRESH_NPC, { buildReloadNpcItem(player) }) {
            player.sendMessage(messages.message(player, "config_menu.messages.npc_reloading"))
            api.refreshNpc()
            player.sendMessage(messages.message(player, "config_menu.messages.npc_reload_success"))
            renderMenu(menu, player)
        }

        menu.setCustomItem(SLOT_SPAWN_DISTANCE, { buildSpawnDistanceItem(player) }) { click ->
            when (click.click) {
                ClickType.LEFT -> adjustSpawnDistance(player, menu, 1.0)
                ClickType.RIGHT -> adjustSpawnDistance(player, menu, -1.0)
                ClickType.SHIFT_LEFT -> adjustSpawnDistance(player, menu, 5.0)
                ClickType.SHIFT_RIGHT -> adjustSpawnDistance(player, menu, -5.0)
                ClickType.MIDDLE -> promptSpawnDistance(player, moduleId, manager)
                else -> Unit
            }
        }

        menu.setCustomItem(SLOT_HOLOGRAM_SETTINGS, { buildHologramSettingsItem(player) }) {
            player.closeInventory()
            Bukkit.getScheduler().runTask(api.plugin, Runnable {
                HologramConfigMenu(messages, api).open(player, moduleId, manager)
            })
        }

        menu.setCustomItem(SLOT_DESPAWN_DISTANCE, { buildDespawnDistanceItem(player) }) { click ->
            when (click.click) {
                ClickType.LEFT -> adjustDespawnDistance(player, menu, 1.0)
                ClickType.RIGHT -> adjustDespawnDistance(player, menu, -1.0)
                ClickType.SHIFT_LEFT -> adjustDespawnDistance(player, menu, 5.0)
                ClickType.SHIFT_RIGHT -> adjustDespawnDistance(player, menu, -5.0)
                ClickType.MIDDLE -> promptDespawnDistance(player, moduleId, manager)
                else -> Unit
            }
        }
    }

    private fun renderMenu(
        menu: SmartInventory,
        player: Player
    ) {
        menu.updateItem(SLOT_STATUS, buildStatusItem(player))
        menu.updateItem(SLOT_NAME, buildNameItem(player))
        menu.updateItem(SLOT_HOLOGRAM, buildHologramItem(player))
        menu.updateItem(SLOT_LOCATION, buildLocationItem(player))
        menu.updateItem(SLOT_REFRESH_NPC, buildReloadNpcItem(player))
        menu.updateItem(SLOT_SPAWN_DISTANCE, buildSpawnDistanceItem(player))
        menu.updateItem(SLOT_HOLOGRAM_SETTINGS, buildHologramSettingsItem(player))
        menu.updateItem(SLOT_DESPAWN_DISTANCE, buildDespawnDistanceItem(player))
    }

    private fun buildStatusItem(player: Player): ItemStack {
        return item(
            material = Material.PAPER,
            name = messages.message(player, "config_menu.shop_menu.status.name"),
            lore = messages.messageList(
                player,
                "config_menu.shop_menu.status.lore",
                "shop" to state(player, api.isShopEnabled()),
                "hologram" to state(player, api.isNpcHologramEnabled()),
                "npc_name" to colorize(api.getNpcName()),
                "location" to formatLocation(player, api.getNpcLocation()),
                "spawn_distance" to formatDistance(api.getNpcSpawnDistance()),
                "despawn_distance" to formatDistance(api.getNpcDespawnDistance())
            )
        )
    }

    private fun buildNameItem(player: Player): ItemStack {
        return item(
            material = Material.NAME_TAG,
            name = messages.message(player, "config_menu.shop_menu.name.name"),
            lore = messages.messageList(
                player,
                "config_menu.shop_menu.name.lore",
                "npc_name" to colorize(api.getNpcName())
            )
        )
    }

    private fun buildLocationItem(player: Player): ItemStack {
        return item(
            material = Material.COMPASS,
            name = messages.message(player, "config_menu.shop_menu.location.name"),
            lore = messages.messageList(
                player,
                "config_menu.shop_menu.location.lore",
                "location" to formatLocation(player, api.getNpcLocation())
            )
        )
    }

    private fun buildHologramItem(player: Player): ItemStack {
        val enabled = api.isNpcHologramEnabled()
        val language = api.getPlayerLanguage(player)

        return item(
            material = if (enabled) Material.ARMOR_STAND else Material.PAPER,
            name = messages.message(player, "config_menu.hologram.name"),
            lore = messages.messageList(
                player,
                if (enabled) "config_menu.hologram.lore.enabled" else "config_menu.hologram.lore.disabled",
                "state" to state(player, enabled),
                "lines" to api.getNpcHologramLineCount(language),
                "language" to formatLanguage(language),
                "available" to state(player, api.isNpcHologramAvailable())
            )
        )
    }

    private fun buildReloadNpcItem(player: Player): ItemStack {
        return item(
            material = Material.CLOCK,
            name = messages.message(player, "config_menu.shop_menu.reload_npc.name"),
            lore = messages.messageList(player, "config_menu.shop_menu.reload_npc.lore")
        )
    }

    private fun buildHologramSettingsItem(player: Player): ItemStack {
        val offset = formatOffset(api.getNpcHologramOffset())
        val language = api.getPlayerLanguage(player)
        val lines = api.getNpcHologramLineCount(language)
        val available = state(player, api.isNpcHologramAvailable())

        return item(
            material = Material.WRITABLE_BOOK,
            name = messages.message(player, "config_menu.hologram_settings.name"),
            lore = messages.messageList(
                player,
                "config_menu.hologram_settings.lore",
                "offset" to offset,
                "lines" to lines,
                "language" to formatLanguage(language),
                "available" to available
            )
        )
    }

    private fun buildSpawnDistanceItem(player: Player): ItemStack {
        return item(
            material = Material.ARROW,
            name = messages.message(player, "config_menu.shop_menu.spawn_distance.name"),
            lore = messages.messageList(
                player,
                "config_menu.shop_menu.spawn_distance.lore",
                "spawn_distance" to formatDistance(api.getNpcSpawnDistance())
            )
        )
    }

    private fun buildDespawnDistanceItem(player: Player): ItemStack {
        return item(
            material = Material.SPECTRAL_ARROW,
            name = messages.message(player, "config_menu.shop_menu.despawn_distance.name"),
            lore = messages.messageList(
                player,
                "config_menu.shop_menu.despawn_distance.lore",
                "despawn_distance" to formatDistance(api.getNpcDespawnDistance())
            )
        )
    }

    private fun promptName(
        player: Player,
        moduleId: String,
        manager: ModuleService
    ) {
        player.closeInventory()
        api.requestInput(
            player,
            messages.message(player, "config_menu.shop_menu.name.prompt")
        ) { actor, raw ->
            val value = api.setNpcName(raw)
            actor.sendMessage(
                messages.message(
                    actor,
                    "config_menu.messages.npc_name_updated",
                    "npc_name" to colorize(value)
                )
            )

            Bukkit.getScheduler().runTask(api.plugin, Runnable {
                open(actor, moduleId, manager)
            })
        }
    }

    private fun saveLocation(
        player: Player,
        menu: SmartInventory
    ) {
        if (!api.setNpcLocation(player)) {
            player.sendMessage(messages.message(player, "shop.npc_invalid"))
            return
        }

        player.sendMessage(messages.message(player, "config_menu.messages.npc_location_updated"))
        renderMenu(menu, player)
    }

    private fun adjustSpawnDistance(
        player: Player,
        menu: SmartInventory,
        delta: Double
    ) {
        val value = api.setNpcSpawnDistance(api.getNpcSpawnDistance() + delta)
        player.sendMessage(
            messages.message(
                player,
                "config_menu.messages.npc_spawn_distance_updated",
                "spawn_distance" to formatDistance(value)
            )
        )
        renderMenu(menu, player)
    }

    private fun adjustDespawnDistance(
        player: Player,
        menu: SmartInventory,
        delta: Double
    ) {
        val value = api.setNpcDespawnDistance(api.getNpcDespawnDistance() + delta)
        player.sendMessage(
            messages.message(
                player,
                "config_menu.messages.npc_despawn_distance_updated",
                "despawn_distance" to formatDistance(value)
            )
        )
        renderMenu(menu, player)
    }

    private fun promptSpawnDistance(
        player: Player,
        moduleId: String,
        manager: ModuleService
    ) {
        promptDistance(
            player = player,
            moduleId = moduleId,
            manager = manager,
            promptKey = "config_menu.shop_menu.spawn_distance.prompt",
            apply = { value ->
                val distance = api.setNpcSpawnDistance(value)
                player.sendMessage(
                    messages.message(
                        player,
                        "config_menu.messages.npc_spawn_distance_updated",
                        "spawn_distance" to formatDistance(distance)
                    )
                )
            }
        )
    }

    private fun promptDespawnDistance(
        player: Player,
        moduleId: String,
        manager: ModuleService
    ) {
        promptDistance(
            player = player,
            moduleId = moduleId,
            manager = manager,
            promptKey = "config_menu.shop_menu.despawn_distance.prompt",
            apply = { value ->
                val distance = api.setNpcDespawnDistance(value)
                player.sendMessage(
                    messages.message(
                        player,
                        "config_menu.messages.npc_despawn_distance_updated",
                        "despawn_distance" to formatDistance(distance)
                    )
                )
            }
        )
    }

    private fun promptDistance(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        promptKey: String,
        apply: (Double) -> Unit
    ) {
        player.closeInventory()
        api.requestInput(
            player,
            messages.message(player, promptKey)
        ) { actor, raw ->
            val normalized = raw.replace(',', '.').trim()
            val value = normalized.toDoubleOrNull()

            if (value == null) {
                actor.sendMessage(messages.message(actor, "config_menu.messages.invalid_number"))
            } else {
                apply(value)
            }

            Bukkit.getScheduler().runTask(api.plugin, Runnable {
                open(actor, moduleId, manager)
            })
        }
    }

    private fun formatLocation(
        player: Player,
        location: Location?
    ): String {
        if (location == null || location.world == null) {
            return messages.message(player, "config_menu.state.not_set")
        }

        return String.format(
            Locale.US,
            "%s (%.2f, %.2f, %.2f)",
            location.world!!.name,
            location.x,
            location.y,
            location.z
        )
    }

    private fun formatDistance(value: Double): String {
        return String.format(Locale.US, "%.2f", value)
    }

    private fun formatOffset(value: Double): String {
        return formatDistance(value)
    }

    private fun formatLanguage(language: String): String {
        return language.trim().lowercase(Locale.ROOT).replace('_', '-').uppercase(Locale.ROOT)
    }

    private fun colorize(value: String): String {
        return ChatColor.translateAlternateColorCodes('&', value)
    }

    private fun state(player: Player, enabled: Boolean): String {
        return messages.message(
            player,
            if (enabled) "config_menu.state.enabled" else "config_menu.state.disabled"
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
