package content.skill.construction

import content.bot.bot
import content.bot.chat.api.Persona
import content.bot.isBot
import content.entity.combat.Target
import content.entity.combat.damageDealers
import content.skill.construction.House.Companion.houseBase
import content.skill.construction.House.Companion.houseOwner
import content.skill.construction.HouseGrid.roomZone
import content.social.ignore.ignores
import world.gregs.voidps.engine.GameLoop
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.entity.World
import world.gregs.voidps.engine.entity.character.mode.combat.CombatMovement
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.character.player.name
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.obj.GameObject
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.network.client.instruction.ChatPublic
import world.gregs.voidps.type.random

/** Actual native misses, special attacks and deaths supply contextual combat banter. */
class HousePartyCombatChat : Script {
    private val combatStyles = setOf("melee", "stab", "slash", "crush", "range", "magic")

    init {
        combatDamage { (source, type, damage, _, _, special) ->
            if (source is Player && damage <= 0 && type in combatStyles) {
                HousePartyChat.missed(this, source, special)
            }
        }
        playerDeath {
            val killer = damageDealers.maxByOrNull { it.value }?.key as? Player ?: return@playerDeath
            HousePartyChat.knockout(killer, this)
        }
    }
}

/** Hosting is a specific social context: acknowledge thanks from nearby guests, including other bots. */
object HousePartyChat {
    private val thanks = setOf("ty", "thanks", "thank you", "thank u", "thankyou", "thx", "thnx", "thanx", "tyvm", "tysm", "cheers")
    private val intensifiers = listOf(" so much", " very much", " a lot", " a bunch", " heaps", " tons")
    private val hosting = listOf(" for hosting", " for hosting us", " for the altar", " for the gilded altar", " for the lit altar", " for the house")
    private val punctuation = Regex("[,.!?]+")
    private val whitespace = Regex("\\s+")
    private val replies = listOf(
        "yw", "np", "you're welcome", "anytime", "enjoy the house", "no worries mate", "gl with prayer", "happy to help", "np at all",
        "have fun", "thanks for coming", "all good", "you're most welcome", "cheers for visiting", "gl on the levels", "make yourself at home",
        "hope you enjoy it", "np man", "it's all good", "always welcome here",
    )
    private val prayer = listOf(
        "gilded altar is so worth it", "finally getting somewhere with prayer", "so many bones lol", "prayer takes ages", "love the lit altar",
        "this is so much quicker", "back for another inv", "gotta keep training", "this house is nice", "wish i had 99 con", "could use a break soon",
        "gratz to anyone levelling", "bones are expensive lol", "trying to get my prayer up", "beats burying them", "nice turnout today",
        "reckon i'll do another trip", "one inv at a time", "this altar saves so much time", "nice place to train", "gl with prayer guys",
    )
    private val prayerNearlyDone = listOf("few bones left", "almost done this inv", "last few then banking", "nearly time for another trip", "just a couple more", "back to the bank soon")
    private val gratitude = listOf("ty for hosting", "thanks for the altar", "tysm for hosting", "cheers for the house", "thanks for hosting us", "thank u for the lit altar", "tyvm for hosting", "thx for the gilded altar")
    private val social = listOf(
        "nice house", "these thrones are awesome", "quite a party here", "love the dungeon", "anyone going downstairs?", "anyone going down?",
        "who's fighting down there?", "anyone for a fight?", "watch out for the trapdoor lol", "could sit here all day", "this is pretty chill", "house parties ftw",
        "wonder how long this house took to build", "nice place to hang out", "those chairs look expensive", "don't pull the lever lol", "might have a look round",
        "anyone tried the combat ring?", "never know when that lever is gonna go", "good crowd today", "imagine having a house this big",
    )
    private val compliments = listOf("nice hit", "nice one", "good hit", "well played", "that hurt lol", "oof", "decent hit mate", "you got me there", "did not see that coming")
    private val openings = listOf("gl", "good luck", "ready?", "lets see what you got", "give it your best shot", "come on then", "show me what you got", "bring it on", "let's have a fair fight")
    private val friendly = listOf("this is fun lol", "good fight so far", "you're pretty good", "not going easy on me eh", "nice gear", "close fight", "let's keep going", "this is a decent fight", "not bad at all", "still going lol", "we could be here a while", "giving me a run for my money")
    private val cheeky = listOf(
        "is that all u got", "ur gonna have to try harder lol", "l0l nice try", "come at me then", "u call that pking?", "whats taking u so long",
        "thought u were good", "get some practice mate", "try hitting me next time", "wake me up when u hit", "ur in for it now", "dont start crying yet",
    )
    private val cockyOpenings = listOf("1v1 me then", "this should be easy lol", "come on noob", "hope ur ready", "lets see those skills then", "dont run now")
    private val cockyWinning = listOf("nearly had u there", "running out of hp eh", "go on keep trying l0l", "ur on the ropes now", "any last words?", "this is getting too easy", "not looking so confident now")
    private val missTaunts = listOf("nice 0 l0l", "0/10 aim", "nice hit mate", "u missed lol", "hit me already", "all that for a 0?", "was that meant to hit?", "0 nice one")
    private val specTaunts = listOf("nice spec l0l", "all that spec for a 0?", "0 spec lol", "wasted that spec didnt u", "that spec was terrible", "big spec mate")
    private val knockouts = listOf("sit", "sit down mate", "l0l gf", "better luck next time", "ez", "next", "back for round 2?", "who's next?")
    private val retorts = listOf("1v1 me then", "all talk lol", "come prove it", "talk is cheap mate", "u first l0l", "says you", "less typing more fighting", "nice ego", "keep dreaming", "show us how its done then")
    private val friendlyRetorts = listOf("lol come fight then", "guess we'll find out", "gl then mate", "go on show us", "we'll see", "haha ur brave")
    private val directTaunts = setOf(
        "noob", "nub", "n00b", "trash", "ez", "easy", "sit", "sit down", "you suck", "u suck", "ur trash", "youre trash", "you're trash",
        "you are trash", "u are trash", "you guys are trash", "u guys are trash", "you lot are trash", "all of you suck", "learn to pk", "learn to fight",
        "get good", "git gud", "get gud", "1v1 me", "1v1 me then", "bad pker", "nice 0", "nice spec lol", "nice spec l0l", "you cant hit", "u cant hit", "cant hit me",
    )

    private fun pvpArea(player: Player) = player["house_ring", ""] == "combat" || player["house_dungeon_pvp", false]

    internal fun isCombatTaunt(text: String): Boolean {
        val message = normalize(text)
        return message in directTaunts || message.removeSuffix(" lol").removeSuffix(" l0l").trim() in directTaunts
    }

    private fun groupTaunt(text: String): Boolean = normalize(text).removeSuffix(" lol").removeSuffix(" l0l") in setOf("you guys are trash", "u guys are trash", "you lot are trash", "all of you suck")

    internal fun missed(player: Player, attacker: Player, special: Boolean) {
        if (player === attacker || player.dead || attacker.dead || !member(player) || !pvpArea(player)) return
        val persona = Persona.of(player.accountName)
        if (persona.friendliness >= 0.45f || random.nextInt(if (special) 2 else 4) != 0) return
        combatEvent(player, attacker, if (special) specTaunts else missTaunts)
    }

    internal fun knockout(killer: Player, victim: Player) {
        if (killer === victim || killer.dead || !member(killer) || !pvpArea(killer)) return
        val persona = Persona.of(killer.accountName)
        if (random.nextFloat() > persona.chattiness) return
        combatEvent(killer, victim, if (persona.friendliness < 0.45f) knockouts else listOf("gf", "good fight", "rematch?", "nice fight"))
    }

    private fun combatEvent(player: Player, other: Player, lines: List<String>) {
        if (!member(player) || !pvpArea(player) || !pvpArea(other) || !near(player, other) || player.tile.zone != other.tile.zone) return
        val host = player.houseOwner() ?: return
        if (other.houseOwner() !== host) return
        val tick = GameLoop.tick
        val room = "poh_room_chat_${player.tile.zone.tile.id}"
        if (tick < player["poh_next_talk", 0] || tick < host[room, 0]) return
        player["poh_next_talk"] = tick + 35 + random.nextInt(45)
        host[room] = tick + 10 + random.nextInt(8)
        player.instructions.trySend(ChatPublic(varied(host, player, "combat", lines), 0))
    }

    private val wounded = listOf("ouch lol", "this could go badly", "don't count me out yet", "getting a bit close now", "uh oh", "alright i'm in trouble", "not looking good for me", "hang on a sec lol", "this is getting tense", "you've got me worried")
    private val winning = listOf("getting close now", "how much hp you got left?", "still with me?", "not over yet", "you hanging in there?", "almost had you", "don't give up yet", "you can still turn it round")

    private fun member(player: Player): Boolean = player.isBot && player.bot.role in setOf("poh_guest", "poh_social") && player.bot.allocation in HousePartyBots.ALLOCATIONS

    private fun near(first: Player, second: Player): Boolean = first.tile.level == second.tile.level && first.tile.distanceTo(second.tile) <= 6 && !first.ignores(second) && !second.ignores(first)

    private fun varied(host: Player, player: Player, context: String, lines: List<String>): String {
        val key = "poh_recent_$context"
        val recent = host.get<List<String>>(key) ?: emptyList()
        val previous = player.get<String>("poh_last_$context")
        val choices = lines.filter { it !in recent && it != previous }.ifEmpty { lines.filter { it != previous }.ifEmpty { lines } }
        val line = choices.random(random)
        host[key] = (recent + line).takeLast((lines.size - 2).coerceIn(1, 12))
        player["poh_last_$context"] = line
        return line
    }

    private fun opponent(player: Player, host: Player): Player? {
        if (!pvpArea(player)) return null
        val target = (player.mode as? CombatMovement)?.target as? Player ?: return null
        return target.takeIf { !it.dead && it.houseOwner() === host && near(player, it) && Target.attackable(player, it, message = false) }
    }

    /** Native activity-aware speech; rendering and public chat still use the ordinary packet. */
    internal fun ambient(player: Player, host: Player, training: Boolean, seated: Boolean): String? {
        val tick = GameLoop.tick
        if (player.houseOwner() !== host || tick < player["poh_next_talk", 0]) return null
        val target = opponent(player, host)
        if (target == null && !training && !seated) return null
        val room = "poh_room_chat_${player.tile.zone.tile.id}"
        if (tick < host[room, 0]) return null
        val persona = Persona.of(player.accountName)
        if (random.nextFloat() > persona.chattiness) {
            player["poh_next_talk"] = tick + 12 + random.nextInt(25)
            return null
        }
        val context: String
        val lines: List<String>
        if (target != null) {
            val newOpponent = player.get<String>("poh_chat_opponent") != target.accountName
            val hp = player.levels.getPercent(Skill.Constitution)
            val otherHp = target.levels.getPercent(Skill.Constitution)
            val previousHp = if (newOpponent) hp else player["poh_chat_previous_hp", hp]
            player["poh_chat_previous_hp"] = hp
            context = "combat"
            lines = when {
                newOpponent -> if (persona.friendliness < 0.45f) openings + cockyOpenings else openings + friendly
                hp < 30.0 -> wounded
                previousHp - hp >= 12.0 -> compliments
                otherHp < 30.0 -> if (persona.friendliness < 0.45f) cockyWinning else winning
                persona.friendliness < 0.45f -> cheeky
                persona.friendliness < 0.65f -> friendly + cheeky
                else -> friendly
            }
            player["poh_chat_opponent"] = target.accountName
            player["poh_next_talk"] = tick + 35 + random.nextInt(65)
            host[room] = tick + 10 + random.nextInt(12)
        } else if (seated) {
            context = "social"
            lines = social
            player["poh_next_talk"] = tick + 85 + random.nextInt(100)
            host[room] = tick + 18 + random.nextInt(15)
        } else {
            context = "prayer"
            val bones = player.inventory.count("dragon_bones")
            val canThank = player.tile.zone == host.tile.zone && near(player, host) && tick >= player["poh_next_gratitude", 0] && random.nextInt(5) == 0
            lines = when {
                canThank -> gratitude
                bones in 1..5 -> prayerNearlyDone + prayer
                else -> prayer
            }
            if (canThank) player["poh_next_gratitude"] = tick + 1000 + random.nextInt(500)
            player["poh_next_talk"] = tick + 120 + random.nextInt(160)
            host[room] = tick + 22 + random.nextInt(20)
        }
        val line = varied(host, player, context, lines)
        if (seated && line.endsWith("?")) player["poh_question_until"] = tick + 50
        return line
    }

    private fun replyToGuest(speaker: Player, host: Player, text: String): Boolean {
        val message = normalize(text)
        val botOpening = speaker.isBot && member(speaker) && (message in setOf("gl", "good luck", "ready", "nice hit", "nice spec", "anyone going downstairs", "anyone going down", "anyone for a fight", "anyone tried the combat ring"))
        // Bot-to-bot responses are restricted to genuine openings; replies cannot start a recursive loop.
        if (speaker.isBot && !botOpening) return false
        val groupChallenge = !speaker.isBot && !speaker.dead && pvpArea(speaker) && groupTaunt(message)
        val nearby = mutableListOf<Player>()
        Players.forEachNear(speaker.tile, 6) {
            if (it !== speaker && !it.dead && member(it) && it.houseOwner() === host && near(it, speaker)) nearby.add(it)
        }
        val base = host.houseBase() ?: return false
        fun socialGuest(player: Player) = player.tile.zone == speaker.tile.zone && (player.get<GameObject>("house_seat") != null || (player.bot.role == "poh_social" && player.tile.zone == roomZone(base, HousePartyLayout.throne)))
        val socialGuests = nearby.filter(::socialGuest)
        val named = nearby.firstOrNull { message.startsWith(normalize(it.name) + " ") || message.endsWith(" " + normalize(it.name)) }
        val target = named
            ?: nearby.firstOrNull { opponent(it, host) === speaker || opponent(speaker, host) === it }
            ?: nearby.filter { groupChallenge && it.tile.zone == speaker.tile.zone && opponent(it, host) != null }.minByOrNull { it.tile.distanceTo(speaker.tile) }
            ?: socialGuests.filter { it["poh_question_until", 0] > GameLoop.tick }.maxByOrNull { it["poh_question_until", 0] }
            ?: socialGuests.let { guests -> if (botOpening) guests.randomOrNull(random) else guests.minByOrNull { it.tile.distanceTo(speaker.tile) } }
            ?: nearby.filter { it.tile.zone == speaker.tile.zone && it.tile.zone == roomZone(base, HousePartyLayout.chapel) }.minByOrNull { it.tile.distanceTo(speaker.tile) }
            ?: return false
        val body = message.removePrefix(normalize(target.name) + " ").removeSuffix(" " + normalize(target.name)).trim()
        val tokens = body.split(" ")
        val fighting = opponent(target, host) === speaker || opponent(speaker, host) === target
        val combatChallenge = !speaker.isBot && !speaker.dead && pvpArea(speaker) && pvpArea(target) && target.tile.zone == speaker.tile.zone && (fighting || named === target || groupChallenge) && isCombatTaunt(body)
        val seated = socialGuest(target)
        val lines = when {
            combatChallenge -> if (Persona.of(target.accountName).friendliness < 0.65f) retorts else friendlyRetorts
            fighting && body in setOf("gl", "good luck", "gl mate", "ready") -> listOf("gl to you too", "thanks mate", "let's go", "you too :) ", "good luck as well")
            fighting && body in setOf("nice hit", "nice spec", "nice", "well played", "good hit") -> listOf("ty mate", "cheers mate", "got lucky lol", "thanks :) ", "you're not bad yourself")
            fighting && body in setOf("gf", "good fight", "gg", "nice fight") -> listOf("gf mate", "good fight", "well played", "that was fun", "gf :) ")
            seated && tokens.any { it in setOf("yes", "yeah", "yep", "sure", "down", "downstairs", "dungeon", "going", "come", "lets", "let's", "fight", "ring") } -> listOf("watch out for the cage lol", "have fun down there", "might go down in a bit", "good luck down there", "don't get stuck in the cage", "the dungeon is pretty fun")
            seated && tokens.any { it in setOf("no", "nah", "nope", "chill", "chilling", "sit", "sitting") } -> listOf("fair enough", "same here tbh", "nice to just chill", "no rush", "these seats are pretty comfy")
            seated && (tokens.any { it in setOf("hi", "hey", "hello", "sup", "yo", "heya", "howdy") } || body in setOf("how are you", "how's it going", "how are you doing")) -> listOf("hey mate", "hiya", "hello :) ", "sup", "hey how's it going")
            target.tile.zone == roomZone(base, HousePartyLayout.chapel) && ("prayer" in tokens || "pray" in tokens) && tokens.any { it in setOf("lvl", "level", "lev", "lv") } -> listOf("${target.levels.getMax(Skill.Prayer)} prayer atm", "prayer is ${target.levels.getMax(Skill.Prayer)}", "im ${target.levels.getMax(Skill.Prayer)} prayer")
            else -> return false
        }
        val tick = GameLoop.tick
        if (botOpening && (Players.any { !it.isBot && it.houseOwner() === host && near(speaker, it) } || tick < host["poh_next_bot_reply", 0])) return true
        if (tick < target["poh_next_reply", 0] || (combatChallenge && tick < speaker["poh_next_combat_reply", 0])) return true
        if (combatChallenge) speaker["poh_next_combat_reply"] = tick + 20
        if (botOpening) host["poh_next_bot_reply"] = tick + 18
        target["poh_next_reply"] = tick + if (combatChallenge) 20 else 7
        target.clear("poh_question_until")
        target["poh_next_talk"] = maxOf(target["poh_next_talk", 0], tick + 30)
        World.queue("poh_guest_reply_${target.accountName}", random.nextInt(2, 5)) {
            if (Players.findByAccount(target.accountName) === target && target.houseOwner() === host && speaker.houseOwner() === host && near(target, speaker)) {
                if (!combatChallenge || (!target.dead && !speaker.dead && pvpArea(target) && pvpArea(speaker) && target.tile.zone == speaker.tile.zone)) {
                    target.instructions.trySend(ChatPublic(varied(host, target, "reply", lines).trim(), 0))
                }
            }
        }
        return true
    }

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
        if (!isThanks(text, host.name)) return replyToGuest(speaker, host, text)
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
            if (Players.findByAccount(host.accountName) !== host ||
                speaker.houseOwner() !== host ||
                host.tile.level != speaker.tile.level ||
                host.tile.distanceTo(speaker.tile) > 8
            ) {
                return@queue
            }
            host.instructions.trySend(ChatPublic(varied(host, host, "ack", replies), 0))
        }
        return true
    }
}
