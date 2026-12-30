package world.gregs.voidps.engine.client.ui

import io.mockk.*
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import world.gregs.voidps.engine.client.sendScript
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.queue.weakQueue
import world.gregs.voidps.engine.suspend.Suspension

class CombatInterfaceCloseTest {

    private lateinit var player: Player

    @BeforeEach
    fun setup() {
        player = Player()
        player.interfaces = mockk(relaxed = true)
        every { player.interfaces.get(any()) } returns null
        mockkStatic("world.gregs.voidps.engine.client.EncodeExtensionsKt")
        every { player.sendScript("close_entry") } just Runs
    }

    @AfterEach
    fun teardown() {
        unmockkStatic("world.gregs.voidps.engine.client.EncodeExtensionsKt")
    }

    @Test
    fun `Combat without server input preserves the client private message prompt`() {
        player.weakQueue("interruptible") {}
        assertFalse(player.closeInterfacesForCombat())
        verify(exactly = 0) { player.sendScript("close_entry") }
        assertFalse(player.queue.contains("interruptible"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["dialogue_box", "dialogue_box_small", "main_screen", "underlay", "wide_screen"])
    fun `Combat still closes actual open server interfaces and entry prompts`(type: String) {
        every { player.interfaces.get(type) } returns "test_interface"
        every { player.interfaces.close("test_interface") } returns true
        assertTrue(player.closeInterfacesForCombat())
        verify(exactly = 1) { player.sendScript("close_entry") }
        verify(exactly = 1) { player.interfaces.close("test_interface") }
    }

    @ParameterizedTest
    @ValueSource(strings = ["continue", "int", "string", "name"])
    fun `Combat still interrupts server owned input`(type: String) {
        player.suspension = when (type) {
            "continue" -> Suspension.Continue(mockk())
            "int" -> Suspension.IntEntry(mockk())
            "string" -> Suspension.StringEntry(mockk())
            else -> Suspension.NameEntry(mockk())
        }
        player.closeInterfacesForCombat()
        assertNull(player.suspension)
        verify(exactly = 1) { player.sendScript("close_entry") }
    }

    @Test
    fun `Explicit interface and dialogue closing retain their existing behavior`() {
        player.closeInterfaces()
        player.closeDialogue()
        verify(exactly = 2) { player.sendScript("close_entry") }
    }
}
