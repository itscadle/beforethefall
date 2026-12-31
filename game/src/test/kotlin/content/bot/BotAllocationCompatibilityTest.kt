package content.bot

import WorldTest
import content.bot.allocation.BotSpawns
import content.bot.allocation.BotWeightedSpawn
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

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
    fun `Requests remain independent across content manager allocations and can be cancelled`() {
        BotCommands.cancelRequests()
        try {
            BotCommands.request("stealing_creation", 4)
            BotCommands.request("barbarian_assault", 3)
            BotCommands.request("stealing_creation", 1)
            assertEquals(5, BotCommands.requested("stealing_creation"))
            assertEquals(3, BotCommands.requested("barbarian_assault"))
            BotCommands.cancelRequests("stealing_creation")
            assertEquals(0, BotCommands.requested("stealing_creation"))
            assertEquals(3, BotCommands.requested("barbarian_assault"))
        } finally {
            BotCommands.cancelRequests()
        }
        assertEquals(0, BotCommands.requested("barbarian_assault"))
    }
}
