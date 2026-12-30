package content.skill.construction

import content.skill.construction.HouseConnections.connectStairs
import content.skill.construction.HouseGrid.DUNGEON_LEVEL
import content.skill.construction.HouseGrid.GROUND_LEVEL
import content.skill.construction.HouseGrid.UPPER_LEVEL
import content.skill.construction.HouseGrid.roomPosition
import content.skill.construction.HouseHotspots.addHouseFurniture
import content.skill.construction.HouseHotspots.directPortal
import content.skill.construction.HouseHotspots.hotspot
import content.skill.construction.HouseLoader.roomTemplate
import content.skill.construction.HouseRooms.addHouseRoom
import content.skill.construction.HouseRooms.hasHouse
import world.gregs.voidps.engine.data.definition.Rows
import world.gregs.voidps.engine.data.definition.Tables
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.obj.GameObjects

/** A furnished demonstration layout using the ordinary revision-634 room and furniture tables. */
object HousePartyLayout {
    data class Room(val x: Int, val y: Int, val level: Int, val id: String, val rotation: Int = 0) {
        val position = roomPosition(x, y, level)
    }

    val rooms = listOf(
        Room(3, 3, GROUND_LEVEL, "garden"),
        Room(3, 4, GROUND_LEVEL, "chapel", rotation = 3),
        Room(2, 3, GROUND_LEVEL, "formal_garden"),
        Room(4, 3, GROUND_LEVEL, "throne_room", rotation = 1),
        Room(3, 2, GROUND_LEVEL, "combat_room", rotation = 1),
        Room(2, 4, GROUND_LEVEL, "portal_chamber"),
        Room(4, 4, GROUND_LEVEL, "portal_chamber", rotation = 1),
        Room(5, 4, GROUND_LEVEL, "portal_chamber"),
        Room(3, 1, GROUND_LEVEL, "quest_hall"),
        Room(2, 2, GROUND_LEVEL, "skill_hall"),
        Room(4, 2, GROUND_LEVEL, "games_room"),
        Room(1, 3, GROUND_LEVEL, "formal_garden"),
        Room(1, 4, GROUND_LEVEL, "study"),
        Room(5, 3, GROUND_LEVEL, "workshop"),
        Room(5, 2, GROUND_LEVEL, "dining_room", rotation = 1),
        Room(4, 1, GROUND_LEVEL, "kitchen", rotation = 1),
        Room(2, 1, GROUND_LEVEL, "bedroom", rotation = 2),
        Room(1, 2, GROUND_LEVEL, "menagerie"),
        Room(1, 1, GROUND_LEVEL, "bedroom", rotation = 1),
        Room(5, 1, GROUND_LEVEL, "costume_room", rotation = 2),
        Room(2, 3, DUNGEON_LEVEL, "dungeon_stairs"),
        Room(3, 3, DUNGEON_LEVEL, "combat_room", rotation = 2),
        Room(4, 3, DUNGEON_LEVEL, "oubliette", rotation = 1),
        Room(2, 2, DUNGEON_LEVEL, "dungeon_stairs"),
        Room(3, 2, DUNGEON_LEVEL, "dungeon_junction"),
        Room(4, 2, DUNGEON_LEVEL, "dungeon_junction"),
        Room(2, 4, DUNGEON_LEVEL, "dungeon_junction"),
        Room(3, 4, DUNGEON_LEVEL, "treasure_room"),
        Room(3, 1, UPPER_LEVEL, "quest_hall"),
        Room(2, 1, UPPER_LEVEL, "bedroom", rotation = 2),
        Room(4, 1, UPPER_LEVEL, "parlour", rotation = 1),
        Room(4, 2, UPPER_LEVEL, "skill_hall"),
    )

    val chapel = roomPosition(3, 4, GROUND_LEVEL)
    val throne = roomPosition(4, 3, GROUND_LEVEL)
    val entrance = roomPosition(2, 3, GROUND_LEVEL)
    val dungeonStairs = roomPosition(2, 3, DUNGEON_LEVEL)
    val oubliette = roomPosition(4, 3, DUNGEON_LEVEL)
    val groundRing = roomPosition(3, 2, GROUND_LEVEL)
    val dungeonRing = roomPosition(3, 3, DUNGEON_LEVEL)
    val returnHall = roomPosition(2, 2, GROUND_LEVEL)
    val returnStairs = roomPosition(2, 2, DUNGEON_LEVEL)
    val treasureRoom = roomPosition(3, 4, DUNGEON_LEVEL)

    fun furnish(owner: Player, location: String) {
        if (owner.hasHouse()) return
        owner["house_location"] = location
        owner["house_style"] = if (location == "yanille") "dark_stone" else "fancy_stone"
        for (room in rooms) {
            owner.addHouseRoom(room.id, room.position, room.rotation)
        }
        // The alternate native skill-hall template has a stairwell leading down.
        owner.addHouseFurniture(returnHall, "skill_hall_stair_space_down", "marble_staircase")
        var portal = 0
        for (room in rooms) {
            val template = owner.roomTemplate(room.id, room.position)
            val hotspots = template.toCuboid().flatMap { GameObjects.at(it) }.mapNotNull { obj ->
                val group = hotspot(obj) ?: return@mapNotNull null
                val row = Rows.getOrNull("house_hotspots.${obj.id}") ?: return@mapNotNull null
                group to row.itemList("furniture")
            }.distinctBy { it.first }
            for ((group, furniture) in hotspots) {
                val chosen = when {
                    group == "garden_centrepiece_space" && room.id == "garden" -> "exit_portal"
                    group == "formal_garden_centrepiece_space" && room.position == entrance -> "dungeon_entrance"
                    group == "combat_ring" -> "combat_ring"
                    group == "throne_room_floor_space" || group.startsWith("throne_room_floor_space_") -> "trapdoor_4"
                    group == "throne_room_trapdoor_space" -> "trapdoor_3"
                    group == "oubliette_floor" -> "tentacle_pool"
                    group == "oubliette_prison" -> "bone_cage"
                    group.startsWith("dungeon_guard_space") -> listOf("skeleton_guard", "hellhound", "baby_red_dragon")[(room.x + room.y + group.length) % 3]
                    group == "treasure_room_monster_space" -> "steel_dragon"
                    group.startsWith("dungeon_trap_space") -> "spike_trap"
                    group == "oubliette_ladder_space" -> "mahogany_ladder"
                    group == "quest_hall_stair_space" && room.level == GROUND_LEVEL -> "marble_spiral"
                    group == "quest_hall_stair_space_down" && room.level == UPPER_LEVEL -> "marble_spiral"
                    room.id == "dungeon_stairs" && group in setOf("skill_hall_stair_space", "quest_hall_stair_space") -> "marble_staircase"
                    group.contains("stair_space") -> continue
                    else -> furniture.lastOrNull { (Tables.intOrNull("house_furniture.$it.level") ?: 100) <= 99 } ?: continue
                }
                if (chosen !in furniture) continue
                owner.addHouseFurniture(room.position, group, chosen)
                if (group.startsWith("portal_chamber_portal_space")) {
                    owner.directPortal(room.position, group, PORTALS[portal++ % PORTALS.size])
                }
            }
        }
        for (room in rooms) {
            owner.connectStairs(room.position)
        }
    }

    // All seven original portal destinations are represented.
    private val PORTALS = listOf(1, 4, 5, 3, 7, 2, 6)
}
