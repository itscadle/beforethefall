package world.gregs.voidps.web.site

import org.junit.jupiter.api.Test
import world.gregs.voidps.cache.definition.Params
import world.gregs.voidps.cache.definition.data.NPCDefinition
import world.gregs.voidps.engine.data.definition.NPCDefinitions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue

class GameDataTest {
    @Test
    fun `Nex has exactly one website tile and a portrait`() {
        val ids = listOf("nex", "nex_soul_split", "nex_deflect_melee", "nex_wrath")
        NPCDefinitions.set(
            ids.mapIndexed { index, id -> NPCDefinition(id = index, name = "Nex", stringId = id, params = mapOf(Params.CATEGORIES to setOf("boss"))) }.toTypedArray(),
            ids.mapIndexed { index, id -> id to index }.toMap(),
        )
        try {
            val data = GameData()
            assertEquals(listOf("nex" to "Nex"), data.bosses)
            assertTrue(data.script().contains("\"id\":\"nex\",\"name\":\"Nex\""))
            assertEquals("images/boss/nex.png", GameData.bossIcon("Nex"))
            assertNotNull(javaClass.getResource("/static/images/boss/nex.png"))
        } finally {
            NPCDefinitions.clear()
        }
    }
}
