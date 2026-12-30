package world.gregs.voidps.engine.data.definition

/**
 * NPC variants which represent the same world boss encounter.
 * Keep explicit aliases: unrelated bosses may legitimately have identical display names.
 */
object BossEncounters {
    private val nex = listOf("nex", "nex_soul_split", "nex_deflect_melee", "nex_wrath")

    fun canonicalId(id: String): String = if (id in nex) "nex" else id

    fun variantIds(id: String): List<String> = if (canonicalId(id) == "nex") nex else listOf(id)

    fun worldBosses(): List<Pair<String, String>> = NPCDefinitions.definitions
        .filter { it.getOrNull<Set<String>>("categories")?.contains("boss") == true }
        .map { canonicalId(it.stringId) to it.name }
        .distinctBy { it.first }
}
