package content.skill.smithing

import WorldTest
import interfaceOption
import itemOnObject
import objectOption
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.client.ui.hasOpen
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.level.Level
import world.gregs.voidps.engine.entity.obj.GameObjects
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.equipment
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.network.login.protocol.visual.update.player.EquipSlot
import world.gregs.voidps.type.Tile
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GoldenHammerTest : WorldTest() {

    @Test
    fun `Anvil accepts a carried or equipped golden hammer and uses the gold animation`() {
        for (wielded in listOf(false, true)) {
            val player = createPlayer(Tile(3187, 3426))
            player.levels.set(Skill.Smithing, 99)
            player.goldenHammer(wielded)
            player.inventory.add("bronze_bar")
            val anvil = GameObjects.find(Tile(3188, 3426), "anvil")
            player.itemOnObject(anvil, player.inventory.indexOf("bronze_bar"))
            tick()
            assertTrue(player.hasOpen("smithing"))
            player.interfaceOption("smithing", "dagger_1", "Make 1 Dagger", optionIndex = 0)
            tick(5)
            assertEquals(1, player.inventory.count("bronze_dagger"))
            assertFalse(player.inventory.contains("hammer"))
            assertTrue(player.hasHammer())
            assertEquals("15121", player.hammerAnimation("smith_item", "15121"))
        }
    }

    @Test
    fun `Ordinary warhammers are not smithing tools`() {
        val player = createPlayer(Tile(3187, 3426))
        player.inventory.add("bronze_bar", "iron_warhammer")
        val anvil = GameObjects.find(Tile(3188, 3426), "anvil")
        player.itemOnObject(anvil, player.inventory.indexOf("bronze_bar"))
        tick()
        assertFalse(player.hasOpen("smithing"))
        assertFalse(player.hasHammer())
        assertEquals(1, player.inventory.count("bronze_bar"))
    }

    @Test
    fun `Golden hammer upgrades a spirit shield wielded or carried`() {
        for (wielded in listOf(false, true)) {
            val player = createPlayer(Tile(3200, 3200))
            val anvil = createObject("anvil", player.tile.addY(1))
            player.experience.set(Skill.Prayer, Level.experience(90))
            player.experience.set(Skill.Smithing, Level.experience(85))
            player.inventory.add("blessed_spirit_shield", "divine_sigil")
            player.goldenHammer(wielded)
            player.itemOnObject(anvil, player.inventory.indexOf("divine_sigil"))
            tick(6)
            assertTrue(player.inventory.contains("divine_spirit_shield"))
            assertTrue(player.hasHammer())
            assertEquals(Level.experience(85) + 1800.0, player.experience.get(Skill.Smithing))
        }
    }

    @Test
    fun `Golden hammer opens the Bandos door`() {
        for (wielded in listOf(false, true)) {
            val player = createPlayer(Tile(2851, 5333, 2))
            player.levels.set(Skill.Strength, 70)
            player.goldenHammer(wielded)
            val door = GameObjects.find(Tile(2851, 5333, 2), "godwars_bandos_big_door")
            player.objectOption(door, "Bang")
            tick(4)
            assertEquals(Tile(2850, 5333, 2), player.tile)
        }
    }

    @Test
    fun `Forge all three pairs and complete a godsword blade with the golden hammer`() {
        val pairs = listOf(Triple(1, 2, 3), Triple(1, 3, 2), Triple(2, 3, 1))
        for ((a, b, c) in pairs) {
            val player = createPlayer(Tile(3200, 3200))
            val anvil = createObject("anvil", player.tile.addY(1))
            player.experience.set(Skill.Smithing, Level.experience(80))
            player.goldenHammer(true)
            player.inventory.add("godsword_shard_$a", "godsword_shard_$b")
            val xp = player.experience.get(Skill.Smithing)
            player.itemOnObject(anvil, player.inventory.indexOf("godsword_shard_$a"))
            tick(6)
            val partial = "godsword_shards_${a}_and_$b"
            assertTrue(player.inventory.contains(partial))
            player.inventory.add("godsword_shard_$c")
            assertEquals(xp + 100.0, player.experience.get(Skill.Smithing))
            player.itemOnObject(anvil, player.inventory.indexOf(partial))
            tick(6)
            assertTrue(player.inventory.contains("godsword_blade"))
            assertEquals(xp + 200.0, player.experience.get(Skill.Smithing))
            assertTrue(player.hasHammer())
        }
    }

    @Test
    fun `Godsword blades require level eighty`() {
        val player = createPlayer(Tile(3200, 3200))
        val anvil = createObject("anvil", player.tile.addY(1))
        player.experience.set(Skill.Smithing, Level.experience(79))
        player.goldenHammer(false)
        player.inventory.add("godsword_shard_1", "godsword_shard_2")
        player.itemOnObject(anvil, player.inventory.indexOf("godsword_shard_1"))
        tick(6)
        assertFalse(player.inventory.contains("godsword_shards_1_and_2"))
        assertEquals(1, player.inventory.count("godsword_shard_1"))
        assertEquals(1, player.inventory.count("godsword_shard_2"))
    }

    @Test
    fun `Godsword forging accepts an ordinary hammer but not duplicate shards`() {
        val player = createPlayer(Tile(3200, 3200))
        val anvil = createObject("anvil", player.tile.addY(1))
        player.experience.set(Skill.Smithing, Level.experience(80))
        player.inventory.add("godsword_shard_1", "godsword_shard_1", "hammer")
        player.itemOnObject(anvil, player.inventory.indexOf("godsword_shard_1"))
        tick(6)
        assertEquals(2, player.inventory.count("godsword_shard_1"))
    }

    @Test
    fun `Godsword shards stay intact without a hammer`() {
        val player = createPlayer(Tile(3200, 3200))
        val anvil = createObject("anvil", player.tile.addY(1))
        player.experience.set(Skill.Smithing, Level.experience(80))
        player.inventory.add("godsword_shard_1", "godsword_shard_2")
        player.itemOnObject(anvil, player.inventory.indexOf("godsword_shard_1"))
        tick(6)
        assertFalse(player.inventory.contains("godsword_shards_1_and_2"))
        assertEquals(1, player.inventory.count("godsword_shard_1"))
        assertEquals(1, player.inventory.count("godsword_shard_2"))
    }

    @Test
    fun `A golden hammer and chisel remove the golem throne gems`() {
        val player = createPlayer(Tile(3200, 3200))
        val throne = createObject("golem_throne_withgems", player.tile.addY(1))
        player.goldenHammer(true)
        player.inventory.add("chisel")
        player.itemOnObject(throne, player.inventory.indexOf("chisel"))
        tick(3)
        assertEquals(2, player.inventory.count("ruby"))
        assertEquals(2, player.inventory.count("emerald"))
        assertEquals(2, player.inventory.count("sapphire"))
    }

    private fun Player.goldenHammer(wielded: Boolean) {
        if (wielded) {
            equipment.set(EquipSlot.Weapon.index, "golden_hammer")
        } else {
            inventory.add("golden_hammer")
        }
    }
}
