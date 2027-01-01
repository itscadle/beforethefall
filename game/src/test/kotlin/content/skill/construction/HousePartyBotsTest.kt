package content.skill.construction

import FakeRandom
import WorldTest
import content.area.wilderness.inSingleCombat
import content.bot.Bot
import content.bot.BotManager
import content.bot.allocation.BotSpawns
import content.bot.allocation.BotWeightedSpawn
import content.bot.behaviour.BehaviourFrame
import content.bot.behaviour.BotGameWorld
import content.bot.behaviour.action.BotPohHosting
import content.bot.behaviour.action.BotPray
import content.entity.combat.attacker
import content.entity.combat.damageDealers
import content.entity.combat.hit.Damage
import content.entity.combat.hit.Hit
import content.entity.combat.hit.hit
import content.entity.combat.target
import content.entity.combat.underAttack
import content.entity.player.combat.special.specialAttack
import content.entity.player.combat.special.specialAttackEnergy
import content.quest.instance
import content.quest.joinInstance
import content.skill.construction.House.Companion.arrival
import content.skill.construction.House.Companion.houseBase
import content.skill.construction.House.Companion.houseOwner
import content.skill.construction.House.Companion.inOwnHouse
import content.skill.construction.House.Companion.leaveHouse
import content.skill.construction.HouseFurniture.Companion.altarBonus
import content.skill.construction.HouseGrid.roomZone
import content.skill.construction.HouseHotspots.houseFurniture
import content.skill.construction.HouseRooms.houseRoomIds
import content.skill.construction.HouseRooms.houseRoomPositions
import content.skill.prayer.PrayerConfigs
import content.skill.prayer.getActivePrayerVarKey
import content.skill.prayer.isCurses
import content.skill.prayer.praying
import content.social.chat.ChatHistory
import kotlinx.coroutines.runBlocking
import objectOption
import org.junit.jupiter.api.Test
import playerOption
import world.gregs.voidps.engine.Contexts
import world.gregs.voidps.engine.GameLoop
import world.gregs.voidps.engine.data.SettingsReload
import world.gregs.voidps.engine.data.definition.Tables
import world.gregs.voidps.engine.entity.character.mode.EmptyMode
import world.gregs.voidps.engine.entity.character.mode.combat.CombatMovement
import world.gregs.voidps.engine.entity.character.move.tele
import world.gregs.voidps.engine.entity.character.player.equip.equipped
import world.gregs.voidps.engine.entity.character.player.name
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.level.Level
import world.gregs.voidps.engine.entity.character.player.skill.level.PlayerLevels
import world.gregs.voidps.engine.entity.item.Item
import world.gregs.voidps.engine.entity.obj.GameObject
import world.gregs.voidps.engine.entity.obj.GameObjects
import world.gregs.voidps.engine.entity.obj.ObjectShape
import world.gregs.voidps.engine.get
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.clear
import world.gregs.voidps.engine.inv.equipment
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.network.client.instruction.ChatPublic
import world.gregs.voidps.network.login.protocol.visual.update.player.EquipSlot
import world.gregs.voidps.type.Direction
import world.gregs.voidps.type.setRandom
import kotlin.math.absoluteValue
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HousePartyBotsTest : WorldTest() {
    @Test
    fun `Native allocation reserves exactly one host and three advertisers per portal`() {
        for (id in HousePartyBots.ALLOCATIONS) {
            val allocation = BotSpawns.get(id) as BotWeightedSpawn
            val counts = allocation.roles.associate { it.id to 0 }.toMutableMap()
            repeat(60) {
                val next = assertNotNull(allocation.allocate(counts))
                counts[next.id] = counts.getValue(next.id) + 1
            }
            assertEquals(mapOf("poh_host" to 1, "poh_advertiser" to 3, "poh_guest" to 50, "poh_social" to 6), counts)
            assertEquals(0, allocation.count)
        }
    }

    @Test
    fun `Both houses are native thirty two room houses with working portals and combat rooms`() {
        val manager = get<BotManager>()
        try {
            for (location in listOf("yanille", "rimmington")) {
                val host = member(location, "poh_host")
                act(host)
                val player = host.player
                assertTrue(player.inOwnHouse())
                assertEquals(32, player.houseRoomIds.size)
                assertEquals(32, player.houseRoomPositions.toSet().size)
                assertEquals("gilded_altar", player.houseFurniture(HousePartyLayout.chapel, "chapel_altar_space"))
                val base = assertNotNull(player.houseBase())
                val chapel = roomZone(base, HousePartyLayout.chapel).toCuboid().flatMap { GameObjects.at(it) }
                assertEquals(2, chapel.count { it.id == "marble_burners" })
                assertEquals(1, chapel.count { it.id.startsWith("prayer_altar_gilded") })
                for (ring in listOf(HousePartyLayout.groundRing, HousePartyLayout.dungeonRing)) {
                    assertTrue(roomZone(base, ring).toCuboid().any { GameObjects.findOrNull(it, "combat_ring") != null })
                }
                val guest = member(location, "poh_guest")
                act(guest)
                assertEquals(player, guest.player.houseOwner())
                player.leaveHouse()
                assertFalse(guest.player.houseOwner() == player)
                manager.remove(guest)
                manager.remove(host)
            }
        } finally {
            manager.bots.filter { it.allocation in HousePartyBots.ALLOCATIONS }.toList().forEach(manager::remove)
        }
    }

    @Test
    fun `Host lights both burners and activates challenge mode via ordinary interactions`() {
        val host = member("rimmington", "poh_host")
        try {
            act(host)
            val player = host.player
            val base = assertNotNull(player.houseBase())
            val altar = roomZone(base, HousePartyLayout.chapel).toCuboid().firstNotNullOf { GameObjects.at(it).firstOrNull { o -> o.id.startsWith("prayer_altar_gilded") } }
            repeat(120) {
                act(host)
                tick()
            }
            assertEquals(3.5, altarBonus(altar), "Host must reach both burners from the throne.")
            assertTrue(player["house_pvp_mode", false])
            val guards = assertNotNull(player.get<List<world.gregs.voidps.engine.entity.character.npc.NPC>>("house_guards"))
            assertTrue(guards.any { it.id == "poh_skeleton" })
            assertTrue(guards.any { it.id == "poh_hellhound" })
            assertTrue(guards.any { it.id == "poh_steel_dragon" })
        } finally {
            host.player.leaveHouse()
            get<BotManager>().remove(host)
        }
    }

    @Test
    fun `Guests train prayer, reach both combat floors and use the native trapdoor`() {
        val members = mutableListOf<Bot>()
        try {
            val host = member("rimmington", "poh_host").also(members::add)
            act(host)
            repeat(60) {
                act(host)
                tick()
            }
            val base = assertNotNull(host.player.houseBase())
            val guests = listOf(0, 3, 4, 5).map { task ->
                val name = (0..200).map { "poh_guest_$it" }.first { it.hashCode().absoluteValue % 6 == task && (task != 4 || it.hashCode().absoluteValue / 6 % 3 != 0) }
                member("rimmington", "poh_guest", name).also(members::add).also(::act)
            }
            val prayer = guests[0].player
            val startXp = prayer.experience.get(Skill.Prayer)
            var groundRing = false
            var dungeonRing = false
            var trapdoor = false
            var triedAfterDeadline = false
            repeat(160) {
                members.forEach(::act)
                tick()
                groundRing = groundRing || guests[1].player["house_ring", ""] == "combat"
                dungeonRing = dungeonRing || (guests[2].player["house_ring", ""] == "combat" && guests[2].player.tile.level == base.level)
                val prisoner = guests[3].player
                trapdoor = trapdoor || prisoner.tile.zone == roomZone(base, HousePartyLayout.oubliette)
                if (!triedAfterDeadline &&
                    !prisoner.delayed &&
                    prisoner.tile.zone == roomZone(base, HousePartyLayout.oubliette) &&
                    prisoner.tile.x - prisoner.tile.zone.tile.x in 2..5 &&
                    prisoner.tile.y - prisoner.tile.zone.tile.y in 2..5
                ) {
                    prisoner["poh_visit_until"] = 0
                    act(guests[3])
                    assertEquals(host.player, prisoner.houseOwner(), "A cage guest must not leave through a visit timeout.")
                    triedAfterDeadline = true
                }
            }
            assertTrue(prayer.experience.get(Skill.Prayer) > startXp, "Prayer visitor must offer real dragon bones.")
            assertTrue(groundRing, "Combat visitor must climb into the main-floor ring.")
            assertTrue(dungeonRing, "Combat visitor must climb into the dungeon ring.")
            assertTrue(trapdoor, "Trapdoor guest must actually be dropped into the oubliette.")
            assertTrue(triedAfterDeadline, "A trapped guest must keep trying beyond its scheduled visit.")
        } finally {
            for (bot in members.reversed()) {
                bot.player.leaveHouse()
                get<BotManager>().remove(bot)
            }
        }
    }

    @Test
    fun `Optional allocations actually staff both portals without overlapping advertisers`() {
        val manager = get<BotManager>()
        settings.setProperty("bots.poh.enabled", "true")
        settings.setProperty("bots.poh.yanille.count", "60")
        settings.setProperty("bots.poh.rimmington.count", "60")
        SettingsReload.now()
        try {
            var remaining = 700
            while (runBlocking(Contexts.Game) { manager.bots.count { it.allocation in HousePartyBots.ALLOCATIONS } } < 120 && remaining-- > 0) {
                tick()
                Thread.sleep(8)
            }
            repeat(70) {
                tick()
                Thread.sleep(4)
            }
            for (allocation in HousePartyBots.ALLOCATIONS) {
                val members = runBlocking(Contexts.Game) { manager.bots.filter { it.allocation == allocation } }
                assertEquals(60, members.size, "Actual allocation $allocation")
                assertEquals(listOf(3, 4), members.mapNotNull { it.player.get<Int>("poh_bomber_task") }.sorted())
                assertEquals(listOf("retribution", "wrath"), members.mapNotNull { it.player.get<String>("poh_death_prayer") }.sorted())
                assertEquals(2, members.count { it.player.equipped(EquipSlot.Weapon).id.startsWith("dharoks_greataxe") })
                val rackWeapons = members.mapNotNull { it.player.get<String>("poh_fun_weapon") }
                assertEquals(2, rackWeapons.size, "Only two guests should be rack fighters.")
                assertTrue(rackWeapons.contains("wooden_sword") && rackWeapons.any { it.startsWith("boxing_gloves") })
                val host = members.single { it.role == "poh_host" }.player
                assertTrue(host.inOwnHouse())
                val ads = members.filter { it.role == "poh_advertiser" }.map { it.player }
                assertEquals(3, ads.size)
                assertEquals(3, ads.map { it.tile }.toSet().size)
                val location = allocation.removePrefix("poh_hosting_")
                val realPortal = assertNotNull(BotPohHosting.advertisingPortal(location))
                assertTrue(ads.all { realPortal.nearestTo(it.tile).distanceTo(it.tile) >= 2 }, "Advertisers must leave the portal footprint and approach clear.")
                assertEquals(3, ads.map { it.equipment.items.map { item -> item.id } }.toSet().size)
                assertTrue(ads.all { it["poh_last_ad", -1] >= 0 })
                val previous = ads.associateWith { it["poh_last_ad", 0] }.toMutableMap()
                val rotation = mutableListOf<String>()
                val colours = mutableListOf<Int>()
                val effects = mutableListOf<Int>()
                val slogans = mutableListOf<Int>()
                var last = previous.values.max()
                repeat(45) {
                    tick()
                    for (ad in ads) {
                        val spoken = ad["poh_last_ad", 0]
                        if (spoken > previous.getValue(ad)) {
                            assertTrue(spoken - last <= 13, "Advertiser silence exceeded 13 ticks.")
                            rotation.add(ad.accountName)
                            colours.add(ad["poh_ad_colour", -1])
                            effects.add(ad["poh_ad_effect", -1])
                            slogans.add(ad["poh_ad_slogan", -1])
                            last = spoken
                            previous[ad] = spoken
                        }
                    }
                }
                assertTrue(GameLoop.tick - last <= 13)
                assertEquals(3, rotation.toSet().size, "All three ready advertisers should take a turn.")
                assertTrue(rotation.zipWithNext().all { (first, second) -> first != second })
                for (style in listOf(colours, effects, slogans)) {
                    assertTrue(style.size >= 3 && style.windowed(3).all { it.toSet().size == 3 }, "Each run of three announcements should vary colour, effect and slogan: $style")
                }
                assertEquals(6, members.count { it.role == "poh_social" })
                val guests = members.count { it.role == "poh_guest" && it.player.houseOwner() === host }
                println("POPULATION $allocation: $guests active guests")
                assertTrue(guests >= 35, "Most guests should be inside; actual $guests")
            }
        } finally {
            settings.setProperty("bots.poh.enabled", "false")
            SettingsReload.now()
            repeat(30) {
                tick()
                Thread.sleep(6)
            }
        }
    }

    @Test
    fun `All thirty two rooms connect through their native doorways and both dungeon stairs work`() {
        for (location in listOf("rimmington", "yanille")) {
            val host = member(location, "poh_host")
            val guest = member(location, "poh_guest")
            try {
                act(host)
                act(guest)
                val owner = host.player
                val base = assertNotNull(owner.houseBase())
                val all = HousePartyLayout.rooms
                val doors = all.associateWith { room ->
                    val template = HouseLoader.run { owner.roomTemplate(room.id, room.position) }
                    template.toCuboid().flatMap { GameObjects.at(it) }.filter { it.id.startsWith("door_hotspot") }
                        .map { HouseGrid.roomSide(it.tile).rotate(room.rotation * 2) }.toSet()
                }
                val chapel = all.single { it.id == "chapel" }
                assertEquals(0, chapel.rotation, "The altar and carpet should face the central garden entrance.")
                assertTrue(Direction.SOUTH in doors.getValue(chapel))
                for ((level, origin) in listOf(0 to HousePartyLayout.dungeonStairs, 1 to HouseGrid.START_ROOM, 2 to HouseGrid.roomPosition(3, 1, 2))) {
                    val floor = all.filter { it.level == level }
                    val start = floor.single { it.position == origin }
                    val visited = mutableSetOf(start)
                    val queue = ArrayDeque(listOf(start))
                    while (queue.isNotEmpty()) {
                        val current = queue.removeFirst()
                        for (dir in doors.getValue(current)) {
                            val next = floor.firstOrNull { it.x == current.x + dir.delta.x && it.y == current.y + dir.delta.y } ?: continue
                            if (dir.inverse() in doors.getValue(next) && visited.add(next)) queue.add(next)
                        }
                    }
                    assertEquals(floor.toSet(), visited, "$location floor $level unreachable rooms: ${floor - visited}")
                }
                // Check the native physical staircase models, not just furniture records.
                val gardenEntrance = roomZone(base, HousePartyLayout.entrance).toCuboid().firstNotNullOf { GameObjects.findOrNull(it, "dungeon_entrance") }
                val first = roomZone(base, HousePartyLayout.dungeonStairs).toCuboid().firstNotNullOf { GameObjects.findOrNull(it, "marble_staircase") }
                val second = roomZone(base, HousePartyLayout.returnStairs).toCuboid().firstNotNullOf { GameObjects.findOrNull(it, "marble_staircase") }
                val visitor = guest.player
                // Native floor changes through the actual garden entrance and both staircase objects.
                get<BotManager>().remove(guest)
                visitor.tele(gardenEntrance.tile.addY(-1))
                visitor.objectOption(gardenEntrance, "Enter")
                tick(8)
                assertEquals(roomZone(base, HousePartyLayout.dungeonStairs), visitor.tile.zone)
                visitor.tele(first.tile.addY(-1))
                visitor.objectOption(first, "Climb-up")
                tick(8)
                assertEquals(roomZone(base, HousePartyLayout.entrance), visitor.tile.zone)
                visitor.tele(second.tile.addY(-1))
                visitor.objectOption(second, "Climb-up")
                tick(8)
                assertEquals(roomZone(base, HousePartyLayout.returnHall), visitor.tile.zone)
            } finally {
                guest.player.leaveHouse()
                ownerCleanup(host)
            }
        }
    }

    @Test
    fun `Prayer visitors offer real bones at several different altar positions`() {
        val members = mutableListOf<Bot>()
        try {
            val host = member("rimmington", "poh_host").also(members::add)
            act(host)
            repeat(60) {
                act(host)
                tick()
            }
            val guests = (0..100).map { "pray$it" }.filter { it.hashCode().absoluteValue % 6 < 2 }.take(10).map { name ->
                member("rimmington", "poh_guest", name).also(members::add).also(::act)
            }
            val initial = guests.associateWith { it.player.experience.get(Skill.Prayer) }
            var most = 0
            repeat(100) {
                members.forEach(::act)
                tick()
                val offering = guests.filter { it.player.experience.get(Skill.Prayer) > initial.getValue(it) }
                most = maxOf(most, offering.map { it.player.tile }.toSet().size)
            }
            assertTrue(guests.all { it.player.experience.get(Skill.Prayer) > initial.getValue(it) }, "Every visitor should continue training.")
            assertTrue(most >= 3, "Prayer visitors should use several positions, actual $most")
        } finally {
            for (bot in members.reversed()) ownerCleanup(bot)
        }
    }

    @Test
    fun `Combat and prayer visitors use varied native armour capes and weapons`() {
        val members = mutableListOf<Bot>()
        try {
            for (task in listOf(0, 3, 4)) {
                val sample = (0..200).map { "kit${task}_$it" }.filter { it.hashCode().absoluteValue % 6 == task && (task != 4 || it.hashCode().absoluteValue / 6 % 3 != 0) }.take(12).map { name ->
                    member("rimmington", "poh_guest", name).also(members::add).also(::act).player
                }
                assertTrue(sample.map { it.equipped(EquipSlot.Chest).id }.toSet().size >= 5)
                assertTrue(sample.map { it.equipped(EquipSlot.Cape).id }.toSet().size >= 4)
                assertTrue(sample.all { it.equipped(EquipSlot.Cape).isNotEmpty() })
                if (task >= 3) {
                    assertTrue(sample.map { it.equipped(EquipSlot.Weapon).id }.toSet().size >= 4)
                    assertTrue(sample.count { it.get<String>("poh_spec_weapon") != null } >= 6)
                    assertTrue(sample.all { it["auto_retaliate", false] })
                }
            }
        } finally {
            members.forEach(::ownerCleanup)
        }
    }

    @Test
    fun `Fighters swap to native special attack weapons and spend real special energy`() {
        val members = mutableListOf<Bot>()
        try {
            val host = member("rimmington", "poh_host").also(members::add)
            act(host)
            repeat(50) {
                act(host)
                tick()
            }
            val guests = (0..200).map { "spec$it" }.filter { it.hashCode().absoluteValue % 6 == 3 }.take(6).map { name ->
                member("rimmington", "poh_guest", name).also(members::add).also(::act).player
            }
            guests.forEach { it.specialAttackEnergy = 1000 }
            var switched = false
            var spent = false
            var mostOccupiedTiles = 0
            var mostFightingTiles = 0
            repeat(150) {
                members.forEach(::act)
                tick()
                val inRing = guests.filter { it["house_ring", ""] == "combat" }
                mostOccupiedTiles = maxOf(mostOccupiedTiles, inRing.map { it.tile }.toSet().size)
                mostFightingTiles = maxOf(mostFightingTiles, inRing.filter { it.mode is CombatMovement }.map { it.tile }.toSet().size)
                switched = switched || guests.any { it.equipped(EquipSlot.Weapon).id == it.get<String>("poh_spec_weapon") }
                spent = spent || guests.any { it.specialAttackEnergy < 1000 }
            }
            assertTrue(switched, "A combat visitor must really equip its special weapon.")
            assertTrue(spent, "Native combat must consume special energy.")
            assertTrue(mostOccupiedTiles >= 4, "Ring guests should spread across at least four tiles, got $mostOccupiedTiles.")
            assertTrue(guests.any { it.get<String>("poh_last_combat") != null }, "Active ring fighters should actually speak during combat.")
            assertTrue(mostFightingTiles >= 3, "Active fighters should occupy more than two tiles, got $mostFightingTiles.")
        } finally {
            members.reversed().forEach(::ownerCleanup)
        }
    }

    @Test
    fun `House fighters retaliate against a real player and do not require a bot opponent`() {
        val host = member("rimmington", "poh_host")
        val name = (0..200).map { "retaliate$it" }.first { it.hashCode().absoluteValue % 6 == 3 }
        val guest = member("rimmington", "poh_guest", name)
        val human = createPlayer(Tables.tile("house_locations.rimmington.exit"), "human_guest")
        try {
            act(host)
            act(guest)
            repeat(100) {
                act(host)
                act(guest)
                tick()
            }
            assertEquals("combat", guest.player["house_ring", ""])
            val instance = assertNotNull(host.player.instance())
            human.joinInstance(instance)
            human.tele(human.arrival(host.player, instance))
            val adjacent = guest.player.tile.zone.toCuboid().filter { tile -> tile.distanceTo(guest.player.tile) == 1 && GameObjects.at(tile).any { it.shape == world.gregs.voidps.engine.entity.obj.ObjectShape.GROUND_DECOR && (it.id.startsWith("combat_ring") || it.id.startsWith("combat_mat")) } }.firstOrNull() ?: guest.player.tile
            human.tele(adjacent)
            human.levels.set(Skill.Constitution, 990)
            human["house_ring"] = "combat"
            human["in_pvp"] = true
            human.options.set(1, "Attack")
            assertTrue(content.entity.combat.Target.attackable(human, guest.player, message = false), "Human must be eligible to attack a bot.")
            human.playerOption(guest.player, "Attack")
            var retaliated = false
            repeat(20) {
                act(guest)
                tick()
                retaliated = retaliated || (guest.player.mode as? CombatMovement)?.target === human
            }
            assertTrue(retaliated, "A house fighter should retaliate against an attacking human. Human mode: ${human.mode}; bot mode: ${guest.player.mode}; human tile: ${human.tile}; bot tile: ${guest.player.tile}; human owner: ${human.houseOwner()}; bot owner: ${guest.player.houseOwner()}")
        } finally {
            human.leaveHouse()
            ownerCleanup(guest)
            ownerCleanup(host)
        }
    }

    @Test
    fun `Host acknowledges real and bot guests without replying to its own thanks`() {
        val host = member("rimmington", "poh_host")
        val guest = member("rimmington", "poh_guest", "thanksbot")
        val human = createPlayer(Tables.tile("house_locations.rimmington.exit"), "thankshuman")
        try {
            act(host)
            act(guest)
            val instance = assertNotNull(host.player.instance())
            human.joinInstance(instance)
            human.tele(human.arrival(host.player, instance))
            val base = assertNotNull(host.player.houseBase())
            val chapel = roomZone(base, HousePartyLayout.chapel).tile.add(3, 3)
            host.player.tele(chapel)
            guest.player.tele(chapel.addX(1))
            human.tele(chapel.addY(1))
            assertTrue(HousePartyChat.isThanks("Ty", host.player.name))
            assertTrue(HousePartyChat.isThanks("Tysm for hosting", host.player.name))
            assertTrue(HousePartyChat.isThanks("Thank you so much for hosting!", host.player.name))
            assertTrue(HousePartyChat.isThanks("Thanks, " + host.player.name, host.player.name))
            assertFalse(HousePartyChat.isThanks("Thanks Bearie", host.player.name))
            assertFalse(HousePartyChat.isThanks("No thanks for hosting", host.player.name))
            assertFalse(HousePartyChat.isThanks("no thanks", host.player.name))
            assertFalse(HousePartyChat.isThanks("yw", host.player.name))
            val before = ChatHistory.recent(host.player.accountName).size
            BotGameWorld().execute(guest.player, ChatPublic("ty for hosting", 0))
            BotGameWorld().execute(human, ChatPublic("Tysm for hosting", 0))
            tick(10)
            val replies = ChatHistory.recent(host.player.accountName).drop(before)
            assertEquals(2, replies.size, "Both guests should receive a host acknowledgement: $replies")
        } finally {
            human.leaveHouse()
            ownerCleanup(guest)
            ownerCleanup(host)
        }
    }

    @Test
    fun `Finished and interrupted special attacks restore the main weapon even without an active opponent`() {
        val host = member("rimmington", "poh_host")
        val name = (0..200).map { "spec_restore$it" }.first { it.hashCode().absoluteValue % 6 == 3 }
        val guest = member("rimmington", "poh_guest", name)
        try {
            act(host)
            act(guest)
            val player = guest.player
            player.clear("poh_fun_weapon")
            player["poh_main_weapon"] = "abyssal_whip"
            player["poh_spec_weapon"] = "dragon_mace"
            player["poh_spec_energy"] = 250
            for (queued in listOf(false, true)) {
                player.mode = EmptyMode
                player.inventory.clear()
                player.inventory.add("abyssal_whip")
                player.equipment.set(EquipSlot.Weapon.index, "dragon_mace")
                player.specialAttackEnergy = 1000
                player.specialAttack = queued
                act(guest)
                assertEquals("abyssal_whip", player.equipped(EquipSlot.Weapon).id)
                assertFalse(player.specialAttack)
                assertEquals(1, player.inventory.count("dragon_mace"))
            }
        } finally {
            ownerCleanup(guest)
            ownerCleanup(host)
        }
    }

    @Test
    fun `A playful guest obtains and equips real rack gloves and the rack weapons retain melee damage`() {
        val host = member("rimmington", "poh_host")
        val name = (0..200).map { "rack_guest$it" }.first { it.hashCode().absoluteValue % 6 == 3 }
        val guest = member("rimmington", "poh_guest", name)
        val human = createPlayer(Tables.tile("house_locations.rimmington.exit"), "rack_test")
        try {
            act(host)
            act(guest)
            val player = guest.player
            player["poh_fun_weapon"] = "boxing_gloves_red"
            player["poh_main_weapon"] = "abyssal_whip"
            player.equipment.set(EquipSlot.Weapon.index, "abyssal_whip")
            assertEquals(0, player.inventory.count("boxing_gloves_red"))
            var equipped = false
            repeat(150) {
                act(host)
                act(guest)
                tick()
                equipped = equipped || player.equipped(EquipSlot.Weapon).id == "boxing_gloves_red"
            }
            assertTrue(equipped, "The rack must supply actual gloves using Search and the native choice dialogue.")
            assertEquals("boxing_gloves_red", player.equipped(EquipSlot.Weapon).id)
            assertTrue(player.inventory.contains("abyssal_whip"))
            for (id in listOf("boxing_gloves_red", "boxing_gloves_blue", "wooden_sword", "pugel")) {
                val weapon = Item(id)
                assertTrue(Damage.maximum(player, human, "crush", weapon) > 0, "$id must have nonzero potential damage.")
                assertTrue(Hit.chance(player, human, "crush", weapon) > 0.0, "$id must be capable of a successful hit.")
            }
            player.leaveHouse()
            assertEquals(0, player.inventory.count("boxing_gloves_red"))
            assertFalse(player.equipped(EquipSlot.Weapon).id == "boxing_gloves_red")
            act(guest)
            assertEquals("abyssal_whip", player.equipped(EquipSlot.Weapon).id)
            player["poh_fun_weapon"] = "wooden_sword"
            repeat(150) {
                act(host)
                act(guest)
                tick()
            }
            assertEquals("wooden_sword", player.equipped(EquipSlot.Weapon).id)
            assertEquals("wooden_shield_weapons_rack", player.equipped(EquipSlot.Shield).id)
        } finally {
            ownerCleanup(guest)
            ownerCleanup(host)
        }
    }

    @Test
    fun `A dungeon fighter pursues an opponent into the combat ring using the native ropes`() {
        val host = member("rimmington", "poh_host")
        val name = (0..200).map { "ring_chase$it" }.first { it.hashCode().absoluteValue % 6 == 4 && it.hashCode().absoluteValue / 6 % 3 == 0 }
        val guest = member("rimmington", "poh_guest", name)
        val human = createPlayer(Tables.tile("house_locations.rimmington.exit"), "ring_chase_human")
        try {
            act(host)
            act(guest)
            val base = assertNotNull(host.player.houseBase())
            val zone = roomZone(base, HousePartyLayout.dungeonRing)
            val rope = zone.toCuboid().flatMap { GameObjects.at(it) }.first { it.id == "combat_ring" && it.shape == ObjectShape.WALL_STRAIGHT }
            val inside = rope.tile.add(rope.direction().rotate(-2))
            val outside = rope.tile
            val instance = assertNotNull(host.player.instance())
            human.joinInstance(instance)
            human.tele(human.arrival(host.player, instance))
            human.tele(inside)
            human["house_ring"] = "combat"
            human["in_pvp"] = true
            human.options.set(1, "Attack")
            human.levels.set(Skill.Constitution, 990)
            guest.player.tele(outside)
            guest.player["house_dungeon_pvp"] = true
            human["house_dungeon_pvp"] = true
            assertFalse(BotGameWorld().canSee(guest.player, human), "The native ring rope retains its projectile collision.")
            guest.player.mode = CombatMovement(guest.player, human)
            var crossed = false
            var resumed = false
            repeat(35) {
                act(guest)
                tick()
                crossed = crossed || guest.player["house_ring", ""] == "combat"
                resumed = resumed || (guest.player["house_ring", ""] == "combat" && (guest.player.mode as? CombatMovement)?.target === human)
            }
            assertTrue(crossed, "The fighter must climb the rope instead of walking into it.")
            assertTrue(resumed, "The fighter should resume combat with its original opponent after crossing.")
        } finally {
            human.leaveHouse()
            ownerCleanup(guest)
            ownerCleanup(host)
        }
    }

    @Test
    fun `Dedicated social visitors take different real benches and answer nearby players and each other`() {
        val host = member("rimmington", "poh_host")
        val visitors = (1..6).map { member("rimmington", "poh_social", "bench$it") }
        val human = createPlayer(Tables.tile("house_locations.rimmington.exit"), "social_human")
        try {
            act(host)
            val base = assertNotNull(host.player.houseBase())
            val throne = roomZone(base, HousePartyLayout.throne)
            var seated = emptyList<Bot>()
            var remaining = 180
            while (remaining-- > 0 && seated.size < 3) {
                act(host)
                visitors.forEach(::act)
                tick()
                seated = visitors.filter { it.player.get<GameObject>("house_seat")?.tile?.zone == throne }
            }
            assertTrue(seated.size >= 3, "Social visitors should really sit on distinct native throne room benches: ${seated.map { it.player.tile }}")
            assertEquals(seated.size, seated.map { it.player.tile }.toSet().size)
            assertTrue(seated.all { it.player.get<GameObject>("house_seat")?.id?.contains("bench") == true })
            assertTrue(throne.toCuboid().flatMap { GameObjects.at(it) }.any { it.id.contains("bench") }, "Keep at least one actual bench free for players.")
            val pair = seated.flatMap { a -> seated.filter { it !== a && it.player.tile.distanceTo(a.player.tile) <= 6 }.map { a to it } }.first()
            val source = pair.first.player
            host.player.clear("poh_next_bot_reply")
            visitors.forEach { it.player.clear("poh_next_reply") }
            BotGameWorld().execute(source, ChatPublic("Anyone going down?", 0))
            tick(8)
            assertTrue(visitors.any { it.player !== source && it.player.get<String>("poh_last_reply") != null }, "A nearby bot should answer a real social opening: ${visitors.map { it.player.name to it.player.get<String>("poh_last_reply") }}")
            val target = pair.second.player
            val instance = assertNotNull(host.player.instance())
            human.joinInstance(instance)
            human.tele(human.arrival(host.player, instance))
            human.tele(throne.tile.add(3, 3))
            tick()
            target.clear("poh_next_reply")
            val before = ChatHistory.recent(target.accountName).size
            BotGameWorld().execute(human, ChatPublic("hello ${target.name}", 0))
            tick(8)
            assertTrue(ChatHistory.recent(target.accountName).size > before, "A named seated visitor must answer a real player.")
            // On getting up the visitor should walk rather than stay on the same tile indefinitely.
            val oldTile = target.tile
            target["poh_seated_until"] = GameLoop.tick
            var walked = false
            repeat(55) {
                visitors.forEach(::act)
                tick()
                walked = walked || (target.get<GameObject>("house_seat") == null && target.tile != oldTile && target["poh_next_stroll", 0] > 0)
            }
            assertTrue(walked, "A visitor getting up should actually stroll before sitting again.")
        } finally {
            human.leaveHouse()
            visitors.reversed().forEach(::ownerCleanup)
            ownerCleanup(host)
        }
    }

    @Test
    fun `Prayer speech is varied and does not thank an absent host`() {
        val host = member("rimmington", "poh_host")
        val guest = member("rimmington", "poh_guest", "prayerchat")
        try {
            act(host)
            act(guest)
            val base = assertNotNull(host.player.houseBase())
            val chapel = roomZone(base, HousePartyLayout.chapel)
            host.player.tele(roomZone(base, HousePartyLayout.throne).tile.add(3, 3))
            guest.player.tele(chapel.tile.add(3, 3))
            guest.player.inventory.add("dragon_bones", 28)
            val lines = mutableListOf<String>()
            repeat(100) {
                host.player.clear("poh_room_chat_${guest.player.tile.zone.tile.id}")
                guest.player.clear("poh_next_talk")
                val line = HousePartyChat.ambient(guest.player, host.player, training = true, seated = false)
                if (line != null) {
                    lines.add(line)
                    BotGameWorld().execute(guest.player, ChatPublic(line, 0))
                }
            }
            assertTrue(lines.size >= 15 && lines.toSet().size >= 12, "Prayer dialogue should be varied: $lines")
            assertTrue(lines.windowed(3).all { it.toSet().size == 3 }, "Adjacent prayer chatter should not repeat.")
            assertTrue(lines.none { HousePartyChat.isThanks(it, host.player.name) }, "Never thank a host in another room.")
        } finally {
            ownerCleanup(guest)
            ownerCleanup(host)
        }
    }

    @Test
    fun `Trapdoor visitors queue at distinct center tiles using ordinary movement`() {
        val host = member("rimmington", "poh_host")
        val guests = (0..200).map { "trapstand$it" }.filter { it.hashCode().absoluteValue % 6 == 5 }.take(4).map { member("rimmington", "poh_guest", it) }
        try {
            act(host)
            host.player["poh_next_drop"] = GameLoop.tick + 500
            val base = assertNotNull(host.player.houseBase())
            val center = roomZone(base, HousePartyLayout.throne).tile.add(3, 3)
            val tiles = setOf(center, center.addX(1), center.addY(1), center.add(1, 1))
            repeat(100) {
                act(host)
                guests.forEach(::act)
                tick()
            }
            assertEquals(4, guests.map { it.player.tile }.toSet().size)
            assertTrue(guests.all { it.player.tile in tiles }, "All four waiting visitors should actually walk to the four trapdoor tiles: ${guests.map { it.player.tile }}")
        } finally {
            guests.reversed().forEach(::ownerCleanup)
            ownerCleanup(host)
        }
    }

    @Test
    fun `Two imprisoned bots continue native escape attempts even while attacked from outside`() {
        val host = member("rimmington", "poh_host")
        val visitors = (0..200).map { "escape$it" }.filter { it.hashCode().absoluteValue % 6 == 5 }.take(2).map { member("rimmington", "poh_guest", it) }
        val human = createPlayer(Tables.tile("house_locations.rimmington.exit"), "cage_attacker")
        try {
            act(host)
            visitors.forEach(::act)
            val base = assertNotNull(host.player.houseBase())
            val zone = roomZone(base, HousePartyLayout.oubliette)
            val center = zone.tile.add(3, 3)
            val door = zone.toCuboid().flatMap { GameObjects.at(it) }.single { it.id.endsWith("_cage_door_closed") }
            val across = content.entity.obj.door.Door.tile(door, 1)
            val outside = if (door.tile.distanceTo(center) > across.distanceTo(center)) door.tile else across
            val instance = assertNotNull(host.player.instance())
            human.joinInstance(instance)
            human.tele(human.arrival(host.player, instance))
            human.tele(outside)
            human["house_dungeon_pvp"] = true
            human["in_pvp"] = true
            human.options.set(1, "Attack")
            human.levels.set(Skill.Constitution, 990)
            visitors.forEachIndexed { index, bot ->
                val player = bot.player
                player.tele(center.addX(index))
                player["poh_trap_visit"] = true
                player["house_dungeon_pvp"] = true
                player["in_pvp"] = true
                player.options.set(1, "Attack")
                player.levels.set(Skill.Strength, 99)
                player.levels.set(Skill.Thieving, 99)
                player.levels.set(Skill.Constitution, 990)
                player.mode = CombatMovement(player, human)
            }
            assertTrue(content.entity.combat.Target.attackable(human, visitors[0].player, message = false), "An outside attacker retains native PvP permission.")
            val escaped = mutableSetOf<Bot>()
            repeat(180) {
                visitors.filter { it !in escaped }.forEach(::act)
                tick()
                visitors.filterTo(escaped) { bot -> bot.player.tile.zone == zone && (bot.player.tile.x - zone.tile.x !in 2..5 || bot.player.tile.y - zone.tile.y !in 2..5) }
            }
            assertEquals(2, escaped.size, "Both prisoners must independently escape through the same normal door, not chase through the bars.")
        } finally {
            human.leaveHouse()
            visitors.reversed().forEach(::ownerCleanup)
            ownerCleanup(host)
        }
    }

    @Test
    fun `A social visitor accidentally dropped into dungeon returns to its bench via native stairs`() {
        val host = member("rimmington", "poh_host")
        val social = member("rimmington", "poh_social", "downstairs_social")
        try {
            act(host)
            act(social)
            val base = assertNotNull(host.player.houseBase())
            val oubliette = roomZone(base, HousePartyLayout.oubliette)
            val dry = oubliette.toCuboid().first { it.x - oubliette.tile.x == 1 && it.y - oubliette.tile.y == 3 && content.skill.construction.House.isFloorFree(it) }
            social.player.tele(dry)
            social.player.levels.set(Skill.Strength, 99)
            social.player.levels.set(Skill.Constitution, 990)
            var climbed = false
            var sat = false
            repeat(180) {
                act(host)
                act(social)
                tick()
                climbed = climbed || social.player.tile.level == base.level + 1
                sat = sat || social.player.get<GameObject>("house_seat")?.id?.contains("bench") == true
            }
            assertTrue(climbed, "Accidentally dropped visitor must travel to real dungeon stairs and climb back up; actual ${social.player.tile}")
            assertTrue(sat, "Returned visitor should take a real bench on the ground floor.")
        } finally {
            ownerCleanup(social)
            ownerCleanup(host)
        }
    }

    @Test
    fun `A dungeon ring fighter survives its visit deadline and returns after native death`() {
        val host = member("rimmington", "poh_host")
        val name = (0..200).map { "ring_respawn$it" }.first { it.hashCode().absoluteValue % 6 == 4 && it.hashCode().absoluteValue / 6 % 3 != 0 }
        val guest = member("rimmington", "poh_guest", name)
        try {
            act(host)
            act(guest)
            val player = guest.player
            player.clear("poh_fun_weapon")
            player.clear("poh_death_prayer")
            val base = assertNotNull(host.player.houseBase())
            val zone = roomZone(base, HousePartyLayout.dungeonRing)
            val rope = zone.toCuboid().flatMap { GameObjects.at(it) }.first { it.id == "combat_ring" && it.shape == ObjectShape.WALL_STRAIGHT }
            player.tele(rope.tile)
            player.objectOption(rope, "Climb-over")
            tick(8)
            assertEquals("combat", player["house_ring", ""])
            val exit = assertNotNull(player.get<world.gregs.voidps.type.Tile>("house_ring_exit"))
            player["poh_visit_until"] = 0
            val gear = player.equipment.items.map { it.id }
            player.levels.set(Skill.Constitution, 0)
            tick(7)
            assertFalse(player.dead)
            assertEquals(exit, player.tile, "Native safe death still respawns just outside the rope.")
            assertEquals(gear, player.equipment.items.map { it.id })
            var returned = false
            repeat(60) {
                act(guest)
                tick()
                assertEquals(host.player, player.houseOwner(), "A ring death must not teleport a visitor out of the house.")
                returned = returned || player["house_ring", ""] == "combat"
            }
            assertTrue(returned, "A recovered fighter must re-enter the ring via the native rope: tile=${player.tile}, exit=$exit, mode=${player.mode}, dead=${player.dead}, delayed=${player.delayed}, now=${GameLoop.tick}, respawn=${player["poh_ring_respawn_until", 0]}, deadline=${player["poh_visit_until", 0]}")
        } finally {
            ownerCleanup(guest)
            ownerCleanup(host)
        }
    }

    @Test
    fun `Crowded ring combat separates stacked fighters using real mat tiles`() {
        val host = member("rimmington", "poh_host")
        val guests = (0..200).map { "ring_crowd$it" }.filter { it.hashCode().absoluteValue % 6 == 3 }.take(4).map { member("rimmington", "poh_guest", it) }
        try {
            act(host)
            guests.forEach(::act)
            val base = assertNotNull(host.player.houseBase())
            val zone = roomZone(base, HousePartyLayout.groundRing)
            val rope = zone.toCuboid().flatMap { GameObjects.at(it) }.first { it.id == "combat_ring" && it.shape == ObjectShape.WALL_STRAIGHT }
            val crowded = rope.tile.add(rope.direction().rotate(-2))
            guests.forEach { bot ->
                val player = bot.player
                player.tele(crowded)
                player["house_ring"] = "combat"
                player["in_pvp"] = true
                player.options.set(1, "Attack")
                player["poh_ring_crowded_since"] = GameLoop.tick - 5
                player["poh_visit_until"] = GameLoop.tick + 100
                player.clear("poh_ring_next_spread")
                player.clear("poh_death_prayer")
                player.clear("poh_fun_weapon")
            }
            val first = guests[0].player
            val second = guests[1].player
            first.mode = CombatMovement(first, guests[2].player)
            second.mode = CombatMovement(second, guests[3].player)
            act(guests[0])
            act(guests[1])
            val firstStand = assertNotNull(first.get<world.gregs.voidps.type.Tile>("poh_ring_spread_tile"))
            val secondStand = assertNotNull(second.get<world.gregs.voidps.type.Tile>("poh_ring_spread_tile"))
            assertTrue(firstStand != crowded && secondStand != crowded && firstStand != secondStand, "Stacked fighters must reserve different free mat tiles.")
            tick(12)
            assertTrue(first.tile != crowded && second.tile != crowded && first.tile != second.tile, "Real walking must separate the fighters.")
        } finally {
            guests.reversed().forEach(::ownerCleanup)
            ownerCleanup(host)
        }
    }

    @Test
    fun `Waiting visitors spread around both public portals and then rejoin normally`() {
        for (location in listOf("rimmington", "yanille")) {
            val host = member(location, "poh_host")
            val guests = (1..8).map { member(location, "poh_guest", "${location}_waiting$it") }
            try {
                act(host)
                val exit = Tables.tile("house_locations.$location.exit")
                val portal = assertNotNull(BotPohHosting.advertisingPortal(location))
                val advertisers = BotPohHosting.advertisingStands(location).toSet()
                guests.forEach {
                    act(it)
                    assertEquals(host.player, it.player.houseOwner())
                    it.player.leaveHouse()
                    it.player["poh_return"] = GameLoop.tick + 60
                }
                assertEquals(setOf(exit), guests.map { it.player.tile }.toSet(), "All guests start on the native exit tile.")
                repeat(25) {
                    guests.forEach(::act)
                    tick()
                }
                val stands = guests.map { it.player.tile }
                assertEquals(guests.size, stands.toSet().size, "Waiting guests use separate public tiles at $location: $stands")
                assertTrue(stands.all { it.distanceTo(exit) in 2..8 && portal.nearestTo(it).distanceTo(it) >= 2 && it !in advertisers })
                assertTrue(guests.all { it.player.houseOwner() == null && it.player.get<world.gregs.voidps.type.Tile>("poh_wait_stand") == it.player.tile })
                guests.forEach {
                    it.player["poh_return"] = 0
                    act(it)
                    assertEquals(host.player, it.player.houseOwner())
                    assertEquals(null, it.player.get<world.gregs.voidps.type.Tile>("poh_wait_stand"))
                }
            } finally {
                guests.reversed().forEach(::ownerCleanup)
                ownerCleanup(host)
            }
        }
    }

    @Test
    fun `Prepared Dharok guest has native low life point damage bonus including worn degraded gear`() {
        settings.setProperty("bots.poh.enabled", "true")
        settings.setProperty("bots.poh.rimmington.count", "60")
        val name = (0..200).map { "dhbomber$it" }.first {
            val seed = it.hashCode().absoluteValue
            seed % 6 == 3 && seed / 6 % 14 == 9
        }
        val guest = member("rimmington", "poh_guest", name)
        val target = createPlayer(emptyTile)
        try {
            val player = guest.player
            player.experience.player = player
            player.levels.link(player, PlayerLevels(player.experience))
            act(guest)
            val fullLife = player.levels.getMax(Skill.Constitution)
            assertTrue(fullLife in 700..990)
            assertTrue(player["dharoks_set_effect", false])
            assertEquals("retribution", player["poh_death_prayer", ""])
            val gear = mapOf(
                EquipSlot.Weapon to "dharoks_greataxe",
                EquipSlot.Hat to "dharoks_helm",
                EquipSlot.Chest to "dharoks_platebody",
                EquipSlot.Legs to "dharoks_platelegs",
            )
            fun maxDamage(): Int {
                val weapon = player.equipped(EquipSlot.Weapon)
                val raw = Damage.maximum(player, target, "slash", weapon)
                return Damage.modify(player, target, "slash", raw, weapon, "")
            }
            for ((slot, id) in gear) {
                assertTrue(player.equipped(slot).id.startsWith(id))
            }
            player.levels.set(Skill.Constitution, fullLife)
            val full = maxDamage()
            player.levels.set(Skill.Constitution, 10)
            val low = maxDamage()
            assertTrue(full > 0 && low > full, "Dharok guest at $fullLife max/10 current LP: full $full, low $low")
            for ((slot, id) in gear) {
                player.equipment.transaction { set(slot.index, Item("${id}_25")) }
                assertTrue(player["dharoks_set_effect", false], "Degraded $id breaks the full-set effect")
            }
            assertEquals(low, maxDamage())
            player.equipment.clear(EquipSlot.Hat.index)
            assertFalse(player["dharoks_set_effect", false])
            assertTrue(maxDamage() < low)
        } finally {
            ownerCleanup(guest)
            settings.setProperty("bots.poh.rimmington.count", "0")
            settings.setProperty("bots.poh.enabled", "false")
        }
    }

    @Test
    fun `A bomber killed by a human in the main floor combat ring damages its opponent after death`() {
        val host = member("rimmington", "poh_host")
        val spawn = Tables.tile("house_locations.rimmington.exit")
        val bomber = createPlayer(spawn, "death_prayer_bot")
        val human = createPlayer(spawn, "death_prayer_human")
        try {
            act(host)
            val instance = assertNotNull(host.player.instance())
            val base = assertNotNull(host.player.houseBase())
            val zone = roomZone(base, HousePartyLayout.groundRing)
            val rope = zone.toCuboid().flatMap { GameObjects.at(it) }.first { it.id == "combat_ring" && it.shape == ObjectShape.WALL_STRAIGHT }
            // Enter the actual house and use the same native climb-over action as live guests.
            for (player in listOf(bomber, human)) {
                player.joinInstance(instance)
                player.tele(player.arrival(host.player, instance))
                player.tele(rope.tile)
                tick()
                player.objectOption(rope, "Climb-over")
                tick(8)
                assertEquals("combat", player["house_ring", ""])
                assertTrue(player.inSingleCombat)
                player.experience.player = player
                player.levels.link(player, PlayerLevels(player.experience))
                player.experience.set(Skill.Constitution, Level.experience(Skill.Constitution, 99))
                player.levels.set(Skill.Constitution, 990)
                player["auto_retaliate"] = false
            }
            val adjacent = Direction.cardinal.map { human.tile.add(it) }.first {
                GameObjects.at(it).any { obj -> obj.shape == ObjectShape.GROUND_DECOR && (obj.id.startsWith("combat_ring") || obj.id.startsWith("combat_mat")) }
            }
            bomber.tele(adjacent)
            tick()
            assertEquals("combat", bomber["house_ring", ""])
            assertEquals(1, human.tile.distanceTo(bomber.tile))

            val bot = Bot(bomber)
            bot.allocation = "poh_hosting_rimmington"
            bot.role = "poh_guest"
            bomber["bot"] = bot
            bomber.experience.set(Skill.Prayer, Level.experience(Skill.Prayer, 99))
            bomber.levels.set(Skill.Prayer, 99)
            bomber[PrayerConfigs.PRAYERS] = "normal"
            bomber.addVarbit(bomber.getActivePrayerVarKey(), "retribution", refresh = false)
            setRandom(object : FakeRandom() {
                override fun nextInt(until: Int) = until - 1
            })

            bomber.playerOption(human, "Attack")
            tick()
            assertEquals(human, bomber.target)
            human.playerOption(bomber, "Attack")
            tick()
            assertEquals(human, bomber.attacker)
            assertTrue(bomber.underAttack)

            human.damageDealers.clear()
            val before = human.levels.get(Skill.Constitution)
            bomber.levels.set(Skill.Constitution, 1)
            human.hit(bomber, offensiveType = "crush", damage = 1)
            tickIf(5) { !bomber.dead }
            tickIf(5) { !bomber.contains("death_tile") }
            assertTrue(bomber.dead)
            assertTrue(human.damageDealers.getOrDefault(bomber, 0) > 0, "Adjacent human must take the dead bomber's Retribution damage")
            assertTrue(human.levels.get(Skill.Constitution) < before)
            val exit = assertNotNull(bomber.get<world.gregs.voidps.type.Tile>("house_ring_exit"))
            tick(6)
            assertFalse(bomber.dead)
            assertEquals(exit, bomber.tile)
            assertEquals(host.player, bomber.houseOwner())
        } finally {
            bomber.clear("bot")
            bomber.leaveHouse()
            human.leaveHouse()
            ownerCleanup(host)
        }
    }

    @Test
    fun `Both houses route Dharok guests with the correct death prayer to each combat floor`() {
        for (location in listOf("rimmington", "yanille")) {
            settings.setProperty("bots.poh.enabled", "true")
            settings.setProperty("bots.poh.$location.count", "60")
            val host = member(location, "poh_host")
            val guests = mutableListOf<Bot>()
            try {
                act(host)
                val base = assertNotNull(host.player.houseBase())
                val reached = mutableSetOf<Int>()
                val lowLifeMaxHits = mutableListOf<Int>()
                for (task in listOf(3, 4)) {
                    // These names would not ordinarily be combat-role guests.
                    val name = (0..200).map { "${location.take(3)}b${task}_$it" }.first { it.hashCode().absoluteValue % 6 < 3 }
                    val guest = member(location, "poh_guest", name).also(guests::add)
                    val player = guest.player
                    player.experience.player = player
                    player.levels.link(player, PlayerLevels(player.experience))
                    act(guest)
                    val prayer = if (task == 3) "retribution" else "wrath"
                    assertEquals(task, player["poh_bomber_task", -1])
                    assertEquals(prayer, player["poh_death_prayer", ""])
                    assertTrue(player["dharoks_set_effect", false])
                    val expectedLevel = if (task == 3) 80..89 else 95..99
                    val expectedPrayer = if (task == 3) 85..94 else 99..99
                    for (skill in listOf(Skill.Attack, Skill.Strength, Skill.Defence)) {
                        assertTrue(player.levels.get(skill) in expectedLevel)
                        assertEquals(player.levels.get(skill), player.levels.getMax(skill))
                    }
                    assertTrue(player.levels.getMax(Skill.Constitution) in (expectedLevel.first * 10)..(expectedLevel.last * 10))
                    assertTrue(player.levels.getMax(Skill.Prayer) in expectedPrayer)
                    assertEquals(player.levels.getMax(Skill.Prayer), player.levels.get(Skill.Prayer))
                    val weapon = player.equipped(EquipSlot.Weapon)
                    val maxLife = player.levels.getMax(Skill.Constitution)
                    val raw = Damage.maximum(player, host.player, "slash", weapon)
                    val full = Damage.modify(player, host.player, "slash", raw, weapon, "")
                    player.levels.set(Skill.Constitution, 10)
                    val low = Damage.modify(player, host.player, "slash", raw, weapon, "")
                    assertTrue(low > full)
                    lowLifeMaxHits.add(low)
                    player.levels.set(Skill.Constitution, maxLife)
                    val activity = assertNotNull(get<BotManager>().activity("poh_hosting"))
                    BotPray(prayer).update(guest, BotGameWorld(), BehaviourFrame(activity))
                    assertEquals(task == 4, player.isCurses())
                    assertTrue(player.praying(prayer))
                }
                assertTrue(lowLifeMaxHits[1] > lowLifeMaxHits[0])
                repeat(160) {
                    act(host)
                    guests.forEach(::act)
                    tick()
                    for ((index, guest) in guests.withIndex()) {
                        val player = guest.player
                        val ring = if (index == 0) HousePartyLayout.groundRing else HousePartyLayout.dungeonRing
                        if (player.tile.zone == roomZone(base, ring) && player["house_ring", ""] == "combat") {
                            reached.add(index)
                        }
                    }
                }
                assertEquals(setOf(0, 1), reached, "$location must have an upstairs Retribution and a downstairs Wrath guest")
                val ordinary = member(
                    location,
                    "poh_guest",
                    (0..500).map { "${location.take(3)}ordinary$it" }.first {
                        val seed = it.hashCode().absoluteValue
                        seed % 6 >= 3 && seed / 6 % 14 == 9
                    },
                ).also(guests::add)
                act(ordinary)
                assertFalse(ordinary.player.contains("poh_bomber_task"))
                assertFalse(ordinary.player.contains("poh_death_prayer"))
                assertFalse(ordinary.player.equipped(EquipSlot.Weapon).id.startsWith("dharoks_greataxe"))
                val departed = guests.removeAt(0)
                ownerCleanup(departed)
                val replacement = member(location, "poh_guest", "${location.take(3)}replacement").also(guests::add)
                act(replacement)
                assertEquals(3, replacement.player["poh_bomber_task", -1])
                assertEquals(listOf(3, 4), guests.mapNotNull { it.player.get<Int>("poh_bomber_task") }.sorted())
            } finally {
                guests.reversed().forEach(::ownerCleanup)
                ownerCleanup(host)
                settings.setProperty("bots.poh.$location.count", "0")
                settings.setProperty("bots.poh.enabled", "false")
            }
        }
    }

    @Test
    fun `Wrath bomber patrols halls and pursues a player through the native rope`() {
        settings.setProperty("bots.poh.enabled", "true")
        settings.setProperty("bots.poh.rimmington.count", "60")
        val host = member("rimmington", "poh_host")
        val upstairs = member("rimmington", "poh_guest", "wrath_test_up")
        val guest = member("rimmington", "poh_guest", "wrath_test_down")
        val human = createPlayer(Tables.tile("house_locations.rimmington.exit"), "wrath_test_human")
        try {
            act(host)
            act(upstairs)
            act(guest)
            val player = guest.player
            assertEquals(4, player["poh_bomber_task", -1])
            val base = assertNotNull(host.player.houseBase())
            val zone = roomZone(base, HousePartyLayout.dungeonRing)
            val rope = zone.toCuboid().flatMap { GameObjects.at(it) }.first { it.id == "combat_ring" && it.shape == ObjectShape.WALL_STRAIGHT }
            val inside = rope.tile.add(rope.direction().rotate(-2))
            val outside = rope.tile
            val instance = assertNotNull(host.player.instance())
            human.joinInstance(instance)
            human.tele(human.arrival(host.player, instance))
            human.tele(inside)
            human["house_ring"] = "combat"
            human["house_dungeon_pvp"] = true
            human["in_pvp"] = true
            human.options.set(1, "Attack")
            human.levels.set(Skill.Constitution, 990)
            player.tele(outside)
            player["house_dungeon_pvp"] = true
            player["in_pvp"] = true
            player.options.set(1, "Attack")
            player["poh_bomber_patrol_halls"] = true
            player["poh_bomber_patrol_until"] = GameLoop.tick + 200
            player["poh_visit_until"] = GameLoop.tick + 200
            player.mode = EmptyMode
            player.steps.clear()
            var resumed = false
            repeat(35) {
                act(guest)
                tick()
                resumed = resumed || (player["house_ring", ""] == "combat" && (player.mode as? CombatMovement)?.target === human)
            }
            assertTrue(resumed, "The roaming bomber must select a target in the ring and use the real rope.")
            // A new, idle patrol chooses a point outside the ring rather than teleporting.
            human.leaveHouse()
            player.mode = EmptyMode
            player.steps.clear()
            player["poh_bomber_patrol_halls"] = true
            player["poh_bomber_patrol_until"] = GameLoop.tick + 200
            var leftRing = false
            var chosePatrol = false
            var reachedHall = false
            val trace = mutableListOf<String>()
            repeat(60) {
                act(guest)
                tick()
                leftRing = leftRing || player["house_ring", ""] != "combat"
                chosePatrol = chosePatrol || player.get<world.gregs.voidps.type.Tile>("poh_bomber_patrol_tile") != null
                reachedHall = reachedHall || (player.houseOwner() === host.player && player.tile.level == base.level && player.tile.zone != zone)
                if (it % 5 == 0) trace.add("tick=${GameLoop.tick} tile=${player.tile} flag=${player["house_dungeon_pvp", false]} ring=${player["house_ring", ""]} mode=${player.mode} target=${(player.mode as? CombatMovement)?.target} dead=${player.dead} delayed=${player.delayed} patrol=${player.get<world.gregs.voidps.type.Tile>("poh_bomber_patrol_tile")}")
            }
            assertTrue(leftRing, "An idle Wrath bomber should leave the ring to patrol: $trace")
            assertTrue(chosePatrol, "The hall patrol should choose a reachable-room destination: $trace")
            assertTrue(reachedHall, "The patrol should reach another dungeon room: $trace")
            // Once out in the halls, only an eligible same-house player is a target.
            human.joinInstance(instance)
            human.tele(human.arrival(host.player, instance))
            human.tele(player.tile)
            human.clear("house_dungeon_pvp")
            human.clear("in_pvp")
            player.mode = EmptyMode
            player.steps.clear()
            act(guest)
            assertFalse((player.mode as? CombatMovement)?.target === human)
            human["house_dungeon_pvp"] = true
            human["in_pvp"] = true
            human.options.set(1, "Attack")
            human.levels.set(Skill.Constitution, 990)
            player.mode = EmptyMode
            player.steps.clear()
            act(guest)
            tickIf(5) { (player.mode as? CombatMovement)?.target !== human }
            assertEquals(human, (player.mode as? CombatMovement)?.target, "The roaming bomber should initiate a fight with an eligible human in the halls.")
        } finally {
            human.leaveHouse()
            ownerCleanup(guest)
            ownerCleanup(upstairs)
            ownerCleanup(host)
            settings.setProperty("bots.poh.rimmington.count", "0")
            settings.setProperty("bots.poh.enabled", "false")
        }
    }

    private fun ownerCleanup(bot: Bot) {
        bot.player.leaveHouse()
        get<BotManager>().remove(bot)
    }
    private fun member(location: String, role: String, name: String = "${location.take(3)}_${role.removePrefix("poh_")}"): Bot {
        val player = createPlayer(Tables.tile("house_locations.$location.exit"), name)
        val bot = Bot(player)
        player["bot"] = bot
        bot.allocation = "poh_hosting_$location"
        bot.role = role
        player["bot_allocation"] = bot.allocation!!
        val manager = get<BotManager>()
        manager.add(bot)
        bot.pinned = "poh_hosting"
        manager.assign(bot, "poh_hosting")
        return bot
    }

    private fun act(bot: Bot) {
        val activity = assertNotNull(get<BotManager>().activity("poh_hosting"))
        BotPohHosting.update(bot, BotGameWorld(), BehaviourFrame(activity))
    }
}
