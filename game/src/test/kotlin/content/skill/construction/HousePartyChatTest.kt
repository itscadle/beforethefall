package content.skill.construction

import WorldTest
import content.bot.Bot
import content.bot.BotManager
import content.bot.behaviour.BehaviourFrame
import content.bot.behaviour.BotGameWorld
import content.bot.behaviour.action.BotPohHosting
import content.bot.chat.api.Persona
import content.entity.combat.hit.directHit
import content.quest.instance
import content.quest.joinInstance
import content.skill.construction.House.Companion.arrival
import content.skill.construction.House.Companion.houseBase
import content.skill.construction.House.Companion.leaveHouse
import content.skill.construction.HouseGrid.roomZone
import content.social.chat.ChatHistory
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.data.definition.Tables
import world.gregs.voidps.engine.entity.character.mode.combat.CombatMovement
import world.gregs.voidps.engine.entity.character.move.tele
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.get
import world.gregs.voidps.network.client.instruction.ChatPublic
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HousePartyChatTest : WorldTest() {
    @Test
    fun `Combat taunts are recognized narrowly and ordinary social chatter is not an insult`() {
        listOf("You guys are trash!", "u suck", "Nice spec l0l", "sit", "1v1 me then", "get good lol").forEach {
            assertTrue(HousePartyChat.isCombatTaunt(it), it)
        }
        listOf("where is the trash", "nice spec", "good fight", "lets sit on the bench", "safing much", "thanks for hosting").forEach {
            assertFalse(HousePartyChat.isCombatTaunt(it), it)
        }
    }

    @Test
    fun `A live player's group taunt receives one actual combat retort without inviting a chat loop`() {
        val host = member("poh_host", "banterhost")
        val guest = member("poh_guest", cockyName())
        val opponent = member("poh_guest", "banterother")
        val human = createPlayer(Tables.tile("house_locations.rimmington.exit"), "banterhuman")
        try {
            act(host)
            act(guest)
            act(opponent)
            val instance = assertNotNull(host.player.instance())
            human.joinInstance(instance)
            human.tele(human.arrival(host.player, instance))
            val zone = roomZone(assertNotNull(host.player.houseBase()), HousePartyLayout.dungeonRing)
            for ((index, player) in listOf(guest.player, opponent.player, human).withIndex()) {
                player.tele(zone.tile.add(3 + index, 3))
                player["house_dungeon_pvp"] = true
                player["house_ring"] = "combat"
                player["in_pvp"] = true
                player.options.set(1, "Attack")
                player.levels.set(Skill.Constitution, 990)
            }
            guest.player.mode = CombatMovement(guest.player, opponent.player)
            val before = ChatHistory.recent(guest.player.accountName).size
            BotGameWorld().execute(human, ChatPublic("You guys are trash", 0))
            BotGameWorld().execute(human, ChatPublic("You guys are trash", 0))
            tick(8)
            assertEquals(before + 1, ChatHistory.recent(guest.player.accountName).size)
            assertEquals("1v1 me then", guest.player.get<String>("poh_last_reply"))
            assertFalse(HousePartyChat.heard(guest.player, "1v1 me then"), "Native bot retorts must not trigger bot-to-bot retaliation loops.")
        } finally {
            human.leaveHouse()
            cleanup(opponent)
            cleanup(guest)
            cleanup(host)
        }
    }

    @Test
    fun `Real missed specials and credited combat ring deaths can prompt contextual banter`() {
        val host = member("poh_host", "eventhost")
        val guest = member("poh_guest", cockyName())
        val human = createPlayer(Tables.tile("house_locations.rimmington.exit"), "eventhuman")
        try {
            act(host)
            act(guest)
            val instance = assertNotNull(host.player.instance())
            human.joinInstance(instance)
            human.tele(human.arrival(host.player, instance))
            val zone = roomZone(assertNotNull(host.player.houseBase()), HousePartyLayout.groundRing)
            for ((index, player) in listOf(guest.player, human).withIndex()) {
                player.tele(zone.tile.add(3 + index, 3))
                player["house_ring"] = "combat"
                player["in_pvp"] = true
                player.options.set(1, "Attack")
            }
            val room = "poh_room_chat_${zone.tile.id}"
            guest.player.clear("poh_next_talk")
            host.player.clear(room)
            guest.player.directHit(human, -1, "slash", special = true)
            assertEquals("nice spec l0l", guest.player.get<String>("poh_last_combat"))
            guest.player.clear("poh_next_talk")
            host.player.clear(room)
            human["house_ring_exit"] = zone.tile.add(3, 1)
            human.levels.set(Skill.Constitution, 10)
            human.directHit(guest.player, 10, "slash")
            assertTrue(human.dead)
            assertEquals("sit", guest.player.get<String>("poh_last_combat"))
            tick(8)
            assertFalse(human.dead)
        } finally {
            human.leaveHouse()
            cleanup(guest)
            cleanup(host)
        }
    }

    private fun cockyName() = (0..100).map { "banter$it" }.first { Persona.of(it).friendliness < 0.45f }

    private fun member(role: String, name: String): Bot {
        val player = createPlayer(Tables.tile("house_locations.rimmington.exit"), name)
        val bot = Bot(player)
        player["bot"] = bot
        bot.allocation = "poh_hosting_rimmington"
        bot.role = role
        player["bot_allocation"] = bot.allocation!!
        get<BotManager>().add(bot)
        bot.pinned = "poh_hosting"
        get<BotManager>().assign(bot, "poh_hosting")
        return bot
    }

    private fun cleanup(bot: Bot) {
        bot.player.leaveHouse()
        get<BotManager>().remove(bot)
    }

    private fun act(bot: Bot) {
        val activity = assertNotNull(get<BotManager>().activity("poh_hosting"))
        BotPohHosting.update(bot, BotGameWorld(), BehaviourFrame(activity))
    }
}
