import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import world.gregs.voidps.engine.data.Settings
import world.gregs.voidps.engine.data.definition.QuestDefinitions
import world.gregs.voidps.web.WebServer
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.file.Path
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

internal class OptionalWebsiteTest {

    @TempDir
    lateinit var pages: Path

    @AfterEach
    fun clearSettings() {
        Settings.clear()
    }

    @Test
    fun `disabled website is never started`() {
        var called = false
        assertNull(
            Main.startOptionalWebsite(false) {
                called = true
                "website"
            },
        )
        assertFalse(called)
    }

    @Test
    fun `healthy website is retained for normal shutdown`() {
        val website = Any()
        assertSame(website, Main.startOptionalWebsite(true) { website })
    }

    @Test
    fun `unavailable website returns normally`() {
        assertNull(Main.startOptionalWebsite<String>(true) { null })
        assertNull(Main.startOptionalWebsite<String>(true) { throw IllegalArgumentException("invalid web port") })
    }

    @Test
    fun `coroutine cancellation is not swallowed`() {
        assertFailsWith<CancellationException> {
            Main.startOptionalWebsite<String>(true) { throw CancellationException("shutdown") }
        }
    }

    @Test
    fun `occupied HTTP port cannot fail optional website startup or close game listener`() {
        Settings.load(mapOf("web.server.pages" to pages.toString()))
        ServerSocket().use { game ->
            game.reuseAddress = false
            game.bind(InetSocketAddress(0))
            ServerSocket().use { occupied ->
                occupied.reuseAddress = false
                occupied.bind(InetSocketAddress(0))
                val website = WebServer(null, occupied.localPort, "localhost", game.localPort, mockk(relaxed = true), QuestDefinitions(), mockk(relaxed = true))
                try {
                    val result = Main.startOptionalWebsite(true) {
                        website.start(wait = false)
                        website
                    }
                    assertNull(result)
                    assertTrue(game.isBound)
                    assertFalse(game.isClosed)
                    assertTrue(occupied.isBound)
                    assertFalse(occupied.isClosed)
                } finally {
                    website.stop()
                }
            }
        }
    }
}
