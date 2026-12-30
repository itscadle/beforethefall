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
    private val thanks = setOf("ty", "thanks", "thank you", "thank u", "thankyou", "thx", "thnx", "thanx", "tyvm", "tysm", "cheers")
    private val intensifiers = listOf(" so much", " very much", " a lot", " a bunch", " heaps", " tons")
    private val hosting = listOf(" for hosting", " for hosting us", " for the altar", " for the gilded altar", " for the lit altar", " for the house")
    private val punctuation = Regex("[,.!?]+")
    private val whitespace = Regex("\\s+")
    private val replies = listOf("yw", "np", "you're welcome", "anytime", "enjoy the house")

    private fun normalize(text: String) = text.lowercase().replace(punctuation, " ").replace(whitespace, " ").trim()

    internal fun isThanks(text: String, hostName: String): Boolean {
        val name = normalize(hostName)
        val message = normalize(text).removePrefix("$name ").removeSuffix(" $name").trim()
        val core = hosting.firstOrNull { message.endsWith(it) }?.let { message.removeSuffix(it) } ?: message
        return core in thanks || intensifiers.any { core.endsWith(it) && core.removeSuffix(it) in thanks }
    }

    private fun isHostDirected(text: String, hostName: String): Boolean {
        val message = normalize(text)
        val name = normalize(hostName)
        return message.startsWith("$name ") || message.endsWith(" $name") || hosting.any { message.endsWith(it) }
    }

    /** True only for a guest's thanks directed at a nearby native POH bot host. */
    fun heard(speaker: Player, text: String): Boolean {
        val host = speaker.houseOwner() ?: return false
        if (host === speaker || !host.isBot || host.bot.role != "poh_host" || host.bot.allocation !in HousePartyBots.ALLOCATIONS) return false
        if (!isThanks(text, host.name)) return false
        // A thanks specifically for hosting belongs to the host even when they're out of earshot.
        // In that case nobody replies, rather than a random visitor accepting the credit.
        if (host.tile.level != speaker.tile.level || host.tile.distanceTo(speaker.tile) > 6 || host.ignores(speaker) || speaker.ignores(host)) {
            return isHostDirected(text, host.name)
        }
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
