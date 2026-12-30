package world.gregs.voidps.web.site

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SiteContentTest {
    @Test
    fun `custom content is escaped and rendered with only referenced images`(@TempDir directory: File) {
        val images = File(directory, "images").apply { mkdirs() }
        File(images, "banner.png").writeText("example")
        File(images, "unused.png").writeText("unused")
        val config = File(directory, "content.json")
        config.writeText(
            """
            {
              "name":"Test Realm",
              "tagline":"Explore the world",
              "favicon":"banner.png",
              "links":{"https://github.com/GregHib/void":"https://example.org/project"},
              "slides":[{"title":"A <new> adventure","description":"Discover","image":"banner.png","link":"play.html"}],
              "posts":[{"id":"update","title":"A new update","summary":"Summary","body":"A <script> is plain text.","date":"9 Jan 2011"}],
              "topics":[{"title":"Community forum","link":"https://example.org/forum"}],
              "poll":{"question":"Next update?","choices":["Skills","Quests"],"voteLink":"https://example.org/poll"}
            }
            """.trimIndent(),
        )
        val output = File(directory, "output").apply { mkdirs() }
        try {
            SiteContent.configure(config)
            val page = ClassicWebsite.homePage()
            assertTrue(page.contains("Test Realm - 2011"))
            assertTrue(page.contains("A &lt;new&gt; adventure"))
            assertTrue(page.contains("custom-content/banner.png"))
            assertTrue(page.contains("posts.html#update"))
            assertTrue(page.contains("https://example.org/project"))
            assertTrue(page.contains("https://example.org/forum"))
            assertTrue(page.contains("https://example.org/poll"))
            assertTrue(page.contains("Next update?"))
            SiteContent.copyImages(output)
            assertTrue(File(output, "custom-content/banner.png").isFile)
            assertFalse(File(output, "custom-content/unused.png").exists())
            SiteContent.writePosts(output)
            assertTrue(File(output, "posts.html").readText().contains("&lt;script&gt;"))
            assertFalse(File(output, "posts.html").readText().contains("<script> is plain text."))
        } finally {
            SiteContent.configure(null)
        }
    }

    @Test
    fun `unsafe paths and executable links are rejected`(@TempDir directory: File) {
        for (link in listOf("javascript:alert(1)", "//evil.example", "../secret", "https://user:password@example.org")) {
            assertFalse(SiteContent.safeLink(link), link)
        }
        assertTrue(SiteContent.safeLink("https://example.org/news"))
        assertTrue(SiteContent.safeLink("play.html"))
        assertThrows(IllegalArgumentException::class.java) {
            SiteContent.validate(WebsiteContent(favicon = "../secret.png"))
        }
        val bad = File(directory, "content.json").apply { writeText("invalid") }
        try {
            SiteContent.configure(bad)
            assertEquals("Void", SiteContent.current.name)
        } finally {
            SiteContent.configure(null)
        }
    }

    @Test
    fun `empty content keeps native feature links and truthful optional panels`() {
        SiteContent.configure(null)
        val page = ClassicWebsite.homePage()
        assertTrue(page.contains("Hot Forum Topics"))
        assertTrue(page.contains("No active poll."))
        assertTrue(page.contains("Void - 2011"))
    }
}
