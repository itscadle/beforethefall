package world.gregs.voidps.engine.entity.character.player.equip

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap
import world.gregs.voidps.cache.config.data.StructDefinition
import world.gregs.voidps.cache.definition.data.EnumDefinition
import world.gregs.voidps.engine.data.definition.EnumDefinitions
import world.gregs.voidps.engine.data.definition.StructDefinitions

class AppearanceOverrides {

    private val maleMid: MutableMap<Int, Int> = Int2IntOpenHashMap(32)
    private val femaleMid: MutableMap<Int, Int> = Int2IntOpenHashMap(48)
    private val maleLow: MutableMap<Int, Int> = Int2IntOpenHashMap(32)
    private val femaleLow: MutableMap<Int, Int> = Int2IntOpenHashMap(48)

    fun hairMid(current: Int, male: Boolean): Int = (if (male) this.maleMid else femaleMid).getOrDefault(current, current) + 0x100

    fun hairLow(current: Int, male: Boolean): Int = if (male) {
        maleLow.getOrDefault(current, 0)
    } else {
        femaleLow.getOrDefault(current, 243)
    } + 0x100

    fun load() {
        load(EnumDefinitions.get("look_hair_male"), EnumDefinitions.get("look_hair_female"), StructDefinitions::getOrNull)
    }

    /** Allows cache-backed tools to use the same native appearance rules without a game world. */
    fun load(maleHair: EnumDefinition, femaleHair: EnumDefinition, structById: (Int) -> StructDefinition?) {
        load(maleMid, maleHair, "body_look_flat_mid", structById)
        load(femaleMid, femaleHair, "body_look_flat_mid", structById)
        load(maleLow, maleHair, "body_look_flat_low", structById)
        load(femaleLow, femaleHair, "body_look_flat_low", structById)
    }

    private fun load(map: MutableMap<Int, Int>, enum: EnumDefinition, key: String, structById: (Int) -> StructDefinition?) {
        for (value in enum.map?.values ?: return) {
            val structId = value as Int
            val struct = structById(structId) ?: continue
            val index: Int = struct.getOrNull("body_look_index") ?: continue
            val replacement: Int = struct.getOrNull(key) ?: continue
            map[index] = replacement
        }
    }
}
