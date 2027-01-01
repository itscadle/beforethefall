package content.bot.behaviour.action

import content.bot.Bot
import content.bot.BotManager
import content.bot.allocation.BotSpawns
import content.bot.behaviour.BehaviourFrame
import content.bot.behaviour.BehaviourState
import content.bot.behaviour.BotWorld
import content.bot.behaviour.Reason
import content.bot.behaviour.loadout.botItem
import content.bot.bot
import content.bot.isBot
import content.entity.combat.Target
import content.entity.combat.attackers
import content.entity.player.combat.special.specialAttack
import content.quest.instance
import content.quest.joinInstance
import content.skill.construction.House.Companion.arrival
import content.skill.construction.House.Companion.createHouse
import content.skill.construction.House.Companion.houseBase
import content.skill.construction.House.Companion.houseOwner
import content.skill.construction.House.Companion.inOwnHouse
import content.skill.construction.House.Companion.isFloorFree
import content.skill.construction.House.Companion.leaveHouse
import content.skill.construction.House.Companion.openHouseDoor
import content.skill.construction.HouseFurniture.Companion.altarBonus
import content.skill.construction.HouseGrid
import content.skill.construction.HouseGrid.roomZone
import content.skill.construction.HousePartyBots
import content.skill.construction.HousePartyChat
import content.skill.construction.HousePartyLayout
import content.skill.construction.HouseThroneRoom.Companion.activateChallenge
import world.gregs.voidps.engine.GameLoop
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.client.ui.hasOpen
import world.gregs.voidps.engine.data.definition.Areas
import world.gregs.voidps.engine.data.definition.InterfaceDefinitions
import world.gregs.voidps.engine.data.definition.ItemDefinitions
import world.gregs.voidps.engine.data.definition.Tables
import world.gregs.voidps.engine.entity.character.mode.EmptyMode
import world.gregs.voidps.engine.entity.character.mode.combat.CombatMovement
import world.gregs.voidps.engine.entity.character.move.tele
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.character.player.equip.equipped
import world.gregs.voidps.engine.entity.character.player.name
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.level.Level
import world.gregs.voidps.engine.entity.item.Item
import world.gregs.voidps.engine.entity.obj.GameObject
import world.gregs.voidps.engine.entity.obj.GameObjects
import world.gregs.voidps.engine.entity.obj.ObjectShape
import world.gregs.voidps.engine.get
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.equipment
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.network.client.instruction.ChatPublic
import world.gregs.voidps.network.client.instruction.InteractDialogue
import world.gregs.voidps.network.client.instruction.InteractInterface
import world.gregs.voidps.network.client.instruction.InteractInterfaceObject
import world.gregs.voidps.network.client.instruction.InteractObject
import world.gregs.voidps.network.client.instruction.InteractPlayer
import world.gregs.voidps.network.login.protocol.visual.update.player.EquipSlot
import world.gregs.voidps.type.Direction
import world.gregs.voidps.type.Tile
import world.gregs.voidps.type.random
import kotlin.math.absoluteValue

/** Real player bots, not NPCs or fake visual effects: the normal interaction packets train and fight. */
data object BotPohHosting : BotAction {
    override fun update(bot: Bot, world: BotWorld, frame: BehaviourFrame): BehaviourState {
        val allocation = bot.allocation
        if (allocation !in HousePartyBots.ALLOCATIONS) return BehaviourState.Failed(Reason.Invalid("Not a POH party member."))
        val player = bot.player
        if (player.dead || player.delayed) return BehaviourState.Running
        val location = allocation!!.removePrefix("poh_hosting_")
        val peers = get<BotManager>().bots.filter { it.allocation == allocation }
        if (!player["poh_bot_prepared", false]) {
            prepare(bot, peers)
        }
        val host = peers.firstOrNull { it.role == "poh_host" }?.player
        if (host != null && bot.role in setOf("poh_guest", "poh_social") && escapeCage(player, host, world)) return BehaviourState.Running
        when (bot.role) {
            "poh_host" -> host(player, location, world)
            "poh_advertiser" -> advertise(player, peers.filter { it.role == "poh_advertiser" }.map { it.player }, host, location, world)
            "poh_social" -> if (host != null) visit(player, host, location, world, benchOnly = true)
            "poh_guest" -> if (host != null) {
                if (GameLoop.tick < player["poh_ring_respawn_until", 0] ||
                    (GameLoop.tick < player["poh_ring_reposition_until", 0] && player.mode !is EmptyMode && player.mode !is CombatMovement)
                ) {
                    return BehaviourState.Running
                }
                if (recoverRingAfterDeath(player, host, world)) return BehaviourState.Running
                if (separateRingCrowd(player, host)) return BehaviourState.Running
                if (pursueAcrossRing(player, host, world)) return BehaviourState.Running
                retaliate(player, host, world)
                maybeSpecial(bot, world, frame)
                visit(player, host, location, world)
            }
        }
        return BehaviourState.Running
    }

    private fun prepare(bot: Bot, peers: List<Bot>) {
        val player = bot.player
        val seed = player.accountName.hashCode().absoluteValue
        val host = bot.role == "poh_host"
        val guest = bot.role == "poh_guest"
        val benchOnly = bot.role == "poh_social"
        // Each enabled house reserves two of its ordinary guest slots, not two extra bots.
        // Preparing a replacement after a guest leaves fills the missing floor reservation.
        val reserved = if (guest && (BotSpawns.getOrNull(bot.allocation ?: "")?.count ?: 0) > 0) {
            player.get<Int>("poh_bomber_task") ?: listOf(3, 4).firstOrNull { task -> peers.none { it !== bot && it.player["poh_bomber_task", -1] == task } }
        } else {
            null
        }
        if (reserved != null) {
            player["poh_bomber_task"] = reserved
        }
        val task = player["poh_bomber_task", seed % 6]
        val outfitIndex = (seed / 6) % COMBAT_OUTFITS.size
        val selectedOutfit = COMBAT_OUTFITS[outfitIndex]
        // Only the two reserved guests wear Dharok; keep the other seeded roles intact.
        val combatOutfit = if (selectedOutfit == DHAROK_OUTFIT) COMBAT_OUTFITS[(outfitIndex + 1) % COMBAT_OUTFITS.size] else selectedOutfit
        val dharok = guest && reserved != null
        val dungeonBomber = dharok && task >= 4
        val combat = if (host) {
            99
        } else if (dungeonBomber) {
            95 + seed % 5
        } else if (dharok) {
            80 + seed % 10
        } else if (guest) {
            70 + seed % 30
        } else {
            15 + seed % 85
        }
        for (skill in listOf(Skill.Attack, Skill.Strength, Skill.Defence, Skill.Constitution, Skill.Ranged, Skill.Magic)) {
            val level = if (skill == Skill.Constitution) combat * 10 else combat
            player.experience.set(skill, Level.experience(skill, level))
            player.levels.set(skill, level)
        }
        if (host) {
            for (skill in listOf(Skill.Construction, Skill.Firemaking, Skill.Prayer)) {
                player.experience.set(skill, Level.experience(skill, 99))
                player.levels.set(skill, 99)
            }
            player.inventory.add("tinderbox")
        } else if (guest) {
            val prayer = 20 + seed % 65
            player.experience.set(Skill.Prayer, Level.experience(Skill.Prayer, prayer))
            player.levels.set(Skill.Prayer, prayer)
            player.experience.set(Skill.Thieving, Level.experience(Skill.Thieving, combat))
            player.levels.set(Skill.Thieving, combat)
        }
        val advertiser = bot.role == "poh_advertiser"
        val slot = peers.filter { it.role == "poh_advertiser" }.indexOf(bot).coerceAtLeast(0)
        val outfit = when {
            host -> HOST_OUTFIT
            advertiser -> SOCIAL_OUTFITS[(slot + if (bot.allocation == "poh_hosting_yanille") 0 else 3) % SOCIAL_OUTFITS.size]
            dharok -> DHAROK_OUTFIT
            !benchOnly && task >= 3 -> combatOutfit
            else -> SOCIAL_OUTFITS[(seed / 6) % SOCIAL_OUTFITS.size]
        }
        player.equipment.transaction {
            for ((slot, id) in outfit) {
                if (ItemDefinitions.getOrNull(id) != null) set(slot.index, botItem(id, 1))
            }
            if (!host) {
                val choices = when {
                    combat >= 90 -> CAPES + listOf("fire_cape", "fire_cape", "fire_cape")
                    combat >= 50 -> CAPES
                    else -> LOW_LEVEL_CAPES
                }
                val cape = choices[(seed / 6 / 3) % choices.size]
                if (ItemDefinitions.getOrNull(cape) != null) set(EquipSlot.Cape.index, botItem(cape, 1))
            }
        }
        // The roaming specialist searches for players rather than being pinned by
        // an auto-retaliation loop with dungeon guards. Guards can still damage him.
        if (guest) player["auto_retaliate"] = !dungeonBomber
        if (guest && task >= 3) {
            val main = outfit[EquipSlot.Weapon]
            val (special, energy) = SPECIAL_WEAPONS[(seed / 6 / COMBAT_OUTFITS.size) % SPECIAL_WEAPONS.size]
            if (main == "dharoks_greataxe") {
                // Main-floor fighters use normal prayers; dungeon fighters use curses.
                player["poh_death_prayer"] = if (task == 3) "retribution" else "wrath"
                val prayer = if (dungeonBomber) 99 else 85 + seed % 10
                player.experience.set(Skill.Prayer, Level.experience(Skill.Prayer, prayer))
                player.levels.set(Skill.Prayer, prayer)
            } else if (main == "karils_crossbow") {
                player.equipment.transaction { set(EquipSlot.Ammo.index, Item("bolt_rack", 500)) }
            } else if (main != null && ItemDefinitions.getOrNull(special) != null) {
                val spec = if (combat < 75 && special == "armadyl_godsword") "dragon_dagger_p++" else special
                player.inventory.add(spec)
                player["poh_main_weapon"] = main
                player["poh_spec_weapon"] = spec
                player["poh_spec_energy"] = if (spec == special) energy else 250
                val rackFighters = peers.count { it.role == "poh_guest" && it.player.get<String>("poh_fun_weapon") != null }
                if ((task == 3 || (task == 4 && seed / 6 % 3 != 0)) && rackFighters < 2) {
                    player["poh_fun_weapon"] = FUN_WEAPONS[if (rackFighters == 0) seed / 6 % 2 else 2]
                }
            }
        }
        player["trade_filter"] = "off"
        player["poh_bot_prepared"] = true
        // These provisioned role bots must not create combat rewards or item drops.
        bot.standIn = true
    }

    private fun host(player: Player, location: String, world: BotWorld) {
        if (!player.inOwnHouse()) {
            HousePartyLayout.furnish(player, location)
            val arrival = player.createHouse(buildMode = false)
            val base = player.houseBase() ?: return
            // The host starts at their lever before admitting visitors.
            val lever = objects(base, HousePartyLayout.throne).firstOrNull { it.id == "mahogany_lever" }
            val stand = lever?.tile?.zone?.toCuboid()?.filter { isFloorFree(it) }?.minByOrNull { it.distanceTo(lever.tile) }
            player.tele(stand ?: arrival)
            if (lever != null) player.activateChallenge(lever, pvp = true)
            // A public party host leaves the garden entrances open, using the ordinary house door operation.
            Script.launch {
                val doors = Tables.objList("house_styles.${player["house_style", "basic_wood"]}.doors")
                for (room in HousePartyLayout.rooms) {
                    for (door in objects(base, room.position).filter { it.id in doors }) {
                        if (GameObjects.findOrNull(door.tile, door.id) != null) player.openHouseDoor(door)
                    }
                }
            }
            return
        }
        if (player.hasOpen("dialogue_multi2")) {
            dialogue(player, "dialogue_multi2", "line2", world)
            return
        }
        if (player.mode !is EmptyMode || player.steps.isNotEmpty()) return
        val base = player.houseBase() ?: return
        val burners = objects(base, HousePartyLayout.chapel).filter { it.id == "marble_burners" }
        if (burners.isNotEmpty()) {
            if (player.inventory.count("clean_marrentill") == 0) player.inventory.add("clean_marrentill", 14)
            interact(player, burners.minBy { it.tile.distanceTo(player.tile) }, "Light", world)
            return
        }
        if (!player["house_pvp_mode", false]) {
            objects(base, HousePartyLayout.throne).firstOrNull { it.id == "mahogany_lever" }?.let {
                interact(player, it, "Challenge-mode", world)
            }
            return
        }
        val throne = roomZone(base, HousePartyLayout.throne)
        val middle = throne.tile.add(3, 3)
        val trapGuests = Players.any {
            it.isBot &&
                it.houseOwner() === player &&
                it["poh_trap_visit", false] &&
                it.tile.level == middle.level &&
                it.tile.x - middle.x in 0..1 &&
                it.tile.y - middle.y in 0..1
        }
        if (trapGuests && GameLoop.tick >= player["poh_next_drop", 0]) {
            objects(base, HousePartyLayout.throne).firstOrNull { it.id == "mahogany_lever" }?.let {
                interact(player, it, "Pull", world)
                player["poh_next_drop"] = GameLoop.tick + 35
            }
            return
        }
        val altar = objects(base, HousePartyLayout.chapel).firstOrNull { it.id.startsWith("prayer_altar_gilded") } ?: return
        if (player.tile.zone != altar.tile.zone) {
            val tile = altar.tile.zone.toCuboid().filter { isFloorFree(it) }.minByOrNull { it.distanceTo(altar.tile) } ?: return
            player.walkTo(tile)
        }
    }

    private fun advertise(player: Player, advertisers: List<Player>, host: Player?, location: String, world: BotWorld) {
        val slot = advertisers.indexOf(player).coerceAtLeast(0)
        val previous = player.get<Tile>("poh_ad_stand")
        val tile = if (previous != null && player["poh_ad_slot", -1] == slot) {
            previous
        } else {
            val stand = advertisingStands(location).getOrNull(slot) ?: return
            player["poh_ad_stand"] = stand
            player["poh_ad_slot"] = slot
            stand
        }
        if (player.tile != tile) {
            if (player.mode is EmptyMode && player.steps.isEmpty()) player.walkTo(tile)
            return
        }
        val owner = host ?: return
        if (!owner.inOwnHouse()) return
        val tick = GameLoop.tick
        val next = owner["poh_next_ad", 0]
        val ready = advertisers.filter { !it.dead && it.get<Tile>("poh_ad_stand") == it.tile }
        val nextSpeaker = ready.minWithOrNull(compareBy({ it["poh_last_ad", Int.MIN_VALUE / 2] }, { it.accountName }))
        if (tick >= next && nextSpeaker === player) {
            val slogan = variedAdChoice(owner, player, "slogan", AD_SLOGANS.indices)
            val colour = variedAdChoice(owner, player, "colour", 0..11)
            val effect = variedAdChoice(owner, player, "effect", 0..5)
            val text = "${AD_SLOGANS[slogan]} - ${owner.name}"
            world.execute(player, ChatPublic(text, (colour shl 8) or effect))
            player["poh_last_ad"] = tick
            owner["poh_next_ad"] = tick + 10 + random.nextInt(4)
        }
        if (tick >= player["poh_next_emote", 0] && player.steps.isEmpty()) {
            player.anim(listOf("emote_dance", "emote_twirl", "emote_wave", "emote_cheer").random(random))
            player["poh_next_emote"] = tick + 12 + random.nextInt(35)
        }
    }

    /** Avoid the last two house announcements and the advertiser's own previous choice. */
    private fun variedAdChoice(owner: Player, advertiser: Player, field: String, choices: IntRange): Int {
        val key = "poh_ad_$field"
        val last = owner["${key}_last", -1]
        val previous = owner["${key}_previous", -1]
        val personal = advertiser[key, -1]
        val available = choices.filter { it != last && it != previous && it != personal }
        val choice = available.random(random)
        owner["${key}_previous"] = last
        owner["${key}_last"] = choice
        advertiser[key] = choice
        return choice
    }

    internal fun advertisingPortal(location: String): GameObject? {
        val exit = Tables.tile("house_locations.$location.exit")
        return (-5..5).asSequence().flatMap { x -> (-5..5).asSequence().map { y -> exit.add(x, y) } }
            .flatMap { GameObjects.at(it).asSequence() }.firstOrNull { it.id == "house_portal_$location" }
    }

    internal fun advertisingStands(location: String): List<Tile> {
        val exit = Tables.tile("house_locations.$location.exit")
        val portal = advertisingPortal(location) ?: return emptyList()
        val eligible = Areas["poh_hosting_$location"].filter { stand ->
            stand.distanceTo(exit) >= 2 && portal.nearestTo(stand).distanceTo(stand) >= 2 && isFloorFree(stand)
        }.sortedWith(compareBy({ it.distanceTo(exit) }, { it.id }))
        // Keep the three spaces visibly separated without standing in the actual portal or its approach.
        val selected = mutableListOf<Tile>()
        for (stand in eligible) {
            if (selected.all { it.distanceTo(stand) >= 2 }) selected.add(stand)
            if (selected.size == 3) return selected
        }
        for (stand in eligible) {
            if (stand !in selected) selected.add(stand)
            if (selected.size == 3) break
        }
        return selected
    }

    /** Guests who are waiting on a host or deciding on another visit occupy real public tiles. */
    private fun waitNearPortal(player: Player, location: String, exit: Tile, world: BotWorld) {
        if (player.tile.level != exit.level || player.tile.distanceTo(exit) > 8 || player.mode !is EmptyMode || player.steps.isNotEmpty()) return
        val portal = advertisingPortal(location) ?: return
        val advertising = advertisingStands(location).toSet()
        val occupied = mutableSetOf<Tile>()
        Players.forEachNear(exit, 8) { other ->
            if (other !== player) {
                occupied.add(other.tile)
                other.get<Tile>("poh_wait_stand")?.let(occupied::add)
            }
        }
        val regular = Areas["poh_hosting_$location"].filter { stand ->
            stand.distanceTo(exit) in 2..8 &&
                portal.nearestTo(stand).distanceTo(stand) >= 2 &&
                isFloorFree(stand) &&
                stand !in advertising &&
                stand !in occupied
        }.sortedBy { it.id }
        val reserved = player.get<Tile>("poh_wait_stand")
        if (player.tile == reserved && reserved in regular) return
        if (regular.isEmpty()) {
            player.clear("poh_wait_stand")
            return
        }
        // Expand reachable local tiles using the same native collision rules as ordinary walking.
        // This keeps a guest from repeatedly choosing the far side of a wall or fence.
        val reachable = mutableSetOf(player.tile)
        val queue = ArrayDeque<Tile>()
        queue.add(player.tile)
        while (queue.isNotEmpty()) {
            val tile = queue.removeFirst()
            for (direction in Direction.cardinal) {
                val next = tile.add(direction)
                if (next.distanceTo(exit) <= 8 && next !in reachable && world.canTravel(tile, direction.delta.x, direction.delta.y)) {
                    reachable.add(next)
                    queue.add(next)
                }
            }
        }
        val available = regular.filter { it in reachable }
        if (available.isEmpty()) {
            player.clear("poh_wait_stand")
            return
        }
        val offset = player.accountName.hashCode().absoluteValue % available.size
        val ordered = available.drop(offset) + available.take(offset)
        val stand = reserved?.takeIf { it in available } ?: ordered.minWithOrNull(
            compareBy(
                { it.distanceTo(exit) > 5 },
                { tile -> occupied.count { it.distanceTo(tile) <= 1 } },
                { it.distanceTo(exit) },
            ),
        ) ?: return
        player["poh_wait_stand"] = stand
        if (player.tile != stand) player.walkTo(stand)
    }

    private fun visit(player: Player, host: Player, location: String, world: BotWorld, benchOnly: Boolean = false) {
        val tick = GameLoop.tick
        val seed = player.accountName.hashCode().absoluteValue
        val task = if (benchOnly) 2 else player["poh_bomber_task", seed % 6] // Prayer, social, upstairs and downstairs combat, and trapdoor guests.
        val social = benchOnly || (task == 2 && seed / 6 % 3 == 0)
        val exit = Tables.tile("house_locations.$location.exit")
        if (player.houseOwner() !== host) {
            if (player.houseOwner() != null) player.leaveHouse()
            if (!host.inOwnHouse() || host["house_locked", false] || host["house_build_mode", false] || tick < player["poh_return", 0]) {
                waitNearPortal(player, location, exit, world)
                return
            }
            if (player.tile.distanceTo(exit) > 8) {
                player.tele(exit)
                return
            }
            val instance = host.instance() ?: return
            player.clear("poh_wait_stand")
            if (task < 3 && !social && player.inventory.count("dragon_bones") == 0) player.inventory.add("dragon_bones", 28)
            player["poh_trap_visit"] = false
            player.clear("poh_rack_choice")
            player.clear("poh_rack_dialogue")
            player.clear("poh_ring_pursuit")
            player.clear("poh_bomber_armed")
            player.clear("poh_bomber_patrol_until")
            player.clear("poh_bomber_patrol_halls")
            player.clear("poh_bomber_patrol_tile")
            player.clear("poh_chat_opponent")
            player.clear("poh_question_until")
            player.clear("poh_trap_stand")
            player.clear("poh_cage_next_attempt")
            player.clear("poh_seat_target")
            player.clear("poh_seat_reserve_until")
            player.clear("poh_ring_spread_tile")
            player.clear("poh_ring_next_spread")
            player.clear("poh_ring_respawn_until")
            player.clear("poh_ring_reposition_until")
            player.clear("poh_ring_crowded_since")
            player["poh_ring_positioned"] = false
            player["poh_prayer_walk_attempts"] = 0
            player["instance_logout"] = true
            player.joinInstance(instance)
            player.tele(player.arrival(host, instance))
            player["poh_visit_until"] = tick + if (benchOnly) 650 + random.nextInt(450) else 180 + random.nextInt(180)
            return
        }
        val rackDialogue = player.get<String>("poh_rack_dialogue")
        val rackChoice = player["poh_rack_choice", 0]
        if (rackDialogue != null && rackChoice > 0 && player.hasOpen(rackDialogue)) {
            dialogue(player, rackDialogue, "line$rackChoice", world)
            return
        }
        if (player.hasOpen("dialogue_skill_creation")) {
            player["skill_creation_amount"] = player.inventory.count("dragon_bones")
            dialogue(player, "dialogue_skill_creation", "choice1", world)
            return
        }
        val base = player.houseBase() ?: return
        val trapped = task == 5 &&
            player["poh_trap_visit", false] &&
            player.tile.zone == roomZone(base, HousePartyLayout.oubliette) &&
            player.tile.x - player.tile.zone.tile.x in 2..5 &&
            player.tile.y - player.tile.zone.tile.y in 2..5
        // A trapped visitor must escape the actual cage (or die safely), never time out through its bars.
        val inRingFight = player["house_ring", ""] == "combat" && (player.mode as? CombatMovement)?.target is Player
        val roamingBombFight = player["poh_bomber_task", -1] == 4 && player["house_dungeon_pvp", false] && (player.mode as? CombatMovement)?.target is Player
        if ((!trapped && !inRingFight && !roamingBombFight && player["poh_visit_until", 0] <= tick) || (task < 3 && !social && player.inventory.count("dragon_bones") == 0)) {
            // The normal house leave operation handles instances, challenge state and owned items.
            player.leaveHouse()
            player["poh_return"] = tick + 8 + random.nextInt(18)
            return
        }
        maybeTalk(player, host, base, social, task, world)
        if (player.mode !is EmptyMode || player.steps.isNotEmpty()) return
        if (task < 4 && player.tile.level == base.level) {
            returnToGround(player, base, world)
            return
        }
        if (social) {
            socialize(player, host, base, world, benchOnly)
            return
        }
        if (task < 3) {
            val altar = objects(base, HousePartyLayout.chapel).firstOrNull { it.id.startsWith("prayer_altar_gilded") } ?: return
            if (altarBonus(altar) != 3.5) return
            // Native interaction pathfinding chooses the nearest side; distribute visitors
            // among the usable orthogonal perimeter tiles instead of converging on one.
            val stands = prayerStands(altar)
            if (stands.isNotEmpty()) {
                val stand = stands[(player.accountName.hashCode().absoluteValue / 6) % stands.size]
                if (player.tile != stand && player["poh_prayer_walk_attempts", 0] < 2) {
                    player.inc("poh_prayer_walk_attempts")
                    player.walkTo(stand)
                    return
                }
            }
            val slot = player.inventory.indexOf("dragon_bones")
            if (slot >= 0) world.execute(player, InteractInterfaceObject(altar.intId, altar.x, altar.y, 149, 0, player.inventory[slot].def.id, slot))
            return
        }
        if (task == 5) {
            if (player.tile.level == base.level) {
                player["poh_trap_visit"] = false
                player.clear("poh_trap_stand")
            } else {
                player["poh_trap_visit"] = true
                val throne = roomZone(base, HousePartyLayout.throne)
                val middle = throne.tile.add(3, 3)
                val center = listOf(middle, middle.addX(1), middle.addY(1), middle.add(1, 1))
                val others = Players.filter { it !== player && it.houseOwner() === host && it.tile.level == middle.level }
                val target = player.get<Tile>("poh_trap_stand")
                val available = center.filter { stand -> others.none { it.tile == stand || (it["poh_trap_visit", false] && it.get<Tile>("poh_trap_stand") == stand) } }
                val stand = target?.takeIf { it in available } ?: available.minByOrNull { it.distanceTo(player.tile) }
                if (stand == null) {
                    player.clear("poh_trap_stand")
                    wanderSocial(player, throne)
                } else {
                    player["poh_trap_stand"] = stand
                    if (player.tile != stand) player.walkTo(stand)
                }
                return
            }
        }
        val dungeon = task >= 4
        if (dungeon && player.tile.level != base.level) {
            objects(base, HousePartyLayout.entrance).firstOrNull { it.id == "dungeon_entrance" }?.let { interact(player, it, "Enter", world) }
            return
        }
        val wrathBomber = player["poh_bomber_task", -1] == 4
        if (dungeon && ((wrathBomber && bomberPatrolHalls(player)) || (!player.contains("poh_bomber_task") && seed / 6 % 3 == 0))) {
            hallFight(player, host, base, world, roamingBomber = wrathBomber)
            return
        }
        val position = if (dungeon) HousePartyLayout.dungeonRing else HousePartyLayout.groundRing
        val ringZone = roomZone(base, position)
        // A guest who escaped the cage still has to unlock ordinary dungeon doors.
        if (dungeon && player.tile.zone != ringZone) {
            val blockedDoor = player.tile.zone.toCuboid().flatMap { GameObjects.at(it) }
                .filter { it.id.startsWith("poh_dungeon_") && it.id.endsWith("_closed") }
                .minByOrNull { it.tile.distanceTo(ringZone.tile.add(3, 3)) }
            if (blockedDoor != null && player.tile.distanceTo(blockedDoor.tile) <= 7) {
                interact(player, blockedDoor, if (player.accountName.hashCode().absoluteValue / 6 % 2 == 0) "Force" else "Pick-lock", world)
                return
            }
        }
        val funWeapon = player.get<String>("poh_fun_weapon")
        val rackItem = when {
            funWeapon == null -> null
            player.equipped(EquipSlot.Weapon).id != funWeapon -> funWeapon
            funWeapon == "wooden_sword" && player.equipped(EquipSlot.Shield).id != "wooden_shield_weapons_rack" -> "wooden_shield_weapons_rack"
            else -> null
        }
        if (rackItem != null && player["house_ring", ""] != "combat") {
            if (player.inventory.contains(rackItem)) {
                if (equipInventory(player, rackItem, world, if (rackItem == "wooden_shield_weapons_rack") EquipSlot.Shield else EquipSlot.Weapon)) {
                    player.clear("poh_rack_choice")
                    player.clear("poh_rack_dialogue")
                }
                return
            }
            val rack = objects(base, position).firstOrNull { it.id in setOf("weapons_rack", "extra_weapons_rack", "glove_rack") }
            val stock = rack?.let { Tables.itemListOrNull("house_storage.${it.id}.items") }
            val choice = stock?.indexOf(rackItem) ?: -1
            if (rack != null && stock != null && choice >= 0) {
                player["poh_rack_choice"] = choice + 1
                player["poh_rack_dialogue"] = "dialogue_multi${stock.size}"
                interact(player, rack, "Search", world)
                return
            }
        }
        val ring = objects(base, position).filter { it.id == "combat_ring" }
        val fighters = ringFighters(player, host, ringZone)
        if (player["house_ring", ""] != "combat") {
            player["poh_ring_positioned"] = false
            val ropes = ring.filter { it.def(player).options?.contains("Climb-over") == true }.sortedBy { it.tile.id }
            if (ropes.isEmpty()) return
            // Different guests prefer different ropes; if one side is crowded, another takes priority.
            val offset = (seed / 6) % ropes.size
            val ordered = ropes.drop(offset) + ropes.take(offset)
            ordered.minWithOrNull(
                compareBy(
                    { rope ->
                        val inside = rope.tile.add(rope.direction().rotate(if (rope.shape == ObjectShape.WALL_STRAIGHT) -2 else -1))
                        fighters.count { it.tile.distanceTo(inside) <= 1 }
                    },
                    { rope -> rope.tile.distanceTo(player.tile) },
                ),
            )?.let { interact(player, it, "Climb-over", world) }
            return
        }
        if (spreadRing(player, ringZone, fighters, seed)) return
        val attack = player.options.indexOf("Attack")
        if (attack == -1) return
        val target = fighters.filter { candidate ->
            (
                (candidate.isBot && candidate.bot.role == "poh_guest" && availableRingOpponent(player, candidate, fighters)) ||
                    (!candidate.isBot && (wrathBomber || seed / 6 % 5 == 0) && fighters.count { it.isBot && (it.mode as? CombatMovement)?.target === candidate } < 2)
                ) &&
                Target.attackable(player, candidate, message = false)
        }.minWithOrNull(
            compareBy(
                { (it.mode as? CombatMovement)?.target !== player },
                { fighters.count { other -> (other.mode as? CombatMovement)?.target === it } },
                { it.mode is CombatMovement },
                { it.tile == player.tile },
                { it.tile.distanceTo(player.tile) },
            ),
        ) ?: return
        world.execute(player, InteractPlayer(target.index, attack))
    }

    /** A ring-assigned visitor can choose to climb back over rather than get stuck retaliating outside. */
    private fun recoverRingAfterDeath(player: Player, host: Player, world: BotWorld): Boolean {
        if (player["poh_ring_respawn_until", 0] == 0) return false
        val seed = player.accountName.hashCode().absoluteValue
        val task = player["poh_bomber_task", seed % 6]
        val base = host.houseBase()
        val ring = if (task == 3) HousePartyLayout.groundRing else HousePartyLayout.dungeonRing
        if (player.houseOwner() !== host ||
            base == null ||
            task < 3 ||
            (task >= 4 && !player.contains("poh_bomber_task") && seed / 6 % 3 == 0) ||
            (player["poh_bomber_task", -1] == 4 && player["poh_bomber_patrol_halls", false]) ||
            player.tile.zone != roomZone(base, ring) ||
            player["house_ring", ""] == "combat"
        ) {
            player.clear("poh_ring_respawn_until")
            return false
        }
        // Guards can reacquire a freshly respawned player outside the dungeon rope.
        // Re-entry uses the ordinary interaction, not immunity or a movement teleport.
        if (player.mode is CombatMovement) {
            player.mode = EmptyMode
            player.steps.clear()
        }
        if (player.mode !is EmptyMode || player.steps.isNotEmpty()) return true
        return crossRing(player, inside = false, world)
    }

    private fun ringFighters(player: Player, host: Player, zone: world.gregs.voidps.type.Zone) = Players.filter {
        it !== player && !it.dead && it.houseOwner() === host && it.tile.zone == zone && it["house_ring", ""] == "combat"
    }

    /** Prefer actual duels rather than sending every idle fighter onto a single bot. */
    private fun availableRingOpponent(player: Player, candidate: Player, fighters: List<Player>): Boolean {
        val opponent = (candidate.mode as? CombatMovement)?.target
        if (opponent === player) return true
        if (opponent is Player && !opponent.dead) return false
        return fighters.none { (it.mode as? CombatMovement)?.target === candidate }
    }

    /** Only break stalled, crowded player-bot combat; ordinary adjacent fighting is unchanged. */
    private fun separateRingCrowd(player: Player, host: Player): Boolean {
        val fight = player.mode as? CombatMovement
        val target = fight?.target as? Player
        if (player.houseOwner() !== host || player["house_ring", ""] != "combat" || target == null || target.dead) {
            player.clear("poh_ring_crowded_since")
            return false
        }
        val fighters = ringFighters(player, host, player.tile.zone)
        val stacked = fighters.count { it.tile == player.tile }
        if (stacked < 2 && target.tile != player.tile) {
            player.clear("poh_ring_crowded_since")
            return false
        }
        val tick = GameLoop.tick
        val since = player["poh_ring_crowded_since", tick]
        player["poh_ring_crowded_since"] = since
        if (tick - since < 5 || tick < player["poh_ring_reposition_until", 0]) return false
        val seed = player.accountName.hashCode().absoluteValue
        if (!spreadRing(player, player.tile.zone, fighters, seed, force = true)) return false
        player.clear("poh_ring_crowded_since")
        player["poh_ring_reposition_until"] = tick + 15
        return true
    }

    /** Spread visitors across genuine, unoccupied ring tiles through native walking. */
    private fun spreadRing(player: Player, zone: world.gregs.voidps.type.Zone, fighters: List<Player>, seed: Int, force: Boolean = false): Boolean {
        val tick = GameLoop.tick
        if (tick < player["poh_ring_next_spread", 0] && !force) return false
        val overlapping = fighters.any { it.tile == player.tile }
        if (!force && player["poh_ring_positioned", false] && !overlapping) return false
        val stands = zone.toCuboid().filter { tile ->
            isFloorFree(tile) &&
                GameObjects.at(tile).any {
                    it.shape == ObjectShape.GROUND_DECOR && (it.id.startsWith("combat_ring") || it.id.startsWith("combat_mat"))
                }
        }.sortedBy { it.id }
        if (stands.isEmpty()) return false
        val offset = (seed / 6) % stands.size
        val ordered = stands.drop(offset) + stands.take(offset)
        val stand = ordered.filter { tile ->
            (!force || tile != player.tile) &&
                fighters.none {
                    it.tile == tile || (it.get<Tile>("poh_ring_spread_tile") == tile && GameLoop.tick < it["poh_ring_next_spread", 0])
                }
        }.minWithOrNull(
            compareBy(
                { tile -> fighters.count { it.tile.distanceTo(tile) <= 1 } },
                { tile -> tile.distanceTo(player.tile) },
            ),
        ) ?: return false
        player["poh_ring_positioned"] = true
        player["poh_ring_spread_tile"] = stand
        player["poh_ring_next_spread"] = tick + 20
        if (stand == player.tile) return false
        player.walkTo(stand)
        return true
    }

    private fun maybeSpecial(bot: Bot, world: BotWorld, frame: BehaviourFrame) {
        val player = bot.player
        // House rack items are removed by native leaveHouse. The original primary remains in inventory.
        if (player.get<String>("poh_fun_weapon") != null) {
            val primary = player.get<String>("poh_main_weapon")
            if (player.houseOwner() == null && primary != null && player.equipped(EquipSlot.Weapon).isEmpty()) {
                equipInventory(player, primary, world)
            }
            return
        }
        val fight = player.mode as? CombatMovement
        val target = fight?.target as? Player
        val fightingPlayer = pvpArea(player) && target != null && !target.dead
        val spec = player.get<String>("poh_spec_weapon")
        val main = player.get<String>("poh_main_weapon")
        val worn = player.equipped(EquipSlot.Weapon).id
        // Restore the main weapon even when combat was interrupted, the opponent died,
        // or the next target is a dungeon NPC. Otherwise a bot can carry its spent special
        // weapon into the next fight and swing it normally for several hits.
        if (spec != null && main != null && spec != main && worn == spec && (!player.specialAttack || !fightingPlayer)) {
            player.specialAttack = false
            BotSpecAttack(spec, main, player["poh_spec_energy", 250]).update(bot, world, frame)
            player["poh_next_spec"] = GameLoop.tick + 10 + random.nextInt(15)
            return
        }
        if (!fightingPlayer) {
            if (spec != null) player.specialAttack = false
            return
        }
        player.get<String>("poh_death_prayer")?.let { prayer ->
            if (!player["poh_bomber_armed", false] && fight.started) {
                player.levels.set(Skill.Constitution, 10)
                player["poh_bomber_armed"] = true
            }
            BotPray(prayer).update(bot, world, frame)
            return
        }
        if (spec == null || main == null) return
        if (player.specialAttack || worn == spec || (fight.started && GameLoop.tick >= player["poh_next_spec", 0])) {
            BotSpecAttack(spec, main, player["poh_spec_energy", 250]).update(bot, world, frame)
            if (player.specialAttack) player["poh_next_spec"] = GameLoop.tick + 10 + random.nextInt(15)
        }
    }

    /** An imprisoned guest keeps trying the real one-person door even when attacked from outside. */
    private fun escapeCage(player: Player, host: Player, world: BotWorld): Boolean {
        if (player.houseOwner() !== host) return false
        val base = player.houseBase() ?: return false
        val zone = roomZone(base, HousePartyLayout.oubliette)
        if (player.tile.zone != zone || player.tile.x - zone.tile.x !in 2..5 || player.tile.y - zone.tile.y !in 2..5) return false
        player.clear("poh_trap_stand")
        // Cancel the prisoner's own attack/chase, not the opponent or the normal PvP permission.
        if (player.mode is CombatMovement) {
            player.mode = EmptyMode
            player.steps.clear()
        }
        val tick = GameLoop.tick
        if (player.mode !is EmptyMode || player.steps.isNotEmpty() || tick < player["poh_cage_next_attempt", 0] || tick < host["poh_cage_next_attempt", 0]) return true
        val door = objects(base, HousePartyLayout.oubliette).filter { it.id.endsWith("_cage_door_closed") }.minByOrNull { it.tile.distanceTo(player.tile) } ?: return true
        // The ordinary door briefly opens for one player; others wait and retry as soon as it closes.
        player["poh_cage_next_attempt"] = tick + 5
        host["poh_cage_next_attempt"] = tick + 4
        val option = if (player.accountName.hashCode().absoluteValue / 6 % 2 == 0) "Force" else "Pick-lock"
        interact(player, door, option, world)
        return true
    }

    private fun pvpArea(player: Player) = player["house_ring", ""] == "combat" || player["house_dungeon_pvp", false]

    private fun retaliate(player: Player, host: Player, world: BotWorld) {
        if (!pvpArea(player) || player.houseOwner() !== host) return
        val attacker = player.attackers.filterIsInstance<Player>().firstOrNull {
            !it.isBot && !it.dead && it.houseOwner() === host && Target.attackable(player, it, message = false)
        } ?: return
        if ((player.mode as? CombatMovement)?.target === attacker) return
        val attack = player.options.indexOf("Attack")
        if (attack >= 0) world.execute(player, InteractPlayer(attacker.index, attack))
    }

    /**
     * A normal combat path cannot cross a ring rope. In the PvP dungeon, pursue
     * an existing opponent through the native climb-over interaction and then attack again.
     * Ground-floor ring rules are never bypassed.
     */
    private fun pursueAcrossRing(player: Player, host: Player, world: BotWorld): Boolean {
        val pending = player.get<String>("poh_ring_pursuit")
        val target = if (pending != null) Players.findByAccount(pending) else (player.mode as? CombatMovement)?.target as? Player
        if (target == null ||
            target.dead ||
            player.houseOwner() !== host ||
            target.houseOwner() !== host ||
            !player["house_dungeon_pvp", false] ||
            !target["house_dungeon_pvp", false] ||
            (
                player.tile.zone != target.tile.zone &&
                    !(
                        player["poh_bomber_task", -1] == 4 &&
                            player.tile.level == target.tile.level &&
                            target["house_ring", ""] != "combat" &&
                            player.tile.distanceTo(target.tile) <= 12 &&
                            (pending != null || player["house_ring", ""] == "combat")
                        )
                )
        ) {
            player.clear("poh_ring_pursuit")
            return false
        }
        val inside = player["house_ring", ""] == "combat"
        val targetInside = target["house_ring", ""] == "combat"
        if (inside == targetInside) {
            if (pending == null) return false
            player.clear("poh_ring_pursuit")
            val attack = player.options.indexOf("Attack")
            if (attack >= 0 && Target.attackable(player, target, message = false)) {
                world.execute(player, InteractPlayer(target.index, attack))
                return true
            }
            return false
        }
        val tick = GameLoop.tick
        if (pending == null) {
            player["poh_ring_pursuit"] = target.accountName
            player["poh_ring_pursuit_until"] = tick + 35
            player["poh_ring_pursuit_next"] = tick
        } else if (tick >= player["poh_ring_pursuit_until", 0]) {
            player.clear("poh_ring_pursuit")
            player.mode = EmptyMode
            return false
        }
        if (tick < player["poh_ring_pursuit_next", 0] || (player.mode !is EmptyMode && player.mode !is CombatMovement)) return true
        player["poh_ring_pursuit_next"] = tick + 3
        return crossRing(player, inside, world)
    }

    private fun crossRing(player: Player, inside: Boolean, world: BotWorld): Boolean {
        val ropes = player.tile.zone.toCuboid().flatMap { GameObjects.at(it) }.filter {
            it.id == "combat_ring" && it.def(player).options?.contains("Climb-over") == true
        }
        // A roaming fighter exits via a straight rope: a nearest corner can have
        // a diagonal landing the ordinary wall interaction cannot reach.
        val choices = if (inside && player["poh_bomber_task", -1] == 4) ropes.filter { it.shape == ObjectShape.WALL_STRAIGHT }.ifEmpty { ropes } else ropes
        val rope = choices.minByOrNull { rope ->
            if (inside && player["poh_bomber_task", -1] == 4) player.tile.distanceTo(rope.tile.add(rope.direction().rotate(-2))) else player.tile.distanceTo(rope.tile)
        } ?: return false
        if (inside) {
            val landing = rope.tile.add(rope.direction().rotate(if (rope.shape == ObjectShape.WALL_STRAIGHT) -2 else -1))
            if (player.tile != landing) {
                player.walkTo(landing)
                return true
            }
        }
        interact(player, rope, "Climb-over", world)
        return true
    }

    /** Alternate ring bouts with hall patrols on uneven intervals, never interrupting an active fight. */
    private fun bomberPatrolHalls(player: Player): Boolean {
        val tick = GameLoop.tick
        val until = player["poh_bomber_patrol_until", 0]
        if (until == 0 || tick >= until) {
            player["poh_bomber_patrol_halls"] = until != 0 && !player["poh_bomber_patrol_halls", false]
            player["poh_bomber_patrol_until"] = tick + 35 + random.nextInt(46)
            player.clear("poh_bomber_patrol_tile")
        }
        return player["poh_bomber_patrol_halls", false]
    }

    private fun hallFight(player: Player, host: Player, base: world.gregs.voidps.type.Zone, world: BotWorld, roamingBomber: Boolean = false) {
        if (!player["house_dungeon_pvp", false]) return
        if (player["house_ring", ""] == "combat" && crossRing(player, true, world)) return
        val attack = player.options.indexOf("Attack")
        if (attack < 0) return
        val targets = Players.filter {
            it !== player &&
                !it.dead &&
                it.houseOwner() === host &&
                it.tile.level == player.tile.level &&
                it["house_dungeon_pvp", false] &&
                (it["house_ring", ""] != "combat" || (roamingBomber && player.tile.zone == it.tile.zone)) &&
                it.tile.distanceTo(player.tile) <= 7 &&
                Target.attackable(player, it, message = false)
        }.filter { candidate ->
            candidate.isBot || Players.count { it.isBot && (it.mode as? CombatMovement)?.target === candidate } < 2
        }
        val target = if (roamingBomber) {
            targets.sortedBy { it.tile.distanceTo(player.tile) }.take(3).randomOrNull(random)
        } else {
            targets.minWithOrNull(compareBy({ it.isBot }, { it.tile.distanceTo(player.tile) }))
        }
        if (target != null) {
            if (roamingBomber && target["house_ring", ""] == "combat") {
                player["poh_ring_pursuit"] = target.accountName
                player["poh_ring_pursuit_until"] = GameLoop.tick + 35
                player["poh_ring_pursuit_next"] = GameLoop.tick
                if (pursueAcrossRing(player, host, world)) return
            }
            world.execute(player, InteractPlayer(target.index, attack))
            return
        }
        val rooms = HousePartyLayout.rooms.filter {
            it.id == "dungeon_junction" ||
                (!roamingBomber && it.id == "oubliette") ||
                (roamingBomber && it.level == HouseGrid.DUNGEON_LEVEL && it.id in setOf("dungeon_stairs", "combat_room"))
        }
        val chosen = if (roamingBomber) {
            val previous = player.get<Tile>("poh_bomber_patrol_tile")
            if (previous != null && player.tile != previous) {
                previous.zone
            } else {
                val zones = rooms.map { roomZone(base, it.position) }
                val adjacent = zones.filter { it != player.tile.zone && it.tile.distanceTo(player.tile.zone.tile) == 8 }
                (adjacent.ifEmpty { zones.filter { it != player.tile.zone } }).randomOrNull(random) ?: player.tile.zone
            }
        } else {
            roomZone(base, rooms[(player.accountName.hashCode().absoluteValue / 6 + GameLoop.tick / 30) % rooms.size].position)
        }
        val zone = chosen
        val stand = zone.toCuboid().filter { isFloorFree(it) }.minByOrNull { it.distanceTo(zone.tile.add(1, 1)) } ?: return
        if (roamingBomber) player["poh_bomber_patrol_tile"] = stand
        val blocked = player.tile.zone.toCuboid().flatMap { GameObjects.at(it) }
            .filter { it.id.startsWith("poh_dungeon_") && it.id.endsWith("_closed") }
            .minByOrNull { it.tile.distanceTo(zone.tile.add(3, 3)) }
        if (blocked != null && player.tile.zone != zone) {
            interact(player, blocked, "Force", world)
            return
        }
        if (player.tile != stand) player.walkTo(stand)
    }

    private fun returnToGround(player: Player, base: world.gregs.voidps.type.Zone, world: BotWorld) {
        // Visitors cannot use the throne-room ladder during challenge mode. Take the ordinary stairs.
        if (player["house_ring", ""] == "combat" && crossRing(player, inside = true, world)) return
        val stairs = (objects(base, HousePartyLayout.dungeonStairs) + objects(base, HousePartyLayout.returnStairs))
            .filter { it.id == "marble_staircase" && it.def(player).options?.contains("Climb-up") == true }
            .minByOrNull { it.tile.distanceTo(player.tile) } ?: return
        if (player.tile.zone != stairs.tile.zone) {
            val closed = player.tile.zone.toCuboid().flatMap { GameObjects.at(it) }
                .filter { it.id.startsWith("poh_dungeon_") && it.id.endsWith("_closed") && it.tile.distanceTo(player.tile) <= 7 }
                .minByOrNull { it.tile.distanceTo(stairs.tile) }
            if (closed != null) {
                interact(player, closed, "Force", world)
                return
            }
        }
        interact(player, stairs, "Climb-up", world)
    }

    private fun socialize(player: Player, host: Player, base: world.gregs.voidps.type.Zone, world: BotWorld, benchOnly: Boolean) {
        val tick = GameLoop.tick
        val seed = player.accountName.hashCode().absoluteValue / 6
        val seat = player.get<GameObject>("house_seat")
        if (seat != null) {
            if (tick >= player["poh_seated_until", 0]) {
                player["poh_seat_after"] = tick + 45 + random.nextInt(75)
                player.get<Tile>("house_seat_from")?.let { player.walkTo(it) }
                if (seat.id.endsWith("_throne")) host["poh_throne_available_after"] = tick + 70
            }
            return
        }
        val throne = roomZone(base, HousePartyLayout.throne)
        val middle = throne.tile.add(3, 3)
        val trapGuest = Players.any {
            it !== player &&
                it.houseOwner() === host &&
                it.tile.level == middle.level &&
                it.tile.x - middle.x in 0..1 &&
                it.tile.y - middle.y in 0..1
        }
        if (!benchOnly && seed % 2 == 0 && trapGuest && host["house_pvp_mode", false] && tick >= host["poh_next_drop", 0]) {
            objects(base, HousePartyLayout.throne).firstOrNull { it.id == "mahogany_lever" }?.let {
                interact(player, it, "Pull", world)
                host["poh_next_drop"] = tick + 45 + random.nextInt(30)
                return
            }
        }
        if (tick < player["poh_seat_after", 0]) {
            wanderSocial(player, throne)
            return
        }
        val chairs = objects(base, HousePartyLayout.throne).filter { it.id.endsWith("_throne") }
        val occupied = Players.count {
            it.houseOwner() === host && it.get<GameObject>("house_seat")?.id?.endsWith("_throne") == true
        }
        val canThrone = !benchOnly && tick >= host["poh_throne_available_after", 0] && (occupied == 0 || (occupied == 1 && seed % 5 == 0))
        val reserved = Players.filter { it !== player && it.houseOwner() === host && tick < it["poh_seat_reserve_until", 0] }.mapNotNull { it.get<Tile>("poh_seat_target") }.toSet()
        val benches = objects(base, HousePartyLayout.throne).filter { it.id.contains("bench") && it.tile !in reserved }
        val dining = objects(base, HouseGrid.roomPosition(5, 2, HouseGrid.GROUND_LEVEL)).filter { it.id.contains("bench") && it.tile !in reserved }
        // Never reserve the final free throne-room bench for a bot. Additional visitors use the dining room or stroll.
        val seats = when {
            canThrone && chairs.isNotEmpty() && seed % 2 == 0 -> chairs.filter { it.tile !in reserved }
            benches.size > 1 -> benches
            dining.size > 1 -> dining
            else -> emptyList()
        }
        val target = seats.minByOrNull { it.tile.distanceTo(player.tile) }
        if (target == null) {
            wanderSocial(player, throne)
            return
        }
        player["poh_seat_target"] = target.tile
        player["poh_seat_reserve_until"] = tick + 25
        player["poh_seated_until"] = tick + 100 + random.nextInt(100)
        if (target.id.endsWith("_throne")) host["poh_throne_available_after"] = tick + 75
        interact(player, target, "Sit-on", world)
    }

    private fun wanderSocial(player: Player, throne: world.gregs.voidps.type.Zone) {
        val tick = GameLoop.tick
        if (tick < player["poh_next_stroll", 0]) return
        val candidates = throne.toCuboid().filter { tile ->
            isFloorFree(tile) && tile.distanceTo(throne.tile.add(3, 3)) >= 3 && tile.distanceTo(player.tile) in 2..12 && Players.none { it.tile == tile }
        }
        val destination = candidates.randomOrNull(random) ?: return
        player["poh_next_stroll"] = tick + 12 + random.nextInt(30)
        player.walkTo(destination)
    }

    private fun maybeTalk(player: Player, host: Player, base: world.gregs.voidps.type.Zone, social: Boolean, task: Int, world: BotWorld) {
        val training = task < 3 && !social && player.tile.zone == roomZone(base, HousePartyLayout.chapel)
        val seated = social && (player.get<GameObject>("house_seat") != null || player.tile.zone == roomZone(base, HousePartyLayout.throne))
        val line = HousePartyChat.ambient(player, host, training, seated) ?: return
        world.execute(player, ChatPublic(line.trim(), 0))
    }

    private fun prayerStands(altar: GameObject): List<Tile> = altar.tile.zone.toCuboid().filter { tile ->
        val edge = altar.nearestTo(tile)
        isFloorFree(tile) && (kotlin.math.abs(edge.x - tile.x) + kotlin.math.abs(edge.y - tile.y) == 1)
    }.sortedBy { it.id }

    private fun objects(base: world.gregs.voidps.type.Zone, position: Int): List<GameObject> = roomZone(base, position).toCuboid().flatMap { GameObjects.at(it) }

    private fun equipInventory(player: Player, item: String, world: BotWorld, equipSlot: EquipSlot = EquipSlot.Weapon): Boolean {
        val slot = player.inventory.indexOf(item)
        if (slot < 0) return false
        val def = InterfaceDefinitions.getOrNull("inventory") ?: return false
        val component = InterfaceDefinitions.getComponent("inventory", "inventory") ?: return false
        val id = InterfaceDefinitions.getComponentId("inventory", "inventory") ?: return false
        val options = component.options ?: component.getOrNull("options") ?: emptyArray()
        val option = options.indexOfFirst { it == "Equip" || it == "Wield" }
        if (option == -1) return false
        return world.execute(player, InteractInterface(def.id, id, player.inventory[slot].def.id, slot, option)) &&
            player.equipped(equipSlot).id == item
    }

    private fun interact(player: Player, target: GameObject, option: String, world: BotWorld) {
        // InteractObject has no plane field; the server resolves it on the player's current floor.
        if (target.tile.level != player.tile.level || !GameObjects.contains(target)) return
        val index = target.def(player).options?.indexOf(option) ?: -1
        if (index >= 0) world.execute(player, InteractObject(target.intId, target.x, target.y, index + 1))
    }

    private fun dialogue(player: Player, id: String, component: String, world: BotWorld) {
        val def = InterfaceDefinitions.getOrNull(id) ?: return
        val index = InterfaceDefinitions.getComponentId(id, component) ?: return
        world.execute(player, InteractDialogue(def.id, index, -1))
    }

    private val AD_SLOGANS = listOf(
        "g altar - dungeon - max house",
        "350% prayer xp - portals - pvp",
        "max house - lit altar - combat rings",
        "open house - lit gilded altar",
        "dungeon pvp - safe deaths - g altar",
        "bones welcome - max house - portals",
        "lit 350% altar - everyone welcome",
        "combat rings - dungeon - come fight",
        "g altar - safe dungeon pvp - max house",
        "prayer training - portals - house party",
    )

    private val HOST_OUTFIT = mapOf(EquipSlot.Hat to "white_partyhat", EquipSlot.Cape to "construction_cape_t", EquipSlot.Chest to "gilded_platebody", EquipSlot.Legs to "gilded_platelegs")
    private val SOCIAL_OUTFITS = listOf(
        mapOf(EquipSlot.Chest to "monks_robe_top", EquipSlot.Legs to "monks_robe_bottom"),
        mapOf(EquipSlot.Hat to "blue_partyhat", EquipSlot.Chest to "black_platebody", EquipSlot.Legs to "black_platelegs"),
        mapOf(EquipSlot.Hat to "wizard_hat", EquipSlot.Chest to "wizard_robe_top", EquipSlot.Legs to "blue_skirt"),
        mapOf(EquipSlot.Hat to "iron_full_helm", EquipSlot.Chest to "iron_platebody", EquipSlot.Legs to "iron_platelegs"),
        mapOf(EquipSlot.Hat to "red_partyhat", EquipSlot.Chest to "monks_robe_top", EquipSlot.Legs to "black_dhide_chaps"),
        mapOf(EquipSlot.Hat to "helm_of_neitiznot", EquipSlot.Chest to "rune_platebody", EquipSlot.Legs to "rune_platelegs", EquipSlot.Weapon to "dragon_scimitar"),
        mapOf(EquipSlot.Hat to "red_partyhat", EquipSlot.Chest to "gilded_platebody", EquipSlot.Legs to "gilded_platelegs", EquipSlot.Cape to "construction_cape_t"),
        mapOf(EquipSlot.Hat to "berserker_helm", EquipSlot.Chest to "proselyte_hauberk", EquipSlot.Legs to "proselyte_cuisse"),
        mapOf(EquipSlot.Hat to "torags_helm", EquipSlot.Chest to "torags_platebody", EquipSlot.Legs to "torags_platelegs"),
        mapOf(EquipSlot.Hat to "purple_partyhat", EquipSlot.Chest to "granite_body", EquipSlot.Legs to "granite_legs"),
        mapOf(EquipSlot.Hat to "white_partyhat", EquipSlot.Chest to "monks_robe_top", EquipSlot.Legs to "monks_robe_bottom", EquipSlot.Cape to "construction_cape"),
        mapOf(EquipSlot.Hat to "guthans_helm", EquipSlot.Chest to "guthans_platebody", EquipSlot.Legs to "guthans_chainskirt"),
    )
    private val DHAROK_OUTFIT = mapOf(EquipSlot.Hat to "dharoks_helm", EquipSlot.Chest to "dharoks_platebody", EquipSlot.Legs to "dharoks_platelegs", EquipSlot.Weapon to "dharoks_greataxe")
    private val COMBAT_OUTFITS = listOf(
        mapOf(EquipSlot.Hat to "rune_full_helm", EquipSlot.Chest to "rune_platebody", EquipSlot.Legs to "rune_platelegs", EquipSlot.Weapon to "rune_scimitar"),
        mapOf(EquipSlot.Hat to "helm_of_neitiznot", EquipSlot.Chest to "dragon_chainbody", EquipSlot.Legs to "dragon_platelegs", EquipSlot.Weapon to "dragon_scimitar"),
        mapOf(EquipSlot.Hat to "berserker_helm", EquipSlot.Chest to "rune_platebody", EquipSlot.Legs to "rune_platelegs", EquipSlot.Weapon to "dragon_longsword"),
        mapOf(EquipSlot.Hat to "torags_helm", EquipSlot.Chest to "torags_platebody", EquipSlot.Legs to "torags_platelegs", EquipSlot.Weapon to "abyssal_whip"),
        mapOf(EquipSlot.Hat to "veracs_helm", EquipSlot.Chest to "veracs_brassard", EquipSlot.Legs to "veracs_plateskirt", EquipSlot.Weapon to "saradomin_sword"),
        mapOf(EquipSlot.Hat to "helm_of_neitiznot", EquipSlot.Chest to "bandos_chestplate", EquipSlot.Legs to "bandos_tassets", EquipSlot.Weapon to "abyssal_whip"),
        mapOf(EquipSlot.Hat to "guthans_helm", EquipSlot.Chest to "guthans_platebody", EquipSlot.Legs to "guthans_chainskirt", EquipSlot.Weapon to "dragon_mace"),
        mapOf(EquipSlot.Hat to "rune_full_helm", EquipSlot.Chest to "granite_body", EquipSlot.Legs to "granite_legs", EquipSlot.Weapon to "rune_2h_sword"),
        mapOf(EquipSlot.Hat to "berserker_helm", EquipSlot.Chest to "proselyte_hauberk", EquipSlot.Legs to "proselyte_cuisse", EquipSlot.Weapon to "dragon_battleaxe"),
        DHAROK_OUTFIT,
        mapOf(EquipSlot.Hat to "veracs_helm", EquipSlot.Chest to "veracs_brassard", EquipSlot.Legs to "veracs_plateskirt", EquipSlot.Weapon to "veracs_flail"),
        mapOf(EquipSlot.Hat to "torags_helm", EquipSlot.Chest to "torags_platebody", EquipSlot.Legs to "torags_platelegs", EquipSlot.Weapon to "torags_hammers"),
        mapOf(EquipSlot.Hat to "guthans_helm", EquipSlot.Chest to "guthans_platebody", EquipSlot.Legs to "guthans_chainskirt", EquipSlot.Weapon to "guthans_warspear"),
        mapOf(EquipSlot.Hat to "karils_coif", EquipSlot.Chest to "karils_top", EquipSlot.Legs to "karils_skirt", EquipSlot.Weapon to "karils_crossbow"),
    )
    private val LOW_LEVEL_CAPES = listOf("red_cape", "blue_cape", "team_1_cape", "team_8_cape", "diving_apparatus", "avas_attractor")
    private val CAPES = LOW_LEVEL_CAPES + listOf("avas_accumulator", "obsidian_cape", "cape_of_legends", "guthix_cape", "team_25_cape")
    private val FUN_WEAPONS = listOf("boxing_gloves_red", "boxing_gloves_blue", "wooden_sword")
    private val SPECIAL_WEAPONS = listOf("dragon_dagger" to 250, "dragon_dagger_p++" to 250, "dragon_claws" to 500, "armadyl_godsword" to 500, "dragon_mace" to 250, "granite_maul" to 500)
}
