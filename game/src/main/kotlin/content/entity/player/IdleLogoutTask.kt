package content.entity.player

import content.area.wilderness.daemonheim.DungeoneeringParty.Companion.inDungeoneering
import content.bot.isBot
import content.entity.combat.underAttack
import content.minigame.duel_arena.duel
import world.gregs.voidps.engine.GameLoop
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.data.AccountManager
import world.gregs.voidps.engine.data.Settings
import world.gregs.voidps.engine.data.Worlds
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.timer.toTicks
import java.util.concurrent.TimeUnit

/** Optional 634 input-idle logout, using the existing account logout path. */
class IdleLogoutTask(private val accounts: AccountManager, private val worlds: Worlds) : Runnable {

    override fun run() {
        val minutes = Settings["world.players.idleLogoutMinutes", 0]
        if (minutes <= 0) {
            return
        }
        val timeout = TimeUnit.MINUTES.toTicks(minutes.coerceAtMost(1440))
        for (player in Players) {
            if (player.client == null || player.isBot || player["logged_out", false] || GameLoop.tick - player.lastInputTick < timeout) {
                continue
            }
            // The time still elapses while fighting, but never use idling to evade the
            // existing combat, duel, cutscene or shared-dungeon logout restrictions.
            if (player.delayed || player.underAttack || player.duel?.active == true || (worlds.shared && player.inDungeoneering)) {
                continue
            }
            Script.launch { accounts.logout(player, safely = true, toLobby = true) }
        }
    }
}
