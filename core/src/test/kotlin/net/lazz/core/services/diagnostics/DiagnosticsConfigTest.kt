package net.lazz.core.services.diagnostics

import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.ServerEnvironment
import net.lazz.core.Core
import net.lazz.core.services.file.FileObject
import net.lazz.core.services.file.FileService
import org.bukkit.configuration.file.YamlConfiguration
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DiagnosticsConfigTest {

    @Test
    fun `server identity in-game notifications and message updates are loaded`() {
        val yaml = YamlConfiguration().apply {
            set("server.id", "dayz-survival-01")
            set("server.name", "DayZ Survival #01")
            set("server.network", "VoxyGames")
            set("server.environment", "PRODUCTION")
            set("server.region", "EU-West")
            set("server.instance-id", "survival-eu-01")
            set("server.description", "Survival instance")
            set("diagnostics.enabled", true)
            set("diagnostics.capture.minimum-severity", "INFO")
            set("diagnostics.notifications.in-game.enabled", true)
            set("diagnostics.notifications.in-game.chat", false)
            set("diagnostics.notifications.in-game.action-bar", true)
            set("diagnostics.notifications.in-game.sound", false)
            set("diagnostics.notifications.in-game.minimum-severity", "ERROR")
            set("diagnostics.notifications.in-game.cooldown-seconds", 15)
            set("diagnostics.notifications.in-game.notify-on-login", false)
            set("diagnostics.discord.message-updates.enabled", false)
            set("diagnostics.discord.message-updates.interval-seconds", 120)
        }
        val fileObject = mock(FileObject::class.java) as FileObject<YamlConfiguration>
        `when`(fileObject.ensureDefaults(false)).thenReturn(fileObject)
        `when`(fileObject.yaml()).thenReturn(yaml)
        val fileService = mock(FileService::class.java)
        `when`(fileService.getYaml("diagnostics.yml")).thenReturn(fileObject)
        val core = mock(Core::class.java)
        `when`(core.fileService).thenReturn(fileService)

        val config = DiagnosticsConfig.load(core)

        assertEquals("dayz-survival-01", config.server.id)
        assertEquals("DayZ Survival #01", config.server.name)
        assertEquals("VoxyGames", config.server.network)
        assertEquals(ServerEnvironment.PRODUCTION, config.server.environment)
        assertEquals("EU-West", config.server.region)
        assertEquals("survival-eu-01", config.server.instanceId)
        assertEquals(DiagnosticSeverity.INFO, config.captureMinimumSeverity)
        assertTrue(config.inGame.enabled)
        assertFalse(config.inGame.chat)
        assertTrue(config.inGame.actionBar)
        assertFalse(config.inGame.sound)
        assertEquals(DiagnosticSeverity.ERROR, config.inGame.minimumSeverity)
        assertEquals(15L, config.inGame.cooldownSeconds)
        assertFalse(config.inGame.notifyOnLogin)
        assertFalse(config.discordMessageUpdates)
        assertEquals(120L, config.discordUpdateIntervalSeconds)
    }
}
