package content.bot.behaviour.action

import WorldTest
import content.bot.Bot
import content.bot.FakeBehaviour
import content.bot.FakeWorld
import content.bot.behaviour.BehaviourFrame
import content.bot.behaviour.BehaviourState
import content.bot.behaviour.BotGameWorld
import content.bot.behaviour.Reason
import content.bot.behaviour.condition.BotEquipmentSetup
import content.bot.behaviour.condition.BotItem
import content.bot.behaviour.setup.DynamicResolvers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.entity.character.player.equip.equipped
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.equipment
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.network.client.instruction.InteractInterface
import world.gregs.voidps.network.login.protocol.visual.update.player.EquipSlot

class BotInterfaceOptionTest : WorldTest() {

    private val frame = BehaviourFrame(FakeBehaviour())

    @Test
    fun `Missing ammunition does not send a negative slot`() {
        val player = createPlayer()
        val bot = Bot(player)
        var attempts = 0
        val world = FakeWorld(execute = { _, _ ->
            attempts++
            true
        })
        val action = BotInterfaceOption("Equip", "inventory:inventory:bronze_arrow")

        assertEquals(BehaviourState.Failed(Reason.NoTarget), action.update(bot, world, frame))
        assertEquals(0, attempts)
    }

    @Test
    fun `Available ammunition uses its actual inventory slot`() {
        val player = createPlayer()
        player.inventory.add("coins")
        player.inventory.add("bronze_arrow", 20)
        val bot = Bot(player)
        var instruction: InteractInterface? = null
        val world = FakeWorld(execute = { _, request ->
            instruction = request as InteractInterface
            true
        })
        val action = BotInterfaceOption("Equip", "inventory:inventory:bronze_arrow")

        assertEquals(BehaviourState.Wait(1, BehaviourState.Success), action.update(bot, world, frame))
        assertNotNull(instruction)
        assertEquals(player.inventory.indexOf("bronze_arrow"), instruction!!.itemSlot)
        assertTrue(instruction!!.itemSlot >= 0)
    }

    @Test
    fun `Buttons without an item may use the native un-slotted instruction`() {
        val player = createPlayer()
        val bot = Bot(player)
        var instruction: InteractInterface? = null
        val world = FakeWorld(execute = { _, request ->
            instruction = request as InteractInterface
            true
        })
        val action = BotInterfaceOption("Turn Run mode on", "energy_orb:run_background")

        assertEquals(BehaviourState.Wait(1, BehaviourState.Success), action.update(bot, world, frame))
        assertNotNull(instruction)
        assertEquals(-1, instruction!!.itemSlot)
        assertEquals(-1, instruction!!.itemId)
    }

    @Test
    fun `Missing shop items and absent sample inventories do not send negative slots`() {
        val player = createPlayer()
        val shop = "lumbridge_general_store"
        player["shop"] = shop
        player.inventories.inventory(shop)
        val bot = Bot(player)
        var attempts = 0
        val world = FakeWorld(execute = { _, _ ->
            attempts++
            true
        })

        assertEquals(BehaviourState.Failed(Reason.NoTarget), BotInterfaceOption("Buy-1", "shop:stock:bronze_arrow").update(bot, world, frame))
        assertEquals(BehaviourState.Failed(Reason.NoTarget), BotInterfaceOption("Take-1", "shop:sample:bronze_arrow").update(bot, world, frame))
        assertFalse(player.inventories.contains("${shop}_sample"))
        assertEquals(0, attempts)
    }

    @Test
    fun `Equipping a partial stack completes its resolver but preserves the full ammo requirement`() {
        val player = createPlayer()
        player.equipment.set(EquipSlot.Ammo.index, "bronze_arrow", 10)
        player.inventory.add("bronze_arrow", 20)
        val bot = Bot(player)
        val requirement = BotEquipmentSetup(mapOf(EquipSlot.Ammo to BotItem(setOf("bronze_arrow"), min = 1000)))
        val resolver = DynamicResolvers.resolver(player, requirement)!!
        assertEquals("equip_items", resolver.id)
        val action = resolver.actions.single() as BotInterfaceOption
        val nativeWorld = BotGameWorld()
        var attempts = 0
        val world = FakeWorld(execute = { owner, request ->
            attempts++
            nativeWorld.execute(owner, request)
        })

        assertFalse(requirement.check(player))
        action.update(bot, world, BehaviourFrame(resolver))
        tick(2)
        assertEquals("bronze_arrow", player.equipped(EquipSlot.Ammo).id)
        assertEquals(30, player.equipped(EquipSlot.Ammo).amount)
        assertEquals(0, player.inventory.count("bronze_arrow"))
        assertEquals(BehaviourState.Success, action.update(bot, world, BehaviourFrame(resolver)))
        assertEquals(1, attempts)
        assertFalse(requirement.check(player))
    }
}
