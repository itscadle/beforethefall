package world.gregs.voidps.web.site

import kotlinx.html.p
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import world.gregs.voidps.web.site.components.hostedWorld
import java.io.File

class SiteThemeTest {

    @Test
    fun `operator local settings persist theme and hosted world without importing credentials`(@TempDir directory: File) {
        val art = File(directory, "art").apply { mkdirs() }
        for (name in ClassicArt.files) File(art, name).writeText(name)
        val config = File(directory, "game.properties")
        config.writeText(
            "web.site.theme=classic\nweb.site.classic.art=${art.invariantSeparatorsPath}\n" +
                "web.site.local.world=true\nweb.site.local.name=Example\nweb.site.local.address=example.invalid:43598\nnetwork.secret=not-a-site-setting\n",
        )
        val options = SiteTheme.localSettings(config)
        assertEquals("classic", options[SiteTheme.SETTING])
        assertEquals(art.invariantSeparatorsPath, options[ClassicArt.SETTING])
        assertEquals("true", options[SiteTheme.LOCAL_WORLD])
        assertEquals("Example", options[SiteTheme.LOCAL_NAME])
        assertEquals("example.invalid:43598", options[SiteTheme.LOCAL_ADDRESS])
        assertFalse(options.containsKey("network.secret"))
        val world = hostedWorld(options.getValue(SiteTheme.LOCAL_NAME), options.getValue(SiteTheme.LOCAL_ADDRESS))
        assertEquals("same-origin", world.web)
        assertEquals("Example", world.name)
        assertEquals("example.invalid:43598", world.address)
    }

    @Test
    fun `missing or invalid optional local settings fall back without blocking generation`(@TempDir directory: File) {
        val config = File(directory, "game.properties")
        assertTrue(SiteTheme.localSettings(config).isEmpty())
        config.writeText("web.site.theme=invalid\nweb.site.classic.art=/missing/directory\nweb.site.local.world=invalid\n")
        assertTrue(SiteTheme.localSettings(config).isEmpty())
    }

    @Test
    fun `modern remains default and only classic includes additional style`() {
        assertNull(SiteTheme.argument(emptyArray()))
        val modern = voidPage("Test", theme = SiteTheme.MODERN) { p { +"content" } }
        assertFalse(modern.contains("data-theme"))
        assertFalse(modern.contains("classic.css"))
        val classic = voidPage("Test", theme = SiteTheme.CLASSIC) { p { +"content" } }
        assertTrue(classic.contains("data-theme=\"classic\""))
        assertTrue(classic.contains("style/classic.css"))
        assertTrue(classic.contains("style/base.css"))
        assertTrue(classic.contains("content"))
    }

    @Test
    fun `classic asset path works for nested pages`() {
        val page = voidPage("Docs", assetPrefix = "../", theme = SiteTheme.CLASSIC) { p { +"Docs" } }
        assertTrue(page.contains("../style/classic.css"))
        assertTrue(page.contains("../js/void.js"))
    }

    @Test
    fun `only accepted themes can be selected`() {
        assertEquals(SiteTheme.CLASSIC, SiteTheme.argument(arrayOf("--theme=classic")))
        assertEquals(SiteTheme.MODERN, SiteTheme.argument(arrayOf("--theme=modern")))
        assertThrows(IllegalArgumentException::class.java) { SiteTheme.argument(arrayOf("--theme=invalid")) }
        assertThrows(IllegalArgumentException::class.java) { SiteTheme.argument(arrayOf("bad")) }
        val args = arrayOf("--theme=classic", "--art=/local/art")
        assertEquals(SiteTheme.CLASSIC, SiteTheme.argument(args))
        assertEquals("/local/art", SiteTheme.artArgument(args))
        assertThrows(IllegalArgumentException::class.java) { SiteTheme.artArgument(arrayOf("--art=")) }
    }

    @Test
    fun `homepage links native features and world count without a new backend`() {
        val page = ClassicWebsite.homePage()
        for (link in listOf("play.html", "worlds.html", "hiscores.html", "exchange.html", "log.html", "world-map.html", "docs/index.html")) {
            assertTrue(page.contains("href=\"$link\""), link)
        }
        assertTrue(page.contains("voidFetchInfo(window.location.origin)"))
        assertTrue(page.contains("class=\"classic-submenu\""))
        assertTrue(page.contains("Game Guide links"))
        assertTrue(page.contains("classic-touch-menu-trigger"))
        assertTrue(page.contains("aria-controls=\"classic-menu-3\""))
        assertTrue(page.contains("classic-submenu-open"))
        assertTrue(page.contains("openMenu = -1"))
        assertTrue(page.contains("Community links"))
        assertTrue(page.contains("color-scheme"))
        assertTrue(page.contains("action=\"docs/index.html\""))
        assertTrue(page.contains("name=\"q\""))
        assertTrue(page.contains("World status unavailable"))
        assertTrue(page.contains("images/repository-bg.png"))
    }

    @Test
    fun `copy only approved static artwork`(@TempDir directory: File) {
        val source = File(directory, "source").apply { mkdirs() }
        val output = File(directory, "output").apply { mkdirs() }
        assertThrows(IllegalArgumentException::class.java) { ClassicArt.validate(source) }
        for (name in ClassicArt.files) {
            File(source, name).writeText(name)
        }
        File(source, "external.js").writeText("not imported")
        ClassicArt.copy(source, output)
        val copied = File(output, "classic-art")
        assertEquals(ClassicArt.files.toSet(), copied.list()!!.toSet())
        assertEquals("head.jpg", File(copied, "head.jpg").readText())
        assertFalse(File(copied, "external.js").exists())
    }

    @Test
    fun `operator public client keys are published without private keys`(@TempDir directory: File) {
        val login = "b" + "0".repeat(254) + "1"
        val js5 = "c" + "0".repeat(254) + "3"
        val config = File(directory, "game.properties")
        config.writeText("world.id=16\nsecurity.game.modulus=$login\nsecurity.file.modulus=$js5\nsecurity.game.private=never-export\nsecurity.file.private=never-export\n")
        val options = SiteTheme.localSettings(config)
        assertEquals("16", options["world.id"])
        assertEquals(login, options[SiteTheme.LOGIN_MODULUS])
        assertEquals(js5, options[SiteTheme.JS5_MODULUS])
        assertFalse(options.values.contains("never-export"))
        val world = hostedWorld("Example", "example.invalid:43594", login, js5, worldNumber = 16)
        assertEquals(16, world.number)
        assertEquals(login, world.loginModulus)
        assertEquals(js5, world.js5Modulus)
        assertNull(hostedWorld("Example", "example.invalid:43594", "bad", null).loginModulus)
    }

    @Test
    fun `hosted lobby is opt-in and its metadata is published`(@TempDir directory: File) {
        val config = File(directory, "game.properties")
        config.writeText("web.site.local.lobby=true\n")
        assertEquals("true", SiteTheme.localSettings(config)[SiteTheme.LOCAL_LOBBY])
        assertTrue(hostedWorld("Example", "example.invalid:43594", lobby = true).lobby)
        assertFalse(hostedWorld("Example", "example.invalid:43594").lobby)
        config.writeText("web.site.local.lobby=invalid\n")
        assertNull(SiteTheme.localSettings(config)[SiteTheme.LOCAL_LOBBY])
    }
}
