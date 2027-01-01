package content.bot

import WorldTest
import content.bot.allocation.BotSpawns
import content.bot.allocation.BotWeightedSpawn
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.data.Settings
import world.gregs.voidps.engine.entity.World

class BotAllocationCompatibilityTest : WorldTest() {
    @Test
    fun `All previous minigame allocations coexist with Castle Wars`() {
        val ids = setOf(
            "world", "clan_wars_ffa_safe", "clan_wars_ffa_dangerous", "castle_wars",
            "stealing_creation", "stealing_creation_hard", "barbarian_assault", "nex",
            "poh_hosting_yanille", "poh_hosting_rimmington",
        )
        assertTrue(BotSpawns.ids.containsAll(ids))
        val house = BotSpawns.get("poh_hosting_yanille") as BotWeightedSpawn
        assertEquals(setOf("poh_host", "poh_advertiser", "poh_guest", "poh_social"), house.roles.map { it.id }.toSet())
        assertNotNull(house.config.enabledSetting)
        assertFalse(house.config.restockOnDeath)
        assertTrue(BotSpawns.get("nex").config.fillAreas.isNotEmpty())
        assertFalse(BotSpawns.get("castle_wars").config.restockOnDeath)
    }

    @Test
    fun `Stealing Creation refill honours legacy team size and explicit allocation counts`() {
        val keys = listOf("stealingCreation.botTeamSize", "stealingCreation.botDifficulty", "bots.minigame.stealing_creation.max", "bots.minigame.stealing_creation.count", "bots.minigame.stealing_creation_hard.count")
        val original = keys.associateWith { Settings[it, ""] }
        try {
            Settings.load(mapOf("stealingCreation.botTeamSize" to "16", "stealingCreation.botDifficulty" to "normal", "bots.minigame.stealing_creation.max" to "32", "bots.minigame.stealing_creation.count" to "", "bots.minigame.stealing_creation_hard.count" to ""))
            assertEquals(32, BotSpawns.get("stealing_creation").count)
            assertEquals(0, BotSpawns.get("stealing_creation_hard").count)
            assertTrue(BotSpawns.get("stealing_creation").config.refill)
            Settings.load(mapOf("stealingCreation.botDifficulty" to "hard"))
            assertEquals(0, BotSpawns.get("stealing_creation").count)
            assertEquals(32, BotSpawns.get("stealing_creation_hard").count)
            Settings.load(mapOf("bots.minigame.stealing_creation.max" to "12"))
            assertEquals(12, BotSpawns.get("stealing_creation_hard").count)
            Settings.load(mapOf("bots.minigame.stealing_creation_hard.count" to "0"))
            assertEquals(0, BotSpawns.get("stealing_creation_hard").count)
        } finally {
            Settings.load(original)
        }
    }

    @Test
    fun `Requests remain independent across content manager allocations and can be cancelled`() {
        BotCommands.cancelRequests()
        try {
            BotCommands.request("poh_hosting_rimmington", 4)
            BotCommands.request("nex", 3)
            BotCommands.request("poh_hosting_rimmington", 1)
            assertEquals(5, BotCommands.requested("poh_hosting_rimmington"))
            assertEquals(3, BotCommands.requested("nex"))
            BotCommands.cancelRequests("poh_hosting_rimmington")
            assertEquals(0, BotCommands.requested("poh_hosting_rimmington"))
            assertEquals(3, BotCommands.requested("nex"))
        } finally {
            BotCommands.cancelRequests()
        }
        assertEquals(0, BotCommands.requested("nex"))
    }

    @Test
    fun `Dedicated bots do not consume the configured general world population`() {
        val commands = scripts.filterIsInstance<BotCommands>().single()
        Settings.load(mapOf("bots.count" to "0", "bots.spawnSeconds" to "1"))
        val oldCounter = commands.counter
        BotCommands.request("poh_hosting_yanille", 3)
        try {
            repeat(60) {
                if (BotCommands.requested("poh_hosting_yanille") > 0) {
                    tick()
                    Thread.sleep(5)
                }
            }
            assertEquals(0, BotCommands.requested("poh_hosting_yanille"))
            assertTrue(commands.counter >= oldCounter + 3)
            assertEquals(3, commands.manager.bots.count { it.allocation == "poh_hosting_yanille" })
            assertEquals(0, commands.manager.bots.count { it.allocation == "world" })
            Settings.load(mapOf("bots.count" to "2", "bots.spawnSeconds" to "1"))
            assertEquals(2, BotSpawns.get("world").count)
            assertEquals(1, BotSpawns.get("world").spawnSeconds)
            World.timers.start("bot_allocations")
            repeat(60) {
                if (commands.manager.bots.count { it.allocation == "world" } < 2) {
                    tick()
                    Thread.sleep(5)
                }
            }
            assertEquals(2, commands.manager.bots.count { it.allocation == "world" })
        } finally {
            BotCommands.cancelRequests()
            for (bot in commands.manager.bots.toList()) {
                commands.manager.remove(bot)
            }
            Settings.load(mapOf("bots.count" to "0"))
        }
    }
}
