package world.gregs.voidps.engine.data

import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.data.exchange.ExchangeOffer
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.chat.clan.ClanRank
import world.gregs.voidps.type.Tile
import kotlin.test.assertEquals

internal class PlayerSaveTest {

    @Test
    fun `Snapshot uses a temporary activity return tile without moving the player`() {
        val player = Player(tile = Tile(6520, 80, 1))
        val exit = Tile(2953, 3224)
        player.saveTile = exit

        assertEquals(exit, player.copy().toPlayer().tile)
        assertEquals(Tile(6520, 80, 1), player.tile)
        player.saveTile = null
        assertEquals(player.tile, player.copy().tile)
    }

    @Test
    fun `Snapshot doesn't share the player's friends`() {
        val player = Player(accountName = "name")
        player.friends["first"] = ClanRank.Friend

        val save = player.copy()
        player.friends["second"] = ClanRank.Friend

        assertEquals(mapOf("first" to ClanRank.Friend), save.friends, "Snapshot changed after the player edited their friends list")
    }

    @Test
    fun `Snapshot doesn't share the player's exchange offers`() {
        val player = Player(accountName = "name")
        player.offers[0] = ExchangeOffer(id = 1, item = "coins", amount = 10, price = 5)

        val save = player.copy()
        player.offers[0].completed = 7

        assertEquals(0, save.offers[0].completed, "Snapshot changed after the player's offer progressed")
    }
}
