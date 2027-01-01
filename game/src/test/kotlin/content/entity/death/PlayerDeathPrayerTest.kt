package content.entity.death

import FakeRandom
import WorldTest
import content.area.wilderness.inSingleCombat
import content.entity.combat.Target
import content.entity.combat.attacker
import content.entity.combat.damageDealers
import content.entity.combat.hit.hit
import content.entity.combat.target
import content.entity.combat.underAttack
import content.skill.prayer.PrayerConfigs
import content.skill.prayer.getActivePrayerVarKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import playerOption
import world.gregs.voidps.engine.entity.character.move.tele
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.level.Level
import world.gregs.voidps.engine.entity.character.player.skill.level.PlayerLevels
import world.gregs.voidps.type.Tile
import world.gregs.voidps.type.setRandom

class PlayerDeathPrayerTest : WorldTest() {

    @ParameterizedTest
    @CsvSource("retribution,true", "wrath,true", "retribution,false", "wrath,false")
    fun `Death prayers damage valid enemy only in PvP combat`(prayer: String, pvp: Boolean) {
        setRandom(object : FakeRandom() {
            override fun nextInt(until: Int) = until - 1
        })
        val tile = if (pvp) Tile(2760, 5520) else Tile(3222, 3218)
        val player = createPlayer(tile)
        val enemy = createPlayer(tile.addX(1))
        player["in_pvp"] = pvp
        enemy["in_pvp"] = pvp
        enemy.experience.player = enemy
        enemy.levels.link(enemy, PlayerLevels(enemy.experience))
        player.experience.player = player
        player.levels.link(player, PlayerLevels(player.experience))
        player.experience.set(Skill.Prayer, Level.experience(Skill.Prayer, 99))
        player.levels.set(Skill.Prayer, 99)
        player[PrayerConfigs.PRAYERS] = if (prayer == "wrath") "curses" else "normal"
        player.addVarbit(player.getActivePrayerVarKey(), prayer, refresh = false)
        player.target = enemy
        val health = enemy.levels.get(Skill.Constitution)

        player.levels.set(Skill.Constitution, 0)
        tick(2)

        if (pvp) {
            assertTrue(enemy.levels.get(Skill.Constitution) < health, "$prayer didn't damage the enemy")
        } else {
            assertEquals(health, enemy.levels.get(Skill.Constitution), "$prayer damaged a player in a safe area")
        }
    }

    @ParameterizedTest
    @CsvSource(
        "retribution,attacking,false", "wrath,attacking,false",
        "retribution,defending,false", "wrath,defending,false",
        "retribution,stale,false", "wrath,stale,false",
        "retribution,attacking,true", "wrath,attacking,true",
        "retribution,diagonal,false", "wrath,diagonal,false",
        "retribution,outside,false", "wrath,outside,false",
        "retribution,two_tiles,false", "wrath,two_tiles,false",
    )
    fun `Death prayer reaches actual opponent after a queued lethal combat hit`(prayer: String, situation: String, safeAtDeath: Boolean) {
        setRandom(object : FakeRandom() {
            override fun nextInt(until: Int) = until - 1
        })
        val dying = createPlayer(emptyTile)
        val enemy = createPlayer(emptyTile.addX(1))
        val bystander = createPlayer(emptyTile.addY(1))
        for (player in listOf(dying, enemy, bystander)) {
            player["in_pvp"] = true
            player["auto_retaliate"] = false
            player.options.set(1, "Attack")
            player.experience.player = player
            player.levels.link(player, PlayerLevels(player.experience))
            player.experience.set(Skill.Constitution, Level.experience(Skill.Constitution, 99))
            player.levels.set(Skill.Constitution, 990)
            assertTrue(player.inSingleCombat)
        }
        dying.experience.set(Skill.Prayer, Level.experience(Skill.Prayer, 99))
        dying.levels.set(Skill.Prayer, 99)
        dying[PrayerConfigs.PRAYERS] = if (prayer == "wrath") "curses" else "normal"
        dying.addVarbit(dying.getActivePrayerVarKey(), prayer, refresh = false)

        if (situation in setOf("attacking", "diagonal", "outside", "two_tiles")) {
            dying.playerOption(enemy, "Attack")
            tick()
            assertEquals(enemy, dying.target)
        }
        enemy.playerOption(dying, "Attack")
        tick()
        assertTrue(dying.underAttack)
        assertEquals(enemy, dying.attacker)
        if (situation == "stale") {
            // The last outgoing target is no longer the current single-combat opponent.
            dying.target = bystander
        }

        enemy.damageDealers.clear()
        val enemyHealth = enemy.levels.get(Skill.Constitution)
        val bystanderHealth = bystander.levels.get(Skill.Constitution)
        dying.levels.set(Skill.Constitution, 1)
        enemy.hit(dying, offensiveType = "crush", damage = 1)
        tickIf(5) { !dying.dead }
        assertTrue(dying.dead)
        if (safeAtDeath) {
            // The opponent left PvP after the lethal hit, before the death prayer executes.
            enemy["in_pvp"] = false
        }
        if (situation == "diagonal") {
            enemy.tele(dying.tile.addX(1).addY(1))
        } else if (situation == "two_tiles") {
            enemy.tele(dying.tile.addX(2))
        } else if (situation == "outside") {
            enemy.tele(dying.tile.addX(3))
        }
        tickIf(5) { !dying.contains("death_tile") }
        assertTrue(dying.dead, "The normal combat attack must kill the prayer user")
        if (safeAtDeath || situation == "outside" || (situation == "two_tiles" && prayer == "retribution")) {
            assertEquals(enemyHealth, enemy.levels.get(Skill.Constitution))
        } else {
            assertTrue(enemy.damageDealers.getOrDefault(dying, 0) > 0, "No death-prayer damage was attributed to the deceased")
            assertTrue(enemy.levels.get(Skill.Constitution) < enemyHealth)
        }
        assertEquals(bystanderHealth, bystander.levels.get(Skill.Constitution), "Single combat must not splash nearby bystanders")
    }

    @ParameterizedTest
    @CsvSource("retribution,1", "wrath,2")
    fun `Multiway death prayers damage only eligible enemies within their radius`(prayer: String, radius: Int) {
        setRandom(object : FakeRandom() {
            override fun nextInt(until: Int) = until - 1
        })
        val dying = createPlayer(emptyTile)
        val killer = createPlayer(emptyTile.addX(1))
        val second = createPlayer(emptyTile.addX(radius).addY(radius))
        val outside = createPlayer(emptyTile.addX(radius + 1))
        val safe = createPlayer(emptyTile.addY(1))
        for (player in listOf(dying, killer, second, outside, safe)) {
            player["in_pvp"] = player != safe
            player["in_multi_combat"] = true
            player["auto_retaliate"] = false
            player.options.set(1, "Attack")
            player.experience.player = player
            player.levels.link(player, PlayerLevels(player.experience))
            player.experience.set(Skill.Constitution, Level.experience(Skill.Constitution, 99))
            player.levels.set(Skill.Constitution, 990)
        }
        dying.experience.set(Skill.Prayer, Level.experience(Skill.Prayer, 99))
        dying.levels.set(Skill.Prayer, 99)
        dying[PrayerConfigs.PRAYERS] = if (prayer == "wrath") "curses" else "normal"
        dying.addVarbit(dying.getActivePrayerVarKey(), prayer, refresh = false)
        dying.playerOption(killer, "Attack")
        tick()
        killer.playerOption(dying, "Attack")
        tick()
        killer.damageDealers.clear()
        val before = listOf(killer, second, outside, safe).associateWith { it.levels.get(Skill.Constitution) }
        dying.levels.set(Skill.Constitution, 1)
        killer.hit(dying, offensiveType = "crush", damage = 1)
        tickIf(5) { !dying.dead }
        tickIf(5) { !dying.contains("death_tile") }
        assertTrue(dying.dead)
        for (enemy in listOf(killer, second)) {
            assertTrue(enemy.damageDealers.getOrDefault(dying, 0) > 0)
            assertTrue(enemy.levels.get(Skill.Constitution) < before.getValue(enemy))
        }
        for (enemy in listOf(outside, safe)) {
            assertEquals(before.getValue(enemy), enemy.levels.get(Skill.Constitution))
        }
    }

    @ParameterizedTest
    @CsvSource("true", "false")
    fun `Wrath uses a large NPC footprint and hits it only once`(multi: Boolean) {
        setRandom(object : FakeRandom() {
            override fun nextInt(until: Int) = until - 1
        })
        val dying = createPlayer(emptyTile)
        val large = createNPC("black_dragon", emptyTile.addX(-3))
        val outside = createNPC("black_dragon", emptyTile.addX(3))
        val protected = createNPC("surok_magis_dagon_hai", emptyTile.addY(1))
        val protectedBefore = protected.levels.get(Skill.Constitution)
        assertEquals(0, Target.damageLimitModifiers(dying, protected, 246))
        assertTrue(large.size >= 2)
        if (multi) dying["in_multi_combat"] = true
        dying.experience.player = dying
        dying.levels.link(dying, PlayerLevels(dying.experience))
        dying.experience.set(Skill.Prayer, Level.experience(Skill.Prayer, 99))
        dying.levels.set(Skill.Prayer, 99)
        dying[PrayerConfigs.PRAYERS] = "curses"
        dying.addVarbit(dying.getActivePrayerVarKey(), "wrath", refresh = false)
        dying.target = large
        val before = large.levels.get(Skill.Constitution)
        val outsideBefore = outside.levels.get(Skill.Constitution)
        assertTrue(before > 246)
        dying.levels.set(Skill.Constitution, 0)
        tick(2)
        val damage = large.damageDealers.getOrDefault(dying, 0)
        assertTrue(damage in 1..246, "A large NPC must receive one normal Wrath damage roll, got $damage")
        assertEquals(before - damage, large.levels.get(Skill.Constitution))
        assertEquals(outsideBefore, outside.levels.get(Skill.Constitution), "NPC footprint entirely beyond radius must not be hit")
        assertEquals(protectedBefore, protected.levels.get(Skill.Constitution), "Native immune NPC must not be damaged")
    }
}
