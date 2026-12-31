package world.gregs.voidps.storage

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import world.gregs.voidps.engine.data.PlayerSave
import world.gregs.voidps.engine.data.exchange.Claim
import world.gregs.voidps.engine.data.exchange.ExchangeOffer
import world.gregs.voidps.engine.data.exchange.OfferState
import world.gregs.voidps.engine.data.file.FileStorage
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Qualification only: native file and SQL storage, a real temporary PostgreSQL instance, no live saves. */
class LobbyMigrationQualificationTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun `Synthetic file account survives database migration outage and restart`() {
        val files = root.resolve("files").toFile().apply { mkdirs() }
        val source = FileStorage(files)
        val fixture = StorageTest.save.copy(
            name = "qualification",
            variables = StorageTest.save.variables + mapOf(
                "display_name" to "Qualification",
                "unstable_foundations" to 40,
                "qualification_house_state" to listOf("room_a", "room_b"),
                "qualification_loan_end" to 1800000000000L,
                "qualification_custom_flag" to true,
            ),
            offers = Array(6) { if (it == 0) ExchangeOffer(1, "item", 4, 123, OfferState.OpenSell, 1, 321) else ExchangeOffer() },
        )
        source.save(listOf(fixture))
        val expected = assertNotNull(source.load(fixture.name))
        val data = root.resolve("postgres")
        fun start(port: Int) = EmbeddedPostgres.builder().setDataDirectory(data).setCleanDataDirectory(false).setPort(port).start()
        fun connect(pg: EmbeddedPostgres) = DatabaseStorage.connect("postgres", "password", "org.postgresql.Driver", pg.getJdbcUrl("postgres", "postgres"), 2)
        var pg: EmbeddedPostgres? = start(0)
        try {
            val port = pg!!.port
            connect(pg!!)
            val storage = DatabaseStorage()
            assertTrue(storage.create(expected))
            storage.saveClaims(mapOf(1 to Claim(1, 123)))
            verify(expected, assertNotNull(storage.load(expected.name)))
            assertEquals(mapOf(1 to Claim(1, 123)), storage.claims())
            pg!!.close()
            pg = null
            assertFails { storage.save(listOf(expected.copy(tile = world.gregs.voidps.type.Tile(3000, 3000)))) }
            pg = start(port)
            connect(pg!!)
            val reopened = DatabaseStorage()
            verify(expected, assertNotNull(reopened.load(expected.name)))
            assertEquals(mapOf(1 to Claim(1, 123)), reopened.claims())
            assertTrue(source.exists(expected.name))
            verify(expected, assertNotNull(source.load(expected.name)))
        } finally {
            pg?.close()
        }
    }

    private fun verify(expected: PlayerSave, actual: PlayerSave) {
        assertEquals(expected.name, actual.name)
        assertEquals(expected.password, actual.password)
        assertEquals(expected.tile, actual.tile)
        assertContentEquals(expected.experience, actual.experience)
        assertEquals(expected.blocked, actual.blocked)
        assertContentEquals(expected.levels, actual.levels)
        assertEquals(expected.male, actual.male)
        assertContentEquals(expected.looks, actual.looks)
        assertContentEquals(expected.colours, actual.colours)
        assertEquals(expected.variables, actual.variables)
        assertEquals(expected.inventories.keys, actual.inventories.keys)
        expected.inventories.forEach { (key, inventory) -> assertContentEquals(inventory, actual.inventories[key]) }
        assertEquals(expected.friends, actual.friends)
        assertEquals(expected.ignores, actual.ignores)
        assertContentEquals(expected.offers, actual.offers)
        assertEquals(expected.history, actual.history)
        assertEquals(expected.kills, actual.kills)
        assertEquals(expected.records, actual.records)
        assertEquals(expected.recentEvents, actual.recentEvents)
    }
}
