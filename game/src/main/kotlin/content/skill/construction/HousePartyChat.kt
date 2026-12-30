package content.skill.construction

import content.bot.bot
import content.bot.isBot
import content.skill.construction.House.Companion.houseOwner
import content.social.ignore.ignores
import world.gregs.voidps.engine.GameLoop
import world.gregs.voidps.engine.entity.World
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.character.player.name
import world.gregs.voidps.network.client.instruction.ChatPublic
import world.gregs.voidps.type.random

/** Hosting is a specific social context: acknowledge thanks from nearby guests, including other bots. */
object HousePartyChat {
    private val thanks = setOf("ty", "thanks", "thank you", "thx", "tyvm", "thankyou", "ty for hosting", "thanks for hosting", "thank you for hosting", "thx for hosting", "ty for the altar", "thanks for the altar")
    private val replies = listOf("yw", "np", "you're welcome", "anytime", "enjoy the house")

    internal fun isThanks(text: String, hostName: String): Boolean {
        val message = text.trim().lowercase().trimEnd('!', '.', '?').trim()
        val name = hostName.lowercase()
        return message in thanks || message.removePrefix("$name ").removeSuffix(" $name").trim() in thanks
    }

    /** True only for a guest's thanks directed at a nearby native POH bot host. */
    fun heard(speaker: Player, text: String): Boolean {
        val host = speaker.houseOwner() ?: return false
        if (host === speaker || !host.isBot || host.bot.role != "poh_host" || host.bot.allocation !in HousePartyBots.ALLOCATIONS ||
            host.tile.level != speaker.tile.level || host.tile.distanceTo(speaker.tile) > 6 || host.ignores(speaker) || speaker.ignores(host)
        ) return false
        if (!isThanks(text, host.name)) return false
        val tick = GameLoop.tick
        val key = "poh_last_thanks_${host.accountName}"
        if (tick < speaker[key, 0]) return true
        // Bot visitors mustn't drown out real guests; real guests have their own short per-host cooldown.
        if (speaker.isBot && tick < host["poh_next_bot_ack", 0]) return true
        speaker[key] = tick + 15
        if (speaker.isBot) host["poh_next_bot_ack"] = tick + 12
        World.queue("poh_host_ack_${host.accountName}_${speaker.accountName}", random.nextInt(1, 4)) {
            if (Players.findByAccount(host.accountName) !== host || speaker.houseOwner() !== host || host.tile.level != speaker.tile.level ||
                host.tile.distanceTo(speaker.tile) > 8
            ) return@queue
            host.instructions.trySend(ChatPublic(replies.random(random), 0))
        }
        return true
    }
}
