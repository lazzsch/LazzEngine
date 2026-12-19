package net.lazz.core.services.module.menu

import net.lazz.api.module.ModuleContext
import net.lazz.api.module.ModuleMenuButton
import net.lazz.core.api.ApiModuleMenuButtonAdapter
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.menu.registry.ModuleMenuButtonRegistry
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack
import org.mockito.Mockito.mock
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ModuleMenuButtonRegistryTest {

    @AfterTest
    fun cleanup() {
        ModuleMenuButtonRegistry.clear()
    }

    @Test
    fun `api button adapter renders and clicks with the module context`() {
        val moduleContext = mock(ModuleContext::class.java)
        val player = mock(Player::class.java)
        val manager = mock(ModuleService::class.java)
        val icon = mock(ItemStack::class.java)
        var clickedWith: Triple<String, ModuleContext, ClickType>? = null

        val apiButton = object : ModuleMenuButton {
            override fun slot(): Int = 12

            override fun item(player: Player, moduleId: String, context: ModuleContext): ItemStack {
                assertSame(moduleContext, context)
                assertEquals("voxyholograms", moduleId)
                return icon
            }

            override fun click(
                player: Player,
                moduleId: String,
                context: ModuleContext,
                click: ClickType
            ) {
                clickedWith = Triple(moduleId, context, click)
            }
        }

        val adapter = ApiModuleMenuButtonAdapter(moduleContext, apiButton)
        ModuleMenuButtonRegistry.register("VoxyHolograms", adapter)

        val registered = ModuleMenuButtonRegistry.get("voxyholograms").single()
        assertSame(adapter, registered)
        assertEquals(12, registered.slot())
        assertSame(icon, registered.item(player, "voxyholograms", manager))

        registered.click(player, "voxyholograms", manager, ClickType.RIGHT)
        val clicked = clickedWith
        assertTrue(clicked != null)
        assertEquals("voxyholograms", clicked.first)
        assertSame(moduleContext, clicked.second)
        assertEquals(ClickType.RIGHT, clicked.third)
    }

    @Test
    fun `duplicate slot registrations are ignored and individual buttons can be removed`() {
        val moduleContext = mock(ModuleContext::class.java)
        val buttonA = adapter(moduleContext, slot = 12)
        val buttonASecond = adapter(moduleContext, slot = 12)
        val buttonB = adapter(moduleContext, slot = 16)

        ModuleMenuButtonRegistry.register("voxyholograms", buttonA)
        ModuleMenuButtonRegistry.register("voxyholograms", buttonASecond)
        ModuleMenuButtonRegistry.register("voxyholograms", buttonB)

        assertEquals(listOf(buttonA, buttonB), ModuleMenuButtonRegistry.get("voxyholograms"))

        ModuleMenuButtonRegistry.unregister("voxyholograms", buttonA)

        assertEquals(listOf(buttonB), ModuleMenuButtonRegistry.get("voxyholograms"))

        ModuleMenuButtonRegistry.unregisterAll("voxyholograms")
        assertTrue(ModuleMenuButtonRegistry.get("voxyholograms").isEmpty())
    }

    private fun adapter(
        moduleContext: ModuleContext,
        slot: Int
    ): ApiModuleMenuButtonAdapter {
        val button = object : ModuleMenuButton {
            override fun slot(): Int = slot

            override fun item(player: Player, moduleId: String, context: ModuleContext): ItemStack =
                mock(ItemStack::class.java)

            override fun click(
                player: Player,
                moduleId: String,
                context: ModuleContext,
                click: ClickType
            ) = Unit
        }
        return ApiModuleMenuButtonAdapter(moduleContext, button)
    }
}
