package content.skill.ranged.ammo

import WorldTest
import content.bot.behaviour.loadout.addBotItem
import content.bot.behaviour.loadout.botItem
import content.skill.melee.weapon.weapon
import content.skill.ranged.ammo
import kotlinx.coroutines.test.runTest
import messages
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.client.ui.InterfaceApi
import world.gregs.voidps.engine.client.ui.ItemOption
import world.gregs.voidps.engine.entity.character.mode.combat.CombatApi
import world.gregs.voidps.engine.entity.character.player.equip.equipped
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.level.Level
import world.gregs.voidps.engine.entity.item.Item
import world.gregs.voidps.engine.entity.item.slot
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.equipment
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.network.login.protocol.visual.update.player.EquipSlot
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChaoticCrossbowAmmoTest : WorldTest() {
    @Test
    fun `Glove and shield switches preserve chaotic crossbow charges and ruby bolt compatibility`() {
        val player = createPlayer(emptyTile)
        val target = createNPC("giant_rat", emptyTile.addY(4))
        for (skill in listOf(Skill.Ranged, Skill.Defence, Skill.Dungeoneering, Skill.Prayer)) {
            player.experience.set(skill, Level.experience(skill, 99))
            player.levels.set(skill, 99)
        }
        player.equipment.transaction {
            set(EquipSlot.Weapon.index, Item("chaotic_crossbow", 12345))
            set(EquipSlot.Shield.index, Item("divine_spirit_shield"))
            set(EquipSlot.Ammo.index, Item("ruby_bolts_e", 100))
        }
        player.inventory.add("boxing_gloves_blue")
        for (id in listOf("boxing_gloves_blue", "chaotic_crossbow", "divine_spirit_shield")) {
            val slot = player.inventory.indexOf(id)
            assertTrue(slot >= 0, "$id should be available for normal equipping")
            runTest { InterfaceApi.itemOption(player, ItemOption(player.inventory[slot], slot, "inventory", "Equip")) }
            if (id == "boxing_gloves_blue") {
                assertEquals(id, player.equipped(EquipSlot.Weapon).id)
                assertEquals(12345, player.inventory[player.inventory.indexOf("chaotic_crossbow")].rawValue())
            }
        }
        assertEquals("chaotic_crossbow", player.weapon.id)
        assertEquals(12345, player.equipped(EquipSlot.Weapon).rawValue())
        assertEquals("divine_spirit_shield", player.equipped(EquipSlot.Shield).id)
        assertTrue(CombatApi.prepare(player, target, "range"))
        assertEquals("ruby_bolts_e", player.ammo)
    }

    @Test
    fun `Provisioned weapons and armour use native full item charges without changing ammo amounts`() {
        val player = createPlayer(emptyTile)
        for ((id, charge) in listOf(
            "chaotic_crossbow" to 30000,
            "chaotic_rapier" to 30000,
            "dharoks_greataxe_100" to 22500,
            "torva_platebody_used" to 60000,
            "pernix_body_used" to 60000,
            "virtus_robe_top_used" to 60000,
        )) {
            assertEquals(charge, botItem(id, 1).rawValue(), id)
            assertEquals(1, botItem(id, 1).amount, id)
            player.inventory.transaction { addBotItem(id, 1) }
            assertEquals(charge, player.inventory[player.inventory.indexOf(id)].rawValue(), "$id in inventory")
        }
        assertEquals(1000, botItem("ruby_bolts_e", 1000).amount)
    }

    @Test
    fun `Charge checking uses the same item value in inventory and equipment`() {
        val player = createPlayer(emptyTile)
        for ((id, charges) in listOf(
            "chaotic_crossbow" to 30000,
            "chaotic_longsword" to 30000,
            "dharoks_greataxe_100" to 22500,
            "torva_platebody_used" to 60000,
            "pernix_body_used" to 60000,
            "virtus_robe_top_used" to 60000,
        )) {
            val item = Item(id, charges)
            val equipSlot = item.def.slot.index
            player.inventory.transaction { set(0, item) }
            player.equipment.transaction { set(equipSlot, item) }
            val before = player.messages.size
            runTest { InterfaceApi.itemOption(player, ItemOption(item, 0, "inventory", "Check-charges")) }
            val inventoryMessage = player.messages.drop(before).last()
            assertTrue(inventoryMessage.contains("100.0%"), id)
            val beforeWorn = player.messages.size
            runTest { InterfaceApi.itemOption(player, ItemOption(item, equipSlot, "worn_equipment", "Check-charges")) }
            assertEquals(inventoryMessage, player.messages.drop(beforeWorn).last(), "$id equipped check")
        }
    }
}
