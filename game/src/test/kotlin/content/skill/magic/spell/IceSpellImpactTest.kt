package content.skill.magic.spell

import FakeRandom
import WorldTest
import content.entity.combat.hit.hit
import content.entity.effect.freeze
import content.entity.effect.freezeImmune
import content.entity.effect.frozen
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.data.definition.GraphicDefinitions
import world.gregs.voidps.engine.entity.character.Character
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.type.setRandom

internal class IceSpellImpactTest : WorldTest() {

    @Test
    fun `New freeze uses ice block and subsequent hits use orb`() {
        val caster = createPlayer(emptyTile)
        val target = createPlayer(emptyTile.addY(4)) { it.levels.set(Skill.Constitution, 990) }

        caster.hit(target, offensiveType = "magic", spell = "ice_barrage", damage = 100)
        assertEquals(listOf(369), graphics(target))
        assertTrue(target.frozen)

        caster.hit(target, offensiveType = "magic", spell = "ice_barrage", damage = 100)
        assertEquals(listOf(1677), graphics(target))
    }

    @Test
    fun `Immune target gets orb not freeze or splash`() {
        val caster = createPlayer(emptyTile)
        val target = createPlayer(emptyTile.addY(4)) { it.levels.set(Skill.Constitution, 990) }
        target.freezeImmune(20)

        caster.hit(target, offensiveType = "magic", spell = "ice_barrage", damage = 100)
        assertEquals(listOf(1677), graphics(target))
        assertFalse(target.frozen)
    }

    @Test
    fun `A missed barrage on frozen target is still a splash`() {
        val caster = createPlayer(emptyTile)
        val target = createPlayer(emptyTile.addY(4)) { it.levels.set(Skill.Constitution, 990) }
        target.freeze(33)

        caster.hit(target, offensiveType = "magic", spell = "ice_barrage", damage = -1)
        assertEquals(listOf(GraphicDefinitions.get("spell_splash").id), graphics(target))
    }

    @Test
    fun `Overlapping casts retain each hit graphic`() {
        val caster = createPlayer(emptyTile)
        val other = createPlayer(emptyTile.addY(1))
        val target = createPlayer(emptyTile.addY(4)) { it.levels.set(Skill.Constitution, 990) }

        caster.hit(target, offensiveType = "magic", spell = "ice_barrage", damage = 50, delay = 120)
        other.hit(target, offensiveType = "magic", spell = "ice_barrage", damage = 50, delay = 0)

        assertEquals(listOf(1677, 369), graphics(target))
    }

    @Test
    fun `NPC secondaries land with primary and respect native damage limits`() {
        setRandom(object : FakeRandom() {
            override fun nextInt(from: Int, until: Int) = until - 1
        })
        val caster = createPlayer(emptyTile) {
            it.levels.set(Skill.Slayer, 99)
            it["god_mode"] = true
        }
        caster.spell = "ice_barrage"
        val primary = createNPC("giant_rat", emptyTile.addY(4))
        val secondary = createNPC("giant_rat", primary.tile.addY(1))
        val immune = createNPC("kurask", primary.tile.addX(1))
        tick()
        for (target in listOf(caster, primary, secondary, immune)) {
            target["in_multi_combat"] = true
        }
        val primaryHealth = primary.levels.get(Skill.Constitution)
        val secondaryHealth = secondary.levels.get(Skill.Constitution)
        val immuneHealth = immune.levels.get(Skill.Constitution)
        val castDamage = caster.hit(primary, offensiveType = "magic", spell = "ice_barrage", damage = 10, delay = 64)
        assertEquals(10, castDamage)
        assertEquals(primaryHealth, primary.levels.get(Skill.Constitution))
        assertEquals(secondaryHealth, secondary.levels.get(Skill.Constitution))

        var primaryTick = -1
        var secondaryTick = -1
        var immuneImpact = false
        val trace = mutableListOf<String>()
        repeat(10) { index ->
            tick()
            if (primary.levels.get(Skill.Constitution) < primaryHealth && primaryTick == -1) primaryTick = index
            if (secondary.levels.get(Skill.Constitution) < secondaryHealth && secondaryTick == -1) secondaryTick = index
            if (immune.visuals.secondaryGraphic.id == 369 || immune.visuals.primaryGraphic.id == 369) immuneImpact = true
            trace.add("p=${primary.levels.get(Skill.Constitution)},s=${secondary.levels.get(Skill.Constitution)},gfx=${primary.visuals.secondaryGraphic.id},dead=${caster.dead},queue=${primary.queue.contains("hit")},npcIndex=${primary.index}")
        }
        assertTrue(primaryTick > 0, "Primary must land after cast: $trace")
        assertEquals(primaryTick, secondaryTick, "Primary and secondary hit together: $trace")
        assertTrue(secondary.frozen)
        assertEquals(immuneHealth, immune.levels.get(Skill.Constitution))
        assertTrue(immuneImpact, "Damage-limited secondary still gets a valid zero-hit impact")
        assertFalse(immune.frozen)
    }

    @Test
    fun `NPC attacks do not acquire player ice spell effects`() {
        val target = createPlayer(emptyTile) { it.levels.set(Skill.Constitution, 990) }
        val npc = createNPC("giant_rat", emptyTile.addY(4))

        npc.hit(target, offensiveType = "magic", spell = "ice_barrage", damage = 10)
        assertEquals(listOf(369), graphics(target))
        assertFalse(target.frozen)
    }

    private fun graphics(target: Character): List<Int> {
        val relevant = setOf(369, 1677, GraphicDefinitions.get("spell_splash").id)
        val played = mutableListOf<Int>()
        repeat(10) {
            for (graphic in listOf(target.visuals.secondaryGraphic, target.visuals.primaryGraphic)) {
                if (graphic.id in relevant) played.add(graphic.id)
            }
            tick()
        }
        return played
    }
}
