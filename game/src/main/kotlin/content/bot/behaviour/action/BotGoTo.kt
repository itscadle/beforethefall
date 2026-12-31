package content.bot.behaviour.action

import content.bot.Bot
import content.bot.behaviour.BehaviourFrame
import content.bot.behaviour.BehaviourState
import content.bot.behaviour.BotWorld
import content.bot.behaviour.Reason
import content.bot.behaviour.condition.Condition
import content.bot.behaviour.navigation.NavigationShortcut
import content.bot.behaviour.setup.Resolver
import world.gregs.voidps.engine.data.definition.Areas
import world.gregs.voidps.engine.entity.character.mode.EmptyMode
import world.gregs.voidps.engine.timer.toTicks
import world.gregs.voidps.network.client.instruction.Walk
import world.gregs.voidps.type.Area
import world.gregs.voidps.type.random
import java.util.concurrent.TimeUnit

/**
 * Walks to the area [target], then when [spread] is set on to a random tile inside it so groups of bots
 * heading to the same place fan out instead of stopping in a clump at its edge.
 * With [scatter] bots already inside the area do the same, for areas where bots are placed in a clump by teleport,
 * although 30% of them stay where they are.
 */
data class BotGoTo(val target: String, val condition: Condition? = null, val spread: Boolean = false, val scatter: Boolean = false) : BotAction {
    override fun start(bot: Bot, world: BotWorld, frame: BehaviourFrame): BehaviourState {
        if (condition != null && !condition.check(bot.player)) {
            return BehaviourState.Success
        }
        val def = Areas.getOrNull(target) ?: return BehaviourState.Failed(Reason.Invalid("No areas found with id '$target'."))
        if (bot.tile in def.area && !scatter) {
            return BehaviourState.Success
        }
        return BehaviourState.Running
    }

    override fun update(bot: Bot, world: BotWorld, frame: BehaviourFrame): BehaviourState {
        if (bot.mode != EmptyMode) {
            return BehaviourState.Running
        }
        val def = Areas.getOrNull(target) ?: return BehaviourState.Failed(Reason.Invalid("No areas found with id '$target'."))
        if (bot.tile in def.area) {
            return if (spread || scatter) settle(bot, world, def.area) else BehaviourState.Success
        }

        val list = mutableListOf<Int>()
        val success = world.find(bot.player, list, target)
        return queueRoute(success, list, world, bot, target)
    }

    /**
     * Walks to a random tile of [area], finishing once the bot is idle again (arrived or blocked)
     */
    private fun settle(bot: Bot, world: BotWorld, area: Area): BehaviourState {
        val player = bot.player
        if (player.contains(SPREAD)) {
            player.clear(SPREAD)
            return BehaviourState.Success
        }
        // Some bots stay where they are
        if (scatter && random.nextInt(100) < STAY_CHANCE) {
            return BehaviourState.Success
        }
        val tile = area.random()
        if (tile.level != bot.tile.level || tile == bot.tile) {
            return BehaviourState.Success
        }
        player[SPREAD] = true
        world.execute(player, Walk(tile.x, tile.y))
        return BehaviourState.Running
    }

    companion object {
        private const val NEARBY = 10
        private const val SPREAD = "go_to_spreading"
        private const val STAY_CHANCE = 30

        /**
         * An actual Castle Wars gate has a 1000 LP pool and variable weapon damage.
         * Allow lower-level attackers time to finish a breach, without lengthening
         * ordinary route deadlines or changing how the bot starts an interaction.
         */
        internal fun routeTimeout(actions: List<BotAction>): Int {
            val breachesGate = actions.any {
                it is BotInteractObject &&
                    it.option == "Attack" &&
                    it.id.startsWith("castle_wars_") &&
                    it.id.contains("_main_door_")
            }
            return TimeUnit.MINUTES.toTicks(if (breachesGate) 4 else 1)
        }

        internal fun queueRoute(success: Boolean, list: MutableList<Int>, world: BotWorld, bot: Bot, target: String): BehaviourState {
            if (!success) {
                return BehaviourState.Failed(Reason.NoRoute)
            }
            val actions = mutableListOf<BotAction>()
            // Walk to the first route node before attempting distant object interactions.
            val start = list.firstOrNull()?.let { world.startTile(it) }
            if (start != null && !bot.tile.within(start, NEARBY)) {
                actions.add(BotWalkTo(start.x, start.y))
            }
            var nav: NavigationShortcut? = null
            for (edge in list) {
                val shortcut = world.shortcut(edge)
                if (shortcut != null) {
                    nav = shortcut
                } else {
                    actions.addAll(world.actions(edge) ?: continue)
                }
            }
            // A short final walk may have jittered outside a boundary tile. If the bot is still
            // outside the area and already within that walk's arrival radius, retry its exact tile.
            val finalWalk = actions.singleOrNull() as? BotWalkTo
            if (nav == null && finalWalk != null && finalWalk.radius > 0 && bot.tile.within(finalWalk.x, finalWalk.y, bot.tile.level, finalWalk.radius)) {
                actions[0] = finalWalk.copy(radius = 0)
            }
            if (actions.isNotEmpty()) {
                bot.queue(BehaviourFrame(Resolver("go_to_$target", 0, routeTimeout(actions), actions = actions)))
            }
            if (nav != null) {
                bot.queue(BehaviourFrame(nav))
            }
            if (bot.frames.isEmpty()) {
                return BehaviourState.Failed(Reason.NoRoute)
            }
            return BehaviourState.Running
        }
    }
}
