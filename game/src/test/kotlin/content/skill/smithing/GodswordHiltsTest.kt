package content.skill.smithing

import WorldTest
import containsMessage
import itemOnItem
import itemOption
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.data.definition.ItemDefinitions
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.inv.remove
import world.gregs.voidps.engine.inv.restrict.ItemRestrictionRule
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GodswordHiltsTest : WorldTest() {

    @Test
    fun `Fit and dismantle each original godsword using either item order with no Smithing requirement`() {
        val player = createPlayer()
        for (god in listOf("armadyl", "bandos", "saradomin", "zamorak")) {
            val sword = "${god}_godsword"
            val hilt = "${god}_hilt"
            assertTrue(ItemDefinitions.get(sword).options.contains("Dismantle"))
            player.inventory.add("godsword_blade", hilt)
            player.itemOnItem(hilt, "godsword_blade")
            tick()
            assertTrue(player.inventory.contains(sword))
            assertFalse(player.inventory.contains(hilt))
            assertFalse(player.inventory.contains("godsword_blade"))
            player.itemOption("Dismantle", sword)
            tick()
            assertTrue(player.inventory.contains(hilt))
            assertTrue(player.inventory.contains("godsword_blade"))
            assertFalse(player.inventory.contains(sword))
            player.itemOnItem("godsword_blade", hilt)
            tick()
            assertTrue(player.inventory.contains(sword))
            assertFalse(player.inventory.contains(hilt))
            assertFalse(player.inventory.contains("godsword_blade"))
        }
        assertEquals(0.0, player.experience.get(Skill.Smithing))
    }

    @Test
    fun `A full inventory cannot dismantle a godsword but one free slot is sufficient`() {
        val player = createPlayer()
        player.inventory.add("armadyl_godsword")
        repeat(player.inventory.spaces) { player.inventory.add("chocolate_bar") }
        val before = player.inventory.items.copyOf()
        player.itemOption("Dismantle", "armadyl_godsword")
        tick()
        assertTrue(before.contentEquals(player.inventory.items))
        assertTrue(player.containsMessage("one free inventory space"))
        player.inventory.remove("chocolate_bar")
        player.itemOption("Dismantle", "armadyl_godsword")
        tick()
        assertTrue(player.inventory.contains("godsword_blade"))
        assertTrue(player.inventory.contains("armadyl_hilt"))
        assertFalse(player.inventory.contains("armadyl_godsword"))
    }

    @Test
    fun `A full inventory can assemble a godsword because it frees a slot`() {
        val player = createPlayer()
        player.inventory.add("godsword_blade", "bandos_hilt")
        repeat(player.inventory.spaces) { player.inventory.add("chocolate_bar") }
        player.itemOnItem("bandos_hilt", "godsword_blade")
        tick()
        assertTrue(player.inventory.contains("bandos_godsword"))
        assertEquals(1, player.inventory.spaces)
    }

    @Test
    fun `Dismantling consumes only the chosen sword`() {
        val player = createPlayer()
        player.inventory.add("armadyl_godsword", "armadyl_godsword")
        player.itemOption("Dismantle", "armadyl_godsword", slot = 1)
        tick()
        assertEquals("armadyl_godsword", player.inventory[0].id)
        assertEquals(1, player.inventory.count("armadyl_godsword"))
        assertEquals(1, player.inventory.count("armadyl_hilt"))
        assertEquals(1, player.inventory.count("godsword_blade"))
    }

    @Test
    fun `Noted ingredients cannot assemble a godsword`() {
        val player = createPlayer()
        player.inventory.add("godsword_blade_noted", "bandos_hilt")
        val before = player.inventory.items.copyOf()
        player.itemOnItem("bandos_hilt", "godsword_blade_noted")
        tick()
        assertTrue(before.contentEquals(player.inventory.items))
    }

    @Test
    fun `Borrowed godswords never create transferable components`() {
        val player = createPlayer()
        player.inventory.add("armadyl_godsword_lent")
        assertTrue(ItemDefinitions.get("armadyl_godsword_lent").lent)
        val before = player.inventory.items.copyOf()
        // Try a direct item action even if the lent item does not present Dismantle.
        world.gregs.voidps.engine.client.ui.InterfaceApi.itemOption(player, "Dismantle", player.inventory[0], 0)
        tick()
        assertTrue(before.contentEquals(player.inventory.items))
    }

    @Test
    fun `Failed hilt assembly keeps both ingredients`() {
        val player = createPlayer()
        player.inventory.add("godsword_blade", "bandos_hilt")
        player.inventory.itemRule = object : ItemRestrictionRule {
            override fun restricted(id: String) = id == "bandos_godsword"
        }
        player.itemOnItem("godsword_blade", "bandos_hilt")
        tick()
        assertTrue(player.inventory.contains("godsword_blade"))
        assertTrue(player.inventory.contains("bandos_hilt"))
        assertFalse(player.inventory.contains("bandos_godsword"))
    }

    @Test
    fun `Failed second dismantle reward preserves the original sword`() {
        val player = createPlayer()
        player.inventory.add("bandos_godsword")
        player.inventory.itemRule = object : ItemRestrictionRule {
            override fun restricted(id: String) = id == "bandos_hilt"
        }
        player.itemOption("Dismantle", "bandos_godsword")
        tick()
        assertTrue(player.inventory.contains("bandos_godsword"))
        assertFalse(player.inventory.contains("godsword_blade"))
        assertFalse(player.inventory.contains("bandos_hilt"))
    }
}
