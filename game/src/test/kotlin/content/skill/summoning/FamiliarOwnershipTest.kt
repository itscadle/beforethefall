package content.skill.summoning

import WorldTest
import content.quest.instance
import content.skill.construction.House.Companion.createHouse
import content.skill.construction.House.Companion.leaveHouse
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import world.gregs.voidps.engine.data.definition.NPCDefinitions
import world.gregs.voidps.engine.entity.Despawn
import world.gregs.voidps.engine.entity.character.move.tele
import world.gregs.voidps.engine.entity.character.npc.NPCs
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.beastOfBurden
import world.gregs.voidps.engine.map.instance.Instances
import world.gregs.voidps.type.Tile
import kotlin.test.*

class FamiliarOwnershipTest : WorldTest() {
    private val yak get() = NPCDefinitions.get("pack_yak_familiar")

    @Test
    fun `two summons in the same tick can create only one familiar`() {
        val player = createPlayer(Tile(3200, 3200))
        assertTrue(player.summonFamiliar(yak, false))
        val original = assertNotNull(player.follower)
        assertFalse(player.summonFamiliar(yak, false))
        tick(4)
        assertSame(original, player.follower)
        assertEquals(1, NPCs.count { it.id == "pack_yak_familiar" })
        assertEquals(player.index, original.ownerIndex)
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 1])
    fun `logout before summon animation leaves no orphan and restores exactly one follower`(elapsed: Int) {
        val player = createPlayer(Tile(3200, 3200), "yak_owner")
        assertTrue(player.summonFamiliar(yak, false))
        val old = assertNotNull(player.follower)
        val oldIndex = old.index
        if (elapsed > 0) tick(elapsed)
        val saved = listOf("follower_details_name", "follower_details_chathead", "familiar_details_minutes_remaining", "familiar_details_seconds_remaining")
            .associateWith { player[it, 0] }
        player["logged_out"] = true
        Despawn.player(player)
        Players.remove(player)
        tick(3)
        assertNull(NPCs.indexed(oldIndex))
        assertNull(player.follower)
        assertEquals(0, NPCs.count { it.id == "pack_yak_familiar" })
        val restored = createPlayer(Tile(3200, 3200), "yak_owner") {
            for ((key, value) in saved) it[key] = value
        }
        tick(4)
        val familiar = assertNotNull(restored.follower)
        assertEquals(restored.index, familiar.ownerIndex)
        assertEquals(1, NPCs.count { it.id == "pack_yak_familiar" })
        assertNotSame(old, familiar)
    }

    @Test
    fun `dismiss clears the follower reference and allows a new summon`() {
        val player = createPlayer(Tile(3200, 3200))
        assertTrue(player.summonFamiliar(yak, false))
        tick(4)
        val oldIndex = assertNotNull(player.follower).index
        player.dismissFamiliar()
        assertNull(player.follower)
        tick(2)
        assertNull(NPCs.indexed(oldIndex))
        assertTrue(player.summonFamiliar(yak, false))
        tick(4)
        assertEquals(1, NPCs.count { it.id == "pack_yak_familiar" })
    }

    @Test
    fun `house entry and exit retain the same follower and its supplies`() {
        val player = createPlayer(Tile(2953, 3224))
        player["house_location"] = "rimmington"
        assertTrue(player.summonFamiliar(yak, false))
        tick(4)
        val familiar = assertNotNull(player.follower)
        player.beastOfBurden.add("coins", 1000)
        player.tele(player.createHouse(false))
        tick(4)
        assertSame(familiar, player.follower)
        assertEquals(player.instance(), Instances.owner(familiar.tile))
        player.leaveHouse()
        tick(4)
        assertSame(familiar, player.follower)
        assertEquals(1, NPCs.count { it.id == "pack_yak_familiar" })
        assertEquals(1000, player.beastOfBurden.count("coins"))
        assertTrue(familiar.tile.distanceTo(player.tile) <= 15)
    }

    @Test
    fun `a reused NPC index never resolves as somebody elses familiar`() {
        val player = createPlayer(Tile(3200, 3200))
        val other = createPlayer(Tile(3202, 3202))
        assertTrue(other.summonFamiliar(yak, false))
        tick(4)
        val familiar = assertNotNull(other.follower)
        player["follower_index"] = familiar.index
        assertNull(player.follower)
        assertSame(familiar, other.follower)
    }
}
