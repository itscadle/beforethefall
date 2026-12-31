package content.bot.behaviour.action

import content.bot.Bot
import content.bot.behaviour.BehaviourFrame
import content.bot.behaviour.BehaviourState
import content.bot.behaviour.BotWorld
import content.bot.behaviour.condition.Condition
import content.minigame.castle_wars.CastleWars
import content.minigame.castle_wars.CastleWarsBattlements.Companion.ropeLanding
import world.gregs.voidps.engine.data.definition.Areas
import world.gregs.voidps.engine.entity.character.mode.EmptyMode
import world.gregs.voidps.engine.entity.character.mode.interact.PlayerOnObjectInteract
import world.gregs.voidps.engine.entity.character.mode.move.Movement
import world.gregs.voidps.engine.entity.obj.GameObjects
import world.gregs.voidps.engine.entity.obj.ObjectLayer
import world.gregs.voidps.engine.map.Spiral
import world.gregs.voidps.network.client.instruction.InteractObject
import world.gregs.voidps.network.client.instruction.Walk

/**
 * A hunter sweeps the enemy's gate approach while no enemy or flag objective is available.
 * After 30 seconds it may attempt a real, already placed enemy battlement rope.
 */
data class BotCastleWarsPatrol(val enemy: String, val condition: Condition) : BotAction {

    override fun start(bot: Bot, world: BotWorld, frame: BehaviourFrame): BehaviourState =
        if (eligible(bot) && inApproach(bot) && bot.mode == EmptyMode) BehaviourState.Running else BehaviourState.Success

    override fun update(bot: Bot, world: BotWorld, frame: BehaviourFrame): BehaviourState {
        if (!eligible(bot) || frame.timeout > PATROL_TICKS + ROPE_TICKS) {
            // Don't cancel a fight or an unrelated interaction when the hunter gains an objective.
            val mode = bot.mode
            if (mode.javaClass == Movement::class.java || (mode is PlayerOnObjectInteract && mode.target.id == ROPE)) {
                bot.steps.clear()
                bot.mode = EmptyMode
            }
            return BehaviourState.Success
        }
        if (bot.mode != EmptyMode || bot.player.delayed) {
            return BehaviourState.Running
        }
        if (!inApproach(bot)) {
            return BehaviourState.Success
        }
        if (frame.timeout >= PATROL_TICKS) {
            return if (climb(bot, world)) BehaviourState.Running else BehaviourState.Success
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

    private fun climb(bot: Bot, world: BotWorld): Boolean {
        val player = bot.player
        for (tile in Spiral.spiral(player.tile, 15)) {
            val rope = GameObjects.findLayerOrNull(tile, ObjectLayer.WALL_DECORATION, ROPE) ?: continue
            if (GameObjects.findLayerOrNull(tile, ObjectLayer.WALL, "castle_wars_battlements_${enemy}_climbable_with_rope") == null) continue
            val inward = ropeLanding(rope).delta(tile)
            val offset = player.tile.delta(tile)
            if (offset.x * inward.x + offset.y * inward.y > 0) continue
            val option = rope.def(player).options?.indexOf("Climb") ?: -1
            if (option != -1 && world.execute(player, InteractObject(rope.intId, rope.x, rope.y, option + 1))) {
                return true
            }
        }
        return false
    }

    companion object {
        private const val PATROL_TICKS = 50
        private const val ROPE_TICKS = 20
        private const val ROPE = "castle_wars_battlements_rope"
    }
}
