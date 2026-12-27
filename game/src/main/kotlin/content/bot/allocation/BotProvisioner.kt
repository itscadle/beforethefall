package content.bot.allocation

import content.bot.Bot
import content.bot.behaviour.activity.BotActivity
import content.entity.player.combat.special.MAX_SPECIAL_ATTACK
import content.entity.player.combat.special.specialAttack
import content.entity.player.combat.special.specialAttackEnergy
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.level.Level
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.clear
import world.gregs.voidps.engine.inv.equipment
import world.gregs.voidps.engine.inv.inventory

/** Provision the empty-kit Stealing Creation roles using the older bot manager. */
class BotProvisioner(private val activity: (String) -> BotActivity?) {
    fun provision(bot: Bot, role: BotRole, items: List<Pair<String, Int>> = emptyList()) {
        require(activity(role.activity) != null) { "Unknown bot activity ${role.activity}" }
        bot.role = role.id
        bot.buildLevels = role.pickBuild()?.roll() ?: emptyMap()
        for ((skill, level) in bot.buildLevels) {
            val stored = if (skill == Skill.Constitution) level * 10 else level
            bot.player.experience.set(skill, Level.experience(skill, stored))
            bot.player.levels.set(skill, stored)
        }
        bot.player.levels.clear(Skill.Constitution)
        bot.player.levels.clear(Skill.Prayer)
        bot.player.specialAttackEnergy = MAX_SPECIAL_ATTACK
        bot.player.specialAttack = false
        if (role.combatStyle != null) {
            bot.player["combat_style"] = role.combatStyle
        }
        bot.player.inventory.clear()
        bot.player.equipment.clear()
        for ((id, amount) in items) {
            bot.player.inventory.add(id, amount)
        }
    }
}
