package content.entity.combat

import WorldTest
import content.entity.combat.hit.directHit
import content.entity.combat.hit.hit
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.network.login.protocol.encode.sendScript

class CombatPrivateMessageTest : WorldTest() {

    @Test
    fun `An incoming attack and its delayed hit do not close client-only text input`() {
        val (player, client) = createClient("private_message", emptyTile)
        val npc = createNPC("giant_rat", emptyTile.addX(4))
        mockkStatic("world.gregs.voidps.network.login.protocol.encode.ScriptEncoderKt")
        try {
            val health = player.levels.get(Skill.Constitution)
            npc.hit(player, offensiveType = "melee", damage = 1, delay = 64)
            verify(exactly = 0) { client.sendScript(101, any()) }
            tick(5)
            assertTrue(player.levels.get(Skill.Constitution) < health)
            verify(exactly = 0) { client.sendScript(101, any()) }
        } finally {
            unmockkStatic("world.gregs.voidps.network.login.protocol.encode.ScriptEncoderKt")
        }
    }

    @Test
    fun `Direct damage does not close client-only text input`() {
        val (player, client) = createClient("private_message_direct", emptyTile)
        mockkStatic("world.gregs.voidps.network.login.protocol.encode.ScriptEncoderKt")
        try {
            val health = player.levels.get(Skill.Constitution)
            player.directHit(damage = 1)
            assertTrue(player.levels.get(Skill.Constitution) < health)
            verify(exactly = 0) { client.sendScript(101, any()) }
        } finally {
            unmockkStatic("world.gregs.voidps.network.login.protocol.encode.ScriptEncoderKt")
        }
    }
}
