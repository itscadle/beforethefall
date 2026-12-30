package world.gregs.voidps.web.hiscores

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import world.gregs.voidps.cache.definition.Params
import world.gregs.voidps.cache.definition.data.NPCDefinition
import world.gregs.voidps.engine.data.PlayerSave
import world.gregs.voidps.engine.data.RecentEvent
import world.gregs.voidps.engine.data.definition.NPCDefinitions
import world.gregs.voidps.engine.data.definition.QuestDefinitions
import world.gregs.voidps.engine.data.file.FileStorage
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.exp.Experience
import world.gregs.voidps.engine.entity.character.player.skill.level.Level
import world.gregs.voidps.type.Tile
import world.gregs.voidps.web.hiscores.HiscoresService.Companion.combatLevel
import world.gregs.voidps.web.hiscores.HiscoresService.Companion.eligibleForHiscores
import world.gregs.voidps.web.hiscores.HiscoresService.Companion.skillLevel
import java.io.File
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HiscoresEligibilityTest {

    @TempDir
    lateinit var directory: File

    private val now = Instant.now().epochSecond.toInt()
    private val quests = QuestDefinitions().apply {
        definitions = emptyArray()
        ids = emptyMap()
    }

    @BeforeEach
    fun setup() {
        NPCDefinitions.set(arrayOf(NPCDefinition(id = 0, name = "Boss", stringId = "boss", params = mapOf(Params.CATEGORIES to setOf("boss")))), mapOf("boss" to 0))
    }

    @AfterEach
    fun teardown() {
        NPCDefinitions.clear()
    }

    @Test
    fun `All competitive boards exclude administrators and active bans before ranking`() {
        val service = service()
        val eligible = setOf("player", "moderator", "expired")
        val overall = service.overall(null, null, 0, 100).items
        assertEquals(eligible, overall.map { it.name }.toSet())
        assertEquals(listOf(1, 2, 3), overall.map { it.rank })
        assertEquals("player", overall.first().name)
        val skill = assertNotNull(service.skill("attack", null, null, 0, 100)).items
        assertEquals(eligible, skill.map { it.name }.toSet())
        assertEquals(listOf(1, 2, 3), skill.map { it.rank })
        val kills = assertNotNull(service.bossKills("boss", null, 0, 100)).items
        assertEquals(eligible, kills.map { it.name }.toSet())
        assertEquals(listOf(1, 2, 3), kills.map { it.rank })
        val times = assertNotNull(service.bossTimes("boss", "all", 0, 100)).items
        assertEquals(eligible, times.map { it.name }.toSet())
        assertEquals(listOf(1, 2, 3), times.map { it.rank })
        val floors = assertNotNull(service.floorTimes(1, null, null, null, 0, 100)).items
        assertEquals(eligible, floors.map { it.name }.toSet())
        assertEquals(listOf(1, 2, 3), floors.map { it.rank })
        assertEquals("player", service.floorRecords(null, null, null).items.single().name)
        assertTrue(service.overall("admin", null, 0, 100).items.isEmpty())
        assertTrue(assertNotNull(service.skill("attack", "temp", null, 0, 100)).items.isEmpty())
    }

    @Test
    fun `Excluded accounts retain profile events avatar lookup and personal bests without a rank`() {
        val service = service()
        for (name in listOf("admin", "temp", "permanent")) {
            assertNull(assertNotNull(service.player(name)).overallRank)
            assertTrue(assertNotNull(service.playerSkills(name)).items.all { it.rank == null })
            assertNull(assertNotNull(service.playerBosses(name)).items.single().rank)
            assertEquals(1, assertNotNull(service.playerFloors(name)).floorsCleared)
            assertNull(assertNotNull(service.playerFloors(name)).items.single().rank)
            assertEquals("A recent achievement", assertNotNull(service.playerEvents(name, null, 0, 10)).items.single().text)
            assertEquals(name, service.accountName(name))
            assertNull(service.searchPlayers(name, 10).single().rank)
            assertTrue(service.searchPlayers(name, 10, rankedOnly = true).isEmpty())
            assertNull(service.compare(name, "player"))
        }
        assertEquals(6, service.searchPlayers(null, 10).size)
        assertEquals(3, service.searchPlayers(null, 10, rankedOnly = true).size)
        assertEquals(6, service.accountsByName().size)
        assertNotNull(service.compare("player", "moderator"))
    }

    @Test
    fun `Bans use the native epoch expiry and expired bans are eligible`() {
        assertTrue(save("expired", 5, bannedUntil = now).eligibleForHiscores(now.toLong()))
        assertFalse(save("temp", 5, bannedUntil = now + 1).eligibleForHiscores(now.toLong()))
        assertFalse(save("permanent", 5, bannedUntil = Int.MAX_VALUE).eligibleForHiscores(now.toLong()))
        assertFalse(save("admin", 5, rights = "ADMIN").eligibleForHiscores(now.toLong()))
        assertTrue(save("mod", 5, rights = "mod").eligibleForHiscores(now.toLong()))
    }

    @Test
    fun `Snapshot refresh removes deleted saves and reflects newly banned and unbanned accounts`() {
        val storage = FileStorage(directory)
        storage.save(listOf(save("deleted", 50), save("banned", 40), save("unbanned", 30, bannedUntil = now + 3600), save("remaining", 20)))
        val service = HiscoresService(storage, quests, refreshMillis = 1)
        assertEquals(listOf("deleted", "banned", "remaining"), service.overall(null, null, 0, 10).items.map { it.name })

        assertTrue(File(directory, "deleted.toml").delete())
        storage.save(listOf(save("banned", 40, bannedUntil = now + 3600), save("unbanned", 30)))
        val deadline = System.nanoTime() + 2_000_000_000
        var names = emptyList<String>()
        while (System.nanoTime() < deadline) {
            names = service.overall(null, null, 0, 10).items.map { it.name }
            if (names == listOf("unbanned", "remaining")) break
            Thread.sleep(10)
        }
        assertEquals(listOf("unbanned", "remaining"), names)
        assertNull(service.player("deleted"))
        assertNull(assertNotNull(service.player("banned")).overallRank)
        assertEquals(1, assertNotNull(service.player("unbanned")).overallRank)
    }

    @Test
    fun `Nex variants share one leaderboard and preserve legacy kills and times`() {
        val ids = listOf("nex", "nex_soul_split", "nex_deflect_melee", "nex_wrath", "another_boss")
        NPCDefinitions.set(
            ids.mapIndexed { index, id -> NPCDefinition(id = index, name = if (id == "another_boss") "Another boss" else "Nex", stringId = id, params = mapOf(Params.CATEGORIES to setOf("boss"))) }.toTypedArray(),
            ids.mapIndexed { index, id -> id to index }.toMap(),
        )
        val storage = FileStorage(directory)
        storage.save(
            listOf(
                save("player", 60).copy(
                    kills = mapOf("nex" to 2, "nex_soul_split" to 3, "nex_deflect_melee" to 4, "nex_wrath" to 5, "another_boss" to 1),
                    records = mapOf("nex" to 20_000, "nex_wrath" to 12_000, "nex_soul_split_duo" to 8_000, "nex_deflect_melee_duo" to 6_000),
                ),
                save("moderator", 50, rights = "mod").copy(kills = mapOf("nex_wrath" to 10)),
                save("admin", 100, rights = "admin").copy(kills = mapOf("nex_soul_split" to 100)),
            ),
        )
        val service = HiscoresService(storage, quests)
        assertEquals(listOf("nex", "another_boss"), service.bosses.keys.toList())
        val kills = assertNotNull(service.bossKills("nex", null, 0, 10))
        assertEquals(listOf(14, 10), kills.items.map { it.kills })
        assertEquals(listOf("player", "moderator"), kills.items.map { it.name })
        assertEquals(kills, service.bossKills("nex_wrath", null, 0, 10))
        assertEquals(12.0, assertNotNull(service.bossTimes("nex", "1", 0, 10)).items.single().timeSeconds)
        assertEquals(6.0, assertNotNull(service.bossTimes("nex_soul_split", "2", 0, 10)).items.single().timeSeconds)
        val profile = assertNotNull(service.playerBosses("player"))
        assertEquals(15, profile.totalKills)
        assertEquals(14, profile.items.single { it.boss == "nex" }.kills)
        assertEquals(6.0, profile.items.single { it.boss == "nex" }.fastestSeconds)
        val admin = assertNotNull(service.playerBosses("admin")).items.single { it.boss == "nex" }
        assertEquals(100, admin.kills)
        assertNull(admin.rank)
        assertEquals(1, assertNotNull(service.compare("player", "moderator")).bosses.count { it.boss == "nex" })
    }

    @Test
    fun `Temporary boosts and drains cannot change any earned website level`() {
        val xp = IntArray(Skill.count) { index ->
            val skill = Skill.all[index]
            (Level.experience(skill, skill.maximum()).toLong() * 10).toInt()
        }
        xp[Skill.Dungeoneering.ordinal] = Experience.MAXIMUM_EXPERIENCE
        val drained = IntArray(Skill.count) { Skill.all[it].maximum() }
        drained[Skill.Summoning.ordinal] = 56
        drained[Skill.Prayer.ordinal] = 1
        drained[Skill.Constitution.ordinal] = 720
        drained[Skill.Attack.ordinal] = 115
        drained[Skill.Strength.ordinal] = 110
        drained[Skill.Dungeoneering.ordinal] = 110
        val maxed = save("maxed", 1).copy(experience = xp, levels = drained)
        val boostedNewbie = save("newbie", 1).copy(
            experience = Experience.defaultExperience.clone(),
            levels = IntArray(Skill.count) { Skill.all[it].maximum() },
        )
        val storage = FileStorage(directory)
        storage.save(listOf(maxed, boostedNewbie))
        val service = HiscoresService(storage, quests, members = true)

        val profile = assertNotNull(service.player("maxed"))
        assertEquals(2496, profile.totalLevel)
        assertEquals(138, profile.combatLevel)
        assertEquals(25, profile.maxedSkills)
        assertEquals(126, maxed.combatLevel(members = false))
        val skills = assertNotNull(service.playerSkills("maxed"))
        assertEquals(2496, skills.totalLevel)
        assertEquals(25, skills.maxedCount)
        assertTrue(skills.items.all { it.level == it.maxLevel && it.progressPercent == 100 })
        assertEquals(99, assertNotNull(service.skill("summoning", "maxed", null, 0, 10)).items.single().level)
        assertEquals(120, assertNotNull(service.skill("dungeoneering", "maxed", null, 0, 10)).items.single().level)
        assertEquals(2496, service.overall("maxed", null, 0, 10).items.single().totalLevel)
        assertEquals(2496, service.searchPlayers("maxed", 10).single().totalLevel)
        assertEquals(2496, assertNotNull(service.compare("maxed", "newbie")).a.totalLevel)
        assertEquals("skiller", assertNotNull(service.player("newbie")).mode)
        assertEquals(34, assertNotNull(service.player("newbie")).totalLevel)
        val justBelow = xp.clone().also { it[Skill.Summoning.ordinal]-- }
        assertEquals(98, maxed.copy(experience = justBelow).skillLevel(Skill.Summoning))
        assertEquals(99, maxed.skillLevel(Skill.Summoning))
    }

    private fun service(): HiscoresService {
        val storage = FileStorage(directory)
        storage.save(
            listOf(
                save("admin", 100, rights = "admin"),
                save("temp", 90, bannedUntil = now + 3600),
                save("permanent", 80, bannedUntil = Int.MAX_VALUE),
                save("player", 60),
                save("moderator", 50, rights = "mod"),
                save("expired", 40, bannedUntil = now - 1),
            ),
        )
        return HiscoresService(storage, quests)
    }

    private fun save(name: String, score: Int, rights: String = "none", bannedUntil: Int = 0) = PlayerSave(
        name = name,
        password = "",
        tile = Tile(3222, 3218),
        experience = IntArray(Skill.count) { score * 100 },
        blocked = emptyList(),
        levels = IntArray(Skill.count) { 1 },
        male = true,
        looks = intArrayOf(),
        colours = intArrayOf(),
        variables = mapOf("rights" to rights, "banned_until" to bannedUntil),
        inventories = emptyMap(),
        friends = emptyMap(),
        ignores = emptyList(),
        offers = emptyArray(),
        history = emptyList(),
        kills = mapOf("boss" to score),
        records = mapOf("boss" to 100_000 - score * 100, "dungeoneering_floor_1_small_c1" to 100_000 - score * 100),
        recentEvents = listOf(RecentEvent(now, "A recent achievement")),
    )
}
