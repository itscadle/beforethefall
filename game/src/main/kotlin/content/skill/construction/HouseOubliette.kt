package content.skill.construction

import content.entity.combat.hit.directHit
import content.skill.construction.House.Companion.houseBase
import content.skill.construction.House.Companion.houseOwner
import content.skill.construction.HouseGrid.roomPosition
import content.skill.construction.HouseGrid.roomZone
import content.skill.construction.HouseHotspots.houseFurniture
import content.skill.construction.HouseRooms.houseRoom
import content.skill.summoning.canFight
import content.skill.summoning.commandFamiliarAttack
import content.skill.summoning.follower
import world.gregs.voidps.engine.GameLoop
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.entity.character.Character
import world.gregs.voidps.engine.entity.character.areaSound
import world.gregs.voidps.engine.entity.character.mode.combat.CombatMovement
import world.gregs.voidps.engine.entity.character.move.tele
import world.gregs.voidps.engine.entity.character.npc.NPC
import world.gregs.voidps.engine.entity.character.npc.NPCs
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.character.player.clearRenderEmote
import world.gregs.voidps.engine.entity.character.player.renderEmote
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.sound
import world.gregs.voidps.engine.timer.Timer
import world.gregs.voidps.type.Zone
import world.gregs.voidps.type.random

/**
 * Oubliettes hold the players dropped into them from the throne room, or caught by a teleport trap, in a cage.
 * Flame pits and tentacle pools hurt anyone inside them while challenge mode is on, spikes only hurt when landing on them.
 * https://runescape.wiki/w/Oubliette?oldid=3920857
 */
class HouseOubliette : Script {
    init {
        moved {
            if (!contains("house_owner") && !softTimers.contains("oubliette")) {
                return@moved
            }
            if (oublietteFloor() == null) {
                // Restore the normal render set on the first dry tile, not the next damage tick.
                softTimers.stop("oubliette")
            } else if (!softTimers.contains("oubliette")) {
                softTimers.start("oubliette")
            }
        }

        timerStart("oubliette") {
            if (oublietteFloor() == "tentacle_pool") {
                if (visuals.tele) {
                    renderEmote("swim")
                } else {
                    // Let the step from the dry tile finish before switching to swimming.
                    softTimers.start("oubliette_swim")
                }
            }
            2
        }

        timerStart("oubliette_swim") { 1 }
        timerTick("oubliette_swim") {
            if (oublietteFloor() == "tentacle_pool") {
                renderEmote("swim")
            }
            Timer.CANCEL
        }

        timerTick("oubliette") {
            val floor = oublietteFloor() ?: return@timerTick Timer.CANCEL
            if (houseOwner()?.get("house_challenge_mode", false) != true) {
                return@timerTick Timer.CONTINUE
            }
            when (floor) {
                // https://runescape.wiki/w/Flame_pit?oldid=4298947
                "flame_pit" -> directHit(random.nextInt(12, 37))
                // https://runescape.wiki/w/Tentacle_pool?oldid=4299066
                "tentacle_pool" -> if (random.nextInt(3) == 0) { // Guessed
                    val tentacle = tentacle()
                    tentacle.anim("tentacle_monster_attack")
                    areaSound("poh_tentacle_hit", tile)
                    directHit(random.nextInt(0, 41))
                }
            }
            Timer.CONTINUE
        }

        npcSpawn("poh_tentacle") {
            if (contains("poh_tentacle_victim")) softTimers.start("poh_tentacle_familiar")
        }
        npcTimerStart("poh_tentacle_familiar") { 1 }
        npcTimerTick("poh_tentacle_familiar") {
            // The normal death queue owns the drop and despawn for a defeated tentacle.
            if (dead) return@npcTimerTick Timer.CANCEL
            val hp = levels.get(Skill.Constitution)
            // A familiar landing real hits keeps this particular tentacle present until the fight resolves.
            if (hp < get("poh_tentacle_previous_hp", 200)) set("poh_tentacle_until", GameLoop.tick + 15)
            set("poh_tentacle_previous_hp", hp)
            val victim = get<String>("poh_tentacle_victim")?.let(Players::findByAccount)
            val familiar = victim?.follower
            if (victim == null || familiar == null || !familiarMayAttackTentacle(familiar, this) || GameLoop.tick >= get("poh_tentacle_until", 0)) {
                NPCs.remove(this)
                return@npcTimerTick Timer.CANCEL
            }
            if (familiar.mode !is CombatMovement) victim.commandFamiliarAttack(this, silent = true)
            Timer.CONTINUE
        }

        timerStop("oubliette") {
            remove<NPC>("poh_active_tentacle")?.takeIf { !it.dead && NPCs.indexed(it.index) === it }?.let { NPCs.remove(it) }
            softTimers.clear("oubliette_swim")
            clearRenderEmote()
        }
    }

    private fun Player.tentacle(): NPC {
        val familiar = follower
        // Preserve the ordinary three-tick visual when no combat familiar can help.
        if (familiar == null || !familiar.canFight() || familiar.dead || familiar.tile.level != tile.level || familiar.tile.zone != tile.zone) {
            return NPCs.add("poh_tentacle", tile, ticks = 3)
        }
        val existing = get<NPC>("poh_active_tentacle")
        if (existing != null && !existing.dead && NPCs.indexed(existing.index) === existing) return existing
        // A finite lifetime lets a familiar land normal attacks without keeping orphaned hazards alive.
        val npc = NPCs.add("poh_tentacle", tile)
        npc["poh_tentacle_victim"] = accountName
        npc["poh_tentacle_until"] = GameLoop.tick + 15
        set("poh_active_tentacle", npc)
        return npc
    }

    companion object {
        /** The 634 NPC has no player attack option. Only the actual victim's combat familiar may target it. */
        fun familiarMayAttackTentacle(source: Character, tentacle: NPC): Boolean {
            if (source !is NPC || source.dead || source.ownerIndex < 0 || tentacle.dead || tentacle.id != "poh_tentacle") return false
            val victim = Players.indexed(source.ownerIndex) ?: return false
            return victim.follower === source &&
                source.canFight() &&
                tentacle.get<String>("poh_tentacle_victim") == victim.accountName &&
                victim.oublietteFloor() == "tentacle_pool" &&
                victim.tile.zone == tentacle.tile.zone &&
                source.tile.zone == tentacle.tile.zone &&
                victim.houseOwner()?.get("house_challenge_mode", false) == true
        }

        /** The harmful floor the player is currently standing on, not just the room's furniture. */
        fun Player.oublietteFloor(): String? {
            val base = houseBase() ?: return null
            val owner = houseOwner() ?: return null
            val position = roomPosition(base, tile.zone) ?: return null
            val corner = tile.zone.tile
            if (owner.houseRoom(position) != "oubliette" || tile.x - corner.x !in 2..5 || tile.y - corner.y !in 2..5) {
                return null
            }
            return owner.houseFurniture(position, "oubliette_floor").takeIf { it == "flame_pit" || it == "tentacle_pool" }
        }

        /**
         * Drops the player into the middle of the oubliette at [position] in [owner]'s house
         */
        fun Player.fallIntoOubliette(owner: Player, base: Zone, position: Int) {
            val floor = owner.houseFurniture(position, "oubliette_floor")
            tele(roomZone(base, position).tile.add(3 + random.nextInt(2), 3 + random.nextInt(2)))
            anim(if (floor == "tentacle_pool") "human_fall_from_sky_water" else "human_fall_from_sky")
            sound(
                when (floor) {
                    "spikes" -> "poh_pitfall_land_spikes"
                    "flame_pit" -> "poh_pitfall_land_fire"
                    "tentacle_pool" -> "poh_pitfall_land_water"
                    else -> "poh_pitfall_land_floor"
                },
            )
            if (floor == "spikes") {
                directHit(random.nextInt(50, 151)) // Guessed
            }
        }
    }
}
