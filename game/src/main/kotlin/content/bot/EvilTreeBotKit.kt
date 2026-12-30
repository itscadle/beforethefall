package content.bot

import content.bot.behaviour.loadout.botItem
import world.gregs.voidps.engine.data.definition.Rows
import world.gregs.voidps.engine.entity.World
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.combatLevel
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.level.Level
import world.gregs.voidps.engine.entity.character.player.skill.level.Level.hasRequirements
import world.gregs.voidps.engine.entity.item.Item
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.equipment
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.network.login.protocol.visual.update.player.EquipSlot
import world.gregs.voidps.type.random
import kotlin.math.roundToInt
import kotlin.random.Random

/** Naturally varied, real skill levels and equipment for the two event specialists. */
internal object EvilTreeBotKit {
    fun equip(player: Player, type: String, rng: Random = random) {
        val rules = Rows.get("evil_tree_type.$type")
        val target = rng.nextInt(79, 139)

        // Interpolate from a legitimate level 79 melee build through the maxed combat build.
        // The native combat-level script derives the actual level from experience.
        fun combat(minimum: Int): Int {
            if (target == 138) return 99
            val base = minimum + ((99 - minimum) * (target - 79) / 59.0).roundToInt()
            return (base + rng.nextInt(-4, 5)).coerceIn(minimum, 99)
        }
        val levels = Skill.entries.associateWith { rng.nextInt(30, 95) }.toMutableMap()
        levels[Skill.Attack] = combat(60)
        levels[Skill.Strength] = combat(65)
        levels[Skill.Defence] = combat(if (World.members) 50 else 72)
        levels[Skill.Constitution] = combat(60)
        levels[Skill.Prayer] = combat(45)
        levels[Skill.Summoning] = combat(45)
        levels[Skill.Ranged] = combat(50)
        levels[Skill.Magic] = combat(50)
        levels[Skill.Woodcutting] = rng.nextInt(maxOf(85, rules.int("woodcutting")), 99)
        levels[Skill.Firemaking] = rng.nextInt(maxOf(85, rules.int("firemaking")), 99)
        levels[Skill.Farming] = rng.nextInt(maxOf(65, rules.int("farming")), 99)

        val capeSkill = Skill.entries.random(rng)
        levels[capeSkill] = 99
        if (rng.nextBoolean() && levels.values.count { it == 99 } == 1) {
            val additional = Skill.entries.filter { it != capeSkill && it.ordinal > 6 && it != Skill.Summoning }.random(rng)
            levels[additional] = 99
        }
        val trimmed = levels.values.count { it == 99 } >= 2
        val cape = capeSkill.name.lowercase() + "_cape" + if (trimmed) "_t" else ""
        for ((skill, level) in levels) {
            val stored = if (skill == Skill.Constitution) level * 10 else level
            player.experience.set(skill, Level.experience(skill, stored))
            player.levels.set(skill, stored)
        }

        val defence = levels.getValue(Skill.Defence)
        val combatLevel = player.combatLevel
        val outfits = mutableListOf<List<String>>()
        // Pick a coherent outfit rather than independently rolling basic armour at every level.
        if (combatLevel < 95) {
            outfits.add(listOf("rune_full_helm", "rune_platebody", "rune_platelegs", "rune_boots"))
        }
        if (combatLevel < 110 && defence >= 50 && levels.getValue(Skill.Strength) >= 50) {
            outfits.add(listOf("granite_helm", "granite_body", "granite_legs", "rune_boots"))
        }
        if (defence >= 60) {
            outfits.add(listOf("dragon_med_helm", "dragon_platebody", "dragon_platelegs", "dragon_boots"))
            if (combatLevel >= 95 && combatLevel < 110) {
                outfits.add(listOf("helm_of_neitiznot", "fighter_torso", "dragon_platelegs", "dragon_boots"))
            }
            if (combatLevel >= 100) {
                outfits.add(listOf("dragon_full_helm", "dragon_platebody", "dragon_platelegs", "dragon_boots"))
                outfits.add(listOf("helm_of_neitiznot", "dragon_platebody", "dragon_plateskirt", "dragon_boots"))
            }
        }
        if (defence >= 70 && combatLevel >= 100) {
            outfits.add(listOf("torags_helm", "torags_platebody", "torags_platelegs", "dragon_boots"))
            outfits.add(listOf("dharoks_helm", "dharoks_platebody", "dharoks_platelegs", "dragon_boots"))
            outfits.add(listOf("guthans_helm", "guthans_platebody", "guthans_chainskirt", "dragon_boots"))
            if (combatLevel >= 110) {
                outfits.add(listOf("helm_of_neitiznot", "bandos_chestplate", "bandos_tassets", "dragon_boots"))
                outfits.add(listOf("torags_helm", "bandos_chestplate", "bandos_tassets", "bandos_boots"))
            }
        }
        // Prayer equipment is a deliberate choice even for an otherwise maxed combat build.
        if (combatLevel >= 95 && defence >= 60 && levels.getValue(Skill.Prayer) >= 43) {
            val helm = if (rng.nextBoolean()) "proselyte_sallet" else "helm_of_neitiznot"
            val legs = if (rng.nextBoolean()) "proselyte_cuisse" else "proselyte_tasset"
            outfits.add(listOf(helm, "proselyte_hauberk", legs, "dragon_boots"))
        }
        val hood = if (rng.nextBoolean()) "lumberjack_hat" else capeSkill.name.lowercase() + "_hood"
        val lumberjack = listOf("lumberjack_hat", "lumberjack_top", "lumberjack_legs", "lumberjack_boots")
        val skillers = mutableListOf(lumberjack, listOf(hood, "lumberjack_top", "lumberjack_legs", "lumberjack_boots"))
        if (levels.getValue(Skill.Agility) >= 90) {
            skillers.add(listOf(hood, "agile_top_2", "agile_legs_2", "boots_of_lightness"))
        }
        fun valid(outfit: List<String>) = outfit.all { id -> Item(id).isNotEmpty() && player.hasRequirements(Item(id)) }
        val combatOutfits = outfits.filter(::valid)
        val skilling = combatOutfits.isEmpty() || rng.nextInt(8) == 0
        val outfit = if (skilling) {
            skillers.filter(::valid).randomOrNull(rng) ?: lumberjack
        } else {
            combatOutfits.random(rng)
        }
        val slots = listOf(EquipSlot.Hat, EquipSlot.Chest, EquipSlot.Legs, EquipSlot.Feet)
        player.equipment.transaction {
            set(EquipSlot.Weapon.index, botItem("dragon_hatchet", 1))
            set(EquipSlot.Cape.index, botItem(cape, 1))
            for ((slot, id) in slots.zip(outfit)) {
                set(slot.index, botItem(id, 1))
            }
            val amulets = if (combatLevel >= 110) listOf("amulet_of_fury", "amulet_of_fury", "amulet_of_glory") else listOf("amulet_of_glory", "amulet_of_strength", "amulet_of_power")
            amulets.filter { player.hasRequirements(Item(it)) }.randomOrNull(rng)?.let { set(EquipSlot.Amulet.index, botItem(it, 1)) }
            val bracelets = if (combatLevel >= 110) listOf("regen_bracelet", "combat_bracelet") else listOf("combat_bracelet")
            bracelets.filter { player.hasRequirements(Item(it)) }.randomOrNull(rng)?.let { set(EquipSlot.Hands.index, botItem(it, 1)) }
        }
        player.inventory.add("tinderbox")
        player.inventory.add("shark", 4)
    }
}
