package content.skill.fishing

import FakeRandom
import WorldTest
import containsMessage
import npcOption
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.data.definition.AnimationDefinitions
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.type.setRandom

internal class FishingTest : WorldTest() {

    @Test
    fun `Fishing gives fish and removes bait`() {
        setRandom(object : FakeRandom() {
            override fun nextInt(until: Int): Int = 0
        })
        val player = createPlayer(emptyTile)
        player.levels.set(Skill.Fishing, 20)
        val fishingSpot = createNPC("fishing_spot_lure_bait_lumbridge", emptyTile.addY(1))
        player.inventory.add("fly_fishing_rod")
        player.inventory.add("feather", 100)

        player.npcOption(fishingSpot, "Lure")
        tickIf { player.inventory.spaces >= 26 }

        assertTrue(player.inventory.count("feather") < 100)
        assertTrue(player.inventory.contains("raw_trout"))
        assertTrue(player.experience.get(Skill.Fishing) > 0)
    }

    @Test
    fun `Clay harpoons catch fish with the class five harpoon's animation`() {
        setRandom(object : FakeRandom() {
            // Enormous fish roll out of 1000 or more
            override fun nextInt(until: Int): Int = if (until >= 1000) 1 else 0
        })
        for (harpoon in listOf("sacred_clay_harpoon", "volatile_clay_harpoon")) {
            val player = createPlayer(emptyTile)
            player.levels.set(Skill.Fishing, 99)
            val fishingSpot = createNPC("fishing_spot_cage_harpoon_catherby", emptyTile.addY(1))
            player.inventory.add(harpoon)

            player.npcOption(fishingSpot, "Harpoon")
            assertEquals(AnimationDefinitions.get("harpoon_class_5_fish").id, AnimationDefinitions.getOrNull("fish_$harpoon")?.id, harpoon)
            tickIf { player.inventory.spaces >= 27 }

            assertTrue(player.inventory.contains("raw_tuna") || player.inventory.contains("raw_swordfish"), harpoon)
            assertTrue(player.containsMessage("You start harpooning fish."), harpoon)
        }
    }
}
