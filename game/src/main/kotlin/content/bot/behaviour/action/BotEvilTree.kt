package content.bot.behaviour.action

import content.activity.evil_tree.EvilTree
import content.bot.Bot
import content.bot.behaviour.BehaviourFrame
import content.bot.behaviour.BehaviourState
import content.bot.behaviour.BotWorld
import content.bot.behaviour.activity.BotActivity
import content.bot.isBot
import org.rsmod.game.pathfinder.PathFinder
import org.rsmod.game.pathfinder.reach.ReachStrategy
import world.gregs.voidps.engine.client.variable.hasClock
import world.gregs.voidps.engine.data.definition.Tables
import world.gregs.voidps.engine.entity.character.mode.EmptyMode
import world.gregs.voidps.engine.entity.character.mode.interact.PlayerOnObjectInteract
import world.gregs.voidps.engine.entity.character.mode.move.findPath
import world.gregs.voidps.engine.entity.character.mode.move.target.TargetStrategy
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.obj.GameObject
import world.gregs.voidps.engine.entity.obj.GameObjects
import world.gregs.voidps.engine.get
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.map.collision.Collisions
import world.gregs.voidps.engine.timer.toTicks
import world.gregs.voidps.network.client.instruction.InteractObject
import world.gregs.voidps.network.client.instruction.Walk
import world.gregs.voidps.type.Tile
import java.util.concurrent.TimeUnit

/**
 * A specialist activity assigned by the existing bot manager for one Evil Tree.
 * All progress is performed through the same object instructions as a player.
 */
data class BotEvilTree(val event: Int, val role: Int) : BotAction {

    private val sides = if (role == 0) listOf("west", "north", "south", "east") else listOf("east", "south", "north", "west")

    override fun update(bot: Bot, world: BotWorld, frame: BehaviourFrame): BehaviourState {
        if (!EvilTree.active || EvilTree.dead || EvilTree.spawnId != event) {
            return BehaviourState.Success
        }
        val player = bot.player
        if (player.mode != EmptyMode || player.delayed || player.hasClock("movement_delay") || player.queue.contains("nurture_evil_sapling")) {
            return BehaviourState.Running
        }
        // Don't race off to finish an event that nobody has come to play.
        if (!hasVisitor()) {
            return BehaviourState.Running
        }
        val tree = sequenceOf(EvilTree.centre, EvilTree.spawnTile)
            .flatMap { GameObjects.at(it).asSequence() }
            .firstOrNull { obj ->
                if (EvilTree.sapling) {
                    obj.id.startsWith("evil_tree_seedling") || obj.id.startsWith("evil_tree_sapling") || obj.id.startsWith("evil_tree_young")
                } else {
                    obj.id == "evil_tree_${EvilTree.type}_full" || obj.id == "evil_tree_${EvilTree.type}_half" || obj.id == "evil_tree_${EvilTree.type}_weak"
                }
            } ?: return BehaviourState.Running
        if (EvilTree.sapling) {
            return workFromSide(player, world, tree, "Nurture")
        }
        val roots = Tables.get("evil_branches").rows().mapNotNull { row ->
            val tile = EvilTree.spawnTile.add(row.int("deltaX"), row.int("deltaY"))
            GameObjects.at(tile).firstOrNull { it.id == row.obj("spawn").removeSuffix("_spawn") }?.let { row.rowId to it }
        }
        if (player.inventory.contains("evil_tree_kindling")) {
            // Light fires from different, reachable sides instead of piling onto the same spot.
            val spots = Tables.get("evil_fires").rows().mapNotNull { row ->
                val tile = EvilTree.spawnTile.add(row.int("deltaX"), row.int("deltaY"))
                if (row.rowId !in sides ||
                    roots.any { it.second.tile.within(tile, 1) } ||
                    GameObjects.at(tile).any { it.id == row.obj("obj") }
                ) {
                    null
                } else {
                    row.rowId to tile
                }
            }
            val spot = spots.sortedBy { sides.indexOf(it.first) }.firstOrNull { (_, tile) -> freeAndReachable(player, tile) }?.second
            if (spot != null) {
                if (spot == player.tile) {
                    return interact(player, world, tree, "Light fire")
                }
                return walk(player, world, spot)
            }
        }
        // Prefer opposing groups of roots and let the other helper finish its current root.
        val occupied = mutableSetOf<GameObject>()
        Players.forEachInRadius(EvilTree.centre, 15) { other ->
            if (other !== player && other.isBot) {
                (other.mode as? PlayerOnObjectInteract)?.target?.let(occupied::add)
            }
        }
        val root = roots.sortedBy { sides.indexOf(it.first) }.firstOrNull { (_, obj) -> obj !in occupied }?.second
        return if (root != null) workFromSide(player, world, root, "Chop") else workFromSide(player, world, tree, "Chop")
    }

    /**
     * Pick an accessible interaction tile from the object's real, rotated footprint.
     * Opposite side preferences stop both helpers taking the same nearest route.
     * Never change normal player collision or teleport a helper into place.
     */
    private fun workFromSide(player: Player, world: BotWorld, obj: GameObject, option: String): BehaviourState {
        val strategy = TargetStrategy(player, obj)
        val tiles = sides.asSequence().flatMap { side ->
            val candidates = when (side) {
                "west" -> (0 until obj.height).map { obj.tile.add(-1, it) }
                "east" -> (0 until obj.height).map { obj.tile.add(obj.width, it) }
                "south" -> (0 until obj.width).map { obj.tile.add(it, -1) }
                else -> (0 until obj.width).map { obj.tile.add(it, obj.height) }
            }
            candidates.sortedBy { it.distanceTo(player.tile) }.asSequence()
        }
        val stand = tiles.firstOrNull { tile ->
            ReachStrategy.reached(
                flags = Collisions.map,
                srcX = tile.x,
                srcZ = tile.y,
                level = tile.level,
                srcSize = player.size,
                destX = strategy.tile.x,
                destZ = strategy.tile.y,
                destWidth = strategy.sizeX,
                destHeight = strategy.sizeY,
                objRot = strategy.rotation,
                objShape = strategy.shape,
                blockAccessFlags = strategy.bitMask,
            ) &&
                freeAndReachable(player, tile)
        } ?: return BehaviourState.Wait(3, BehaviourState.Running)
        return if (stand == player.tile) interact(player, world, obj, option) else walk(player, world, stand)
    }

    private fun freeAndReachable(player: Player, tile: Tile): Boolean {
        if (Players.at(tile).any { it !== player }) return false
        if (tile == player.tile) return true
        val route = get<PathFinder>().findPath(player, TargetStrategy(player, tile), null)
        return route.success && !route.alternative
    }

    private fun walk(player: Player, world: BotWorld, tile: Tile): BehaviourState {
        world.execute(player, Walk(tile.x, tile.y))
        return BehaviourState.Wait(3, BehaviourState.Running)
    }

    private fun interact(player: Player, world: BotWorld, obj: GameObject, option: String): BehaviourState {
        val index = obj.def(player).options?.indexOf(option) ?: -1
        if (index >= 0) {
            world.execute(player, InteractObject(obj.intId, obj.x, obj.y, index + 1))
        }
        return BehaviourState.Wait(2, BehaviourState.Running)
    }

    companion object {
        const val ID = "evil_tree_helper"

        fun activity(event: Int, role: Int) = BotActivity(ID, timeout = TimeUnit.HOURS.toTicks(2), actions = listOf(BotEvilTree(event, role)), reactive = listOf(BotEatFood(60)))

        fun hasVisitor(): Boolean {
            if (!EvilTree.active || EvilTree.dead) return false
            var visitor = false
            Players.forEachInRadius(EvilTree.centre, 15) { if (!it.isBot && !it.dead) visitor = true }
            return visitor
        }
    }
}
