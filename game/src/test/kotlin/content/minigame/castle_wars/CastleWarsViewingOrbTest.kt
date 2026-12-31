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
import world.gregs.voidps.network.login.protocol.encode.clearCamera
import world.gregs.voidps.network.login.protocol.encode.moveCamera
import world.gregs.voidps.network.login.protocol.encode.turnCamera
import world.gregs.voidps.type.Tile

internal class CastleWarsViewingOrbTest : WorldTest() {
    private val lobby = Tile(2442, 3090)

    @Test
    fun `All six views keep the native follow camera centred on the selected minimap tile`() {
        mockkStatic("world.gregs.voidps.network.login.protocol.encode.CameraEncodersKt")
        try {
            val views = listOf(
                Tile(2416, 3089),
                Tile(2383, 3118),
                Tile(2407, 3101),
                Tile(2392, 3106),
                Tile(2373, 3088),
                Tile(2423, 3123),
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

                assertEquals(view, player.tile)
                assertTrue(player.appearance.hidden)
                verify(exactly = 1) { client.clearCamera() }

                get<InstructionHandlers>().handle(player, FinishRegionLoad)
                tick(8)
                assertEquals(view, player.tile)
                verify(exactly = 0) { client.moveCamera(any(), any(), any(), any(), any()) }
                verify(exactly = 0) { client.turnCamera(any(), any(), any(), any(), any()) }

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
    fun `Changing views and cancelling never schedule a cinematic camera takeover`() {
        mockkStatic("world.gregs.voidps.network.login.protocol.encode.CameraEncodersKt")
        try {
            val (player, client) = createClient("spectator", lobby)
            val viewport = player.viewport!!
            viewport.lastLoadZone = lobby.zone
            viewport.loaded = true
            val orb = createObject("viewing_orb_castle_wars", lobby.addX(1))
            player.objectOption(orb, "Use")
            tick(3)
            player.dialogueOption("line1")
            tick(2)
            get<InstructionHandlers>().handle(player, FinishRegionLoad)
            player.dialogueOption("line2")
            tick(2)
            get<InstructionHandlers>().handle(player, FinishRegionLoad)
            tick(8)
            assertEquals(Tile(2383, 3118), player.tile)
            player.dialogueOption("line5")
            tick(2)
            get<InstructionHandlers>().handle(player, FinishRegionLoad)
            tick(8)

            verify(exactly = 0) { client.moveCamera(any(), any(), any(), any(), any()) }
            verify(exactly = 0) { client.turnCamera(any(), any(), any(), any(), any()) }
            assertEquals(lobby, player.tile)
            assertFalse(player.appearance.hidden)
        } finally {
            unmockkStatic("world.gregs.voidps.network.login.protocol.encode.CameraEncodersKt")
        }
    }
}
