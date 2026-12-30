package content.entity.player.inv

import FakeRandom
import WorldTest
import containsMessage
import dialogueOption
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.client.instruction.InstructionHandlers
import world.gregs.voidps.engine.client.ui.closeInterfaces
import world.gregs.voidps.engine.client.ui.dialogue
import world.gregs.voidps.engine.data.definition.AnimationDefinitions
import world.gregs.voidps.engine.entity.character.mode.interact.ItemOnPlayerInteract
import world.gregs.voidps.engine.entity.character.move.tele
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.PlayerRights
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.character.player.rights
import world.gregs.voidps.engine.entity.item.Item
import world.gregs.voidps.engine.get
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.inv.restrict.ItemRestrictionRule
import world.gregs.voidps.network.client.instruction.InteractInterfacePlayer
import world.gregs.voidps.type.Tile
import world.gregs.voidps.type.setRandom
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChristmasCrackerTest : WorldTest() {

    @Test
    fun `All 128 hat tickets match the historical distribution`() {
        val actual = (0 until 128).map { ChristmasCracker.partyhat(it) }.groupingBy { it.id }.eachCount()
        assertEquals(mapOf("red_partyhat" to 32, "yellow_partyhat" to 28, "white_partyhat" to 23, "green_partyhat" to 20, "blue_partyhat" to 15, "purple_partyhat" to 10), actual)
    }

    @Test
    fun `All 128 other prize tickets match the historical distribution and quantities`() {
        val actual = (0 until 128).map { ChristmasCracker.otherPrize(it) }.groupingBy { it }.eachCount()
        assertEquals(
            mapOf(
                Item("chocolate_bar") to 24, Item("silver_bar") to 18, Item("spinach_roll") to 16,
                Item("iron_ore_noted", 5) to 14, Item("chocolate_cake") to 16, Item("holy_symbol") to 10,
                Item("silk") to 10, Item("gold_ring") to 10, Item("black_dagger") to 6, Item("law_rune") to 4,
            ),
            actual,
        )
    }

    @Test
    fun `Native item-on-player packet opens the confirmation and can reward the owner`() {
        val (owner, target) = players()
        val slot = owner.inventory.indexOf("christmas_cracker")
        assertTrue(get<InstructionHandlers>().interactInterfacePlayer.validate(owner, InteractInterfacePlayer(target.index, 149, 0, 962, slot)))
        tick()
        assertNotNull(owner.dialogue)
        assertEquals(1, owner.inventory.count("christmas_cracker"))
        owner.dialogueOption(1)
        tickIf(limit = 5) { owner.inventory.contains("christmas_cracker") }
        assertEquals(1, owner.inventory.count("red_partyhat"))
        assertEquals(1, owner.inventory.count("chocolate_bar"))
        assertTrue(target.inventory.isEmpty())
        assertFalse(owner.inventory.contains("christmas_cracker"))
        assertEquals(365, owner.visuals.animation.force)
        assertEquals(-1, target.visuals.animation.force)
        assertEquals(-1, owner.visuals.primaryGraphic.id)
        assertEquals(-1, owner.visuals.secondaryGraphic.id)
        assertEquals(-1, target.visuals.primaryGraphic.id)
        assertEquals(-1, target.visuals.secondaryGraphic.id)
    }

    @Test
    fun `The other player can win both prizes and the owner gets nothing`() {
        val (owner, target) = players()
        setRandom(object : FakeRandom() {
            override fun nextInt(until: Int): Int = until - 1
        })
        use(owner, target)
        owner.dialogueOption(1)
        tick()
        assertEquals(1, target.inventory.count("purple_partyhat"))
        assertEquals(1, target.inventory.count("law_rune"))
        assertTrue(owner.inventory.isEmpty())
        assertFalse(owner.inventory.contains("christmas_cracker"))
    }

    @Test
    fun `Five noted iron ore pieces arrive in one stack`() {
        val (owner, target) = players()
        setRandom(object : FakeRandom() {
            override fun nextInt(until: Int): Int = if (until == 128) 60 else 0
        })
        use(owner, target)
        owner.dialogueOption(1)
        tick()
        assertEquals(5, owner.inventory.count("iron_ore_noted"))
        assertEquals(2, owner.inventory.count)
        assertTrue(target.inventory.isEmpty())
    }

    @Test
    fun `Cancel does not consume the cracker or give any prizes`() {
        val (owner, target) = players()
        use(owner, target)
        owner.dialogueOption(2)
        tick()
        assertUntouched(owner, target)
    }

    @Test
    fun `Closing the dialogue cancels the interaction`() {
        val (owner, target) = players()
        use(owner, target)
        owner.closeInterfaces()
        tick()
        assertUntouched(owner, target)
    }

    @Test
    fun `Owner with one free space can win both items`() {
        val (owner, target) = players()
        repeat(owner.inventory.spaces - 1) { owner.inventory.add("chocolate_bar") }
        val bars = owner.inventory.count("chocolate_bar")
        assertEquals(1, owner.inventory.spaces)
        use(owner, target)
        owner.dialogueOption(1)
        tick()
        assertFalse(owner.inventory.contains("christmas_cracker"))
        assertEquals(1, owner.inventory.count("red_partyhat"))
        assertEquals(bars + 1, owner.inventory.count("chocolate_bar"))
        assertTrue(target.inventory.isEmpty())
        assertTrue(owner.inventory.isFull())
    }

    @Test
    fun `Full owner inventory cannot start a pull`() {
        val (owner, target) = players()
        fill(owner)
        val before = owner.inventory.items.copyOf()
        use(owner, target)
        assertNull(owner.dialogue)
        assertTrue(before.contentEquals(owner.inventory.items))
        assertTrue(target.inventory.isEmpty())
    }

    @Test
    fun `Owner filling inventory during confirmation preserves the cracker`() {
        val (owner, target) = players()
        use(owner, target)
        fill(owner)
        val before = owner.inventory.items.copyOf()
        owner.dialogueOption(1)
        tick()
        assertTrue(before.contentEquals(owner.inventory.items))
        assertTrue(target.inventory.isEmpty())
    }

    @Test
    fun `Target with only one free space cannot start a pull`() {
        val (owner, target) = players()
        repeat(target.inventory.spaces - 1) { target.inventory.add("chocolate_bar") }
        val before = target.inventory.items.copyOf()
        use(owner, target)
        assertNull(owner.dialogue)
        assertEquals(1, owner.inventory.count("christmas_cracker"))
        assertTrue(before.contentEquals(target.inventory.items))
    }

    @Test
    fun `Target with two free spaces can win both items`() {
        val (owner, target) = players()
        repeat(target.inventory.spaces - 2) { target.inventory.add("chocolate_bar") }
        setRandom(object : FakeRandom() {
            override fun nextInt(until: Int): Int = until - 1
        })
        use(owner, target)
        owner.dialogueOption(1)
        tick()
        assertEquals(1, target.inventory.count("purple_partyhat"))
        assertEquals(1, target.inventory.count("law_rune"))
        assertTrue(owner.inventory.isEmpty())
        assertTrue(target.inventory.isFull())
    }

    @Test
    fun `Full target inventory prevents the confirmation`() {
        val (owner, target) = players()
        fill(target)
        val before = target.inventory.items.copyOf()
        use(owner, target)
        assertNull(owner.dialogue)
        assertEquals(1, owner.inventory.count("christmas_cracker"))
        assertTrue(before.contentEquals(target.inventory.items))
    }

    @Test
    fun `Target fills inventory while confirmation is open`() {
        val (owner, target) = players()
        use(owner, target)
        fill(target)
        val before = target.inventory.items.copyOf()
        owner.dialogueOption(1)
        tick()
        assertEquals(1, owner.inventory.count("christmas_cracker"))
        assertTrue(before.contentEquals(target.inventory.items))
    }

    @Test
    fun `A failed target prize rolls back both item changes and consumption`() {
        val (owner, target) = players()
        setRandom(object : FakeRandom() {
            override fun nextInt(until: Int): Int = until - 1
        })
        use(owner, target)
        target.inventory.itemRule = object : ItemRestrictionRule {
            override fun restricted(id: String) = id == "law_rune"
        }
        owner.dialogueOption(1)
        tick()
        assertUntouched(owner, target)
    }

    @Test
    fun `A failed owner prize also rolls back the whole transaction`() {
        val (owner, target) = players()
        use(owner, target)
        owner.inventory.itemRule = object : ItemRestrictionRule {
            override fun restricted(id: String) = id == "chocolate_bar"
        }
        owner.dialogueOption(1)
        tick()
        assertUntouched(owner, target)
    }

    @Test
    fun `Target moving before confirmation invalidates the pull`() {
        val (owner, target) = players()
        use(owner, target)
        target.tele(Tile(3225, 3218))
        owner.dialogueOption(1)
        tick()
        assertUntouched(owner, target)
    }

    @Test
    fun `Target logout before confirmation invalidates the pull`() {
        val (owner, target) = players()
        use(owner, target)
        Players.remove(target)
        owner.dialogueOption(1)
        tick()
        assertUntouched(owner, target)
    }

    @Test
    fun `The same slot must still contain the unnoted cracker`() {
        val (owner, target) = players()
        use(owner, target)
        val slot = owner.inventory.indexOf("christmas_cracker")
        owner.inventory.set(slot, "christmas_cracker_noted")
        owner.inventory.add("christmas_cracker")
        owner.dialogueOption(1)
        tick()
        assertEquals(1, owner.inventory.count("christmas_cracker_noted"))
        assertEquals(1, owner.inventory.count("christmas_cracker"))
        assertEquals(2, owner.inventory.count)
        assertTrue(target.inventory.isEmpty())
    }

    @Test
    fun `A stale repeat of a used cracker cannot award any extra prizes`() {
        val (owner, target) = players()
        val slot = owner.inventory.indexOf("christmas_cracker")
        use(owner, target)
        owner.dialogueOption(1)
        tick()
        owner.mode = ItemOnPlayerInteract(target, "inventory:inventory", Item("christmas_cracker"), slot, owner)
        tick()
        assertNull(owner.dialogue)
        assertEquals(1, owner.inventory.count("red_partyhat"))
        assertEquals(1, owner.inventory.count("chocolate_bar"))
        assertTrue(target.inventory.isEmpty())
    }

    @Test
    fun `A noted cracker cannot open a pull confirmation`() {
        val (owner, target) = players()
        val slot = owner.inventory.indexOf("christmas_cracker")
        owner.inventory.set(slot, "christmas_cracker_noted")
        owner.mode = ItemOnPlayerInteract(target, "inventory:inventory", Item("christmas_cracker_noted"), slot, owner)
        tick()
        assertNull(owner.dialogue)
        assertEquals(1, owner.inventory.count("christmas_cracker_noted"))
        assertTrue(target.inventory.isEmpty())
    }

    @Test
    fun `Moderator and administrator targets are protected`() {
        for (rights in listOf(PlayerRights.Mod, PlayerRights.Admin)) {
            val (owner, target) = players()
            target.rights = rights
            use(owner, target)
            assertNull(owner.dialogue)
            assertTrue(owner.containsMessage("Sorry, but you can't do that to Staff Mods."))
            assertUntouched(owner, target)
        }
    }

    @Test
    fun `Target can decline item aid`() {
        val (owner, target) = players()
        target["accept_aid"] = false
        use(owner, target)
        assertNull(owner.dialogue)
        assertUntouched(owner, target)
    }

    @Test
    fun `Legacy cracker animation exists in the stock cache`() {
        assertEquals(365, AnimationDefinitions.get(365).id)
    }

    private fun players(): Pair<Player, Player> {
        val owner = createPlayer(Tile(3221, 3218))
        val target = createPlayer(Tile(3222, 3218))
        owner.inventory.add("christmas_cracker")
        return owner to target
    }

    private fun use(owner: Player, target: Player) {
        owner.mode = ItemOnPlayerInteract(target, "inventory:inventory", Item("christmas_cracker"), owner.inventory.indexOf("christmas_cracker"), owner)
        tick()
    }

    private fun fill(player: Player) {
        repeat(player.inventory.spaces) {
            player.inventory.add("chocolate_bar")
        }
    }

    private fun assertUntouched(owner: Player, target: Player) {
        assertEquals(1, owner.inventory.count("christmas_cracker"))
        assertEquals(1, owner.inventory.count)
        assertTrue(target.inventory.isEmpty())
    }
}
