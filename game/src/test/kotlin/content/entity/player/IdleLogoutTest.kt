package content.entity.player

import WorldTest
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.GameLoop
import world.gregs.voidps.engine.client.instruction.InstructionHandlers
import world.gregs.voidps.engine.client.instruction.InstructionTask
import world.gregs.voidps.engine.client.variable.start
import world.gregs.voidps.engine.client.variable.stop
import world.gregs.voidps.engine.data.AccountManager
import world.gregs.voidps.engine.data.Settings
import world.gregs.voidps.engine.data.Worlds
import world.gregs.voidps.engine.get
import world.gregs.voidps.network.client.instruction.InputActivity
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal class IdleLogoutTest : WorldTest() {

    @Test
    fun `Idle timeout is opt in and sends player to lobby at threshold`() {
        val (player, _) = createClient("idler")
        val accounts = mockk<AccountManager>(relaxed = true)
        val task = IdleLogoutTask(accounts, Worlds.Single)
        player.lastInputTick = GameLoop.tick - 1000
        task.run()
        coVerify(exactly = 0) { accounts.logout(any(), any(), any()) }

        Settings.load(mapOf("world.players.idleLogoutMinutes" to "10"))
        player.lastInputTick = GameLoop.tick - 999
        task.run()
        coVerify(exactly = 0) { accounts.logout(any(), any(), any()) }
        player.lastInputTick--
        task.run()
        coVerify(exactly = 1) { accounts.logout(player, true, true) }
    }

    @Test
    fun `Input resets timer but combat protection only defers logout`() {
        val (player, _) = createClient("idler")
        val accounts = mockk<AccountManager>(relaxed = true)
        val task = IdleLogoutTask(accounts, Worlds.Single)
        val instructions = InstructionTask(get<InstructionHandlers>())
        Settings.load(mapOf("world.players.idleLogoutMinutes" to "5"))
        player.lastInputTick = GameLoop.tick - 501
        assertTrue(player.instructions.trySend(InputActivity).isSuccess)
        instructions.run()
        assertEquals(GameLoop.tick, player.lastInputTick)
        task.run()
        coVerify(exactly = 0) { accounts.logout(any(), any(), any()) }

        player.lastInputTick = GameLoop.tick - 500
        player.start("under_attack", 10)
        task.run()
        coVerify(exactly = 0) { accounts.logout(any(), any(), any()) }
        player.stop("under_attack")
        task.run()
        coVerify(exactly = 1) { accounts.logout(player, true, true) }
    }
}
