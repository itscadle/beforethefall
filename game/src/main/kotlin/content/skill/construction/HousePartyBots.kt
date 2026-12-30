package content.skill.construction

import content.bot.BotCommands
import content.bot.BotManager
import content.bot.allocation.BotSpawns
import content.bot.bot
import content.bot.isBot
import content.skill.construction.House.Companion.leaveHouse
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.data.AccountManager
import world.gregs.voidps.engine.entity.World
import world.gregs.voidps.engine.get
import world.gregs.voidps.engine.timer.Timer

/** Optional hosting parties use the standard world tick and bot account allocator. */
class HousePartyBots : Script {
    init {
        worldTimerStart(TIMER) { 10 }
        worldSpawn { startIfEnabled() }
        settingsReload { startIfEnabled() }
        worldTimerTick(TIMER) {
            val manager = get<BotManager>()
            for (id in ALLOCATIONS) {
                val desired = BotSpawns.getOrNull(id)?.count?.coerceIn(0, 60) ?: 0
                val members = manager.bots.filter { it.allocation == id }
                val pending = BotCommands.requested(id)
                if (desired == 0 || members.size + pending > desired) {
                    BotCommands.cancelRequests(id)
                }
                if (members.size + pending < desired) {
                    BotCommands.request(id, desired - members.size - pending)
                }
                // Retire guests first, then advertisers and the host last.
                members.sortedBy {
                    if (it.role == "poh_social") {
                        -1
                    } else if (it.role == "poh_host") {
                        2
                    } else if (it.role == "poh_advertiser") {
                        1
                    } else {
                        0
                    }
                }
                    .take((members.size - desired).coerceAtLeast(0))
                    .forEach { bot ->
                        if (manager.remove(bot)) {
                            bot.player.leaveHouse()
                            Script.launch { get<AccountManager>().logout(bot.player, true) }
                        }
                    }
            }
            if (ALLOCATIONS.none { (BotSpawns.getOrNull(it)?.count ?: 0) > 0 } &&
                manager.bots.none { it.allocation in ALLOCATIONS } &&
                ALLOCATIONS.none { BotCommands.requested(it) > 0 }
            ) {
                Timer.CANCEL
            } else {
                Timer.CONTINUE
            }
        }
        playerDeath {
            if (isBot && bot.allocation in ALLOCATIONS) {
                it.dropItems = false
                clear("poh_visit_until")
                clear("poh_trap_visit")
            }
        }
    }

    private fun startIfEnabled() {
        if (ALLOCATIONS.any { (BotSpawns.getOrNull(it)?.count ?: 0) > 0 } && !World.timers.contains(TIMER)) {
            World.timers.start(TIMER)
        }
    }

    companion object {
        val ALLOCATIONS = listOf("poh_hosting_yanille", "poh_hosting_rimmington")
        private const val TIMER = "poh_hosting_bots"
    }
}
