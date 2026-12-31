package content.entity.death

import FakeRandom
import WorldTest
import content.entity.combat.target
import content.skill.prayer.PrayerConfigs
import content.skill.prayer.getActivePrayerVarKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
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
}
