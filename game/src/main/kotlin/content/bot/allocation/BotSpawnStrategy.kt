package content.bot.allocation

import content.bot.Bot
import world.gregs.voidps.engine.data.Settings

/**
 * Strategy for how many bots spawn into a part of the world and which role each is given.
 */
sealed class BotSpawnStrategy(val config: BotSpawnConfig) {
    val id: String
        get() = config.id

    val count: Int
        get() = when {
            config.enabledSetting != null && !Settings[config.enabledSetting, false] -> 0
            config.countSetting != null -> Settings[config.countSetting, defaultCount()]
            else -> config.count
        }

    // Native compatibility for worlds configured before the Stealing Creation refill allocation was introduced.
    private fun defaultCount(): Int {
        if (id != "stealing_creation" && id != "stealing_creation_hard") {
            return config.count
        }
        val hard = Settings["stealingCreation.botDifficulty", "normal"] == "hard"
        if (hard != (id == "stealing_creation_hard")) {
            return 0
        }
        val fill = Settings["stealingCreation.botTeamSize", 16].coerceAtLeast(0) * 2
        return minOf(fill, Settings["bots.minigame.stealing_creation.max", fill].coerceAtLeast(0))
    }

    val spawnSeconds: Int
        get() = config.spawnSecondsSetting?.let { Settings[it, config.spawnSeconds] } ?: config.spawnSeconds

    /**
     * The role a newly spawned bot should be given considering the current [members], or null to let it pick activities freely.
     */
    abstract fun allocate(members: List<Bot>): BotRole?

    open fun role(id: String): BotRole? = null
}
