package content.area.kandarin.yanille

import WorldTest
import content.bot.behaviour.navigation.NavigationGraph
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import objectOption
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.client.ui.dialogue
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.level.Level
import world.gregs.voidps.engine.entity.obj.GameObjects
import world.gregs.voidps.engine.entity.obj.ObjectShape
import world.gregs.voidps.network.login.protocol.encode.npcDialogueHead
import world.gregs.voidps.type.Tile
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MagicGuildDoorTest : WorldTest() {
    @Test
    fun `Boosted player crosses and both guild doors close`() {
        val tile = Tile(4000, 4000)
        val player = createPlayer(tile.addX(-1))
        player.experience.set(Skill.Magic, Level.experience(63))
        player.levels.set(Skill.Magic, 66)
        val door = createObject("magic_guild_door_closed", tile, ObjectShape.WALL_STRAIGHT, 0)
        createObject("magic_guild_door_2_closed", tile.addY(1), ObjectShape.WALL_STRAIGHT, 0)
        player.objectOption(door, "Open")
        tick(8)
        assertEquals(tile, player.tile)
        assertNotNull(GameObjects.findOrNull(tile, "magic_guild_door_closed"))
        assertNotNull(GameObjects.findOrNull(tile.addY(1), "magic_guild_door_2_closed"))
    }

    @Test
    fun `Insufficient Magic leaves player outside and doors closed`() {
        val tile = Tile(4000, 4000)
        val start = tile.addX(-1)
        val player = createPlayer(start)
        val door = createObject("magic_guild_door_closed", tile, ObjectShape.WALL_STRAIGHT, 0)
        createObject("magic_guild_door_2_closed", tile.addY(1), ObjectShape.WALL_STRAIGHT, 0)
        player.objectOption(door, "Open")
        tick(8)
        assertEquals(start, player.tile)
        assertNotNull(GameObjects.findOrNull(tile, "magic_guild_door_closed"))
        assertNotNull(GameObjects.findOrNull(tile.addY(1), "magic_guild_door_2_closed"))
        assertTrue(player.dialogue?.startsWith("dialogue_npc_chat") == true)
    }

    @Test
    fun `Both stock guild entrances refuse low Magic with Wizard Distentor dialogue`() {
        mockkStatic("world.gregs.voidps.network.login.protocol.encode.InterfaceEncodersKt")
        try {
            for ((outside, _) in entrances) {
                val (player, client) = createClient("guild" + outside.x, outside)
                val door = assertNotNull(GameObjects.findOrNull(outside, "magic_guild_door_2_closed"))
                player.levels.set(Skill.Magic, 65)
                player.objectOption(door, "Open")
                tick(8)
                assertEquals(outside, player.tile)
                assertTrue(player.dialogue?.startsWith("dialogue_npc_chat") == true)
                verify { client.npcDialogueHead(any(), 462) }
                assertNotNull(GameObjects.findOrNull(outside, "magic_guild_door_2_closed"))
            }
        } finally {
            unmockkStatic("world.gregs.voidps.network.login.protocol.encode.InterfaceEncodersKt")
        }
    }

    @Test
    fun `Both stock guild doors allow exit after Magic boost expires`() {
        for ((outside, inside) in entrances) {
            val player = createPlayer(inside)
            player.levels.set(Skill.Magic, 63)
            val door = assertNotNull(GameObjects.findOrNull(outside, "magic_guild_door_2_closed"))
            player.objectOption(door, "Open")
            tick(8)
            assertEquals(outside, player.tile)
            assertNull(player.dialogue)
            assertNotNull(GameObjects.findOrNull(outside, "magic_guild_door_2_closed"))
        }
    }

    @Test
    fun `Bot routes require current Magic 66 to enter either side but never trap a player inside`() {
        val graph = NavigationGraph.loadGraph(listOf("../data/area/kandarin/yanille/yanille.nav-edges.toml"), emptyList())
        fun node(tile: Tile) = (1 until graph.nodeCount).single { graph.tile(it) == tile }
        val player = createPlayer(entrances.first().first)
        player.experience.set(Skill.Magic, Level.experience(63))
        player.levels.set(Skill.Magic, 65)
        for ((outside, inside) in entrances) {
            assertFalse(graph.find(player, mutableListOf(), NavigationGraph.Node(node(outside)), node(inside)))
            assertTrue(graph.find(player, mutableListOf(), NavigationGraph.Node(node(inside)), node(outside)))
        }
        player.levels.set(Skill.Magic, 66)
        for ((outside, inside) in entrances) {
            assertTrue(graph.find(player, mutableListOf(), NavigationGraph.Node(node(outside)), node(inside)))
        }
    }

    private val entrances = listOf(Tile(2597, 3088) to Tile(2596, 3088), Tile(2584, 3087) to Tile(2585, 3087))
}
