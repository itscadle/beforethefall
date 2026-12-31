package content.minigame.castle_wars

import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.client.message
import world.gregs.voidps.engine.entity.character.move.tele
import world.gregs.voidps.engine.entity.obj.GameObject
import world.gregs.voidps.engine.entity.obj.GameObjects
import world.gregs.voidps.engine.entity.obj.ObjectShape
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.inv.remove
import world.gregs.voidps.type.Direction
import world.gregs.voidps.type.Tile

/**
 * Walls around each castle can be scaled by tying a climbing rope to their battlements,
 * the rope stays until the arena is reset at the end of the game.
 */
class CastleWarsBattlements : Script {
    init {
        itemOnObjectOperate("climbing_rope", "castle_wars_battlements_*_climbable") { (target) ->
            if (CastleWars.playingTeam(this) == null) {
                message("You can't use that here.")
                return@itemOnObjectOperate
            }
            val decoration = GameObjects.getShape(target.tile, ObjectShape.WALL_DECOR_STRAIGHT_NO_OFFSET)
            if (decoration != null) {
                message(if (decoration.id == "castle_wars_battlements_rope") "There is already a rope tied here." else "You can't tie a rope here.")
                return@itemOnObjectOperate
            }
            if (!inventory.remove("climbing_rope")) {
                return@itemOnObjectOperate
            }
            val tile = target.tile
            val rotation = target.rotation
            GameObjects.add("castle_wars_battlements_rope", tile, ObjectShape.WALL_DECOR_STRAIGHT_NO_OFFSET, rotation)
            message("You tie the rope to the battlements.")
        }

        objectOperate("Climb", "castle_wars_battlements_rope") { (target) ->
            tele(ropeLanding(target))
        }
    }

    companion object {
        /** The native rope is a one-way climb from the outside to the adjacent wall tile. */
        fun ropeLanding(obj: GameObject): Tile = obj.tile.add(
            when (obj.rotation) {
                0 -> Direction.WEST
                1 -> Direction.NORTH
                2 -> Direction.EAST
                else -> Direction.SOUTH
            },
        )
    }
}
