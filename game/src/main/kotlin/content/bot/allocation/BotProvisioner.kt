package content.bot.allocation

import content.bot.Bot
import content.bot.behaviour.activity.BotActivity
import content.bot.behaviour.condition.BotEquipmentSetup
import content.bot.behaviour.condition.BotInventorySetup
import content.bot.behaviour.loadout.botItem
import content.bot.behaviour.loadout.addBotItem
import content.entity.player.combat.special.MAX_SPECIAL_ATTACK
import content.entity.player.combat.special.specialAttack
import content.entity.player.combat.special.specialAttackEnergy
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.level.Level
import world.gregs.voidps.engine.inv.clear
import world.gregs.voidps.engine.inv.equipment
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.type.random

/** Provision role bots with this revision's existing equipment and loadout definitions. */
class BotProvisioner(private val activity: (String) -> BotActivity?) {
    fun provision(bot: Bot, role: BotRole, items: List<Pair<String, Int>> = emptyList()) {
        bot.role = role.id
        bot.buildLevels = role.pickBuild()?.roll() ?: emptyMap()
        bot.loadout = null
        restore(bot, role, items)
    }

    fun restore(bot: Bot, role: BotRole, items: List<Pair<String, Int>> = emptyList()) {
        val definition = requireNotNull(activity(role.activity)) { "Unknown bot activity ${role.activity}" }
        val player = bot.player
        for ((skill, level) in bot.buildLevels) {
            val stored = if (skill == Skill.Constitution) level * 10 else level
            player.experience.set(skill, Level.experience(skill, stored))
            player.levels.set(skill, stored)
        }
        player.levels.clear(Skill.Constitution)
        player.levels.clear(Skill.Prayer)
        player.specialAttackEnergy = MAX_SPECIAL_ATTACK
        player.specialAttack = false
        if (role.combatStyle != null) {
            player["combat_style"] = role.combatStyle
        }
        player.inventory.clear()
        player.equipment.clear()
        player.inventory.transaction {
            for ((id, amount) in items) addBotItem(id, amount)
        }
        val loadout = definition.loadouts[bot.loadout] ?: definition.loadouts.values.randomOrNull(random)
        bot.loadout = loadout?.name
        val setup = definition.setup + listOfNotNull(loadout?.equipment, loadout?.extraInventory)
        for (condition in setup) {
            when (condition) {
                is BotEquipmentSetup -> player.equipment.transaction {
                    for ((slot, item) in condition.items) {
                        val id = item.ids.firstOrNull { it != "empty" } ?: continue
                        set(slot.index, botItem(id, item.min ?: 1))
                    }
                }
                is BotInventorySetup -> player.inventory.transaction {
                    for (item in condition.items) {
                        val id = item.ids.firstOrNull { it != "empty" } ?: continue
                        addBotItem(id, item.min ?: 1)
                    }
                }
                else -> Unit
            }
        }
    }
}
