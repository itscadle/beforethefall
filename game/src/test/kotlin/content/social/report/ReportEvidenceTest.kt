package content.social.report

import WorldTest
import content.social.chat.ChatHistory
import content.social.chat.QuickChat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import world.gregs.voidps.engine.data.Settings
import world.gregs.voidps.network.client.instruction.ChatPrivate
import world.gregs.voidps.network.client.instruction.ChatPublic
import world.gregs.voidps.network.client.instruction.QuickChatPrivate
import world.gregs.voidps.network.client.instruction.QuickChatPublic
import world.gregs.voidps.network.client.instruction.ReportAbuse
import world.gregs.voidps.type.Tile
import java.io.File
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class ReportEvidenceTest : WorldTest() {

    @Test
    fun `Report timestamps display selected zone with correct DST and preserve UTC fallback`() {
        val previous = Settings["storage.reports.timeZone", "UTC"]
        val winter = ChatHistory.Entry(Instant.parse("2026-01-10T12:34:56Z").toEpochMilli(), 1, "public", "speaker", "Speaker", "hello")
        val summer = winter.copy(time = Instant.parse("2026-07-10T12:34:56Z").toEpochMilli())
        try {
            Settings.load(mapOf("storage.reports.timeZone" to "America/New_York"))
            assertEquals("[2026-01-10 07:34:56 -05:00] public: Speaker: hello", winter.format(ChatHistory.evidenceFormatter()))
            assertEquals("[2026-07-10 08:34:56 -04:00] public: Speaker: hello", summer.format(ChatHistory.evidenceFormatter()))
            for (zone in listOf("UTC", "Not/AZone")) {
                Settings.load(mapOf("storage.reports.timeZone" to zone))
                assertEquals("[2026-01-10 12:34:56 Z] public: Speaker: hello", winter.format(ChatHistory.evidenceFormatter()))
            }
            assertEquals("[12:34:56] public: Speaker: hello", winter.format())
        } finally {
            Settings.load(mapOf("storage.reports.timeZone" to previous))
        }
    }

    @Test
    fun `Report file includes witnessed public and both directions of private chat only`(@TempDir directory: File) = runTest {
        val (reporter, _) = createClient("evreporter", Tile(10, 10))
        val (accused, _) = createClient("evaccused", Tile(11, 10))
        val (witness, _) = createClient("evwitness", Tile(12, 10))
        val (distant, _) = createClient("evdistant", Tile(100, 100))
        reporter.instructions.send(ChatPublic("reporter line", 0))
        tick()
        accused.instructions.send(ChatPublic("accused line", 0))
        tick()
        witness.instructions.send(ChatPublic("context line", 0))
        tick()
        distant.instructions.send(ChatPublic("remote line must not leak", 0))
        tick()
        reporter.instructions.send(ChatPrivate(accused.accountName, "private outbound"))
        tick()
        accused.instructions.send(ChatPrivate(reporter.accountName, "private inbound"))
        tick()
        accused.instructions.send(ChatPrivate(witness.accountName, "unrelated private must not leak"))
        tick()
        reporter.instructions.send(ChatPrivate(witness.accountName, "reporter's unrelated private must not leak"))
        tick()
        ChatHistory.clear(accused.accountName) // Reporter retains evidence even after accused's history is cleared on logout.

        val evidence = ChatHistory.evidence(reporter.accountName, accused.accountName)
        assertEquals(5, evidence.size, evidence.toString())
        assertTrue(evidence[0].endsWith("Reporter line"))
        assertTrue(evidence[1].endsWith("Accused line"))
        assertTrue(evidence[2].endsWith("Context line"))
        assertTrue(evidence[3].endsWith("private outbound"))
        assertTrue(evidence[4].endsWith("private inbound"))
        assertTrue(evidence[3].contains("->"))
        assertTrue(evidence[4].contains("->"))

        Settings.load(mapOf("storage.disabled" to "false", "storage.reports.path" to directory.absolutePath))
        try {
            reporter.instructions.send(ReportAbuse(accused.accountName, 15, 0, "test"))
            tick()
            val deadline = System.nanoTime() + 5_000_000_000L
            var fileText = ""
            while (System.nanoTime() < deadline) {
                fileText = directory.listFiles()?.firstOrNull()?.readText().orEmpty()
                if (fileText.contains("private inbound") && fileText.trimEnd().endsWith("]")) break
                Thread.sleep(10)
            }
            assertEquals(
                evidence.mapIndexed { index, line -> "    \"$line\"" + if (index == evidence.lastIndex) "" else "," },
                fileText.substringAfter("evidence = [\n").substringBefore("\n]").lines(),
            )
            assertFalse(fileText.contains("must not leak"), fileText)
        } finally {
            Settings.load(mapOf("storage.disabled" to "true", "storage.reports.path" to "reports/"))
        }
    }

    @Test
    fun `Bystander public messages do not use participant allowance and private has separate allowance`() {
        val reporter = createPlayer(name = "capreporter")
        val accused = createPlayer(name = "capaccused")
        val witness = createPlayer(name = "capwitness")
        repeat(25) { index ->
            val sender = if (index % 2 == 0) reporter else accused
            val message = ChatHistory.publicMessage(sender, "participant-$index")
            if (sender != reporter) ChatHistory.observePublic(reporter, message)
            ChatHistory.observePublic(reporter, ChatHistory.publicMessage(witness, "context-$index"))
            ChatHistory.privateMessage(reporter, accused, "direct-$index")
        }
        val evidence = ChatHistory.evidence(reporter.accountName, accused.accountName)
        assertEquals(20, evidence.count { it.contains("participant-") })
        assertEquals(20, evidence.count { it.contains("context-") })
        assertEquals(20, evidence.count { it.contains("direct-") })
        assertFalse(evidence.any { it.endsWith("participant-4") })
        assertTrue(evidence.any { it.endsWith("participant-5") })
        assertTrue(evidence.any { it.endsWith("participant-24") })
    }

    @Test
    fun `Quick Chat is decoded for both public and private evidence`() = runTest {
        val (reporter, _) = createClient("qreporter", Tile(10, 10))
        val (accused, _) = createClient("qaccused", Tile(11, 10))
        val definitions = scripts.filterIsInstance<QuickChat>().single().phrases.definitions
        val phrase = definitions.indexOfFirst { (it.types == null || it.types!!.isEmpty()) && it.stringParts?.singleOrNull()?.isNotBlank() == true }
        assertTrue(phrase >= 0)
        val expected = definitions[phrase].stringParts!!.single()
        accused.instructions.send(QuickChatPublic(0, phrase, byteArrayOf()))
        tick()
        reporter.instructions.send(QuickChatPrivate(accused.accountName, phrase, byteArrayOf()))
        tick()
        val evidence = ChatHistory.evidence(reporter.accountName, accused.accountName)
        assertEquals(2, evidence.size, evidence.toString())
        assertTrue(evidence[0].contains("public:"))
        assertTrue(evidence[1].contains("private:"))
        assertTrue(evidence.all { it.endsWith(expected) }, evidence.toString())
    }

    @Test
    fun `Ignored or unseen messages are not evidence`() = runTest {
        val (reporter, _) = createClient("igreporter", Tile(10, 10))
        val (accused, _) = createClient("igaccused", Tile(11, 10))
        reporter.ignores.add(accused.accountName)
        accused.instructions.send(ChatPublic("ignored public", 0))
        tick()
        accused.instructions.send(ChatPrivate(reporter.accountName, "blocked private"))
        tick()
        assertTrue(ChatHistory.evidence(reporter.accountName, accused.accountName).isEmpty())
    }
}
