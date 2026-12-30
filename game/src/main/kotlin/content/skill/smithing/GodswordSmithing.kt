package content.skill.smithing

import content.entity.player.dialogue.type.statement
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.client.message
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.exp.exp
import world.gregs.voidps.engine.entity.character.player.skill.level.Level.has
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.inv.transact.operation.AddItem.add
import world.gregs.voidps.engine.inv.transact.operation.RemoveItem.remove

/**
 * Reforge the three Godsword shards in any order, two pieces per action.
 * https://2011.rs/kb/smithing_extra_features
 */
class GodswordSmithing : Script {

    private val shards = mapOf(
        "godsword_shard_1" to 1,
        "godsword_shard_2" to 2,
        "godsword_shard_3" to 4,
        "godsword_shards_1_and_2" to 3,
        "godsword_shards_1_and_3" to 5,
        "godsword_shards_2_and_3" to 6,
    )

    private val hilts = mapOf(
        "armadyl_hilt" to "armadyl_godsword",
        "bandos_hilt" to "bandos_godsword",
        "saradomin_hilt" to "saradomin_godsword",
        "zamorak_hilt" to "zamorak_godsword",
    )

    init {
        itemOnItem(hilts.keys.joinToString(","), "godsword_blade") { hilt, blade, hiltSlot, bladeSlot ->
            val sword = hilts[hilt.id] ?: return@itemOnItem
            if (hiltSlot == bladeSlot || inventory[hiltSlot] != hilt || inventory[bladeSlot] != blade || hilt.def.noted || hilt.def.lent || blade.def.noted || blade.def.lent) {
                return@itemOnItem
            }
            val success = inventory.transaction {
                remove(hiltSlot, hilt.id)
                remove(bladeSlot, blade.id)
                add(sword)
            }
            if (success) {
                message("You attach the hilt to the godsword blade.")
            }
        }

        itemOption("Dismantle", hilts.values.joinToString(",")) { (sword, slot) ->
            val hilt = hilts.entries.firstOrNull { it.value == sword.id }?.key ?: return@itemOption
            if (inventory[slot] != sword || sword.def.noted || sword.def.lent) {
                return@itemOption
            }
            if (inventory.spaces < 1) {
                message("You need one free inventory space to dismantle the godsword.")
                return@itemOption
            }
            val success = inventory.transaction {
                remove(slot, sword.id)
                add("godsword_blade")
                add(hilt)
            }
            if (success) {
                message("You dismantle the godsword blade from the hilt.")
            }
        }

        itemOnObjectOperate(shards.keys.joinToString(","), "anvil*") { (_, item) ->
            val first = shards.getValue(item.id)
            val second = shards.entries.firstOrNull { (id, mask) -> first and mask == 0 && inventory.contains(id) }
            if (second == null) {
                statement("You need another different godsword shard to reforge the blade.")
                return@itemOnObjectOperate
            }
            if (!has(Skill.Smithing, 80, message = true)) {
                return@itemOnObjectOperate
            }
            if (!hasHammer()) {
                statement("You need a hammer to work the metal with.")
                return@itemOnObjectOperate
            }
            val result = when (first or second.value) {
                3 -> "godsword_shards_1_and_2"
                5 -> "godsword_shards_1_and_3"
                6 -> "godsword_shards_2_and_3"
                7 -> "godsword_blade"
                else -> return@itemOnObjectOperate
            }
            anim(hammerAnimation("smith_item", "15121"))
            delay(4)
            if (!hasHammer() || !has(Skill.Smithing, 80, message = false)) {
                return@itemOnObjectOperate
            }
            val success = inventory.transaction {
                remove(item.id)
                remove(second.key)
                add(result)
            }
            if (success) {
                exp(Skill.Smithing, 100.0)
                message("You forge the godsword shards together.")
            }
        }
    }
}
