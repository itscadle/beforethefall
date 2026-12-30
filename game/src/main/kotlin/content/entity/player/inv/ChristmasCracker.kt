package content.entity.player.inv

import content.entity.player.dialogue.type.choice
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.client.message
import world.gregs.voidps.engine.client.ui.dialogue
import world.gregs.voidps.engine.client.ui.menu
import world.gregs.voidps.engine.data.definition.ItemDefinitions
import world.gregs.voidps.engine.entity.character.mode.EmptyMode
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.character.player.isMod
import world.gregs.voidps.engine.entity.character.player.name
import world.gregs.voidps.engine.entity.item.Item
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.inv.transact.operation.AddItem.add
import world.gregs.voidps.engine.inv.transact.operation.RemoveItem.remove
import world.gregs.voidps.type.random

/**
 * Free-trade Christmas crackers: one partyhat and one other prize for the randomly selected winner.
 * https://www.youtube.com/watch?v=TkXUvsbUNbM (2011 winner rewards)
 * https://www.youtube.com/watch?v=_pBk4TGnTwU (winner and loser outcome)
 * https://www.youtube.com/watch?v=lAudN2ui_iE (2012 reward sample)
 */
class ChristmasCracker : Script {

    init {
        itemOnPlayerOperate("christmas_cracker") { (target, _, _, slot) ->
            if (!canPull(target, slot)) {
                return@itemOnPlayerOperate
            }
            val from = tile
            val to = target.tile
            val response = choice(listOf("That's okay, I might get a party hat!", "Stop. I want to keep my cracker."), "If you pull the cracker, it will be destroyed.")
            // The dialogue suspends the interaction. Validate both players and the exact slot again.
            if (response != 1 || tile != from || target.tile != to || !canPull(target, slot)) {
                return@itemOnPlayerOperate
            }
            pull(target, slot)
        }
    }

    private fun Player.canPull(target: Player, slot: Int): Boolean {
        if (target.isMod()) {
            message("Sorry, but you can't do that to Staff Mods.")
            return false
        }
        if (target === this || dead || target.dead || Players.indexed(index) !== this || Players.indexed(target.index) !== target || !tile.within(target.tile, 1)) {
            return false
        }
        if (inventory[slot] != Item("christmas_cracker")) {
            message("Nothing interesting happens.")
            return false
        }
        if (!target["accept_aid", true]) {
            message("That player doesn't want to accept your items.")
            return false
        }
        if (target.delayed || target.menu != null || target.dialogue != null || target.mode != EmptyMode) {
            message("That player is busy.")
            return false
        }
        // Either player could win two items. Check capacity before drawing the winner so
        // inventory space cannot be used to influence the result or lose a prize.
        if (inventory.spaces < 1) {
            message("You need one free inventory space to open this cracker.")
            return false
        }
        if (target.inventory.spaces < 2) {
            message("The other player doesn't have enough inventory space to open this cracker.")
            return false
        }
        return true
    }

    private fun Player.pull(target: Player, slot: Int) {
        val ownerWins = random.nextInt(2) == 0
        val hat = partyhat(random.nextInt(128))
        val extra = otherPrize(random.nextInt(128))
        val winner = if (ownerWins) this else target
        val loser = if (ownerWins) target else this
        // Commit the cracker removal and both rewards together, even when the target wins.
        val success = inventory.transaction {
            remove(slot, "christmas_cracker")
            val recipient = if (ownerWins) this else link(target.inventory)
            recipient.add(hat.id, hat.amount)
            recipient.add(extra.id, extra.amount)
        }
        if (!success) {
            message("There is not enough inventory space to open this cracker.")
            return
        }
        face(target)
        target.face(this)
        // The ordinary cracker uses the legacy exploding-vial animation, not the golden pull.
        // Archived RS2 footage: https://wiki.darkan.org/images/9/9f/Pulling_Christmas_cracker.gif
        anim("365")
        winner.say("Hey! I got the cracker!")
        message("You pull a Christmas cracker...")
        target.message("You pull a Christmas cracker with $name...")
        winner.message("You receive ${ItemDefinitions.get(hat.id).name}.")
        winner.message("You receive ${ItemDefinitions.get(extra.id).name}.")
        loser.message("The person you pulled the cracker with gets the prize.")
    }

    companion object {
        // Mod Ash's published rolls (128 tickets each).
        private val partyhats = listOf(
            Item("red_partyhat") to 32,
            Item("yellow_partyhat") to 28,
            Item("white_partyhat") to 23,
            Item("green_partyhat") to 20,
            Item("blue_partyhat") to 15,
            Item("purple_partyhat") to 10,
        )
        private val extras = listOf(
            Item("chocolate_bar") to 24,
            Item("silver_bar") to 18,
            Item("spinach_roll") to 16,
            Item("iron_ore_noted", 5) to 14,
            Item("chocolate_cake") to 16,
            Item("holy_symbol") to 10,
            Item("silk") to 10,
            Item("gold_ring") to 10,
            Item("black_dagger") to 6,
            Item("law_rune") to 4,
        )

        internal fun partyhat(roll: Int): Item = reward(partyhats, roll)

        internal fun otherPrize(roll: Int): Item = reward(extras, roll)

        private fun reward(table: List<Pair<Item, Int>>, roll: Int): Item {
            require(roll in 0 until 128)
            var ticket = roll
            for ((item, weight) in table) {
                if (ticket < weight) {
                    return item
                }
                ticket -= weight
            }
            error("Incomplete Christmas cracker reward table")
        }
    }
}
