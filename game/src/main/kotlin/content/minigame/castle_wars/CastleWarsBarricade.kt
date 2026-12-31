package content.minigame.castle_wars

import content.entity.combat.Combat
import content.entity.combat.hit.directHit
import content.entity.effect.clearTransform
import content.entity.effect.transform
import content.entity.gfx.areaGfx
import org.rsmod.game.pathfinder.flag.CollisionFlag
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.client.clearCamera
import world.gregs.voidps.engine.client.message
import world.gregs.voidps.engine.client.shakeCamera
import world.gregs.voidps.engine.data.Settings
import world.gregs.voidps.engine.data.definition.Areas
import world.gregs.voidps.engine.entity.character.mode.EmptyMode
import world.gregs.voidps.engine.entity.character.mode.combat.CombatMovement
import world.gregs.voidps.engine.entity.character.mode.interact.Interact
import world.gregs.voidps.engine.entity.character.mode.interact.PlayerOnFloorItemInteract
import world.gregs.voidps.engine.entity.character.mode.interact.PlayerOnPlayerInteract
import world.gregs.voidps.engine.entity.character.npc.NPCs
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.chat.noInterest
import world.gregs.voidps.engine.entity.character.player.equip.equipped
import world.gregs.voidps.engine.entity.character.sound
import world.gregs.voidps.engine.entity.obj.GameObjects
import world.gregs.voidps.engine.entity.obj.ObjectLayer
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.inv.remove
import world.gregs.voidps.engine.inv.replace
import world.gregs.voidps.engine.map.collision.Collisions
import world.gregs.voidps.engine.map.collision.check
import world.gregs.voidps.engine.queue.queue
import world.gregs.voidps.engine.timer.Timer
import world.gregs.voidps.network.login.protocol.visual.update.player.EquipSlot
import world.gregs.voidps.type.Tile

class CastleWarsBarricade : Script {
    init {
        npcSpawn("castle_wars_barricade_*") {
            Collisions.add(tile.x, tile.y, tile.level, CollisionFlag.OBJECT_PROJECTILE_BLOCKER)
            set("absorb_melee", 0)
            set("absorb_stab", 0)
            set("absorb_slash", 0)
            set("absorb_crush", 0)
            set("absorb_range", 0)
            set("absorb_magic", 0)
            set("absorb_typeless", 0)
            set("absorb_damage", 0)
            set("absorb_blaze", 0)
            set("absorb_scorch", 0)
            set("absorb_dragonfire", 0)
            set("absorb_cannon", 0)
            set("absorb_deflect", 0)
        }

        npcDeath("castle_wars_barricade_*") {
            Collisions.remove(tile.x, tile.y, tile.level, CollisionFlag.OBJECT_PROJECTILE_BLOCKER)
            if (tile in Areas["castle_wars"] || tile in Areas["castle_wars_basement"]) {
                CastleWarsFlag.restoreDroppedFlagCollision(tile)
            }
        }

        npcDespawn("castle_wars_barricade_*") {
            Collisions.remove(tile.x, tile.y, tile.level, CollisionFlag.OBJECT_PROJECTILE_BLOCKER)
            if (tile in Areas["castle_wars"] || tile in Areas["castle_wars_basement"]) {
                CastleWarsFlag.restoreDroppedFlagCollision(tile)
            }
        }

        timerStart("barricade_attack") { 1 }

        timerTick("barricade_attack") {
            if (NPCs.at(tile).none { it.id.startsWith("castle_wars_barricade_") }) {
                return@timerTick Timer.CANCEL
            }
            val target = when (val current = mode) {
                is PlayerOnPlayerInteract -> if (current.option == "Attack") current.target else null
                is CombatMovement -> current.target
                else -> null
            }
            if (target is Player && CastleWars.opposingTeams(this, target) && target.tile.level == tile.level) {
                val origin = tile
                val blocked = Collisions.check(origin, CollisionFlag.OBJECT)
                if (blocked) Collisions.remove(origin.x, origin.y, origin.level, CollisionFlag.OBJECT)
                try {
                    Combat.combat(this, target)
                } finally {
                    if (blocked) Collisions.add(origin.x, origin.y, origin.level, CollisionFlag.OBJECT)
                }
            }
            Timer.CONTINUE
        }

        moved {
            if (NPCs.at(tile).any { it.id.startsWith("castle_wars_barricade_") }) {
                softTimers.start("barricade_attack")
            } else {
                softTimers.stop("barricade_attack")
            }
        }

        itemOption("Set-up", "barricade_castle_wars") {
            if (GameObjects.getLayer(tile, ObjectLayer.GROUND) != null) {
                // https://youtu.be/UUiSohxhRuw?t=178
                message("You can't set up a barricade here.")
                return@itemOption
            }
            if (NPCs.at(tile).any { it.id.startsWith("castle_wars_barricade_") }) {
                // https://youtu.be/UUiSohxhRuw?t=178
                message("You can't set up a barricade here.")
                return@itemOption
            }
            if (blocked(tile)) {
                message("You can't set up a barricade here.")
                return@itemOption
            }
            val team = equipped(EquipSlot.Cape).id.removeSuffix("_cloak_castle_wars")
            if (team != "saradomin" && team != "zamorak") return@itemOption
            val existing = NPCs.count { it.id == "castle_wars_barricade_$team" && !it.dead }
            val maxBarricades = Settings["castleWars.barricadeTeamLimit", 10]
            if (existing >= maxBarricades) {
                message("Your team has already set up $maxBarricades defensive barricades.")
                return@itemOption
            }
            if (!inventory.remove("barricade_castle_wars")) {
                return@itemOption
            }
            // Cancel pending object/item interactions but leave ordinary walking alone.
            val floorTarget = (mode as? PlayerOnFloorItemInteract)?.target?.tile
            if (mode is Interact || mode is CombatMovement) {
                mode = EmptyMode
                clearWatch()
                queue.clearWeak()
                suspension = null
                steps.clear()
                if (floorTarget != null && floorTarget != tile) walkTo(floorTarget)
            }
            anim("castle_wars_barricade_setup")
            val barricade = NPCs.addNow("castle_wars_barricade_$team", tile)
            if (barricade.index < 0) {
                inventory.add("barricade_castle_wars")
                return@itemOption
            }
            softTimers.start("barricade_attack")
        }

        itemOnNPCOperate("tinderbox", "castle_wars_barricade_*") { (target) ->
            if (target.transformId.endsWith("burning")) {
                noInterest()
                return@itemOnNPCOperate
            }
            target.transform("${target.id}_burning")
            target.queue("barricade_burn_down", BURN_TICKS) {
                if (target.transformId.endsWith("burning")) {
                    target.animDelay("castle_wars_barricade_collapse")
                    NPCs.remove(target)
                }
            }
        }

        itemOnNPCOperate("explosive_potion", "castle_wars_barricade_*") { (target, _, slot) ->
            if (target.transformId.endsWith("burning")) {
                noInterest()
                return@itemOnNPCOperate
            }
            if (NPCs.remove(target)) {
                inventory.remove(slot, "explosive_potion")
                areaGfx("fire_wave_impact", target.tile, height = 90)
            }
        }

        itemOption("Drop", "explosive_potion") { (_, slot) ->
            if (!inventory.remove(slot, "explosive_potion")) {
                return@itemOption
            }
            shakeCamera(5, 0, 0, 0, 0)
            delay(3)
            say("Ow!")
            directHit(150)
            sound("human_hit")
            // https://youtu.be/jpxVDaLInOQ?t=724
            message("You were injured by the exploding potion.")
            clearCamera()
        }

        itemOnNPCOperate("bucket_of_water", "castle_wars_barricade_*_burning") { (target) ->
            if (inventory.replace("bucket_of_water", "bucket")) {
                target.clearTransform()
                message("You put out the fire!")
            }
        }
    }

    private fun blocked(tile: Tile) = BLOCKED_AREAS.any { tile in Areas[it] }

    companion object {
        private const val BURN_TICKS = 10
        private val BLOCKED_AREAS = listOf(
            "castle_wars_saradomin_start_room",
            "castle_wars_zamorak_start_room",
            "castle_wars_stones_south_west",
            "castle_wars_stones_north_east",
            "castle_wars_rocks_north",
            "castle_wars_rocks_west",
            "castle_wars_rocks_east",
            "castle_wars_rocks_south",
        )
    }
}
