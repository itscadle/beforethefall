package content.minigame.castle_wars

import WorldTest
import dialogueOption
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import objectOption
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.client.instruction.InstructionHandlers
import world.gregs.voidps.engine.entity.character.player.appearance
import world.gregs.voidps.engine.get
import world.gregs.voidps.network.client.instruction.FinishRegionLoad
import world.gregs.voidps.network.login.protocol.encode.moveCamera
import world.gregs.voidps.network.login.protocol.encode.turnCamera
import world.gregs.voidps.type.Tile

internal class CastleWarsViewingOrbTest : WorldTest() {
    private val lobby = Tile(2442, 3090)

    @Test
    fun `All six views preserve minimap tiles and aim at their landmarks after region loading`() {
        mockkStatic("world.gregs.voidps.network.login.protocol.encode.CameraEncodersKt")
        try {
            val views = listOf(
                View(Tile(2416, 3089), Tile(2413, 3094), Tile(2423, 3082), 1800, 200),
                View(Tile(2383, 3118), Tile(2386, 3113), Tile(2376, 3125), 1800, 200),
                View(Tile(2407, 3101), Tile(2412, 3094), Tile(2405, 3102), 1500),
                View(Tile(2392, 3106), Tile(2387, 3113), Tile(2394, 3105), 1500),
                View(Tile(2373, 3088), Tile(2370, 3079), Tile(2378, 3086), 1800),
                View(Tile(2423, 3123), Tile(2429, 3128), Tile(2421, 3121), 1800),
            )
            val orb = createObject("viewing_orb_castle_wars", lobby.addX(1))
            for ((index, view) in views.withIndex()) {
                val (player, client) = createClient("spectator_$index", lobby)
                val viewport = player.viewport!!
                viewport.lastLoadZone = lobby.zone
                viewport.loaded = true
                player.objectOption(orb, "Use")
                tick(3)
                if (index >= 3) {
                    player.dialogueOption("line4")
                    tick(2)
                }
                viewport.loaded = false
                player.dialogueOption("line${index % 3 + 1}")
                tick(2)

                assertEquals(view.tile, player.tile)
                assertTrue(player.appearance.hidden)
                verify(exactly = 0) { client.moveCamera(any(), any(), any(), any(), any()) }
                verify(exactly = 0) { client.turnCamera(any(), any(), any(), any(), any()) }

                get<InstructionHandlers>().handle(player, FinishRegionLoad)
                tick(4)
                val base = viewport.lastLoadZone.safeMinus(viewport.zoneRadius, viewport.zoneRadius).tile
                val camera = view.camera.minus(base)
                val focus = view.focus.minus(base)
                verify(exactly = 1) { client.moveCamera(camera.x, camera.y, view.height, 232, 232) }
                verify(exactly = 1) { client.turnCamera(focus.x, focus.y, view.focusHeight, 232, 232) }

                player.dialogueOption("line5")
                tick(2)
                assertFalse(player.appearance.hidden)
                assertEquals(lobby, player.tile)
            }
        } finally {
            unmockkStatic("world.gregs.voidps.network.login.protocol.encode.CameraEncodersKt")
        }
    }

    @Test
    fun `Cancelling a loading view prevents delayed camera packets`() {
        mockkStatic("world.gregs.voidps.network.login.protocol.encode.CameraEncodersKt")
        try {
            val (player, client) = createClient("spectator", lobby)
            val viewport = player.viewport!!
            viewport.lastLoadZone = lobby.zone
            viewport.loaded = true
            val orb = createObject("viewing_orb_castle_wars", lobby.addX(1))
            player.objectOption(orb, "Use")
            tick(3)
            viewport.loaded = false
            player.dialogueOption("line1")
            tick(2)
            player.dialogueOption("line5")
            tick(2)
            get<InstructionHandlers>().handle(player, FinishRegionLoad)
            tick(4)

            verify(exactly = 0) { client.moveCamera(any(), any(), any(), any(), any()) }
            verify(exactly = 0) { client.turnCamera(any(), any(), any(), any(), any()) }
            assertEquals(lobby, player.tile)
            assertFalse(player.appearance.hidden)
        } finally {
            unmockkStatic("world.gregs.voidps.network.login.protocol.encode.CameraEncodersKt")
        }
    }

    private data class View(val tile: Tile, val camera: Tile, val focus: Tile, val height: Int, val focusHeight: Int = 0)
}
