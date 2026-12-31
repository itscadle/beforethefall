package content.bot.behaviour.action

import content.bot.Bot
import content.bot.behaviour.BehaviourFrame
import content.bot.behaviour.BehaviourState
import content.bot.behaviour.BotWorld
import content.bot.behaviour.condition.Condition
import content.minigame.castle_wars.CastleWars
import world.gregs.voidps.engine.data.definition.Areas
import world.gregs.voidps.engine.entity.character.mode.EmptyMode
import world.gregs.voidps.engine.entity.character.mode.interact.ItemOnObjectInteract
import world.gregs.voidps.engine.entity.character.mode.interact.PlayerOnObjectInteract
import world.gregs.voidps.engine.entity.character.mode.move.Movement
import world.gregs.voidps.engine.entity.obj.GameObjects
import world.gregs.voidps.engine.entity.obj.ObjectLayer
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.map.Spiral
import world.gregs.voidps.network.client.instruction.InteractInterfaceObject
import world.gregs.voidps.network.client.instruction.InteractObject
import world.gregs.voidps.network.client.instruction.Walk
import world.gregs.voidps.type.Tile

/**
 * A hunter sweeps the enemy's gate approach while no enemy or flag objective is available.
 * After 30 seconds it may climb an enemy battlement rope, tying one from its actual inventory if needed.
 */
data class BotCastleWarsPatrol(val enemy: String, val condition: Condition) : BotAction {

    override fun start(bot: Bot, world: BotWorld, frame: BehaviourFrame): BehaviourState {
        bot.player.clear(TYING_ROPE)
        return if (eligible(bot) && inApproach(bot) && bot.mode == EmptyMode) BehaviourState.Running else BehaviourState.Success
    }

    override fun update(bot: Bot, world: BotWorld, frame: BehaviourFrame): BehaviourState {
        if (!eligible(bot) || frame.timeout > PATROL_TICKS + ROPE_TICKS) {
            // Don't cancel a fight or an unrelated interaction when the hunter gains an objective.
            val mode = bot.mode
            if (mode.javaClass == Movement::class.java ||
                (mode is PlayerOnObjectInteract && mode.target.id == ROPE) ||
                (mode is ItemOnObjectInteract && mode.target.id == "castle_wars_battlements_${enemy}_climbable" && mode.item.id == "climbing_rope")
            ) {
                bot.steps.clear()
                bot.mode = EmptyMode
            }
            bot.player.clear(TYING_ROPE)
            return BehaviourState.Success
        }
        if (bot.mode != EmptyMode || bot.player.delayed) {
            return BehaviourState.Running
        }
        val tied = bot.player.get<Int>(TYING_ROPE)
        if (tied != null) {
            bot.player.clear(TYING_ROPE)
            // Tying may have walked away from the initial gate area; climb the resulting real rope.
            return if (climbAt(bot, world, Tile(tied))) BehaviourState.Running else BehaviourState.Success
        }
        if (!inApproach(bot)) {
            return BehaviourState.Success
        }
        if (frame.timeout >= PATROL_TICKS) {
            return if (climbOrTie(bot, world)) BehaviourState.Running else BehaviourState.Success
        }
        val area = Areas["castle_wars_${enemy}_door_front"]
        val tile = area.random().takeIf { it != bot.tile }
            ?: area.firstOrNull { it.distanceTo(bot.tile) >= 3 }
            ?: return BehaviourState.Success
        world.execute(bot.player, Walk(tile.x, tile.y))
        return BehaviourState.Running
    }

    private fun inApproach(bot: Bot) = bot.tile in Areas["castle_wars_${enemy}_door_front"]

    private fun eligible(bot: Bot): Boolean {
        val team = CastleWars.playingTeam(bot.player)
        return !bot.player.dead && team != null && team != enemy && condition.check(bot.player)
    }

    private fun climbOrTie(bot: Bot, world: BotWorld): Boolean {
        val player = bot.player
        for (tile in Spiral.spiral(player.tile, 15)) {
            if (climbAt(bot, world, tile)) return true
        }
        // Reuse a rope placed by anyone before spending the hunter's own.
        val slot = player.inventory.indexOf("climbing_rope")
        if (slot == -1) return false
        val item = player.inventory[slot]
        for (tile in Spiral.spiral(player.tile, 15)) {
            val wall = GameObjects.findLayerOrNull(tile, ObjectLayer.WALL, "castle_wars_battlements_${enemy}_climbable") ?: continue
            if (GameObjects.findLayerOrNull(tile, ObjectLayer.WALL_DECORATION, ROPE) != null) continue
            if (world.execute(player, InteractInterfaceObject(wall.intId, wall.x, wall.y, 149, 0, item.def.id, slot))) {
                player[TYING_ROPE] = tile.id
                return true
            }
        }
        return false
    }

    private fun climbAt(bot: Bot, world: BotWorld, tile: Tile): Boolean {
        val player = bot.player
        val rope = GameObjects.findLayerOrNull(tile, ObjectLayer.WALL_DECORATION, ROPE) ?: return false
        if (GameObjects.findLayerOrNull(tile, ObjectLayer.WALL, "castle_wars_battlements_${enemy}_climbable") == null) return false
        // Let the native object interaction find a walkable approach to the actual rope.
        val option = rope.def(player).options?.indexOf("Climb") ?: -1
        return option != -1 && world.execute(player, InteractObject(rope.intId, rope.x, rope.y, option + 1))
    }

    companion object {
        private const val PATROL_TICKS = 50
        private const val ROPE_TICKS = 20
        private const val ROPE = "castle_wars_battlements_rope"
        private const val TYING_ROPE = "castle_wars_patrol_tying_rope"
    }
}
