package content.skill.construction

import WorldTest
import content.bot.Bot
import content.bot.BotManager
import content.bot.allocation.BotSpawns
import content.bot.allocation.BotWeightedSpawn
import content.bot.behaviour.BehaviourFrame
import content.bot.behaviour.BotGameWorld
import content.bot.behaviour.action.BotPohHosting
import content.skill.construction.House.Companion.houseBase
import content.skill.construction.House.Companion.houseOwner
import content.skill.construction.House.Companion.inOwnHouse
import content.skill.construction.House.Companion.leaveHouse
import content.skill.construction.HouseFurniture.Companion.altarBonus
import content.skill.construction.HouseGrid.roomZone
import content.skill.construction.HouseHotspots.houseFurniture
import content.skill.construction.HouseRooms.houseRoomIds
import content.skill.construction.HouseRooms.houseRoomPositions
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.data.SettingsReload
import world.gregs.voidps.engine.data.definition.Tables
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.obj.GameObjects
import world.gregs.voidps.engine.get
import world.gregs.voidps.engine.inv.equipment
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
            repeat(54) {
                val next = assertNotNull(allocation.allocate(counts))
                counts[next.id] = counts.getValue(next.id) + 1
            }
            assertEquals(mapOf("poh_host" to 1, "poh_advertiser" to 3, "poh_guest" to 50), counts)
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
                val name = (0..200).map { "poh_guest_$it" }.first { it.hashCode().absoluteValue % 6 == task }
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
                if (!triedAfterDeadline && !prisoner.delayed && prisoner.tile.zone == roomZone(base, HousePartyLayout.oubliette) &&
                    prisoner.tile.x - prisoner.tile.zone.tile.x in 2..5 && prisoner.tile.y - prisoner.tile.zone.tile.y in 2..5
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
        settings.setProperty("bots.poh.yanille.count", "54")
        settings.setProperty("bots.poh.rimmington.count", "54")
        SettingsReload.now()
        try {
            var remaining = 700
            while (manager.bots.count { it.allocation in HousePartyBots.ALLOCATIONS } < 108 && remaining-- > 0) {
                tick()
                Thread.sleep(8)
            }
            repeat(70) {
                tick()
                Thread.sleep(4)
            }
            for (allocation in HousePartyBots.ALLOCATIONS) {
                val members = manager.bots.filter { it.allocation == allocation }
                assertEquals(54, members.size, "Actual allocation $allocation")
                val host = members.single { it.role == "poh_host" }.player
                assertTrue(host.inOwnHouse())
                val ads = members.filter { it.role == "poh_advertiser" }.map { it.player }
                assertEquals(3, ads.size)
                assertEquals(3, ads.map { it.tile }.toSet().size)
                assertEquals(3, ads.map { it.equipment.items.map { item -> item.id } }.toSet().size)
                assertTrue(ads.all { it["poh_next_ad", 0] > 0 })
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
