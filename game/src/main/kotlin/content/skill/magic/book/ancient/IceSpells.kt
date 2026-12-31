package content.skill.magic.book.ancient

import content.area.wilderness.inMultiCombat
import content.entity.combat.Target
import content.entity.combat.hit.directHit
import content.entity.effect.freeze
import content.entity.effect.frozen
import content.entity.effect.frozenImmune
import content.skill.melee.weapon.multiTargets
import org.rsmod.game.pathfinder.LineValidator
import world.gregs.voidps.engine.data.definition.Tables
import world.gregs.voidps.engine.entity.character.Character
import world.gregs.voidps.engine.entity.character.mode.move.hasLineOfSight
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.item.Item
import world.gregs.voidps.engine.get
import world.gregs.voidps.type.random
import kotlin.random.nextInt

internal object IceSpells {

    data class SecondaryHit(val target: Character, val damage: Int)

    /**
     * The primary freeze still starts when the cast is made. Keep the graphic for
     * that specific hit, not on the target, since another cast can land first.
     */
    fun impactGraphic(source: Character, target: Character, damage: Int, spell: String): String? {
        if (damage < 0 || !spell.startsWith("ice_") || target.dead) {
            return null
        }
        val ticks = Tables.int("spells.$spell.freeze_ticks")
        if (ticks <= 0) {
            return null
        }
        val newFreeze = if (damage > 0) source.freeze(target, ticks) else !target.frozen && !target.frozenImmune
        return if (spell == "ice_barrage" && !newFreeze) "ice_barrage_orb" else null
    }

    fun secondaryHits(source: Character, target: Character, damage: Int, spell: String): List<SecondaryHit> {
        if (damage <= 0 || !target.inMultiCombat || (spell != "ice_burst" && spell != "ice_barrage")) {
            return emptyList()
        }
        val lineValidator = get<LineValidator>()
        return multiTargets(source, target, 9)
            .filter { lineValidator.hasLineOfSight(target, it) }
            .map { SecondaryHit(it, random.nextInt(0..damage)) }
    }

    /**
     * Resolve the captured secondary hits on the primary impact tick. Apply
     * damage limits before freezing so immune NPCs cannot be frozen by a zero.
     */
    fun hitSecondaries(source: Character, hits: List<SecondaryHit>, type: String, weapon: Item, spell: String) {
        for ((target, damage) in hits) {
            if (source.dead || target.dead || !target.inMultiCombat || !Target.attackable(source, target, message = false)) {
                continue
            }
            val dealt = Target.damageLimitModifiers(source, target, damage, type, weapon, spell)
                .coerceAtMost(target.levels.get(Skill.Constitution))
            val graphic = impactGraphic(source, target, dealt, spell)
            target.directHit(source, dealt, type, weapon, spell, impactGraphic = graphic)
        }
    }
}
