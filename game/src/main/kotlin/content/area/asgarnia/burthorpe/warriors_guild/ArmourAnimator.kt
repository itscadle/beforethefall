package content.area.asgarnia.burthorpe.warriors_guild

import content.entity.combat.killer
import content.entity.player.bank.bank
import content.entity.player.dialogue.type.npc
import content.entity.player.dialogue.type.player
import content.entity.player.dialogue.type.statement
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.client.instruction.handle.interactPlayer
import world.gregs.voidps.engine.client.message
import world.gregs.voidps.engine.client.ui.closeDialogue
import world.gregs.voidps.engine.entity.character.npc.NPC
import world.gregs.voidps.engine.entity.character.npc.NPCs
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.obj.GameObject
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.inv.transact.operation.RemoveItem.remove
import world.gregs.voidps.engine.timer.toTicks
import java.util.concurrent.TimeUnit

class ArmourAnimator : Script {
    private val active = mutableMapOf<String, NPC>()

    init {
        itemOnObjectOperate(obj = "magical_animator") { (target, item) ->
            val metal = METALS.firstOrNull { item.id in pieces(it) }
            if (metal == null) {
                message("Use an unnoted full helm, platebody or platelegs from a bronze to rune armour set.")
                return@itemOnObjectOperate
            }
            animate(target, metal)
        }

        npcCombatAttack(ARMOUR) { refreshDespawn() }
        npcCombatDamage(ARMOUR) { refreshDespawn() }
        canAttack(ARMOUR) { target ->
            if (target.get<String>("owner") != null && target.get<String>("owner") != accountName) {
                message("That armour isn't yours to fight.") // TODO proper message
                false
            } else {
                true
            }
        }

        npcDeath(ARMOUR) {
            it.respawn = false
            val account = get<String>("owner") ?: return@npcDeath
            val player = owner
            if (active[account] !== this || player == null) {
                // A refunded or disconnected owner must not also produce the armour on the floor.
                it.dropItems = false
                return@npcDeath
            }
            active.remove(account)
            val dealer = killer
            val attackingPlayer = if (dealer is NPC) Players.indexed(dealer.ownerIndex) else dealer as? Player
            if (attackingPlayer !== player) {
                // Even an indirect hit outside the normal attack checks cannot take someone else's armour.
                it.dropItems = false
                returnArmour(player)
                return@npcDeath
            }
            player.clear(ARMOUR_HELD)
            player.inc("warriors_guild_combat_tokens", TOKENS[METALS.indexOf(id.removePrefix("animated_").removeSuffix("_armour"))], max = 65535)
        }
        npcDespawn(ARMOUR) {
            val account = get<String>("owner") ?: return@npcDespawn
            if (active[account] === this) {
                active.remove(account)
                owner?.let { returnArmour(it) }
            }
        }
        playerSpawn { if (!active.containsKey(accountName)) returnArmour(this) }
        entered("warriors_guild_building") { if (!active.containsKey(accountName)) returnArmour(this) }
        exited("warriors_guild") { abandon(this) }
        playerDespawn { abandon(this) }
        // Armour is lost when it kills its owner
        playerDeath { abandon(this, returned = false) }
        worldSpawn { active.clear() }
    }

    private suspend fun Player.animate(animator: GameObject, metal: String) {
        if (active.containsKey(accountName)) {
            message("You must finish fighting your animated armour first.")
            return
        }
        returnArmour(this)
        if (contains(ARMOUR_HELD)) {
            message("Make room in your inventory or bank for the armour you previously animated.")
            return
        }
        val pieces = pieces(metal)
        if (pieces.any { !inventory.contains(it) }) {
            statement("You need a plate body, plate legs and full helm of the same type to activate the armour animator.")
            return
        }
        anim("climb_down")
        statement("You place your armour on the platform where it disappears...", clickToContinue = false)
        delay(2)
        statement("The animator hums, something appears to be working. You stand back...", clickToContinue = false)
        walkToDelay(animator.tile.addY(4))
        face(animator.tile)
        delay(2)
        closeDialogue()
        // Re-check after the animation because a second interaction may have resumed meanwhile.
        if (active.containsKey(accountName) || contains(ARMOUR_HELD) || !inventory.transaction { pieces.forEach { remove(it) } }) {
            return
        }
        set(ARMOUR_HELD, pieces.joinToString(","))
        val npc = NPCs.add("animated_${metal}_armour", animator.tile.addY(1), ticks = IDLE_TICKS, owner = this)
        if (npc.index < 0) {
            returnArmour(this)
            message("The animator cannot start right now. Please try again.")
            return
        }
        active[accountName] = npc
        npc.say("I'M ALIVE!")
        npc.anim("warriors_guild_armour_rise")
        npc.interactPlayer(this, "Attack")
    }

    private fun returnArmour(player: Player) {
        val held = player.get<String>(ARMOUR_HELD) ?: return
        // A deposit can fail in both containers. Retain the unreturned pieces in
        // the existing saved player-variable mechanism until space is available.
        val remaining = held.split(",").filter { piece ->
            piece in METALS.flatMap(::pieces) && !player.inventory.add(piece) && !player.bank.add(piece)
        }
        if (remaining.isEmpty()) {
            player.clear(ARMOUR_HELD)
        } else {
            player[ARMOUR_HELD] = remaining.joinToString(",")
            player.message("Some animated armour is waiting for you to make space in your inventory or bank.")
        }
    }

    private fun abandon(player: Player, returned: Boolean = true) {
        val npc = active.remove(player.accountName) ?: return
        if (!npc.dead) {
            if (returned) {
                returnArmour(player)
            } else {
                player.clear(ARMOUR_HELD)
            }
            // Native removal also cancels a spawn queued but not yet registered.
            if (!npc.hide) NPCs.remove(npc)
        }
    }

    private fun NPC.refreshDespawn() {
        if (!dead && !hide && lifecycle < 0) {
            despawn(IDLE_TICKS)
        }
    }

    companion object {
        const val ARMOUR_HELD = "warriors_guild_armour_held"
        val METALS = listOf("bronze", "iron", "steel", "black", "mithril", "adamant", "rune")
        val ARMOUR = METALS.joinToString(",") { "animated_${it}_armour" }
        val IDLE_TICKS = TimeUnit.MINUTES.toTicks(2)

        // https://runescape.wiki/w/Warriors%27_Guild?oldid=3754794
        private val TOKENS = listOf(10, 20, 30, 40, 50, 60, 80)

        fun pieces(metal: String) = listOf("${metal}_full_helm", "${metal}_platebody", "${metal}_platelegs")
    }
}
