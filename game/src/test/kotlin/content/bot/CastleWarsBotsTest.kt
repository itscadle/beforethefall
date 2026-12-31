package content.bot

import FakeRandom
import WorldTest
import containsMessage
import content.bot.allocation.BotProvisioner
import content.bot.allocation.BotRole
import content.bot.allocation.BotSpawns
import content.bot.behaviour.BehaviourFrame
import content.bot.behaviour.BehaviourState
import content.bot.behaviour.BotGameWorld
import content.bot.behaviour.BotWorld
import content.bot.behaviour.action.BotCastSpell
import content.bot.behaviour.action.BotCastleWarsPatrol
import content.bot.behaviour.action.BotChase
import content.bot.behaviour.action.BotClearBarricade
import content.bot.behaviour.action.BotFightPlayer
import content.bot.behaviour.action.BotGoTo
import content.bot.behaviour.action.BotInteractObject
import content.bot.behaviour.action.BotSpecAttack
import content.bot.behaviour.action.BotWait
import content.bot.behaviour.activity.BotActivity
import content.bot.behaviour.condition.BotEnemiesNearby
import content.bot.behaviour.condition.BotInArea
import content.bot.behaviour.loadout.LoadoutDefinitions
import content.bot.behaviour.setup.Resolver
import content.entity.combat.Target
import content.entity.combat.attacker
import content.entity.combat.attackers
import content.entity.combat.hit.directHit
import content.entity.combat.target
import content.entity.effect.frozen
import content.entity.player.combat.special.specialAttack
import content.entity.player.combat.special.specialAttackEnergy
import content.entity.player.effect.energy.runEnergy
import content.minigame.castle_wars.CastleWars
import content.minigame.castle_wars.CastleWarsBattlements.Companion.ropeLanding
import content.minigame.castle_wars.CastleWarsFlag
import content.minigame.castle_wars.guaranteeDoorDamage
import content.skill.magic.spell.spellBook
import content.skill.melee.weapon.multiTargets
import content.skill.prayer.praying
import content.skill.summoning.follower
import itemOnObject
import objectOption
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.koin.test.get
import world.gregs.voidps.engine.GameLoop
import world.gregs.voidps.engine.client.ui.hasOpen
import world.gregs.voidps.engine.client.variable.start
import world.gregs.voidps.engine.client.variable.stop
import world.gregs.voidps.engine.data.Settings
import world.gregs.voidps.engine.data.definition.Areas
import world.gregs.voidps.engine.data.definition.EnumDefinitions
import world.gregs.voidps.engine.data.definition.MapDefinitions
import world.gregs.voidps.engine.data.definition.Rows
import world.gregs.voidps.engine.entity.character.mode.EmptyMode
import world.gregs.voidps.engine.entity.character.mode.interact.PlayerOnPlayerInteract
import world.gregs.voidps.engine.entity.character.move.running
import world.gregs.voidps.engine.entity.character.move.tele
import world.gregs.voidps.engine.entity.character.npc.NPC
import world.gregs.voidps.engine.entity.character.npc.NPCs
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.combatLevel
import world.gregs.voidps.engine.entity.character.player.equip.equipped
import world.gregs.voidps.engine.entity.character.player.name
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.level.Level
import world.gregs.voidps.engine.entity.item.floor.FloorItems
import world.gregs.voidps.engine.entity.obj.GameObjects
import world.gregs.voidps.engine.entity.obj.ObjectLayer
import world.gregs.voidps.engine.entity.obj.ObjectShape
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.clear
import world.gregs.voidps.engine.inv.equipment
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.inv.remove
import world.gregs.voidps.engine.inv.removeToLimit
import world.gregs.voidps.network.client.Instruction
import world.gregs.voidps.network.client.instruction.InteractInterfaceObject
import world.gregs.voidps.network.client.instruction.InteractObject
import world.gregs.voidps.network.login.protocol.visual.update.player.EquipSlot
import world.gregs.voidps.type.Tile
import world.gregs.voidps.type.Zone
import world.gregs.voidps.type.setRandom
import kotlin.random.Random

class CastleWarsBotsTest : WorldTest() {

    private lateinit var lanthus: NPC
    private lateinit var manager: BotManager
    private lateinit var provisioner: BotProvisioner

    @BeforeEach
    fun setup() {
        val maps = get<MapDefinitions>()
        for (level in 0..3) {
            for (x in 2360..2447 step 8) {
                for (y in 3064..3144 step 8) {
                    val zone = Zone(x shr 3, y shr 3, level)
                    maps.loadZone(zone, zone, 0)
                }
            }
        }
        for (x in 2360..2440 step 8) {
            for (y in 9472..9536 step 8) {
                val zone = Zone(x shr 3, y shr 3, 0)
                maps.loadZone(zone, zone, 0)
            }
        }
        lanthus = createNPC("lanthus", Tile(2442, 3089))
        manager = scripts.filterIsInstance<BotCommands>().single().manager
        provisioner = BotProvisioner(manager::activity)
    }

    @Test
    fun `Allocation gives a team of five two attackers, a hunter, a defender and a guard`() {
        val counts = allocate(10)
        for (team in listOf("saradomin", "zamorak")) {
            assertEquals(1, counts["castle_wars_${team}_attacker"], team)
            assertEquals(1, counts["castle_wars_${team}_attacker_2"], team)
            assertEquals(1, counts["castle_wars_${team}_hunter"], team)
            assertEquals(1, counts["castle_wars_${team}_defender"], team)
            assertEquals(1, counts["castle_wars_${team}_guard"], team)
            assertEquals(null, counts["castle_wars_${team}_escort"], team)
            assertEquals(null, counts["castle_wars_${team}_archer"], team)
            assertEquals(null, counts["castle_wars_${team}_mage"], team)
            assertEquals(null, counts["castle_wars_${team}_catapult"], team)
        }
        assertEquals(10, counts.values.sum())
    }

    @Test
    fun `Allocation adds offensive ranged and ice roles before the existing static roles`() {
        val twelve = allocate(12)
        val fourteen = allocate(14)
        val sixteen = allocate(16)
        val eighteen = allocate(18)
        val twenty = allocate(20)
        val twentyTwo = allocate(22)
        val twentyFour = allocate(24)
        for (team in listOf("saradomin", "zamorak")) {
            assertEquals(1, twelve["castle_wars_${team}_offensive_archer"], team)
            assertEquals(null, twelve["castle_wars_${team}_ice_mage"], team)
            assertEquals(1, fourteen["castle_wars_${team}_offensive_archer"], team)
            assertEquals(1, fourteen["castle_wars_${team}_ice_mage"], team)
            assertEquals(7, fourteen.filterKeys { it.startsWith("castle_wars_$team") }.values.sum(), team)
            assertEquals(null, fourteen["castle_wars_${team}_escort"], team)
            assertEquals(null, fourteen["castle_wars_${team}_archer"], team)
            assertEquals(null, fourteen["castle_wars_${team}_mage"], team)
            assertEquals(1, (sixteen["castle_wars_${team}_escort"] ?: 0) + (sixteen["castle_wars_${team}_archer"] ?: 0), team)
            assertEquals(1, eighteen["castle_wars_${team}_escort"], team)
            assertEquals(1, eighteen["castle_wars_${team}_archer"], team)
            assertEquals(1, twenty["castle_wars_${team}_mage"], team)
            assertEquals(1, twentyTwo["castle_wars_${team}_wall_mage"], team)
            assertEquals(1, twentyFour["castle_wars_${team}_catapult"], team)
        }
        // There is no population cap, only the single catapult operator, mages, and the defenders, battlement and top floor bots are limited
        val members = allocated(124)
        val large = members.groupingBy { it.role!! }.eachCount()
        assertEquals(124, large.values.sum())
        for (team in listOf("saradomin", "zamorak")) {
            assertEquals(1, large["castle_wars_${team}_catapult"])
            assertTrue(large.getValue("castle_wars_${team}_mage") in 1..3)
            assertTrue(large.getValue("castle_wars_${team}_wall_mage") in 1..2)
            assertTrue(large.getValue("castle_wars_${team}_guard") > 1)
            assertTrue(large.getValue("castle_wars_${team}_skirmisher_north_east") >= 3, large.toString())
            assertTrue(large.getValue("castle_wars_${team}_skirmisher_south_west") >= 3, large.toString())
            assertEquals(62, large.filterKeys { it.startsWith("castle_wars_$team") }.values.sum(), team)
        }
        assertTrue(allocation().allocate(members) != null)
    }

    @Test
    fun `Saradomin offensive archer collects a rope and fires real ammunition at the enemy gate`() = offensiveRanged("saradomin", "zamorak")

    @Test
    fun `Zamorak offensive archer collects a rope and fires real ammunition at the enemy gate`() = offensiveRanged("zamorak", "saradomin")

    @Test
    fun `Saradomin ice mage collects a rope and freezes at the enemy gate using real runes`() = offensiveIce("saradomin", "zamorak")

    @Test
    fun `Zamorak ice mage collects a rope and freezes at the enemy gate using real runes`() = offensiveIce("zamorak", "saradomin")

    private fun offensiveFixture(team: String, enemy: String, role: String): Pair<List<Player>, Player> {
        val bots = startGame(listOf("castle_wars_${team}_$role", "castle_wars_${team}_guard", "castle_wars_${enemy}_guard", "castle_wars_${enemy}_guard"))
        val player = bots.first()
        for (other in bots.drop(1)) {
            manager.remove(other.bot)
            other["auto_retaliate"] = false
            other.tele(Areas["castle_wars_${other["castle_wars_team", ""]}_start_room"].random())
        }
        until(1000, bots) { player.tile !in Areas["castle_wars_${enemy}_door_front"] }
        assertEquals(1, player.inventory.count("climbing_rope"), "The role must take an actual rope from supplies")
        assertTrue(player.inventory.spaces >= 2, "The role leaves room for a teammate or enemy flag")
        assertTrue(player.bot.frames.first().behaviour.actions.any { it is BotCastleWarsPatrol }, "The role uses the native rope-placement and climbing patrol")
        val opponent = bots[2]
        val gate = if (enemy == "saradomin") Tile(2426, 3095) else Tile(2374, 3113)
        player.tele(gate)
        opponent.tele(gate.addY(if (enemy == "saradomin") 3 else -3))
        opponent.experience.set(Skill.Constitution, Level.experience(Skill.Constitution, 990))
        opponent.levels.set(Skill.Constitution, 990)
        setRandom(object : FakeRandom() {
            override fun nextInt(from: Int, until: Int) = until - 1
            override fun nextDouble() = 0.01
        })
        return bots to opponent
    }

    private fun offensiveRanged(team: String, enemy: String) {
        val (bots, opponent) = offensiveFixture(team, enemy, "offensive_archer")
        val archer = bots.first()
        val ammo = archer.equipped(EquipSlot.Ammo)
        assertTrue(ammo.amount >= 1000)
        assertTrue(archer.equipped(EquipSlot.Weapon).id.contains("bow"))
        val frame = archer.bot.frames.first()
        frame.index = frame.behaviour.actions.indexOfFirst { it is BotFightPlayer }
        assertTrue(frame.index >= 0)
        frame.state = BehaviourState.Running
        val before = opponent.levels.get(Skill.Constitution)
        until(40, bots) { archer.equipped(EquipSlot.Ammo).amount >= ammo.amount }
        until(40, bots) { opponent.levels.get(Skill.Constitution) >= before }
        assertTrue(archer.equipped(EquipSlot.Ammo).amount < ammo.amount)
        assertTrue(opponent.levels.get(Skill.Constitution) < before)
    }

    private fun offensiveIce(team: String, enemy: String) {
        val (bots, opponent) = offensiveFixture(team, enemy, "ice_mage")
        val mage = bots.first()
        assertTrue(mage.levels.getMax(Skill.Magic) >= 82)
        val before = mage.inventory.count("death_rune")
        assertTrue(before > 100)
        // Low health must not switch a dedicated ice role to blood spells.
        mage.inventory.removeToLimit("bandages_castle_wars", 28)
        mage.levels.set(Skill.Constitution, mage.levels.getMax(Skill.Constitution) / 3)
        val frame = mage.bot.frames.first()
        frame.index = frame.behaviour.actions.indexOfFirst { it is BotCastSpell }
        assertTrue(frame.index >= 0)
        assertTrue((frame.behaviour.actions[frame.index] as BotCastSpell).iceOnly)
        frame.state = BehaviourState.Running
        until(60, bots) { !opponent.frozen || mage.inventory.count("death_rune") >= before }
        assertEquals("ancient_spellbook", mage.spellBook)
        assertTrue(mage["autocast_spell", ""].startsWith("ice_"))
        assertTrue(mage.inventory.count("death_rune") < before)
        val frozenAt = opponent.tile
        opponent.walkTo(frozenAt.addX(2))
        tick(3)
        assertTrue(opponent.frozen)
        assertEquals(frozenAt, opponent.tile)
    }

    @Test
    fun `Bots are provisioned without a hat or cape so they can enter`() {
        val player = spawn("castle_wars_saradomin_attacker")
        assertTrue(player.equipped(EquipSlot.Hat).isEmpty())
        assertTrue(player.equipped(EquipSlot.Cape).isEmpty())
        assertTrue(player.equipped(EquipSlot.Weapon).isNotEmpty())
        assertFalse(player.inventory.contains("lobster"))
    }

    @Test
    fun `Every combat tier has a build that qualifies for its loadouts and wears no hat or cape`() {
        val tiers = listOf(
            Triple("melee_low", listOf("castle_wars_melee_low"), listOf("scimitar", "longsword", "sword")),
            Triple("melee_mid", listOf("castle_wars_melee_mid"), listOf("scimitar", "longsword", "sword")),
            Triple("melee_high", listOf("castle_wars_melee_high"), listOf("whip", "flail", "longsword", "scimitar")),
            Triple("ranged_low", listOf("castle_wars_ranged_low"), listOf("shortbow")),
            Triple("ranged_mid", listOf("castle_wars_ranged_mid"), listOf("shortbow")),
            Triple("ranged_high", listOf("castle_wars_ranged_high", "castle_wars_ranged_high_crossbow", "castle_wars_ranged_high_familiar"), listOf("magic_shortbow", "rune_crossbow")),
            Triple("magic_low", listOf("castle_wars_magic_low"), listOf("staff_of_")),
            Triple("magic_mid", listOf("castle_wars_magic_mid"), listOf("staff")),
            Triple("magic_high", listOf("castle_wars_magic_high", "castle_wars_magic_high_familiar"), listOf("ahrims_staff", "ancient_staff")),
            Triple("melee_elite", listOf("castle_wars_melee_elite", "castle_wars_melee_elite_familiar"), listOf("godsword", "claws")),
            Triple("ranged_elite", listOf("castle_wars_ranged_elite", "castle_wars_ranged_elite_zaryte", "castle_wars_ranged_elite_familiar"), listOf("dark_bow", "zaryte_bow")),
            Triple("magic_elite", listOf("castle_wars_magic_elite", "castle_wars_magic_elite_familiar"), listOf("zuriels_staff", "ahrims_staff", "ancient_staff")),
        )
        var number = 0
        for ((buildId, loadouts, weapons) in tiers) {
            val row = Rows.get("bot_builds.$buildId")
            for (top in listOf(false, true)) {
                for (loadoutId in loadouts) {
                    val loadout = LoadoutDefinitions.get(loadoutId).copy(variance = 0)
                    val player = createPlayer(name = "cw_tier_${number++}")
                    for (skill in Skill.all) {
                        val range = row.intRangeOrNull(skill.name.lowercase()) ?: continue
                        if (skill == Skill.Constitution) {
                            continue
                        }
                        val level = if (top) range.last else range.first
                        player.experience.set(skill, Level.experience(skill, level))
                        player.levels.set(skill, level)
                    }
                    val description = "$loadoutId at ${if (top) "top" else "bottom"} of $buildId"
                    assertTrue(loadout.qualifies(player), "$description should qualify")
                    assertTrue(loadout.equip(player), "$description should fit")
                    assertTrue(player.equipped(EquipSlot.Hat).isEmpty(), "$description wears a hat")
                    assertTrue(player.equipped(EquipSlot.Cape).isEmpty(), "$description wears a cape")
                    val weapon = player.equipped(EquipSlot.Weapon).id
                    assertTrue(weapons.any { weapon.contains(it) }, "$description wields $weapon")
                    assertTrue(player.equipped(EquipSlot.Chest).isNotEmpty(), "$description has no body")
                    if (buildId.startsWith("ranged") && loadoutId != "castle_wars_ranged_elite_zaryte") {
                        assertTrue(player.equipped(EquipSlot.Ammo).isNotEmpty(), "$description has no ammo")
                    }
                    if (buildId.startsWith("magic")) {
                        assertTrue(player.inventory.contains("death_rune") || player.inventory.contains("chaos_rune"), "$description has no runes")
                    }
                    if (loadoutId.endsWith("_familiar")) {
                        val pouch = player.inventory.items.first { it.id.endsWith("_pouch") }
                        assertTrue(player.levels.getMax(Skill.Summoning) >= EnumDefinitions.get("summoning_pouch_levels").int(pouch.def.id), "$description can't summon ${pouch.id}")
                    }
                    if (!buildId.endsWith("low")) {
                        assertTrue(player.levels.getMax(Skill.Prayer) >= 52, "$description can't use Smite")
                    }
                }
            }
        }
    }

    @Test
    fun `Castle wars roles mix the tiers of their combat type`() {
        val allocation = BotSpawns.get("castle_wars")
        for (team in listOf("saradomin", "zamorak")) {
            for (role in listOf("attacker", "hunter", "defender", "guard", "escort", "catapult")) {
                assertTiers(allocation.role("castle_wars_${team}_$role")!!, "melee", "${team}_$role")
            }
            assertTiers(allocation.role("castle_wars_${team}_archer")!!, "ranged", "${team}_archer")
            assertTiers(allocation.role("castle_wars_${team}_mage")!!, "magic", "${team}_mage")
            assertTiers(allocation.role("castle_wars_${team}_wall_mage")!!, "magic", "${team}_wall_mage")
        }
    }

    @Test
    fun `Castle wars bots are mostly mid tier or better and a fifth are elite`() {
        val allocation = BotSpawns.get("castle_wars")
        for (team in listOf("saradomin", "zamorak")) {
            for (role in listOf("attacker", "hunter", "defender", "guard", "escort", "catapult", "archer", "mage", "wall_mage")) {
                val builds = allocation.role("castle_wars_${team}_$role")!!.builds.associate { it.first.id.substringAfterLast('_') to it.second }
                val total = builds.values.sum()
                assertTrue(builds.getValue("low") * 10 <= total, "${team}_$role has too many low levels")
                assertTrue(builds.getValue("high") + builds.getValue("elite") > total / 2, "${team}_$role is mostly low or mid levels")
                assertEquals(total / 5, builds.getValue("elite"), "${team}_$role elite share")
            }
        }
    }

    private fun assertTiers(role: BotRole, type: String, description: String) {
        val builds = role.builds.map { it.first.id.substringAfter('.') }
        assertEquals(listOf("${type}_low", "${type}_mid", "${type}_high", "${type}_elite"), builds, description)
    }

    @Test
    fun `Bots join their team and head to their posts`() {
        val (saradominAttacker, saradominDefender, zamorakAttacker, zamorakDefender) = startGame(ROLES)
        assertEquals("saradomin", saradominAttacker["castle_wars_team", ""])
        assertEquals("zamorak", zamorakDefender["castle_wars_team", ""])

        val posts = mapOf(
            saradominAttacker to "castle_wars_zamorak_gate",
            saradominDefender to "castle_wars_saradomin_gate",
            zamorakAttacker to "castle_wars_saradomin_gate",
            zamorakDefender to "castle_wars_zamorak_gate",
        )
        val reached = mutableSetOf<Player>()
        until(400, posts.keys.toList()) {
            for ((bot, post) in posts) {
                if (bot.tile in Areas[post]) {
                    reached.add(bot)
                }
            }
            reached.size < posts.size
        }
        assertEquals(posts.keys, reached)
    }

    @Test
    fun `Bots fight enemy team members`() {
        val bots = startGame(ROLES)
        until(500, bots) { bots.none { it.target is Player } }
        for (bot in bots) {
            val target = bot.target as? Player ?: continue
            assertNotEquals(bot["castle_wars_team", ""], target["castle_wars_team", ""])
        }
    }

    @Test
    fun `Bots return to their post after respawning`() {
        val bots = startGame(ROLES)
        val defender = bots[1]
        until(400, bots) { defender.tile !in Areas["castle_wars_saradomin_gate"] }
        defender.levels.drain(Skill.Constitution, 1000)
        until(20, bots) { defender.tile !in Areas["castle_wars_saradomin_start_room"] }
        assertEquals("saradomin_cloak_castle_wars", defender.equipped(EquipSlot.Cape).id)
        until(200, bots) { defender.tile !in Areas["castle_wars_saradomin_gate"] }
    }

    @Test
    fun `All Castle Wars roles stagger briefly before collecting bandages`() {
        val roles = listOf("attacker", "defender", "guard", "hunter", "mage", "wall_mage", "skirmisher_north_east", "escort", "archer", "catapult", "runner")
        for (role in roles) {
            val activity = manager.activity("castle_wars_saradomin_$role")!!
            val wait = activity.actions.filterIsInstance<BotWait>().single {
                (it.condition as? BotInArea)?.id == "castle_wars_saradomin_start_room"
            }
            assertEquals(1, wait.ticks, role)
            assertEquals(6, wait.maxTicks, role)
        }
    }

    @Test
    fun `Defender collects bandages and exits promptly after respawn`() = respawnAndResupply("saradomin", "defender")

    @Test
    fun `Guard collects bandages and exits promptly after respawn`() = respawnAndResupply("zamorak", "guard")

    private fun respawnAndResupply(team: String, role: String) {
        val enemy = if (team == "saradomin") "zamorak" else "saradomin"
        val bots = startGame(listOf("castle_wars_${team}_$role", "castle_wars_${team}_guard", "castle_wars_${enemy}_guard", "castle_wars_${enemy}_guard"))
        val bot = bots.first()
        bots.drop(1).forEach { manager.remove(it.bot) }
        val room = Areas["castle_wars_${team}_start_room"]
        until(100, bots) { bot.tile in room }
        bot.inventory.removeToLimit("bandages_castle_wars", 20)
        // Use the maximum start-room wait, keeping other randomness deterministic.
        setRandom(object : FakeRandom() {
            override fun nextInt(from: Int, until: Int): Int = if (from == 1 && until in setOf(7, 21)) until - 1 else super.nextInt(from, until)
        })
        bot.levels.drain(Skill.Constitution, 1000)
        until(20, bots) { bot.tile !in room }
        // Time the beginning of the supply action separately from walking to the table.
        until(21, bots) {
            val action = bot.bot.frames.firstOrNull()?.action() as? BotInteractObject
            action?.id?.startsWith("castle_wars_counter_bandages_") != true && bot.inventory.count("bandages_castle_wars") == 0
        }
        until(8, bots) { bot.inventory.count("bandages_castle_wars") == 0 }
        until(25, bots) { bot.tile in room }
        assertEquals(20, bot.inventory.count("bandages_castle_wars"))
        assertEquals(team, CastleWars.playingTeam(bot))
    }

    @Test
    fun `Skirmishers settle in their battlefield area and stay there`() {
        val bots = startGame(listOf("castle_wars_saradomin_skirmisher_north_east", "castle_wars_zamorak_skirmisher_south_west", "castle_wars_saradomin_defender", "castle_wars_zamorak_defender"))
        val lanes = listOf("castle_wars_battlefield_north_east", "castle_wars_battlefield_south_west")
        for ((index, lane) in lanes.withIndex()) {
            until(1500, bots) { bots[index].tile in Areas[lane] }
        }
    }

    @Test
    fun `Attackers break down the enemy door when it's undefended`() {
        val bots = startGame(listOf("castle_wars_saradomin_attacker", "castle_wars_saradomin_attacker", "castle_wars_zamorak_defender", "castle_wars_zamorak_defender"))
        // Take the defenders out of the game so the door is undefended
        for (defender in bots.drop(2)) {
            manager.remove(defender.bot)
            defender.tele(Tile(2372, 3130, 1))
        }
        until(600, bots) { lanthus["castle_wars_zamorak_door_health_percent", 100] != 0 }
    }

    @Test
    fun `Zamorak attackers breach a Saradomin gate that closed after route selection`() = enterEnemyGate("zamorak", "saradomin", closedAfterPlanning = true)

    @Test
    fun `Saradomin attackers breach a Zamorak gate that closed after route selection`() = enterEnemyGate("saradomin", "zamorak", closedAfterPlanning = true)

    @Test
    fun `Zamorak attackers can plan a new crossing of a closed Saradomin gate`() = enterEnemyGate("zamorak", "saradomin", closedAfterPlanning = false)

    @Test
    fun `Saradomin attackers can plan a new crossing of a closed Zamorak gate`() = enterEnemyGate("saradomin", "zamorak", closedAfterPlanning = false)

    private fun enterEnemyGate(team: String, enemy: String, closedAfterPlanning: Boolean) {
        val bots = startGame(listOf("castle_wars_${team}_attacker", "castle_wars_${team}_defender", "castle_wars_${enemy}_defender", "castle_wars_${enemy}_defender"))
        val attacker = bots.first()
        val owner = bots[2]
        for (bot in bots) {
            manager.remove(bot.bot)
            bot["auto_retaliate"] = false
        }

        val blueGate = enemy == "saradomin"
        val outside = if (blueGate) Tile(2426, 3090) else Tile(2372, 3117)
        val inside = if (blueGate) Tile(2426, 3085) else Tile(2373, 3121)
        val closedTile = if (blueGate) Tile(2426, 3088) else Tile(2372, 3119)
        val openedTile = if (blueGate) Tile(2426, 3089) else Tile(2372, 3118)
        val half = if (blueGate) "l" else "r"
        val closedId = "castle_wars_${enemy}_main_door_${half}_closed"
        val openedId = "castle_wars_${enemy}_main_door_${half}_opened"
        val health = "castle_wars_${enemy}_door_health_percent"

        attacker.tele(outside)
        owner.tele(inside)
        val closed = GameObjects.find(closedTile, closedId)
        assertEquals(1, closed.def(attacker).options!!.indexOf("Attack"), "Native option 2 attacks the opposing gate")

        val world = BotGameWorld()
        val graph = world.graph
        val start = (1 until graph.nodeCount).first { graph.tile(it) == outside }
        val inward = graph.edges(start)!!.filter { graph.endTile(it) == inside }
        val openCrossing = inward.single { edge ->
            graph.weight(edge) == 5 && graph.actions(edge).orEmpty().any { it is BotInteractObject && it.option == "Attack" }
        }
        val closedCrossing = inward.single { edge ->
            graph.weight(edge) > 5 && graph.actions(edge).orEmpty().any { it is BotInteractObject && it.option == "Attack" }
        }
        assertTrue(inward.any { edge -> graph.actions(edge).orEmpty().any { it is BotInteractObject && it.option == "Open" } }, "Own-team open route remains intact")

        val actions = if (closedAfterPlanning) {
            owner.objectOption(closed, "Open")
            until(20, bots) { GameObjects.findOrNull(openedTile, openedId) == null }
            val planned = graph.actions(openCrossing)!!
            val attack = planned.first() as BotInteractObject
            val attackCondition = attack.condition!!
            assertFalse(attackCondition.check(attacker), "An open gate does not initiate an attack")
            owner.objectOption(GameObjects.find(openedTile, openedId), "Close")
            until(20, bots) { GameObjects.findOrNull(closedTile, closedId) == null }
            assertTrue(attackCondition.check(attacker), "The queued gate action reacts to the real closure")
            owner.tele(outside.addX(1))
            assertFalse(attackCondition.check(owner), "Own-cloak bots do not attack their own gate")
            owner.tele(inside)
            planned
        } else {
            val route = mutableListOf<Int>()
            assertTrue(world.find(attacker, route, "castle_wars_${enemy}_supplies"))
            assertTrue(closedCrossing in route, "Closed adjacent gate has a valid direct breach route")
            graph.actions(closedCrossing)!!
        }

        manager.add(attacker.bot)
        val routeTimeout = BotGoTo.routeTimeout(actions)
        attacker.bot.queue(BehaviourFrame(Resolver("gate_crossing_regression", 0, routeTimeout, actions = actions)))
        until(25, bots) { lanthus[health, 100] == 100 }
        assertTrue(lanthus[health, 100] < 100, "Native ramming damages the gate")
        until(routeTimeout, bots) { lanthus[health, 100] != 0 }
        until(40, bots) { attacker.tile !in Areas["castle_wars_${enemy}_supplies"] }
        assertEquals(0, lanthus[health, 100])
    }

    @Test
    fun `Attackers capture the enemy flag once their door is down`() {
        val bots = startGame(listOf("castle_wars_saradomin_attacker", "castle_wars_saradomin_attacker", "castle_wars_zamorak_defender", "castle_wars_zamorak_defender"))
        for (defender in bots.drop(2)) {
            manager.remove(defender.bot)
            defender.tele(Tile(2372, 3130, 1))
        }
        until(1200, bots) { lanthus["castle_wars_zamorak_flag", "safe"] == "safe" }
        assertTrue(bots.take(2).any { it.equipped(EquipSlot.Weapon).id == "zamorak_flag" })
        until(1200, bots) { lanthus["castle_wars_saradomin_score", 0] == 0 }
        assertEquals("safe", lanthus["castle_wars_zamorak_flag", "safe"])
    }

    @Test
    fun `Saradomin attacker captures with full inventory and a nearby enemy`() = captureWithFullInventory("saradomin", "zamorak", "attacker", twoHanded = false)

    @Test
    fun `Zamorak attacker captures with full inventory and a two handed weapon`() = captureWithFullInventory("zamorak", "saradomin", "attacker", twoHanded = true)

    @Test
    fun `Saradomin runner captures with full inventory and a two handed weapon`() = captureWithFullInventory("saradomin", "zamorak", "runner", twoHanded = true)

    @Test
    fun `Zamorak runner captures with full inventory and a nearby enemy`() = captureWithFullInventory("zamorak", "saradomin", "runner", twoHanded = false)

    private fun captureWithFullInventory(team: String, enemy: String, role: String, twoHanded: Boolean) {
        val roleId = "castle_wars_${team}_$role"
        val bots = startGame(listOf(roleId, "castle_wars_${team}_defender", "castle_wars_${enemy}_defender", "castle_wars_${enemy}_defender"))
        val player = bots.first()
        val opponent = bots[2]
        for (other in bots.drop(1)) {
            manager.remove(other.bot)
            other["auto_retaliate"] = false
        }
        val weapon = if (twoHanded) "armadyl_godsword" else "rune_scimitar"
        player.equipment.set(EquipSlot.Weapon.index, weapon)
        if (twoHanded) {
            player.equipment.clear(EquipSlot.Shield.index)
        } else {
            player.equipment.set(EquipSlot.Shield.index, "rune_kiteshield")
        }
        player.inventory.clear()
        player.inventory.add("bandages_castle_wars", 28)
        assertEquals(0, player.inventory.spaces)
        val stand = if (enemy == "zamorak") Tile(2370, 3133, 3) else Tile(2429, 3074, 3)
        assertTrue(GameObjects.at(stand).any { it.id == "castle_wars_${enemy}_banner_stand" })
        player.tele(stand.addX(if (enemy == "zamorak") 1 else -1))
        opponent.tele(player.tile.addY(1))
        val frame = player.bot.frames.first()
        // Attackers may be in an earlier fight; runners are at their normal stand interaction.
        frame.index = if (role == "attacker") {
            frame.behaviour.actions.indexOfFirst { it is BotFightPlayer }
        } else {
            frame.behaviour.actions.indexOfFirst { it is BotInteractObject && it.id == "castle_wars_${enemy}_banner_stand" }
        }
        assertTrue(frame.index >= 0)
        frame.state = BehaviourState.Running
        player.mode = PlayerOnPlayerInteract(opponent, "Attack", player)

        until(40, bots) { player.equipped(EquipSlot.Weapon).id != "${enemy}_flag" }

        assertTrue(player.inventory.contains(weapon))
        assertTrue(player.equipped(EquipSlot.Shield).isEmpty())
        if (!twoHanded) {
            assertTrue(player.inventory.contains("rune_kiteshield"))
            assertTrue(player.inventory.count("bandages_castle_wars") <= 26)
        } else {
            assertTrue(player.inventory.count("bandages_castle_wars") <= 27)
        }
        assertEquals("taken", lanthus["castle_wars_${enemy}_flag", "safe"])
        assertTrue(GameObjects.at(stand).any { it.id == "castle_wars_${enemy}_banner_stand_empty" })
    }

    @Test
    fun `Saradomin flag carrier scores before continuing a fight at their stand`() = scoreWhileFighting("saradomin", "zamorak", "attacker")

    @Test
    fun `Zamorak mage carrying the flag scores even without a main scoring action`() = scoreWhileFighting("zamorak", "saradomin", "mage")

    private fun scoreWhileFighting(team: String, enemy: String, role: String) {
        val bots = startGame(listOf("castle_wars_${team}_$role", "castle_wars_${team}_defender", "castle_wars_${enemy}_attacker", "castle_wars_${enemy}_defender"))
        val carrier = bots.first()
        val opponent = bots[2]
        for (other in bots.drop(1)) {
            manager.remove(other.bot)
            other["auto_retaliate"] = false
        }
        carrier.inventory.clear()
        assertTrue(CastleWarsFlag.takeFlag(carrier, enemy))
        val stand = if (team == "saradomin") Tile(2429, 3074, 3) else Tile(2370, 3133, 3)
        carrier.tele(stand.addX(if (team == "saradomin") -3 else 3))
        opponent.tele(carrier.tile.addY(1))
        assertTrue(Target.attackable(opponent, carrier, message = false), "The pursuer can still attack the carrier")
        val frame = carrier.bot.frames.first()
        frame.index = frame.behaviour.actions.indexOfFirst { it is BotFightPlayer || it is BotCastSpell }
        assertTrue(frame.index >= 0)
        frame.state = BehaviourState.Running
        carrier.mode = PlayerOnPlayerInteract(opponent, "Attack", carrier)
        opponent.mode = PlayerOnPlayerInteract(carrier, "Attack", opponent)
        assertEquals("${enemy}_flag", carrier.equipped(EquipSlot.Weapon).id)
        assertEquals(0, lanthus["castle_wars_${team}_score", 0])

        until(35, bots) { lanthus["castle_wars_${team}_score", 0] == 0 }

        assertFalse(opponent.dead, "Scoring must not require killing the pursuer")
        assertFalse(carrier.dead)
        assertEquals(1, lanthus["castle_wars_${team}_score", 0])
        assertEquals("safe", lanthus["castle_wars_${enemy}_flag", "taken"])
        assertNotEquals("${enemy}_flag", carrier.equipped(EquipSlot.Weapon).id)
    }

    @Test
    fun `Flag objectives stop on arrival without scattering while defensive posts still disperse`() {
        val bots = startGame(listOf("castle_wars_saradomin_attacker", "castle_wars_saradomin_escort", "castle_wars_zamorak_runner", "castle_wars_zamorak_hunter"))
        val (attacker, escort, runner, hunter) = bots
        fun roomVisits(player: Player, team: String) = player.bot.frames.first().behaviour.actions.filterIsInstance<BotGoTo>()
            .filter { it.target == "castle_wars_${team}_flag_room" }

        for ((player, team) in listOf(attacker to "saradomin", runner to "zamorak")) {
            val enemy = if (team == "saradomin") "zamorak" else "saradomin"
            val inbound = roomVisits(player, enemy).single()
            assertFalse(inbound.scatter || inbound.spread)
            val outbound = roomVisits(player, team).single()
            assertFalse(outbound.scatter || outbound.spread)

            val stand = if (team == "saradomin") Tile(2429, 3074, 3) else Tile(2370, 3133, 3)
            player.tele(stand.addX(if (team == "saradomin") -3 else 3))
            val frame = player.bot.frames.first()
            var walks = 0
            val world = FakeWorld(execute = { _, _ ->
                walks++
                true
            })
            assertEquals(BehaviourState.Success, outbound.update(player.bot, world, frame))
            assertEquals(0, walks, "A completed objective approach must not queue a random walk")
        }

        assertTrue(roomVisits(escort, "saradomin").any { it.scatter }, "Escort defensive post still disperses")
        assertTrue(roomVisits(hunter, "saradomin").any { it.scatter }, "Hunter enemy-room pursuit still disperses")
    }

    @Test
    fun `An attacker scores at an empty own stand when the flag return setting is disabled`() = scoreAtEmptyStand(false)

    @Test
    fun `An attacker cannot score at an empty own stand when the flag return setting is enabled`() = scoreAtEmptyStand(true)

    private fun scoreAtEmptyStand(returnFlagToCapture: Boolean) {
        val setting = "castleWars.returnFlagToCapture"
        val previous = Settings[setting, false]
        Settings.load(mapOf(setting to returnFlagToCapture.toString()))
        try {
            val bots = startGame(ROLES)
            val (attacker, _, enemy) = bots
            for (other in bots.drop(1)) {
                manager.remove(other.bot)
                other["auto_retaliate"] = false
            }
            attacker.inventory.clear()
            enemy.inventory.clear()
            assertTrue(CastleWarsFlag.takeFlag(attacker, "zamorak"))
            assertTrue(CastleWarsFlag.takeFlag(enemy, "saradomin"))
            attacker.tele(Tile(2428, 3074, 3))
            val frame = attacker.bot.frames.first()
            frame.index = frame.behaviour.actions.indexOfFirst { it is BotInteractObject && it.id.startsWith("castle_wars_saradomin_banner_stand") && it.option == "Capture" }
            assertTrue(frame.index >= 0)
            frame.state = BehaviourState.Running
            enemy.tele(attacker.tile.addY(1))
            attacker.mode = PlayerOnPlayerInteract(enemy, "Attack", attacker)
            val reactiveScore = frame.behaviour.reactive.filterIsInstance<BotInteractObject>().single { it.option == "Capture" && it.id == "castle_wars_saradomin_banner_stand" }
            assertFalse(reactiveScore.condition!!.check(attacker), "Do not reactively spam the empty stand")
            if (returnFlagToCapture) {
                tick(15)
                assertEquals(0, lanthus["castle_wars_saradomin_score", 0])
                assertEquals("zamorak_flag", attacker.equipped(EquipSlot.Weapon).id)
            } else {
                until(40, bots) { lanthus["castle_wars_saradomin_score", 0] == 0 }
                assertEquals(1, lanthus["castle_wars_saradomin_score", 0])
                assertEquals("safe", lanthus["castle_wars_zamorak_flag", "taken"])
            }
            assertEquals("taken", lanthus["castle_wars_saradomin_flag", "safe"])
        } finally {
            Settings.load(mapOf(setting to previous.toString()))
        }
    }

    @Test
    fun `Saradomin runners take the enemy flag through the tunnels`() = runnerTakesFlag("saradomin", "zamorak", "runner")

    @Test
    fun `Zamorak runners take the enemy flag through the tunnels`() = runnerTakesFlag("zamorak", "saradomin", "runner")

    @Test
    fun `Saradomin trapdoor runners take the enemy flag through the tunnels`() = runnerTakesFlag("saradomin", "zamorak", "runner_trapdoor")

    @Test
    fun `Zamorak trapdoor runners take the enemy flag through the tunnels`() = runnerTakesFlag("zamorak", "saradomin", "runner_trapdoor")

    private fun runnerTakesFlag(team: String, enemy: String, role: String) {
        val bots = startGame(listOf("castle_wars_${team}_$role", "castle_wars_${team}_defender", "castle_wars_${enemy}_defender", "castle_wars_${enemy}_defender"))
        val runner = bots.first()
        for (frozen in bots.drop(1)) {
            manager.remove(frozen.bot)
            frozen["auto_retaliate"] = false
            frozen.tele(Areas["castle_wars_${frozen["castle_wars_team", ""]}_start_room"].random())
        }
        var underground = false
        until(3000, bots) {
            underground = underground || runner.tile in Areas["castle_wars_basement"]
            lanthus["castle_wars_${enemy}_flag", "safe"] == "safe"
        }
        assertTrue(underground, "$role never went underground")
    }

    @Test
    fun `Defenders pick up their dropped flag to return it`() {
        val bots = startGame(ROLES)
        val (_, defender, carrier) = bots
        until(400, bots) { defender.tile !in Areas["castle_wars_saradomin_gate"] }
        manager.remove(carrier.bot)
        assertTrue(CastleWarsFlag.takeFlag(carrier, "saradomin"))
        carrier.tele(Tile(2424, 3093))
        tick()
        carrier.levels.drain(Skill.Constitution, 1000)
        until(20, bots) { lanthus["castle_wars_saradomin_flag", "safe"] != "dropped" }
        until(100, bots) { lanthus["castle_wars_saradomin_flag", "safe"] != "safe" }
        assertTrue(GameObjects.at(Tile(2429, 3074, 3)).any { it.id == "castle_wars_saradomin_banner_stand" })
    }

    @Test
    fun `Bots wait in the lobby after a game ends before entering the portal`() {
        val bots = startGame(ROLES)
        tick(20)
        lanthus["castle_wars_timer"] = 19
        until(110, bots) { lanthus["castle_wars_game_active", false] }
        tick(5)
        assertTrue(bots.all { it.tile in Areas["castle_wars_lobby"] }, describe(bots))
    }

    @Test
    fun `Fourteen bots complete the actual full duration Castle Wars match`() {
        val roles = listOf("saradomin", "zamorak").flatMap { team ->
            listOf("attacker", "attacker", "hunter", "defender", "guard", "offensive_archer", "ice_mage").map { "castle_wars_${team}_$it" }
        }
        val bots = startGame(roles)
        // Use a real seeded distribution for the entire match, not the maximum-roll fixture.
        setRandom(Random(634))
        val started = GameLoop.tick
        assertEquals(roles.size / 2, bots.count { CastleWars.playingTeam(it) == "saradomin" })
        assertEquals(roles.size / 2, bots.count { CastleWars.playingTeam(it) == "zamorak" })

        until(2100, bots) { lanthus["castle_wars_game_active", false] }

        assertTrue(GameLoop.tick - started >= 1900, "The match must not end early")
        assertTrue(bots.all { it["castle_wars_games_played", 0] == 1 }, describe(bots))
        assertTrue(bots.none { CastleWars.playingTeam(it) != null }, describe(bots))
        assertTrue(bots.none { it.equipped(EquipSlot.Weapon).id.endsWith("_flag") })
        assertTrue(bots.sumOf { it["castle_wars_total_tickets", 0] } > 0)
    }

    @Test
    fun `Bots rejoin once a game ends`() {
        val bots = startGame(ROLES)
        tick(20)
        lanthus["castle_wars_timer"] = 19
        until(110, bots) { lanthus["castle_wars_game_active", false] }
        until(50, bots) { bots.any { it.tile !in Areas["castle_wars_lobby"] && CastleWars.playingTeam(it) != null } }
        assertTrue(bots.all { it.equipped(EquipSlot.Cape).isEmpty() })
        until(100, bots) { bots.any { it["castle_wars_team", ""].isEmpty() } }
        assertTrue(bots.all { it.tile in Areas["castle_wars_saradomin_waiting_room"] || it.tile in Areas["castle_wars_zamorak_waiting_room"] }, describe(bots))
    }

    @Test
    fun `Bots take bandages and supplies before leaving their castle`() {
        val (attacker, defender) = startGame(ROLES)
        until(300, listOf(attacker, defender)) {
            !attacker.inventory.contains("explosive_potion") || !defender.inventory.contains("toolkit_castle_wars")
        }
        assertEquals(20, attacker.inventory.count("bandages_castle_wars"))
        assertEquals(5, attacker.inventory.count("explosive_potion"))
        assertEquals(20, defender.inventory.count("bandages_castle_wars"))
        assertEquals(5, defender.inventory.count("barricade_castle_wars"))
        assertEquals(1, defender.inventory.count("toolkit_castle_wars"))
    }

    @Test
    fun `Bots heal with bandages`() {
        val bots = startGame(ROLES)
        val defender = bots[1]
        until(400, bots) { defender.tile !in Areas["castle_wars_saradomin_gate"] }
        defender.levels.drain(Skill.Constitution, defender.levels.getMax(Skill.Constitution) / 2)
        val bandages = defender.inventory.count("bandages_castle_wars")
        until(10, bots) { defender.inventory.count("bandages_castle_wars") == bandages }
        assertTrue(defender.levels.get(Skill.Constitution) > defender.levels.getMax(Skill.Constitution) / 2)
    }

    @Test
    fun `Defenders set up barricades on level 1 outside their start room`() {
        val bots = startGame(listOf("castle_wars_saradomin_defender", "castle_wars_saradomin_defender", "castle_wars_zamorak_defender", "castle_wars_zamorak_defender"))
        until(800, bots) { barricades("castle_wars_barricade_saradomin", "castle_wars_saradomin_barricade_line") < 1 || barricades("castle_wars_barricade_zamorak", "castle_wars_zamorak_barricade_line") < 1 }
        assertTrue(bots.take(2).any { it.inventory.count("barricade_castle_wars") < 5 })
        assertEquals(1, Areas["castle_wars_saradomin_barricade_line"].toList().map { it.level }.distinct().single())
    }

    @Test
    fun `Attackers blow up enemy barricades`() {
        val bots = startGame(listOf("castle_wars_saradomin_attacker", "castle_wars_saradomin_attacker", "castle_wars_zamorak_defender", "castle_wars_zamorak_defender"))
        for (defender in bots.drop(2)) {
            manager.remove(defender.bot)
            defender.tele(Tile(2372, 3130, 1))
        }
        val barricade = NPCs.add("castle_wars_barricade_zamorak", Tile(2374, 3114))
        until(400, bots) { NPCs.indexed(barricade.index) == barricade }
        assertTrue(bots.take(2).any { it.inventory.count("explosive_potion") < 5 })
    }

    @Test
    fun `Doors can be opened by anyone from the inside but only broken from the outside`() {
        val bots = startGame(ROLES)
        val (_, defender, enemy) = bots
        manager.remove(defender.bot)
        manager.remove(enemy.bot)
        // Zamorak player inside the Saradomin castle
        enemy.tele(Tile(2426, 3087))
        val door = GameObjects.find(Tile(2426, 3088), "castle_wars_saradomin_main_door_l_closed")
        enemy.objectOption(door, "Attack")
        tick(10)
        assertTrue(enemy.containsMessage("from the inside"))
        assertEquals(100, lanthus["castle_wars_saradomin_door_health_percent", 100])
        enemy.objectOption(door, "Open")
        until(20, listOf(enemy)) { GameObjects.findOrNull(Tile(2426, 3089), "castle_wars_saradomin_main_door_l_opened") == null }
    }

    @Test
    fun `Defenders repair their broken door`() {
        val bots = startGame(ROLES)
        val (_, defender, attacker) = bots
        until(400, bots) { defender.tile !in Areas["castle_wars_saradomin_gate"] || !defender.inventory.contains("toolkit_castle_wars") }
        manager.remove(attacker.bot)
        // Return the flag if it's already been taken, otherwise the defender goes after it instead
        attacker.equipment.remove(EquipSlot.Weapon.index, "saradomin_flag")
        // The former fixed 50 LP per swing hid the unarmed fixture; choose a proper melee weapon.
        attacker.equipment.set(EquipSlot.Weapon.index, "rune_warhammer")
        attacker.levels.set(Skill.Strength, 99)
        attacker["combat_style"] = "crush"
        CastleWarsFlag.returnFlag("saradomin")
        attacker.tele(Tile(2426, 3090))
        val opened = GameObjects.findOrNull(Tile(2426, 3089), "castle_wars_saradomin_main_door_l_opened")
        if (opened != null) {
            manager.remove(defender.bot)
            defender.objectOption(opened, "Close")
            until(10, bots) { GameObjects.findOrNull(Tile(2426, 3088), "castle_wars_saradomin_main_door_l_closed") == null }
            manager.add(defender.bot)
            manager.assign(defender.bot, "castle_wars_saradomin_defender")
        }
        attacker.objectOption(GameObjects.find(Tile(2426, 3088), "castle_wars_saradomin_main_door_l_closed"), "Attack")
        until(80, bots) { lanthus["castle_wars_saradomin_door_health_percent", 100] != 0 }
        attacker.tele(Tile(2372, 3130, 1))
        until(100, bots) { lanthus["castle_wars_saradomin_door_health_percent", 100] != 100 }
    }

    @Test
    fun `Bots re-equip their weapon and shield once they no longer hold a flag`() {
        val bots = startGame(ROLES)
        val (_, defender, carrier) = bots
        until(400, bots) { defender.tile !in Areas["castle_wars_saradomin_gate"] }
        manager.remove(defender.bot)
        val weapon = carrier.equipped(EquipSlot.Weapon).id
        val shield = carrier.equipped(EquipSlot.Shield).id
        assertTrue(CastleWarsFlag.takeFlag(carrier, "saradomin"))
        tick(5)
        assertEquals("saradomin_flag", carrier.equipped(EquipSlot.Weapon).id)
        assertTrue(carrier.equipped(EquipSlot.Shield).isEmpty())
        CastleWarsFlag.captureFlag(carrier, "zamorak", "saradomin")
        until(10, bots) { carrier.equipped(EquipSlot.Weapon).id != weapon || carrier.equipped(EquipSlot.Shield).id != shield }
    }

    @Test
    fun `Bots turn run back on once they have enough energy`() {
        val bots = startGame(ROLES)
        val defender = bots[1]
        defender.runEnergy = 2000
        defender.running = false
        tick(3)
        assertFalse(defender.running)
        defender.runEnergy = 5000
        until(5, bots) { !defender.running }
    }

    @Test
    fun `Bots use protection prayers against attackers`() {
        val bots = startGame(ROLES)
        val defender = bots[1]
        val attacker = bots[2]
        assertTrue(defender.levels.getMax(Skill.Prayer) >= 43)
        until(400, bots) { defender.tile !in Areas["castle_wars_saradomin_gate"] }
        manager.remove(attacker.bot)
        defender.attackers.add(attacker)
        defender.attacker = attacker
        defender.start("under_attack", 8)
        until(3, bots) { !defender.praying("protect_from_melee") }
        defender.stop("under_attack")
        until(15, bots) { defender.praying("protect_from_melee") }
    }

    @Test
    fun `Bots use protection prayers in multi combat where only the attackers list is set`() {
        val bots = startGame(ROLES)
        val defender = bots[1]
        val attacker = bots[2]
        until(400, bots) { defender.tile !in Areas["castle_wars_saradomin_gate"] }
        manager.remove(attacker.bot)
        // Single combat is the only time Combat sets Character.attacker
        defender.attackers.add(attacker)
        attacker.target = defender
        defender.start("under_attack", 8)
        assertNull(defender.attacker)
        until(5, bots) { !defender.praying("protect_from_melee") }
    }

    @Test
    fun `Bots blow up or attack barricades when they stop moving beside one`() {
        val bots = startGame(ROLES)
        val bot = bots[0]
        val others = bots.drop(1)
        for (other in others) {
            manager.remove(other.bot)
        }
        until(400, bots) { bot.bot.destination() != null && bot.tile in Areas["castle_wars_saradomin_supplies"] }
        manager.remove(bot.bot)
        bot.bot.reset()
        val barricade = NPCs.add("castle_wars_barricade_zamorak", bot.tile.copy(x = bot.tile.x + 1))
        bot.steps.last = 0
        bot.inventory.add("explosive_potion")
        val action = BotClearBarricade()
        bot.bot.queue(BehaviourFrame(BotActivity("test", actions = listOf(BotGoTo("castle_wars_lobby"))), BehaviourState.Running))
        // Spawned npcs are only added to the world on the next tick
        tick()
        action.update(bot.bot, BotGameWorld(), bot.bot.frame())
        until(10, bots) { NPCs.indexed(barricade.index) == barricade }
        assertEquals(0, bot.inventory.count("explosive_potion"))
    }

    @Test
    fun `Multi target spells don't hit teammates`() {
        val bots = startGame(ROLES)
        val (attacker, teammate, enemy, otherEnemy) = bots
        for (bot in bots) {
            manager.remove(bot.bot)
        }
        val tile = Tile(2400, 3100)
        attacker.tele(tile)
        enemy.tele(tile.copy(x = tile.x + 2))
        teammate.tele(tile.copy(x = tile.x + 2, y = tile.y + 1))
        otherEnemy.tele(tile.copy(x = tile.x + 3))
        val targets = multiTargets(attacker, enemy, 9)
        assertFalse(targets.contains(teammate))
        assertTrue(targets.contains(otherEnemy))
    }

    @Test
    fun `Bots in elite gear use curses instead of protection prayers`() {
        val bots = startGame(ROLES)
        val defender = bots[1]
        val attacker = bots[2]
        until(400, bots) { defender.tile !in Areas["castle_wars_saradomin_gate"] }
        manager.remove(attacker.bot)
        defender.experience.set(Skill.Prayer, Level.experience(Skill.Prayer, 90))
        defender.levels.set(Skill.Prayer, 90)
        defender.equipment.set(EquipSlot.Chest.index, "torva_platebody")
        defender.attackers.add(attacker)
        defender.attacker = attacker
        defender.start("under_attack", 8)
        until(5, bots) { !defender.praying("deflect_melee") }
        assertFalse(defender.praying("protect_from_melee"))
    }

    @Test
    fun `Bots drink a prayer restore when their prayer runs low`() {
        val bots = startGame(ROLES)
        val defender = bots[1]
        until(400, bots) { defender.tile !in Areas["castle_wars_saradomin_gate"] }
        assertTrue(defender.inventory.items.any { it.id.startsWith("super_restore") })
        val max = defender.levels.getMax(Skill.Prayer)
        defender.levels.set(Skill.Prayer, 2)
        until(10, bots) { defender.levels.get(Skill.Prayer) <= 2 }
        assertTrue(defender.levels.get(Skill.Prayer) > max / 4)
    }

    @Test
    fun `Bots use the special attack of their weapon in a fight once they have the energy`() {
        val bots = startGame(ROLES)
        val defender = bots[1]
        val attacker = bots[2]
        until(400, bots) { defender.tile !in Areas["castle_wars_saradomin_gate"] }
        manager.remove(attacker.bot)
        manager.remove(defender.bot)
        defender.equipment.set(EquipSlot.Weapon.index, "dragon_dagger")
        defender.specialAttack = false
        defender.specialAttackEnergy = 100
        val action = BotSpecAttack(chance = 100)
        action.update(defender.bot, BotGameWorld(), BehaviourFrame(FakeBehaviour()))
        assertFalse(defender.specialAttack, "not fighting and not enough energy")
        defender.specialAttackEnergy = 1000
        action.update(defender.bot, BotGameWorld(), BehaviourFrame(FakeBehaviour()))
        assertFalse(defender.specialAttack, "not fighting")
        defender.target = attacker
        action.update(defender.bot, BotGameWorld(), BehaviourFrame(FakeBehaviour()))
        assertTrue(defender.specialAttack)
    }

    @Test
    fun `Bots follow their target up and down stairs`() {
        followRoute(
            Tile(2421, 3077),
            Tile(2419, 3077),
            listOf(
                Tile(2419, 3078) to "Climb-up",
                Tile(2428, 3081, 1) to "Climb-up",
                Tile(2430, 3081, 2) to "Climb-down",
                Tile(2419, 3080, 1) to "Climb-down",
            ),
        )
    }

    @Test
    fun `Bots follow their target up and down cellar ladders`() {
        followRoute(
            Tile(2429, 9484),
            Tile(2430, 9483),
            listOf(
                Tile(2430, 9482) to "Climb-up",
                Tile(2430, 3082) to "Climb-down",
            ),
        )
    }

    @Test
    fun `Bots follow their target onto the castle wall`() {
        followRoute(
            Tile(2419, 3075),
            Tile(2419, 3076),
            listOf(
                Tile(2417, 3077) to "Climb-up",
                Tile(2417, 3075) to "Climb-down",
            ),
        )
    }

    @Test
    fun `Bots follow a target over Saradomin's side wall rope`() = followRope("saradomin", Tile(2413, 3080), 2)

    @Test
    fun `Bots follow a target over Zamorak's side wall rope`() = followRope("zamorak", Tile(2386, 3127), 0)

    private fun followRope(team: String, outside: Tile, rotation: Int) {
        val bots = startGame(ROLES)
        val target = bots.first { CastleWars.playingTeam(it) == team }
        val defender = bots.first { CastleWars.playingTeam(it) != team }
        bots.forEach { manager.remove(it.bot) }
        target["auto_retaliate"] = false
        val wall = createObject("castle_wars_battlements_${team}_climbable", outside, ObjectShape.WALL_STRAIGHT, rotation)
        target.tele(outside)
        defender.tele(if (rotation == 2) outside.addX(-1) else outside.addX(1))
        tick(2)
        target.inventory.add("climbing_rope")
        target.itemOnObject(wall, target.inventory.indexOf("climbing_rope"))
        tick(5)
        val rope = GameObjects.findLayer(outside, ObjectLayer.WALL_DECORATION, "castle_wars_battlements_rope")
        val landing = ropeLanding(rope)
        val option = rope.def(target).options!!.indexOf("Climb") + 1
        assertTrue(option > 0)
        assertEquals(outside.level, landing.level)

        val interactions = mutableListOf<InteractObject>()
        val actual = BotGameWorld()
        val world = object : BotWorld by actual {
            override fun execute(player: Player, instruction: Instruction): Boolean {
                if (instruction is InteractObject) interactions.add(instruction)
                return actual.execute(player, instruction)
            }
        }
        val bot = defender.bot
        val action = BotFightPlayer(success = BotEnemiesNearby(radius = 10, max = 0), chase = BotInArea("castle_wars"))
        val frame = BehaviourFrame(BotActivity("rope_chase"))
        fun fight() {
            target.levels.restore(Skill.Constitution, 1000)
            defender.levels.restore(Skill.Constitution, 1000)
            action.update(bot, world, frame)
            tick()
        }
        repeat(3) { fight() }
        assertEquals(target, bot.chase?.target)
        target.objectOption(rope, "Climb")
        var crossed = false
        repeat(40) {
            fight()
            if (defender.tile == landing) crossed = true
        }
        assertEquals(landing, target.tile)
        assertTrue(crossed, "The defender must land on the other side of the same-plane wall")
        assertTrue(interactions.contains(InteractObject(rope.intId, rope.x, rope.y, option)), "The bot must use the actual rope interaction")
        assertEquals(target, bot.chase?.target)
    }

    @Test
    fun `Same-plane target movement does not choose an unrelated Climb object`() {
        val bots = startGame(ROLES)
        val defender = bots[1]
        val target = bots[2]
        bots.forEach { manager.remove(it.bot) }
        val outside = Tile(2413, 3080)
        defender.tele(outside.addX(-1))
        target.tele(outside)
        tick(2)
        val unrelated = createObject("giant_mole_lair_escape_rope", outside)
        assertTrue(unrelated.def(target).options!!.contains("Climb"))
        val bot = defender.bot
        val chase = BotChase(target)
        bot.chase = chase
        val interactions = mutableListOf<InteractObject>()
        val actual = BotGameWorld()
        val world = object : BotWorld by actual {
            override fun execute(player: Player, instruction: Instruction): Boolean {
                if (instruction is InteractObject) interactions.add(instruction)
                return actual.execute(player, instruction)
            }
        }
        target.tele(outside.addX(1))
        assertNull(chase.update(bot, world, 10))
        assertTrue(interactions.isEmpty(), "Only the exact Castle Wars battlement rope may be used")
        assertEquals(target, bot.chase?.target)
    }

    @Test
    fun `Bots stop chasing a target in their start room`() {
        val bots = startGame(ROLES)
        val (_, defender, target) = bots
        manager.remove(defender.bot)
        manager.remove(target.bot)
        target["auto_retaliate"] = false
        defender.tele(Tile(2421, 3077))
        target.tele(Tile(2419, 3077))
        tick(2)
        val action = BotFightPlayer(success = BotEnemiesNearby(radius = 10, max = 0), chase = BotInArea("castle_wars"))
        val bot = defender.bot
        val world = BotGameWorld()
        val frame = BehaviourFrame(BotActivity("chase"))
        repeat(3) {
            action.update(bot, world, frame)
            tick()
        }
        assertEquals(target, bot.chase?.target)
        target.tele(Tile(2427, 3076, 1))
        repeat(3) {
            action.update(bot, world, frame)
            tick()
        }
        assertNull(bot.chase)
    }

    private fun followRoute(defenderTile: Tile, targetTile: Tile, route: List<Pair<Tile, String>>) {
        val bots = startGame(ROLES)
        val (_, defender, target) = bots
        manager.remove(defender.bot)
        manager.remove(target.bot)
        target["auto_retaliate"] = false
        defender.tele(defenderTile)
        target.tele(targetTile)
        tick(2)

        val action = BotFightPlayer(
            success = BotEnemiesNearby(radius = 10, max = 0),
            chase = BotInArea(listOf("castle_wars", "castle_wars_basement")),
        )
        val bot = defender.bot
        val world = BotGameWorld()
        val frame = BehaviourFrame(BotActivity("chase"))
        val states = mutableListOf<BehaviourState>()
        fun fight(ticks: Int) = repeat(ticks) {
            target.levels.restore(Skill.Constitution, 1000)
            defender.levels.restore(Skill.Constitution, 1000)
            action.update(bot, world, frame)?.let { states.add(it) }
            tick()
        }
        fight(3)
        assertEquals(target, bot.chase?.target)

        for ((tile, option) in route) {
            val before = target.tile
            val stairs = GameObjects.at(tile).first { it.def(target).options?.contains(option) == true }
            target.objectOption(stairs, option)
            var remaining = 30
            while (target.tile == before) {
                check(remaining-- > 0) { "Target didn't climb $stairs ${describe(listOf(target))}" }
                fight(1)
            }
            fight(40)
            assertEquals(target.tile.level, defender.tile.level, "Didn't follow $option $stairs ${defender.tile} ${bot.chase}")
            assertTrue(defender.tile.distanceTo(target.tile) < 20, "Didn't follow $option $stairs ${defender.tile} ${target.tile} ${bot.chase}")
            assertEquals(target, bot.chase?.target)
        }
        assertTrue(states.none { it == BehaviourState.Success })
    }

    @Test
    fun `Idle Saradomin defender engages a hostile participant at the gate immediately`() = idlePostIntercept("saradomin", "defender")

    @Test
    fun `Idle Zamorak defender engages a hostile participant at the gate immediately`() = idlePostIntercept("zamorak", "defender")

    @Test
    fun `Idle Saradomin guard engages a hostile participant at the post immediately`() = idlePostIntercept("saradomin", "guard")

    @Test
    fun `Idle Zamorak guard engages a hostile participant at the post immediately`() = idlePostIntercept("zamorak", "guard")

    private fun idlePostIntercept(team: String, role: String) {
        val enemyTeam = if (team == "saradomin") "zamorak" else "saradomin"
        val roleId = "castle_wars_${team}_$role"
        val bots = startGame(listOf(roleId, "castle_wars_${team}_guard", "castle_wars_${enemyTeam}_guard", "castle_wars_${enemyTeam}_guard"))
        val (defender, ally, enemy) = bots
        for (bot in bots) {
            manager.remove(bot.bot)
            bot["auto_retaliate"] = false
        }
        // Make the two adjacent participants ordinary players; their game memberships are unchanged.
        ally.clear("bot")
        enemy.clear("bot")
        val blue = team == "saradomin"
        val post = if (role == "defender") "gate" else "first_floor"
        val position = when {
            role == "defender" && blue -> Tile(2426, 3093)
            role == "defender" -> Tile(2372, 3115)
            blue -> Tile(2421, 3077, 1)
            else -> Tile(2378, 3129, 1)
        }
        defender.tele(position)
        tick(2)
        val area = Areas["castle_wars_${team}_$post"]
        assertTrue(defender.tile in area)
        val world = BotGameWorld()
        val adjacent = listOf(position.add(1, 0), position.add(-1, 0), position.add(0, 1), position.add(0, -1)).first {
            it in area && world.canTravel(position, it.x - position.x, it.y - position.y)
        }
        ally.tele(adjacent)
        manager.add(defender.bot)
        manager.assign(defender.bot, roleId)
        tick(2)
        assertNull(defender.target, "An idle guard must not attack its own team")
        enemy.tele(adjacent)
        until(5, listOf(defender)) { defender.target != enemy }
        assertEquals(enemy, defender.target)
    }

    @Test
    fun `Idle hunter patrols the open gate then attacks an adjacent enemy`() {
        val (bots, hunter, enemy) = patrolFixture("saradomin")
        val area = Areas["castle_wars_saradomin_door_front"]
        hunter.tele(Tile(2425, 3097))
        tick(2)
        manager.add(hunter.bot)
        manager.assign(hunter.bot, "castle_wars_zamorak_hunter")
        until(100, bots) { hunter.bot.frames.firstOrNull()?.action() !is BotCastleWarsPatrol }
        val start = hunter.tile
        until(25, bots) { hunter.tile == start }
        assertTrue(hunter.tile in area)
        val adjacent = listOf(hunter.tile.add(1, 0), hunter.tile.add(-1, 0), hunter.tile.add(0, 1), hunter.tile.add(0, -1)).first {
            BotGameWorld().canTravel(hunter.tile, it.x - hunter.tile.x, it.y - hunter.tile.y)
        }
        enemy.tele(adjacent)
        // A real hostile participant entering the patrol area ends the patrol and starts combat.
        until(15, bots) { hunter.target != enemy }
        assertEquals(enemy, hunter.target)
    }

    @Test
    fun `Zamorak hunter can invade over a placed Saradomin rope after patrol`() = patrolRope("saradomin", true, collect = true)

    @Test
    fun `Saradomin hunter can invade over a placed Zamorak rope after patrol`() = patrolRope("zamorak", true, collect = true)

    @Test
    fun `Hunter without a rope finishes a bounded patrol and can resume it`() = patrolRope("saradomin", false)

    @Test
    fun `Zamorak hunter collects a rope and ties it to Saradomin battlements before climbing`() = patrolRope("saradomin", false, collect = true)

    @Test
    fun `Saradomin hunter collects a rope and ties it to Zamorak battlements before climbing`() = patrolRope("zamorak", false, collect = true)

    @Test
    fun `Hunter carrying a flag does not divert to tie a rope`() = patrolRope("saradomin", false, collect = true, carryFlag = true)

    @Test
    fun `Saradomin offensive archer takes and climbs its own rope`() = patrolRope("zamorak", false, collect = true, role = "offensive_archer")

    @Test
    fun `Zamorak ice mage takes and climbs its own rope`() = patrolRope("saradomin", false, collect = true, role = "ice_mage")

    private fun patrolRope(enemyTeam: String, placed: Boolean, collect: Boolean = false, carryFlag: Boolean = false, role: String = "hunter") {
        val (bots, hunter, enemy) = patrolFixture(enemyTeam, role)
        val blue = enemyTeam == "saradomin"
        val outside = if (blue) Tile(2413, 3080) else Tile(2386, 3127)
        val rotation = if (blue) 2 else 0
        val wall = if (placed || collect) createObject("castle_wars_battlements_${enemyTeam}_climbable", outside, ObjectShape.WALL_STRAIGHT, rotation) else null
        if (placed) {
            enemy.tele(outside)
            tick(2)
            enemy.inventory.add("climbing_rope")
            enemy.itemOnObject(wall!!, enemy.inventory.indexOf("climbing_rope"))
            tick(5)
            assertTrue(GameObjects.findLayerOrNull(outside, ObjectLayer.WALL_DECORATION, "castle_wars_battlements_rope") != null)
            enemy.tele(if (blue) Tile(2428, 3077, 1) else Tile(2372, 3130, 1))
            tick(2)
        }
        if (collect) {
            val role = hunter.bot.pinned!!
            manager.add(hunter.bot)
            manager.assign(hunter.bot, role)
            until(180, bots) { hunter.inventory.count("climbing_rope") != 1 }
            val team = hunter["castle_wars_team", ""]
            until(100, bots) { hunter.tile in Areas["castle_wars_${team}_supplies"] }
            assertEquals(1, hunter.inventory.count("climbing_rope"))
            assertTrue(hunter.inventory.spaces >= 2)
            manager.remove(hunter.bot)
        }
        val position = if (blue) Tile(2420, 3092) else Tile(2379, 3116)
        hunter.tele(position)
        tick(2)
        // Alternate between two nearby approach tiles, keeping the actual rope in interaction range.
        setRandom(object : FakeRandom() {
            private var side = 0
            override fun nextInt(from: Int, until: Int) = when {
                from == 2418 && until == 2431 -> 2420 + (++side % 2)
                from == 3091 && until == 3101 -> 3092
                from == 2369 && until == 2381 -> 2378 + (++side % 2)
                from == 3109 && until == 3118 -> 3116
                else -> super.nextInt(from, until)
            }
        })
        val activity = manager.activity("castle_wars_${hunter["castle_wars_team", ""]}_$role")!!
        val index = activity.actions.indexOfFirst { it is BotCastleWarsPatrol }
        val frame = BehaviourFrame(activity, index = index)
        val tied = mutableListOf<Tile>()
        val climbed = mutableListOf<Tile>()
        val nativeWorld = BotGameWorld()
        val world = object : BotWorld by nativeWorld {
            override fun execute(player: Player, instruction: Instruction): Boolean {
                val accepted = nativeWorld.execute(player, instruction)
                if (accepted && instruction is InteractInterfaceObject) {
                    val tile = Tile(instruction.x, instruction.y, player.tile.level)
                    assertEquals(instruction.objectId, GameObjects.findLayer(tile, ObjectLayer.WALL, "castle_wars_battlements_${enemyTeam}_climbable").intId)
                    tied.add(tile)
                }
                if (accepted && instruction is InteractObject) {
                    val tile = Tile(instruction.x, instruction.y, player.tile.level)
                    assertEquals(instruction.objectId, GameObjects.findLayer(tile, ObjectLayer.WALL_DECORATION, "castle_wars_battlements_rope").intId)
                    climbed.add(tile)
                }
                return accepted
            }
        }
        if (carryFlag) {
            assertTrue(CastleWarsFlag.takeFlag(hunter, enemyTeam))
            frame.start(hunter.bot, world)
            assertEquals(BehaviourState.Success, frame.state)
            assertEquals(1, hunter.inventory.count("climbing_rope"))
            assertNull(GameObjects.findLayerOrNull(outside, ObjectLayer.WALL_DECORATION, "castle_wars_battlements_rope"))
            return
        }
        frame.start(hunter.bot, world)
        assertEquals(BehaviourState.Running, frame.state)
        repeat(49) {
            frame.update(hunter.bot, world)
            tick()
            assertEquals(BehaviourState.Running, frame.state)
        }
        if (placed || collect) {
            assertTrue(climbed.isEmpty(), "No rope invasion before 50 uninterrupted patrol ticks")
            assertTrue(tied.isEmpty(), "No rope tying before 50 uninterrupted patrol ticks")
            var crossed = false
            repeat(22) {
                if (frame.state == BehaviourState.Running) frame.update(hunter.bot, world)
                tick()
                val landing = climbed.lastOrNull()?.let {
                    ropeLanding(GameObjects.findLayer(it, ObjectLayer.WALL_DECORATION, "castle_wars_battlements_rope"))
                }
                crossed = crossed || hunter.tile == landing
            }
            assertTrue(crossed, describe(bots))
            val ropeTile = climbed.single()
            if (placed) {
                assertEquals(outside, ropeTile)
                assertTrue(tied.isEmpty(), "Use the existing rope even if a closer untied wall is available")
            } else {
                assertEquals(ropeTile, tied.single(), "Climb the exact enemy wall to which the hunter tied its rope")
            }
            assertTrue(GameObjects.findLayerOrNull(ropeTile, ObjectLayer.WALL, "castle_wars_battlements_${enemyTeam}_climbable") != null)
            assertEquals(if (placed) 1 else 0, hunter.inventory.count("climbing_rope"), "An existing rope must be reused without consuming a second one")
        } else {
            repeat(22) {
                if (frame.state == BehaviourState.Running) frame.update(hunter.bot, world)
                tick()
            }
            assertEquals(BehaviourState.Success, frame.state)
            frame.timeout = 0
            frame.start(hunter.bot, world)
            assertEquals(BehaviourState.Running, frame.state, "No rope should not disable future patrols")
        }
    }

    private fun patrolFixture(enemyTeam: String, role: String = "hunter"): Triple<List<Player>, Player, Player> {
        val team = if (enemyTeam == "saradomin") "zamorak" else "saradomin"
        val bots = startGame(listOf("castle_wars_${team}_$role", "castle_wars_${team}_guard", "castle_wars_${enemyTeam}_guard", "castle_wars_${enemyTeam}_guard"))
        for (bot in bots) {
            manager.remove(bot.bot)
            bot["auto_retaliate"] = false
        }
        val hunter = bots.first()
        val enemy = bots[2]
        val blue = enemyTeam == "saradomin"
        val inside = if (blue) Tile(2426, 3085) else Tile(2373, 3121)
        val closed = if (blue) Tile(2426, 3088) else Tile(2372, 3119)
        val opened = if (blue) Tile(2426, 3089) else Tile(2372, 3118)
        val half = if (blue) "l" else "r"
        enemy.tele(inside)
        enemy.objectOption(GameObjects.find(closed, "castle_wars_${enemyTeam}_main_door_${half}_closed"), "Open")
        until(20, bots) { GameObjects.findOrNull(opened, "castle_wars_${enemyTeam}_main_door_${half}_opened") == null }
        enemy.tele(if (blue) Tile(2428, 3077, 1) else Tile(2372, 3130, 1))
        tick(2)
        return Triple(bots, hunter, enemy)
    }

    @Test
    fun `Hunters attack the enemy carrying their flag before a nearer enemy`() {
        val bots = startGame(listOf("castle_wars_saradomin_hunter", "castle_wars_saradomin_defender", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender"))
        val (hunter, defender, carrier, decoy) = bots
        for (other in listOf(defender, carrier, decoy)) {
            manager.remove(other.bot)
            other["auto_retaliate"] = false
        }
        until(600, bots) { hunter.tile !in Areas["castle_wars_zamorak_gate"] }
        settle(hunter, bots)
        assertTrue(CastleWarsFlag.takeFlag(carrier, "saradomin"))
        decoy.tele(hunter.tile.add(1, 0))
        carrier.tele(hunter.tile.add(if (hunter.tile.x - 4 >= 2369) -4 else 4, 0))
        assertTrue(hunter.tile.distanceTo(decoy.tile) < hunter.tile.distanceTo(carrier.tile))
        until(20, bots) { hunter.target != carrier }
        assertEquals(carrier, hunter.target)
    }

    @Test
    fun `Hunters switch to the carrier of their flag mid fight`() {
        val bots = startGame(listOf("castle_wars_saradomin_hunter", "castle_wars_saradomin_defender", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender"))
        val (hunter, defender, carrier, decoy) = bots
        for (other in listOf(defender, carrier, decoy)) {
            manager.remove(other.bot)
            other["auto_retaliate"] = false
        }
        until(600, bots) { hunter.tile !in Areas["castle_wars_zamorak_gate"] }
        settle(hunter, bots)
        decoy.tele(hunter.tile.add(1, 0))
        until(20, bots) { hunter.target != decoy }
        assertTrue(CastleWarsFlag.takeFlag(carrier, "saradomin"))
        carrier.tele(hunter.tile.add(if (hunter.tile.x - 4 >= 2369) -4 else 4, 0))
        until(20, bots) { hunter.target != carrier }
        assertEquals(carrier, hunter.target)
    }

    @Test
    fun `Escorts guard their flag room while their team holds the enemy flag`() {
        val bots = startGame(listOf("castle_wars_saradomin_escort", "castle_wars_saradomin_defender", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender"))
        val (escort, carrier) = bots
        manager.remove(carrier.bot)
        until(600, bots) { escort.tile !in Areas["castle_wars_saradomin_gate"] }
        assertTrue(CastleWarsFlag.takeFlag(carrier, "zamorak"))
        until(800, bots) { escort.tile !in Areas["castle_wars_saradomin_flag_room"] }
        CastleWarsFlag.captureFlag(carrier, "saradomin", "zamorak")
        until(800, bots) { escort.tile !in Areas["castle_wars_saradomin_gate"] }
    }

    @Test
    fun `Bots summon the familiar they carry once in the arena`() {
        val bots = startGame(ROLES)
        val bot = bots.first()
        bot.experience.set(Skill.Summoning, Level.experience(Skill.Summoning, 99))
        bot.levels.set(Skill.Summoning, 99)
        bot.inventory.add("iron_titan_pouch")

        until(30, bots) { bot.follower == null }

        assertFalse(bot.inventory.contains("iron_titan_pouch"))
    }

    @Test
    fun `Archers shoot from their battlements`() {
        val bots = startGame(listOf("castle_wars_saradomin_archer", "castle_wars_saradomin_defender", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender"))
        val (archer, defender, enemy, other) = bots
        for (frozen in listOf(defender, enemy, other)) {
            manager.remove(frozen.bot)
            frozen["auto_retaliate"] = false
        }
        until(800, bots) { archer.tile !in Areas["castle_wars_saradomin_battlement_front"] }
        assertTrue(archer.equipped(EquipSlot.Weapon).id.endsWith("shortbow"), archer.equipped(EquipSlot.Weapon).id)
        assertTrue(archer.equipped(EquipSlot.Ammo).amount > 100)
        assertEquals("saradomin_cloak_castle_wars", archer.equipped(EquipSlot.Cape).id)

        enemy.tele(archer.tile.add(0, 5))
        until(30, bots) { archer.target != enemy }
        assertEquals(enemy, archer.target)
        assertTrue(archer.tile in Areas["castle_wars_saradomin_battlement_front"])
    }

    @Test
    fun `Archers pick up the ammo they shot when nobody is near`() {
        val bots = startGame(listOf("castle_wars_saradomin_archer", "castle_wars_saradomin_defender", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender"))
        val (archer, defender, enemy, other) = bots
        for (frozen in listOf(defender, enemy, other)) {
            manager.remove(frozen.bot)
            frozen.tele(Areas["castle_wars_zamorak_start_room_teleport"].random())
        }
        until(800, bots) { archer.tile !in Areas["castle_wars_saradomin_battlement_front"] }
        val ammo = archer.equipped(EquipSlot.Ammo).id
        val before = archer.equipped(EquipSlot.Ammo).amount
        FloorItems.add(archer.tile, ammo, 5, owner = archer.name)
        FloorItems.run()

        until(40, bots) { archer.equipped(EquipSlot.Ammo).amount < before + 5 }

        assertEquals(before + 5, archer.equipped(EquipSlot.Ammo).amount)
        assertTrue(FloorItems.at(archer.tile).none { it.id == ammo })
    }

    @Test
    fun `Archers shoot the carrier of their flag before a nearer enemy`() {
        val bots = startGame(listOf("castle_wars_zamorak_archer", "castle_wars_zamorak_defender", "castle_wars_saradomin_attacker", "castle_wars_saradomin_defender"))
        val (archer, defender, carrier, decoy) = bots
        for (frozen in listOf(defender, carrier, decoy)) {
            manager.remove(frozen.bot)
            frozen["auto_retaliate"] = false
        }
        until(800, bots) { archer.tile !in Areas["castle_wars_zamorak_battlement_front"] }
        assertTrue(CastleWarsFlag.takeFlag(carrier, "zamorak"))
        decoy.tele(archer.tile.add(1, 0))
        carrier.tele(archer.tile.add(0, -4))
        until(30, bots) { archer.target != carrier }
        assertEquals(carrier, archer.target)
    }

    @Test
    fun `Catapult operators fire a rock then guard their gate once they run out`() {
        val bots = startGame(listOf("castle_wars_saradomin_catapult", "castle_wars_saradomin_defender", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender"))
        val operator = bots.first()
        for (other in bots.drop(1)) {
            manager.remove(other.bot)
        }
        until(1500, bots) { operator["castle_wars_catapult_landing", 0] == 0 }
        assertEquals(4, operator.inventory.count("rock_castle_wars"))
        assertEquals(5, operator["catapult_x", 0])
        assertEquals(6, operator["catapult_y", 0])
        until(30, bots) { operator.hasOpen("castle_wars_catapult_controls") }

        operator.inventory.removeToLimit("rock_castle_wars", 28)
        until(600, bots) { operator.tile !in Areas["castle_wars_saradomin_gate"] }
    }

    @Test
    fun `Catapult operators wait between shots`() {
        val bots = startGame(listOf("castle_wars_zamorak_catapult", "castle_wars_zamorak_defender", "castle_wars_saradomin_attacker", "castle_wars_saradomin_defender"))
        val operator = bots.first()
        for (other in bots.drop(1)) {
            manager.remove(other.bot)
        }
        until(1500, bots) { operator["castle_wars_catapult_landing", 0] == 0 }
        assertEquals(4, operator.inventory.count("rock_castle_wars"))
        assertEquals(4, operator["catapult_x", 0])
        assertEquals(3, operator["catapult_y", 0])
        val fired = GameLoop.tick
        until(60, bots) { operator.inventory.count("rock_castle_wars") == 4 }
        assertTrue(GameLoop.tick - fired >= 20, "Fired again after ${GameLoop.tick - fired} ticks")
        assertEquals(3, operator.inventory.count("rock_castle_wars"))
    }

    @Test
    fun `Saradomin guards hold the first floor of their castle without barricades`() = guardsHoldFirstFloor("saradomin", "zamorak")

    @Test
    fun `Zamorak guards hold the first floor of their castle without barricades`() = guardsHoldFirstFloor("zamorak", "saradomin")

    private fun guardsHoldFirstFloor(team: String, enemy: String) {
        val bots = startGame(listOf("castle_wars_${team}_guard", "castle_wars_${team}_defender", "castle_wars_${enemy}_attacker", "castle_wars_${enemy}_defender"))
        val guard = bots.first()
        for (other in bots.drop(1)) {
            manager.remove(other.bot)
            other["auto_retaliate"] = false
        }
        until(800, bots) { guard.tile !in Areas["castle_wars_${team}_first_floor"] }
        assertEquals(1, guard.tile.level, team)
        assertFalse(guard.inventory.contains("barricade_castle_wars"), team)
        assertEquals("${team}_cloak_castle_wars", guard.equipped(EquipSlot.Cape).id)
        tick(30)
        assertTrue(guard.tile in Areas["castle_wars_${team}_first_floor"], "Guard left the first floor at ${guard.tile}")
    }

    @Test
    fun `Guards attack the carrier of their flag before a nearer enemy`() {
        val bots = startGame(listOf("castle_wars_saradomin_guard", "castle_wars_saradomin_defender", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender"))
        val (guard, defender, carrier, decoy) = bots
        for (other in listOf(defender, carrier, decoy)) {
            manager.remove(other.bot)
            other["auto_retaliate"] = false
        }
        until(800, bots) { guard.tile !in Areas["castle_wars_saradomin_first_floor"] }
        guard.tele(Tile(2421, 3078, 1))
        tick()
        assertTrue(CastleWarsFlag.takeFlag(carrier, "saradomin"))
        decoy.tele(Tile(2421, 3079, 1))
        carrier.tele(Tile(2421, 3075, 1))
        until(30, bots) { guard.target != carrier }
        assertEquals(carrier, guard.target)
    }

    @Test
    fun `Guards follow the carrier of their flag down the stairs`() {
        val bots = startGame(listOf("castle_wars_saradomin_guard", "castle_wars_saradomin_defender", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender"))
        val (guard, defender, carrier, decoy) = bots
        for (other in listOf(defender, carrier, decoy)) {
            manager.remove(other.bot)
            other["auto_retaliate"] = false
        }
        decoy.tele(Tile(2372, 3130, 1))
        until(800, bots) { guard.tile !in Areas["castle_wars_saradomin_first_floor"] }
        assertTrue(CastleWarsFlag.takeFlag(carrier, "saradomin"))
        carrier.tele(Tile(2420, 3079, 1))
        until(30, bots) { guard.target != carrier }

        val stairs = GameObjects.at(Tile(2419, 3080, 1)).first { it.def(carrier).options?.contains("Climb-down") == true }
        carrier.objectOption(stairs, "Climb-down")
        until(30, bots) { carrier.tile.level != 0 }
        until(120, bots) { guard.tile.level != 0 }
        assertEquals(0, guard.tile.level)
    }

    @Test
    fun `Saradomin defenders leave spawn before chasing the flag carrier`() = escapeSpawnForFlag("saradomin", "zamorak", Tile(2421, 3076, 1))

    @Test
    fun `Zamorak defenders leave spawn before chasing the flag carrier`() = escapeSpawnForFlag("zamorak", "saradomin", Tile(2373, 3125, 1))

    private fun escapeSpawnForFlag(team: String, enemy: String, outside: Tile) {
        val bots = startGame(listOf("castle_wars_${team}_defender", "castle_wars_${team}_guard", "castle_wars_${enemy}_attacker", "castle_wars_${enemy}_defender"))
        val (defender, guard, carrier, decoy) = bots
        for (other in listOf(carrier, decoy)) {
            manager.remove(other.bot)
            other["auto_retaliate"] = false
        }
        val start = Areas["castle_wars_${team}_start_room"]
        assertTrue(defender.tile in start)
        assertTrue(guard.tile in start)
        decoy.tele(Areas["castle_wars_${enemy}_start_room"].random())
        assertTrue(CastleWarsFlag.takeFlag(carrier, team))
        carrier.tele(outside)
        until(160, bots) { defender.tile in start || guard.tile in start }
        until(60, bots) { defender.target != carrier && guard.target != carrier }
    }

    @Test
    fun `Defenders stop walking to set up barricades to attack the carrier of their flag`() {
        val bots = startGame(listOf("castle_wars_saradomin_defender", "castle_wars_saradomin_attacker", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender"))
        val (defender, other, carrier, decoy) = bots
        for (frozen in listOf(other, carrier, decoy)) {
            manager.remove(frozen.bot)
            frozen["auto_retaliate"] = false
        }
        decoy.tele(Tile(2372, 3130, 1))
        until(800, bots) { defender.tile !in Areas["castle_wars_saradomin_gate"] }
        // Leaves the gate for the barricade line
        until(200, bots) { defender.tile in Areas["castle_wars_saradomin_gate"] }
        assertTrue(defender.inventory.contains("barricade_castle_wars"))
        assertTrue(CastleWarsFlag.takeFlag(carrier, "saradomin"))
        carrier.tele(defender.tile.add(0, 3))
        until(30, bots) { defender.target != carrier }
        assertEquals(carrier, defender.target)
    }

    @Test
    fun `Saradomin archers stand on the side wall (archer_side)`() = reachesPost("saradomin", "zamorak", "archer_side", "battlement_side")

    @Test
    fun `Saradomin archers stand in the tower (archer_tower)`() = reachesPost("saradomin", "zamorak", "archer_tower", "tower")

    @Test
    fun `Saradomin wall mages stand on the side wall (wall_mage_side)`() = reachesPost("saradomin", "zamorak", "wall_mage_side", "battlement_side")

    @Test
    fun `Saradomin wall mages stand in the tower (wall_mage_tower)`() = reachesPost("saradomin", "zamorak", "wall_mage_tower", "tower")

    @Test
    fun `Saradomin guards stand beside the castle (guard_side)`() = reachesPost("saradomin", "zamorak", "guard_side", "side")

    @Test
    fun `Zamorak archers stand on the side wall (archer_side)`() = reachesPost("zamorak", "saradomin", "archer_side", "battlement_side")

    @Test
    fun `Zamorak archers stand in the tower (archer_tower)`() = reachesPost("zamorak", "saradomin", "archer_tower", "tower")

    @Test
    fun `Zamorak wall mages stand on the side wall (wall_mage_side)`() = reachesPost("zamorak", "saradomin", "wall_mage_side", "battlement_side")

    @Test
    fun `Zamorak wall mages stand in the tower (wall_mage_tower)`() = reachesPost("zamorak", "saradomin", "wall_mage_tower", "tower")

    @Test
    fun `Zamorak guards stand beside the castle (guard_side)`() = reachesPost("zamorak", "saradomin", "guard_side", "side")

    private fun reachesPost(team: String, enemyTeam: String, role: String, area: String) {
        val bots = startGame(listOf("castle_wars_${team}_$role", "castle_wars_${team}_defender", "castle_wars_${enemyTeam}_attacker", "castle_wars_${enemyTeam}_defender"))
        val bot = bots.first()
        for (frozen in bots.drop(1)) {
            manager.remove(frozen.bot)
            frozen["auto_retaliate"] = false
        }
        until(1500, bots) { bot.tile !in Areas["castle_wars_${team}_$area"] }
        assertTrue(bot.tile in Areas["castle_wars_${team}_$area"], "$role at ${bot.tile}")
    }

    @Test
    fun `Saradomin wall mages cast spells at nearby enemies from their battlement`() = wallMageCasts("saradomin", "zamorak")

    @Test
    fun `Zamorak wall mages cast spells at nearby enemies from their battlement`() = wallMageCasts("zamorak", "saradomin")

    private fun wallMageCasts(team: String, enemyTeam: String) {
        val bots = startGame(listOf("castle_wars_${team}_wall_mage", "castle_wars_${team}_defender", "castle_wars_${enemyTeam}_attacker", "castle_wars_${enemyTeam}_defender"))
        val (mage, defender, enemy, other) = bots
        for (frozen in listOf(defender, enemy, other)) {
            manager.remove(frozen.bot)
            frozen["auto_retaliate"] = false
        }
        until(800, bots) { mage.tile !in Areas["castle_wars_${team}_battlement_front"] }
        assertTrue(mage.equipped(EquipSlot.Weapon).id.contains("staff"), mage.equipped(EquipSlot.Weapon).id)
        enemy.levels.restore(Skill.Constitution, 1000)
        val before = enemy.levels.get(Skill.Constitution)
        // Low magic levels rarely land a spell on well armoured enemies
        setRandom(object : FakeRandom() {
            override fun nextInt(from: Int, until: Int) = until - 1
        })
        enemy.tele(mage.tile.add(0, if (team == "saradomin") 5 else -5))
        until(80, bots) { enemy.levels.get(Skill.Constitution) >= before }
        assertTrue(enemy.levels.get(Skill.Constitution) < before, team)
        assertTrue(mage.tile in Areas["castle_wars_${team}_battlement_front"], "Wall mage left its battlement at ${mage.tile}")
    }

    @Test
    fun `Mages cast spells at nearby enemies`() {
        val bots = startGame(listOf("castle_wars_saradomin_mage", "castle_wars_saradomin_defender", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender"))
        val (mage, defender, enemy, other) = bots
        val start = mage.inventory.count("air_rune")
        for (frozen in listOf(defender, enemy, other)) {
            manager.remove(frozen.bot)
            frozen["auto_retaliate"] = false
        }
        until(600, bots) { mage.tile !in Areas["castle_wars_saradomin_gate"] }
        settle(mage, bots)
        assertEquals(start, mage.inventory.count("air_rune"))
        enemy.levels.restore(Skill.Constitution, 1000)
        val before = enemy.levels.get(Skill.Constitution)
        // Low magic levels rarely land a spell on well armoured enemies
        setRandom(object : FakeRandom() {
            override fun nextInt(from: Int, until: Int) = until - 1
        })
        enemy.tele(mage.tile.add(-4, 0))
        until(80, bots) { enemy.levels.get(Skill.Constitution) >= before }
        assertTrue(enemy.levels.get(Skill.Constitution) < before)
        assertTrue(mage["autocast_spell", ""].isNotEmpty())
    }

    @Test
    fun `Mages freeze the enemy carrying their flag before a nearer enemy`() {
        val bots = startGame(listOf("castle_wars_saradomin_mage", "castle_wars_saradomin_defender", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender"))
        val (mage, defender, carrier, decoy) = bots
        for (other in listOf(defender, carrier, decoy)) {
            manager.remove(other.bot)
            other["auto_retaliate"] = false
        }
        until(600, bots) { mage.tile !in Areas["castle_wars_saradomin_gate"] }
        settle(mage, bots)
        assertTrue(mage.equipped(EquipSlot.Weapon).id.contains("staff"), mage.equipped(EquipSlot.Weapon).id)
        assertEquals("saradomin_cloak_castle_wars", mage.equipped(EquipSlot.Cape).id)
        // Low tier mages can't cast bind, and spell effects need damage to land
        if (mage.levels.getMax(Skill.Magic) < 50) {
            mage.experience.set(Skill.Magic, Level.experience(Skill.Magic, 50))
            mage.levels.set(Skill.Magic, 50)
        }
        setRandom(object : FakeRandom() {
            override fun nextInt(from: Int, until: Int) = until - 1
        })

        assertTrue(CastleWarsFlag.takeFlag(carrier, "saradomin"))
        decoy.tele(mage.tile.add(1, 0))
        carrier.tele(mage.tile.add(-4, 0))
        until(60, bots) { !carrier.frozen }
        assertFalse(decoy.frozen)
        assertTrue(mage.tile in Areas["castle_wars_saradomin_gate"], "Mage left its gate at ${mage.tile}")
    }

    @Test
    fun `Mages stay at their gate when their flag is taken and the door is down`() {
        val bots = startGame(listOf("castle_wars_saradomin_mage", "castle_wars_saradomin_defender", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender"))
        val (mage, defender, carrier, decoy) = bots
        for (other in listOf(defender, carrier, decoy)) {
            manager.remove(other.bot)
            other.tele(Tile(2372, 3130, 1))
        }
        until(600, bots) { mage.tile !in Areas["castle_wars_saradomin_gate"] }
        settle(mage, bots)
        assertTrue(CastleWarsFlag.takeFlag(carrier, "saradomin"))
        carrier.tele(Tile(2371, 3132, 3))
        // The door is still up
        CastleWars.updateStatus("castle_wars_zamorak_door_health_percent", 100)
        tick(30)
        assertTrue(mage.tile in Areas["castle_wars_saradomin_gate"], "Mage left its gate at ${mage.tile}")

        CastleWars.updateStatus("castle_wars_zamorak_door_health_percent", 0)
        tick(100)
        assertTrue(mage.tile !in Areas["castle_wars_zamorak_flag_room"], "Mage went to the enemy flag room")
    }

    @Test
    fun `Hunters turn on smite against a target using a protection prayer who isn't fighting back`() {
        val (hunter, target) = hunterAndTarget()
        target.addVarbit("activated_prayers", "protect_from_melee")
        target.tele(hunter.tile.add(1, 0))
        until(30, listOf(hunter, target)) { hunter.target != target }

        until(10, listOf(hunter, target)) { !hunter.praying("smite") }
        assertTrue(hunter.praying("smite"))
        assertFalse(hunter.praying("protect_from_melee"))

        target.removeVarbit("activated_prayers", "protect_from_melee")
        until(10, listOf(hunter, target)) { hunter.praying("smite") }
        assertFalse(hunter.praying("smite"))
    }

    @Test
    fun `Hunters don't smite a target who isn't using a protection prayer`() {
        val (hunter, target) = hunterAndTarget()
        target.tele(hunter.tile.add(1, 0))
        until(30, listOf(hunter, target)) { hunter.target != target }
        tick(10)
        assertFalse(hunter.praying("smite"))
    }

    @Test
    fun `Hunters don't smite a similar level target which is fighting back`() {
        val (hunter, target) = hunterAndTarget()
        target["auto_retaliate"] = true
        target.combatLevel = hunter.combatLevel
        target.addVarbit("activated_prayers", "protect_from_melee")
        target.tele(hunter.tile.add(1, 0))
        until(30, listOf(hunter, target)) { hunter.target != target }
        until(30, listOf(hunter, target)) { target.target != hunter }
        tick(10)
        assertFalse(hunter.praying("smite"))
    }

    @Test
    fun `Hunters smite a much lower level target even if it is fighting back`() {
        val (hunter, target) = hunterAndTarget()
        target["auto_retaliate"] = true
        target.combatLevel = hunter.combatLevel - 15
        target.addVarbit("activated_prayers", "protect_from_melee")
        target.tele(hunter.tile.add(1, 0))
        until(30, listOf(hunter, target)) { hunter.target != target }
        until(30, listOf(hunter, target)) { target.target != hunter }
        until(10, listOf(hunter, target)) { !hunter.praying("smite") }
        assertTrue(hunter.praying("smite"))
    }

    @Test
    fun `Hunters can't smite below 52 prayer`() {
        val (hunter, target) = hunterAndTarget()
        hunter.experience.set(Skill.Prayer, Level.experience(Skill.Prayer, 45))
        hunter.levels.set(Skill.Prayer, 45)
        target.addVarbit("activated_prayers", "protect_from_melee")
        target.tele(hunter.tile.add(1, 0))
        until(30, listOf(hunter, target)) { hunter.target != target }
        tick(10)
        assertFalse(hunter.praying("smite"))
    }

    @Test
    fun `A hunter goes after the enemy carrier and returns its flag so the stalemate ends`() {
        val setting = "castleWars.returnFlagToCapture"
        val previous = Settings[setting, false]
        Settings.load(mapOf(setting to "true"))
        try {
            val bots = startGame(listOf("castle_wars_saradomin_attacker", "castle_wars_saradomin_hunter", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender"))
            val (ourCarrier, hunter, theirCarrier, defender) = bots
            manager.remove(theirCarrier.bot)
            manager.remove(defender.bot)
            // Both teams are holding the other's flag, theirs waiting at their stand
            assertTrue(CastleWarsFlag.takeFlag(theirCarrier, "saradomin"))
            theirCarrier.tele(Tile(2371, 3132, 3))
            defender.tele(Tile(2372, 3130, 1))
            until(600, bots) { ourCarrier.tile in Areas["castle_wars_saradomin_start_room"] }
            assertTrue(CastleWarsFlag.takeFlag(ourCarrier, "zamorak"))
            assertEquals("taken", lanthus["castle_wars_saradomin_flag", "safe"])
            assertEquals("taken", lanthus["castle_wars_zamorak_flag", "safe"])

            // The hunter fights its way to the carrier's flag room
            until(1000, bots) { hunter.target != theirCarrier }
            assertTrue(hunter.tile in Areas["castle_wars_zamorak_flag_room"])

            // Our carrier is waiting at its stand for their flag to come back
            until(1000, bots) { ourCarrier.tile !in Areas["castle_wars_saradomin_flag_room"] }
            assertEquals("zamorak_flag", ourCarrier.equipped(EquipSlot.Weapon).id)

            theirCarrier.directHit(10_000)
            until(1000, bots) { lanthus["castle_wars_saradomin_score", 0] == 0 }
            assertEquals("safe", lanthus["castle_wars_saradomin_flag", "safe"])
            assertEquals("safe", lanthus["castle_wars_zamorak_flag", "safe"])
        } finally {
            Settings.load(mapOf(setting to previous.toString()))
        }
    }

    /**
     * A hunter with 70 Prayer waiting at the enemy gate and an enemy that doesn't fight back, the only other players in the game
     */
    private fun hunterAndTarget(): Pair<Player, Player> {
        val bots = startGame(listOf("castle_wars_saradomin_hunter", "castle_wars_saradomin_defender", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender"))
        val (hunter, defender, target, decoy) = bots
        for (other in listOf(defender, target, decoy)) {
            manager.remove(other.bot)
            other["auto_retaliate"] = false
        }
        decoy.tele(Tile(2372, 3130, 1))
        hunter.experience.set(Skill.Prayer, Level.experience(Skill.Prayer, 70))
        hunter.levels.set(Skill.Prayer, 70)
        until(600, bots) { hunter.tile !in Areas["castle_wars_zamorak_gate"] }
        return hunter to target
    }

    private fun allocation() = BotSpawns.get("castle_wars")

    private fun allocated(count: Int): List<Bot> {
        val allocation = allocation()
        val members = mutableListOf<Bot>()
        repeat(count) {
            val bot = Bot(createPlayer(name = "cw_allocated_${this.count++}"))
            bot.allocation = allocation.id
            bot.role = allocation.allocate(members)?.id
            members.add(bot)
        }
        return members
    }

    private fun allocate(count: Int) = allocated(count).groupingBy { it.role!! }.eachCount()

    private fun barricades(id: String, area: String): Int = Areas[area].toList().sumOf { tile -> NPCs.at(tile).count { it.id == id } }

    private fun startGame(roles: List<String>): List<Player> {
        val bots = roles.map { spawn(it) }
        until(50, bots) { bots.any { it["castle_wars_team", ""].isEmpty() } }
        lanthus["castle_wars_timer"] = 4
        until(150, bots) { bots.any { CastleWars.playingTeam(it) == null } }
        guaranteeDoorDamage(bots)
        return bots
    }

    /**
     * Waits for [bot] to finish scattering across the area it arrived in, so enemies placed relative to it aren't left behind as it walks off
     */
    private fun settle(bot: Player, bots: List<Player>) {
        tick(2)
        until(100, bots) {
            bot.contains("go_to_spreading") || bot.mode != EmptyMode || bot.steps.isNotEmpty() || bot.bot.frames.lastOrNull()?.action() is BotGoTo
        }
    }

    private fun until(limit: Int, bots: List<Player>, block: () -> Boolean) {
        var remaining = limit
        while (block()) {
            check(remaining-- > 0) { "Exceeded tick limit $limit\n${describe(bots)}" }
            tick()
        }
    }

    private fun describe(bots: List<Player>) = bots.joinToString("\n") { player ->
        val bot = player.bot
        "${player.accountName} ${player.tile} team=${player["castle_wars_team", ""]} inv=${player.inventory.items.filter { it.isNotEmpty() }.groupingBy { it.id }.eachCount()} frames=${bot.frames.map { "${it.behaviour.id}[${it.index}]=${it.state}" }}"
    }

    private var count = 0

    companion object {
        private val ROLES = listOf("castle_wars_saradomin_attacker", "castle_wars_saradomin_defender", "castle_wars_zamorak_attacker", "castle_wars_zamorak_defender")
    }

    private fun spawn(roleId: String): Player {
        val allocation = BotSpawns.get("castle_wars")
        val role = allocation.role(roleId)!!
        val player = createPlayer(Areas["castle_wars_teleport"].random(), name = "cw_bot_${count++}")
        val bot = Bot(player)
        player["bot"] = bot
        bot.allocation = allocation.id
        bot.role = role.id
        provisioner.provision(bot, role, allocation.config.starterItems)
        manager.add(bot)
        bot.pinned = role.activity
        bot.available.clear()
        bot.available.add(role.activity)
        manager.assign(bot, role.activity)
        return player
    }
}
