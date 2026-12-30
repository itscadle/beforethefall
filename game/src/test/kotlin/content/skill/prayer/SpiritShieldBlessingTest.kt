package content.skill.prayer

import WorldTest
import containsMessage
import itemOnItem
import itemOnObject
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.level.Level
import world.gregs.voidps.engine.entity.obj.GameObjects
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.type.Tile
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpiritShieldBlessingTest : WorldTest() {

    @Test
    fun `Bless a spirit shield on an altar of Saradomin`() {
        val player = createPlayer(Tile(3244, 3207))
        player.experience.set(Skill.Prayer, Level.experience(85))
        player.inventory.add("spirit_shield")
        player.inventory.add("holy_elixir")

        player.blessOnAltar()

        assertTrue(player.inventory.contains("blessed_spirit_shield"))
        assertFalse(player.inventory.contains("spirit_shield"))
        assertFalse(player.inventory.contains("holy_elixir"))
        assertEquals(Level.experience(85) + 1500.0, player.experience.get(Skill.Prayer))
    }

    @Test
    fun `Blessing a spirit shield needs eighty five prayer`() {
        val player = createPlayer(Tile(3244, 3207))
        player.experience.set(Skill.Prayer, Level.experience(84))
        player.inventory.add("spirit_shield")
        player.inventory.add("holy_elixir")

        player.blessOnAltar()

        assertFalse(player.inventory.contains("blessed_spirit_shield"))
        assertTrue(player.inventory.contains("spirit_shield"))
        assertTrue(player.inventory.contains("holy_elixir"))
    }

    @Test
    fun `Blessing a spirit shield needs a holy elixir`() {
        val player = createPlayer(Tile(3244, 3207))
        player.experience.set(Skill.Prayer, Level.experience(85))
        player.inventory.add("spirit_shield")

        player.blessOnAltar()

        assertFalse(player.inventory.contains("blessed_spirit_shield"))
        assertTrue(player.inventory.contains("spirit_shield"))
    }

    @Test
    fun `Holy elixir and spirit shield can be combined directly at a Saradomin altar in either order`() {
        for (reverse in listOf(false, true)) {
            val player = createPlayer(Tile(3244, 3206))
            val altar = GameObjects.find(Tile(3243, 3206), "prayer_altar_lumbridge")
            player.experience.set(Skill.Prayer, Level.experience(85))
            player.inventory.add("spirit_shield", "holy_elixir")
            if (reverse) {
                player.itemOnItem("spirit_shield", "holy_elixir")
            } else {
                player.itemOnItem("holy_elixir", "spirit_shield")
            }
            tick(2)
            assertTrue(player.inventory.contains("blessed_spirit_shield"))
            assertFalse(player.inventory.contains("spirit_shield"))
            assertFalse(player.inventory.contains("holy_elixir"))
            assertEquals(Level.experience(85) + 1500.0, player.experience.get(Skill.Prayer))
            assertEquals("prayer_altar_lumbridge", altar.id)
        }
    }

    @Test
    fun `Combining items away from a Saradomin altar preserves both`() {
        val player = createPlayer(Tile(3200, 3200))
        createObject("prayer_altar_lumbridge", player.tile.addX(4))
        player.experience.set(Skill.Prayer, Level.experience(85))
        player.inventory.add("spirit_shield", "holy_elixir")
        player.itemOnItem("holy_elixir", "spirit_shield")
        tick(2)
        assertTrue(player.containsMessage("altar of Saradomin"))
        assertTrue(player.inventory.contains("spirit_shield"))
        assertTrue(player.inventory.contains("holy_elixir"))
        assertEquals(Level.experience(85), player.experience.get(Skill.Prayer))
    }

    @Test
    fun `Chaos altars do not bless spirit shields`() {
        val player = createPlayer(Tile(3200, 3200))
        createObject("prayer_altar_chaos_varrock", player.tile.addX(1))
        player.experience.set(Skill.Prayer, Level.experience(85))
        player.inventory.add("spirit_shield", "holy_elixir")
        player.itemOnItem("holy_elixir", "spirit_shield")
        tick(2)
        assertTrue(player.inventory.contains("spirit_shield"))
        assertTrue(player.inventory.contains("holy_elixir"))
        assertFalse(player.inventory.contains("blessed_spirit_shield"))
    }

    @Test
    fun `Direct combination also requires eighty five base prayer`() {
        val player = createPlayer(Tile(3244, 3206))
        player.experience.set(Skill.Prayer, Level.experience(84))
        player.inventory.add("spirit_shield", "holy_elixir")
        player.itemOnItem("holy_elixir", "spirit_shield")
        tick(2)
        assertTrue(player.containsMessage("Prayer level of 85"))
        assertTrue(player.inventory.contains("spirit_shield"))
        assertTrue(player.inventory.contains("holy_elixir"))
        assertFalse(player.inventory.contains("blessed_spirit_shield"))
    }

    private fun Player.blessOnAltar() {
        val altar = GameObjects.find(Tile(3243, 3206), "prayer_altar_lumbridge")
        itemOnObject(altar, inventory.indexOf("spirit_shield"))
        tick(2)
    }
}
